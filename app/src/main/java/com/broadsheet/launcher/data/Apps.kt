package com.broadsheet.launcher.data

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import android.provider.Settings as AndroidSettings
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** A launchable activity. [key] is stable across launches: "package/class#userSerial". */
data class AppEntry(
    val key: String,
    val label: String,
    val component: ComponentName,
    val user: UserHandle,
    val isWork: Boolean,
)

object AppKey {
    fun of(component: ComponentName, serial: Long) = "${component.flattenToString()}#$serial"
    fun component(key: String): ComponentName? =
        ComponentName.unflattenFromString(key.substringBefore('#'))
}

class AppRepository(private val context: Context, private val store: Store) {
    private val launcherApps = context.getSystemService(LauncherApps::class.java)
    private val userManager = context.getSystemService(UserManager::class.java)
    private val _apps = MutableStateFlow<List<AppEntry>>(emptyList())
    /** Every launchable app (hidden ones included), sorted by system label. */
    val apps: StateFlow<List<AppEntry>> = _apps
    private val infoByKey = ConcurrentHashMap<String, LauncherActivityInfo>()
    private val iconCache = ConcurrentHashMap<String, Bitmap>()
    val iconPacks = IconPacks(context)

    private val callback = object : LauncherApps.Callback() {
        override fun onPackageRemoved(p: String?, u: UserHandle?) = reload()
        override fun onPackageAdded(p: String?, u: UserHandle?) = reload()
        override fun onPackageChanged(p: String?, u: UserHandle?) = reload()
        override fun onPackagesAvailable(p: Array<out String>?, u: UserHandle?, r: Boolean) = reload()
        override fun onPackagesUnavailable(p: Array<out String>?, u: UserHandle?, r: Boolean) = reload()
    }

    init {
        launcherApps.registerCallback(callback, Handler(Looper.getMainLooper()))
        reload()
    }

    fun reload() {
        val list = mutableListOf<AppEntry>()
        infoByKey.clear()
        iconCache.clear()
        for (user in userManager.userProfiles) {
            val serial = userManager.getSerialNumberForUser(user)
            for (info in launcherApps.getActivityList(null, user)) {
                if (info.componentName.packageName == context.packageName) continue
                val key = AppKey.of(info.componentName, serial)
                infoByKey[key] = info
                list += AppEntry(key, info.label.toString(), info.componentName, user, user != Process.myUserHandle())
            }
        }
        _apps.value = list.sortedBy { it.label.lowercase() }
        // First run (or first run after an upgrade): put the six everyday apps on the page.
        DefaultApps.ensurePlaced(context, store, _apps.value)
    }

    /** Label for a tile or panel entry: the user's rename, else the role name ("Browser"), else the app's own. */
    fun labelOf(key: String, role: AppRole?): String =
        store.state.value.apps[key]?.label?.takeIf { it.isNotBlank() } ?: role?.title ?: labelOf(key)

    fun labelOf(key: String): String {
        val meta = store.state.value.apps[key]
        return meta?.label?.takeIf { it.isNotBlank() } ?: infoByKey[key]?.label?.toString()
            ?: AppKey.component(key)?.packageName ?: "App"
    }

    fun entry(key: String) = _apps.value.firstOrNull { it.key == key }

    fun launch(key: String, bounds: android.graphics.Rect? = null): Boolean {
        val e = entry(key) ?: return false
        return try {
            if (e.user == Process.myUserHandle()) {
                // Same launch intent the system launcher sends.
                context.startActivity(
                    Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(e.component)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
                        .also { if (bounds != null) it.sourceBounds = bounds }
                )
            } else {
                launcherApps.startMainActivity(e.component, e.user, bounds, null)
            }
            store.update { s -> s.copy(launchCounts = s.launchCounts + (key to (s.launchCounts[key] ?: 0) + 1)) }
            true
        } catch (_: Exception) { false }
    }

