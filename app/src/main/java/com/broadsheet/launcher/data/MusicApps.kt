package com.broadsheet.launcher.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager

class MusicApp(val packageName: String, val label: String)

/**
 * Installed media apps, found from what they declare (as Searchlight finds them): a
 * MediaBrowserService (Spotify, YouTube Music, Pocket Casts…), a media-button receiver, or the
 * music-app category. Only apps that can be opened are offered.
 */
object MusicApps {
    private const val MEDIA_BROWSER = "android.media.browse.MediaBrowserService"

    fun installed(context: Context): List<MusicApp> {
        val pm = context.packageManager
        val packages = LinkedHashSet<String>()
        runCatching { pm.queryIntentServices(Intent(MEDIA_BROWSER), 0).forEach { packages += it.serviceInfo.packageName } }
        runCatching { pm.queryBroadcastReceivers(Intent(Intent.ACTION_MEDIA_BUTTON), 0).forEach { packages += it.activityInfo.packageName } }
        runCatching {
            pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MUSIC), 0)
                .forEach { packages += it.activityInfo.packageName }
        }
        return packages
            .filter { it != context.packageName && pm.getLaunchIntentForPackage(it) != null }
            .map { MusicApp(it, label(pm, it)) }
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.label })
    }

    fun isInstalled(context: Context, pkg: String) = context.packageManager.getLaunchIntentForPackage(pkg) != null

    fun label(context: Context, pkg: String) = label(context.packageManager, pkg)

    private fun label(pm: PackageManager, pkg: String): String = try {
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    } catch (_: PackageManager.NameNotFoundException) { pkg }

    /** Opens [pkg] with its launch intent. False if it can't be opened (uninstalled). */
    fun open(context: Context, pkg: String): Boolean {
        val i = context.packageManager.getLaunchIntentForPackage(pkg) ?: return false
        return try { context.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true } catch (_: Exception) { false }
    }
}
