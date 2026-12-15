package dev.searchlight.lookout.search

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class AppEntry(
    val label: String,
    val pkg: String,
    val component: ComponentName,
    val androidCategory: Int,
    val installedAt: Long,
) {
    val norm: String = Fuzzy.normalize(label)
    val words: List<String> = norm.split(' ').filter { it.isNotEmpty() }
    val compact: String = norm.replace(" ", "")
    val initials: String = Fuzzy.initials(words)
    val key: String get() = component.flattenToShortString()
    val isGame get() = androidCategory == ApplicationInfo.CATEGORY_GAME
}

/** In-memory index of launchable apps. Rebuilt on package changes. */
class AppIndex(private val ctx: Context, private val scope: CoroutineScope) {
    private val _apps = MutableStateFlow<List<AppEntry>>(emptyList())
    val apps: StateFlow<List<AppEntry>> = _apps
    private val icons = LruCache<String, ImageBitmap>(300)
    private val gameCache = HashMap<String, Boolean>()

    fun start() {
        refresh()
        val f = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }
        ctx.registerReceiver(object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                synchronized(gameCache) { gameCache.clear() }
                refresh()
            }
        }, f, Context.RECEIVER_NOT_EXPORTED)
    }

    fun refresh() {
        scope.launch(Dispatchers.Default) { _apps.value = load() }
    }

    private fun load(): List<AppEntry> {
        val pm = ctx.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val list = pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
        return list.mapNotNull { ri ->
            val ai = ri.activityInfo ?: return@mapNotNull null
            val label = ri.loadLabel(pm)?.toString()?.trim().orEmpty().ifEmpty { ai.packageName }
            val installed = runCatching {
                pm.getPackageInfo(ai.packageName, PackageManager.PackageInfoFlags.of(0)).firstInstallTime
            }.getOrDefault(0L)
            AppEntry(label, ai.packageName, ComponentName(ai.packageName, ai.name), ai.applicationInfo.category, installed)
        }.distinctBy { it.key }.sortedBy { it.label.lowercase() }
    }

    fun byPkg(pkg: String): AppEntry? = _apps.value.firstOrNull { it.pkg == pkg }

    fun isInstalled(pkg: String): Boolean =
        runCatching { ctx.packageManager.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0)); true }.getOrDefault(false)

    fun isGame(pkg: String?): Boolean {
        if (pkg == null) return false
        synchronized(gameCache) {
            return gameCache.getOrPut(pkg) {
                runCatching {
                    val ai = ctx.packageManager.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0))
                    ai.category == ApplicationInfo.CATEGORY_GAME
                }.getOrDefault(false)
            }
        }
    }

    fun cachedIcon(key: String): ImageBitmap? = icons.get(key)

    suspend fun icon(entry: AppEntry, sizePx: Int = 128): ImageBitmap? = withContext(Dispatchers.IO) {
        icons.get(entry.key) ?: runCatching {
            ctx.packageManager.getActivityIcon(entry.component).toBitmap(sizePx, sizePx).asImageBitmap()
        }.getOrNull()?.also { icons.put(entry.key, it) }
    }

    fun packageIcon(pkg: String, sizePx: Int = 96): ImageBitmap? =
        icons.get("pkg:$pkg") ?: runCatching {
            ctx.packageManager.getApplicationIcon(pkg).toBitmap(sizePx, sizePx).asImageBitmap()
        }.getOrNull()?.also { icons.put("pkg:$pkg", it) }

    fun packageLabel(pkg: String): String = runCatching {
        val pm = ctx.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0))).toString()
    }.getOrDefault(pkg)

    fun launchIntent(entry: AppEntry): Intent = Intent(Intent.ACTION_MAIN)
        .addCategory(Intent.CATEGORY_LAUNCHER)
        .setComponent(entry.component)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
}