    fun openAppInfo(key: String) {
        val e = entry(key) ?: return
        try { launcherApps.startAppDetailsActivity(e.component, e.user, null, null) } catch (_: Exception) {}
    }

    fun uninstall(key: String) {
        val pkg = AppKey.component(key)?.packageName ?: return
        context.startActivity(
            Intent(Intent.ACTION_DELETE, Uri.parse("package:$pkg")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    /**
     * The top-six panel: the same six apps in the same order every time (Phone, Messages,
     * Browser, Settings, Photos, Camera, as found on this phone). If none could be found,
     * falls back to the six most-opened apps (counted only inside Broadsheet).
     */
    fun topSix(): List<Shortcut> {
        val s = store.state.value
        val installed = _apps.value.map { it.key }.toSet()
        val fixed = s.topSix.filterNotNull().filter { it.appKey in installed }
        if (fixed.isNotEmpty()) return fixed
        val visible = _apps.value.filter { s.apps[it.key]?.hidden != true }
        return visible.sortedWith(compareByDescending<AppEntry> { s.launchCounts[it.key] ?: 0 }.thenBy { it.label.lowercase() })
            .take(6).map { Shortcut(it.key) }
    }

    /**
     * Icon for an app, already in the house style: a user-chosen icon, then the icon pack,
     * then the app's own monochrome layer, then its normal icon. Colour is removed at draw time.
     */
    fun icon(key: String, sizePx: Int): Bitmap? {
        val meta = store.state.value.apps[key]
        val pack = store.state.value.settings.iconPack
        val cacheKey = "$key|${meta?.icon}|$pack|$sizePx"
        iconCache[cacheKey]?.let { return it }
        val bmp = try {
            customIcon(meta?.icon, sizePx)
                ?: pack?.let { p -> AppKey.component(key)?.let { iconPacks.iconFor(p, it, sizePx) } }
                ?: infoByKey[key]?.let { systemIcon(it, sizePx) }
        } catch (_: Exception) { null }
        if (bmp != null) iconCache[cacheKey] = bmp
        return bmp
    }

    /** True when the user picked an icon for this app, or the chosen icon pack has one. */
    fun hasCustomOrPackIcon(key: String): Boolean {
        if (store.state.value.apps[key]?.icon != null) return true
        val pack = store.state.value.settings.iconPack ?: return false
        val comp = AppKey.component(key) ?: return false
        val m = iconPacks.mapping(pack)
        return m.containsKey(comp.flattenToString()) || m.containsKey("${comp.packageName}/${comp.className}")
    }

    private fun customIcon(spec: String?, sizePx: Int): Bitmap? {
        spec ?: return null
        return when {
            spec.startsWith("pack:") -> {
                val (_, pkg, name) = spec.split(":", limit = 3)
                iconPacks.drawableByName(pkg, name, sizePx)
            }
            spec.startsWith("file:") -> {
                val f = File(context.filesDir, "icons/" + spec.removePrefix("file:"))
                if (f.exists()) BitmapFactory.decodeFile(f.path) else null
            }
            else -> null
        }
    }

    private fun systemIcon(info: LauncherActivityInfo, sizePx: Int): Bitmap {
        val d: Drawable = info.getIcon(context.resources.displayMetrics.densityDpi)
        if (Build.VERSION.SDK_INT >= 33 && d is AdaptiveIconDrawable && d.monochrome != null) {
            // The app's own one-colour glyph, scaled like the launcher does it.
            val mono = d.monochrome!!
            val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            val inset = -(sizePx * 0.25f).toInt()
            mono.setBounds(inset, inset, sizePx - inset, sizePx - inset)
            mono.setTint(android.graphics.Color.BLACK)
            mono.draw(c)
            return bmp
        }
        return d.toBitmap(sizePx, sizePx)
    }

    fun clearIconCache() = iconCache.clear()

    fun openDefaultLauncherSettings() {
        context.startActivity(Intent(AndroidSettings.ACTION_HOME_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
