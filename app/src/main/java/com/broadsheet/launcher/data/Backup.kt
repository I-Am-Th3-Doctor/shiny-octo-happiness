package com.broadsheet.launcher.data

import android.content.Context
import android.net.Uri
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

@Serializable
data class BackupFile(
    val format: String = "broadsheet-backup",
    val version: Int = 1,
    val createdAt: Long = System.currentTimeMillis(),
    val state: LauncherState,
    /** The engraved picture-tile image, PNG as base64, when the user set their own. */
    val picturePng: String? = null,
)

/**
 * Backup = settings, layout, gestures, app renames/hidden list, launch counts and the
 * picture tile. Cached weather and dismissed events are left out. App keys include the
 * component name, so tiles reconnect to the same apps once they're installed on the new phone.
 */
object Backup {
    suspend fun write(context: Context, store: Store, uri: Uri) = withContext(Dispatchers.IO) {
        // This phone's wallpaper state (and its saved previous wallpaper) doesn't travel.
        val s = store.state.value.copy(weather = null, dismissedEvents = emptySet(), wallpaper = WallpaperState())
        val pic = Engrave.pictureFile(context).takeIf { s.customPicture && it.exists() }
            ?.readBytes()?.let { Base64.encodeToString(it, Base64.NO_WRAP) }
        val text = BroadsheetJson.encodeToString(BackupFile.serializer(), BackupFile(state = s, picturePng = pic))
        context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(text.toByteArray()) }
    }

    /** Returns null on success, or a short reason on failure. */
    suspend fun restore(context: Context, store: Store, uri: Uri): String? = withContext(Dispatchers.IO) {
        try {
            val text = context.contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() }
            val file = BroadsheetJson.decodeFromString(BackupFile.serializer(), text)
            if (file.format != "broadsheet-backup") return@withContext "Not a Broadsheet backup"
            file.picturePng?.let { Engrave.pictureFile(context).writeBytes(Base64.decode(it, Base64.NO_WRAP)) }
            // Keep this phone's current weather so the page isn't blank until the next fetch.
            store.replaceAll(file.state.copy(weather = store.state.value.weather, customPicture = file.picturePng != null))
            null
        } catch (e: Exception) {
            "Couldn't read that file"
        }
    }
}
