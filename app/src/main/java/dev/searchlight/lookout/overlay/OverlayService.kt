package dev.searchlight.lookout.overlay

import android.accessibilityservice.AccessibilityService
import android.content.res.Configuration
import android.graphics.Rect
import android.view.WindowInsets
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.inputmethod.InputMethodManager
import dev.searchlight.lookout.LookoutApp
import dev.searchlight.lookout.data.ScreenKind
import dev.searchlight.lookout.live.SystemMonitors
import dev.searchlight.lookout.system.Haptics
import dev.searchlight.lookout.system.PauseTileService
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Everything the overlay windows need to decide where and whether to draw. */
data class OverlayEnv(
    val foregroundPkg: String? = null,
    val statusBarVisible: Boolean = true,
    val screen: ScreenKind = ScreenKind.COVER,
    val bounds: Rect = Rect(),
    val cutout: Rect? = null,
    val statusBarHeight: Int = 0,
    val landscape: Boolean = false,
    val locked: Boolean = false,
    val searchOpen: Boolean = false,
    val paused: Boolean = false,
    val density: Float = 1f,
)

/**
 * Accessibility service used for two things only:
 *  1. hosting TYPE_ACCESSIBILITY_OVERLAY windows (pill, Juice, search) over every app;
 *  2. the package name from TYPE_WINDOW_STATE_CHANGED, for hide rules and "already open".
 * canRetrieveWindowContent=false; it never reads the screen and never performs gestures.
 */
class OverlayService : AccessibilityService() {
    companion object {
        @Volatile var instance: OverlayService? = null
            private set
    }

    lateinit var wm: WindowManager
        private set
    val scope = MainScope()
    private val _env = MutableStateFlow(OverlayEnv())
    val env: StateFlow<OverlayEnv> = _env
    private var pill: PillWindow? = null
    private var juice: JuiceWindow? = null
    private var search: SearchWindow? = null
    private lateinit var monitors: SystemMonitors
    private var ignored: Set<String> = emptySet()

    override fun onServiceConnected() {
        instance = this
        wm = getSystemService(WindowManager::class.java)
        ignored = buildSet {
            add(packageName); add("com.android.systemui"); add("android")
            runCatching { getSystemService(InputMethodManager::class.java).inputMethodList.forEach { add(it.packageName) } }
        }
        updateMetrics()
        monitors = SystemMonitors(this).also { it.start() }
        scope.launch { monitors.locked.collect { l -> _env.update { it.copy(locked = l) } } }
        scope.launch {
            LookoutApp.prefs.version.collectLatest {
                val until = LookoutApp.prefs.pausedUntil
                val now = System.currentTimeMillis()
                _env.update { it.copy(paused = now < until) }
                if (now < until) {
                    delay(until - now + 50)
                    _env.update { it.copy(paused = false) }
                    PauseTileService.refresh(this@OverlayService)
                }
            }
        }
        pill = PillWindow(this).also { it.attach() }
        juice = JuiceWindow(this).also { it.attach() }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg in ignored) return
        if (_env.value.foregroundPkg != pkg) _env.update { it.copy(foregroundPkg = pkg) }
    }

    override fun onInterrupt() {}

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        updateMetrics()
    }

    fun setStatusBarVisible(v: Boolean) {
        if (_env.value.statusBarVisible != v) _env.update { it.copy(statusBarVisible = v) }
    }

    private fun updateMetrics() {
        val m = wm.currentWindowMetrics
        val insets = m.windowInsets
        val cut = insets.displayCutout?.boundingRectTop?.takeIf { !it.isEmpty }
        val sb = insets.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars()).top
        _env.update {
            it.copy(
                screen = ScreenKind.of(resources.configuration),
                bounds = Rect(m.bounds),
                cutout = cut,
                statusBarHeight = sb,
                landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE,
                density = resources.displayMetrics.density,
            )
        }
    }

    /** Pill geometry in px: centre X, top Y, width, height. */
    fun pillRectPx(): FloatArray {
        val e = _env.value
        val p = LookoutApp.prefs
        val d = e.density
        val h = p.pillH(e.screen) * d
        val w = p.pillW(e.screen) * d
        val baseCx = e.cutout?.exactCenterX() ?: (e.bounds.width() / 2f)
        val baseCy = e.cutout?.exactCenterY() ?: (if (e.statusBarHeight > 0) e.statusBarHeight / 2f else 14 * d)
        val cx = baseCx + p.pillX(e.screen) * d
        val top = (baseCy - h / 2f + p.pillY(e.screen) * d).coerceAtLeast(0f)
        return floatArrayOf(cx, top, w, h)
    }

    fun toggleSearch() { if (search != null) closeSearch() else openSearch() }

    fun openSearch() {
        if (search != null) return
        Haptics.open(this)
        _env.update { it.copy(searchOpen = true) }
        search = SearchWindow(this).also { it.attach() }
    }

    fun closeSearch() { search?.close() }

    internal fun onSearchClosed() {
        search = null
        _env.update { it.copy(searchOpen = false) }
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        teardown()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        teardown()
        super.onDestroy()
    }

    private fun teardown() {
        if (instance == null) return
        instance = null
        search?.destroy(); search = null
        pill?.destroy(); pill = null
        juice?.destroy(); juice = null
        runCatching { monitors.stop() }
        scope.cancel()
    }
}
