package dev.searchlight.lookout.overlay

import android.accessibilityservice.AccessibilityButtonController
import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.res.Configuration
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.provider.Settings
import android.view.Display
import android.view.WindowInsets
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.inputmethod.InputMethodManager
import dev.searchlight.lookout.LookoutApp
import dev.searchlight.lookout.data.ScreenKind
import dev.searchlight.lookout.live.SystemMonitors
import dev.searchlight.lookout.system.Diag
import dev.searchlight.lookout.system.Diag.State
import dev.searchlight.lookout.system.Diag.Step
import dev.searchlight.lookout.system.Haptics
import dev.searchlight.lookout.system.PauseTileService
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus

/** Everything the overlay windows need to decide where and whether to draw. */
data class OverlayEnv(
    val foregroundPkg: String? = null,
    val statusBarVisible: Boolean = true,
    val screen: ScreenKind = ScreenKind.COVER,
    val bounds: Rect = Rect(0, 0, 1080, 2400),
    val cutout: Rect? = null,
    val statusBarHeight: Int = 0,
    val landscape: Boolean = false,
    val locked: Boolean = false,
    val searchOpen: Boolean = false,
    val paused: Boolean = false,
    val density: Float = 3f,
    val imeVisible: Boolean = false,
    val displayId: Int = Display.DEFAULT_DISPLAY,
)

/** Where the overlay is in its start-up, for the Setup screen. */
enum class OverlayPhase { STARTING, WAITING_FOR_PERMISSION, RUNNING, SAFE_MODE, FAILED }

/**
 * Accessibility service used for two things only:
 *  1. hosting overlay windows (pill, Juice, search) over every app;
 *  2. the package name from TYPE_WINDOW_STATE_CHANGED, for hide rules and "already open".
 * canRetrieveWindowContent=false; it never reads the screen and never performs gestures.
 *
 * Start-up is defensive: every step is guarded and recorded in [Diag]. An exception here would
 * kill the process, and Android responds by switching the service back off — so nothing may throw.
 */
class OverlayService : AccessibilityService() {
    companion object {
        @Volatile var instance: OverlayService? = null
            private set
        val phase = MutableStateFlow(OverlayPhase.STARTING)

        /** True when search can open as an overlay (otherwise use SearchActivity). */
        val overlayReady: Boolean get() = instance != null && phase.value == OverlayPhase.RUNNING

        /** Whether the system accessibility button (floating button / nav-bar icon) is claimed and shown. */
        val button = MutableStateFlow(ButtonState.NOT_CLAIMED)
    }

    enum class ButtonState { NOT_CLAIMED, CLAIMED_HIDDEN, CLAIMED_AVAILABLE }

    private var buttonCallback: AccessibilityButtonController.AccessibilityButtonCallback? = null

    lateinit var wm: WindowManager
        private set
    val scope = MainScope() + CoroutineExceptionHandler { _, t -> Diag.error("overlay coroutine", t) }
    private val _env = MutableStateFlow(OverlayEnv())
    val env: StateFlow<OverlayEnv> = _env
    var preferredWindowType = WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
    private var pill: PillWindow? = null
    private var juice: JuiceWindow? = null
    private var search: SearchWindow? = null
    private var topSix: TopSixWindow? = null
    private var monitors: SystemMonitors? = null
    private var ignored: Set<String> = emptySet()
    private var overlayJob: Job? = null

    // Folding/unfolding switches the panel under the same logical display; services don't always
    // get onConfigurationChanged for that, so listen to the display itself.
    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) {}
        override fun onDisplayRemoved(displayId: Int) {}
        override fun onDisplayChanged(displayId: Int) {
            if (displayId == Display.DEFAULT_DISPLAY && instance != null) {
                runCatching { updateMetrics() }.onFailure { Diag.error("onDisplayChanged", it) }
            }
        }
    }

    override fun onServiceConnected() {
        try {
            super.onServiceConnected()
            instance = this
            phase.value = OverlayPhase.STARTING
            Diag.step(Step.SERVICE, State.OK, "bound by the system")
            wm = getSystemService(WindowManager::class.java)
            ignored = buildSet {
                add(packageName); add("com.android.systemui"); add("android")
                runCatching { getSystemService(InputMethodManager::class.java).inputMethodList.forEach { add(it.packageName) } }
            }
            Diag.guard(Step.METRICS) { updateMetrics() }
            runCatching { getSystemService(DisplayManager::class.java).registerDisplayListener(displayListener, null) }
            Diag.guard(Step.A11Y_BUTTON) { claimAccessibilityButton() }
            monitors = Diag.guard(Step.MONITORS) {
                SystemMonitors(this).also { m ->
                    m.start()
                    scope.launch { m.locked.collect { l -> _env.update { it.copy(locked = l) } } }
                }
            }
            scope.launch {
                LookoutApp.prefs.version.collectLatest {
                    runCatching { monitors?.refreshBluetooth() }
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
            if (Diag.crashLoopDetected()) {
                phase.value = OverlayPhase.SAFE_MODE
                Diag.step(Step.PILL, State.SKIPPED, "safe mode: Lookout crashed right after the overlay started last time")
                Diag.step(Step.JUICE, State.SKIPPED, "safe mode")
                Diag.clearOverlayStart()
                return
            }
            startOverlays()
        } catch (t: Throwable) {
            // Belt and braces: keep the service alive no matter what.
            Diag.error("onServiceConnected", t)
            phase.value = OverlayPhase.FAILED
        }
    }

    /**
     * Claims the system accessibility button (floating button or nav-bar icon) as a search trigger.
     * Once claimed, a tap on it opens/closes search instead of toggling the service. Turning the
     * service itself on or off lives in Settings › Accessibility › Installed apps.
     */
    private fun claimAccessibilityButton() {
        // The XML already declares flagRequestAccessibilityButton; set it at runtime too in case an
        // older cached service info is in effect.
        serviceInfo?.let { info ->
            if (info.flags and AccessibilityServiceInfo.FLAG_REQUEST_ACCESSIBILITY_BUTTON == 0) {
                info.flags = info.flags or AccessibilityServiceInfo.FLAG_REQUEST_ACCESSIBILITY_BUTTON
                serviceInfo = info
            }
        }
        val controller = accessibilityButtonController
        val cb = object : AccessibilityButtonController.AccessibilityButtonCallback() {
            override fun onClicked(controller: AccessibilityButtonController) {
                Diag.info("Accessibility button tapped")
                try { toggleSearch() } catch (t: Throwable) {
                    Diag.error("accessibility button", t)
                    runCatching { dev.searchlight.lookout.SummonActivity.openFallback(this@OverlayService) }
                }
            }
            override fun onAvailabilityChanged(controller: AccessibilityButtonController, available: Boolean) {
                updateButtonState(available)
            }
        }
        controller.registerAccessibilityButtonCallback(cb)
        buttonCallback = cb
        updateButtonState(controller.isAccessibilityButtonAvailable)
    }

    private fun updateButtonState(available: Boolean) {
        button.value = if (available) ButtonState.CLAIMED_AVAILABLE else ButtonState.CLAIMED_HIDDEN
        Diag.step(
            Step.A11Y_BUTTON, State.OK,
            if (available) "claimed — tapping the system button opens search"
            else "claimed — not shown right now (add Lookout to the accessibility button/shortcut)",
        )
    }

    /** Waits for "Display over other apps", then creates the pill and Juice windows. */
    fun startOverlays() {
        overlayJob?.cancel()
        overlayJob = scope.launch {
            if (!Settings.canDrawOverlays(this@OverlayService)) {
                phase.value = OverlayPhase.WAITING_FOR_PERMISSION
                Diag.step(Step.OVERLAY_PERMISSION, State.WAITING, "grant “Display over other apps” in Lookout › Setup")
                while (!Settings.canDrawOverlays(this@OverlayService)) delay(1500)
            }
            Diag.step(Step.OVERLAY_PERMISSION, State.OK, "granted")
            createOverlays()
        }
    }

    private fun createOverlays() {
        destroyOverlays()
        Diag.markOverlayStart()
        Diag.guard(Step.METRICS) { updateMetrics() }
        pill = Diag.guard(Step.PILL, "type=${typeName()}") { PillWindow(this).also { it.attach() } }
        juice = Diag.guard(Step.JUICE, "type=${typeName()}") { JuiceWindow(this).also { it.attach() } }
        phase.value = if (pill == null && juice == null) OverlayPhase.FAILED else OverlayPhase.RUNNING
        if (juice != null) scope.launch {
            delay(1500)
            val st = juice?.status() ?: return@launch
            val where = "at ${st.onScreenX},${st.onScreenY} size ${st.laidOutW}×${st.laidOutH} on ${st.screenW}×${st.screenH} (${st.windowType})"
            when {
                !st.attached -> Diag.step(Step.JUICE, State.FAILED, "window not attached")
                st.visibleOnScreen == false -> Diag.step(Step.JUICE, State.FAILED, "window is off-screen: $where")
                st.lastDrawAt == 0L -> Diag.step(Step.JUICE, State.WAITING, "attached but hasn't drawn yet: $where")
                !st.shown -> Diag.step(Step.JUICE, State.OK, "drawn but hidden: ${st.hiddenBecause.joinToString("; ")}")
                else -> Diag.step(Step.JUICE, State.OK, "drawn $where")
            }
        }
        // If we're still alive after a while, the windows rendered fine: stop counting this start
        // toward crash-loop detection.
        scope.launch { delay(20_000); Diag.clearOverlayStart() }
    }

    /** Called from the Setup screen: leave safe mode / try again without toggling the service. */
    fun retryOverlays() {
        Diag.info("Retry requested from Setup")
        Diag.clearCrash()
        startOverlays()
    }

    private fun destroyOverlays() {
        runCatching { search?.destroy() }; search = null
        runCatching { topSix?.destroy() }; topSix = null
        runCatching { pill?.destroy() }; pill = null
        runCatching { juice?.destroy() }; juice = null
    }

    private fun typeName() =
        if (preferredWindowType == WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY) "accessibility overlay" else "application overlay"

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        try {
            if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
            val pkg = event.packageName?.toString() ?: return
            if (pkg in ignored) return
            if (_env.value.foregroundPkg != pkg) {
                _env.update { it.copy(foregroundPkg = pkg) }
                OverlayProof.onForeground(this, pkg)
            }
        } catch (t: Throwable) {
            Diag.error("onAccessibilityEvent", t)
        }
    }

    override fun onInterrupt() {}

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        runCatching { updateMetrics() }.onFailure { Diag.error("onConfigurationChanged", it) }
    }

    fun setStatusBarVisible(v: Boolean) {
        if (_env.value.statusBarVisible != v) _env.update { it.copy(statusBarVisible = v) }
    }

    fun setImeVisible(v: Boolean) {
        if (_env.value.imeVisible != v) _env.update { it.copy(imeVisible = v) }
    }

    /**
     * Screen size, camera cutout, orientation and cover/inner screen, read from the Display itself.
     * A service's own configuration and window metrics can lag behind a fold/unfold; the display
     * object is always the panel that's on right now, so each screen gets its own calibration.
     */
    @Suppress("DEPRECATION")
    private fun updateMetrics() {
        val display = getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)
        val dm = android.util.DisplayMetrics()
        display?.getRealMetrics(dm)
        var bounds = if (dm.widthPixels > 0 && dm.heightPixels > 0) Rect(0, 0, dm.widthPixels, dm.heightPixels) else null
        val m = runCatching { wm.currentWindowMetrics }.getOrNull()
        if (bounds == null) bounds = m?.bounds?.let { Rect(it) }?.takeIf { it.width() > 0 && it.height() > 0 }
        if (bounds == null) {
            val r = resources.displayMetrics
            bounds = Rect(0, 0, r.widthPixels.coerceAtLeast(1), r.heightPixels.coerceAtLeast(1))
            Diag.info("Display metrics empty; using resources ${bounds.width()}×${bounds.height()}")
        }
        val density = (if (dm.density > 0f) dm.density else resources.displayMetrics.density).takeIf { it > 0f } ?: 3f
        val cut = (display?.cutout ?: m?.windowInsets?.displayCutout)?.boundingRectTop?.takeIf { !it.isEmpty }
        val sb = m?.windowInsets?.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars())?.top ?: 0
        val smallestDp = minOf(bounds.width(), bounds.height()) / density
        val screen = if (smallestDp >= 600f) ScreenKind.INNER else ScreenKind.COVER
        if (cut != null) LookoutApp.prefs.setDetectedCutout(screen,
            "${cut.left},${cut.top},${cut.right},${cut.bottom}@${bounds.width()}x${bounds.height()}")
        val prev = _env.value
        _env.update {
            it.copy(
                screen = screen,
                bounds = bounds,
                cutout = cut,
                statusBarHeight = sb,
                landscape = bounds.width() > bounds.height(),
                density = density,
                displayId = display?.displayId ?: Display.DEFAULT_DISPLAY,
            )
        }
        if (prev.screen != screen || prev.bounds != bounds) {
            if (prev.foregroundPkg != null) OverlayProof.recheck(this)
            Diag.info("Display: ${screen.title} ${bounds.width()}×${bounds.height()} @${"%.2f".format(density)} cutout=${cut?.toShortString() ?: "none"}")
        }
    }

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

    /** Pill tap while media is docked: back to the app that owns the session. */
    fun openMediaSource(m: dev.searchlight.lookout.live.MediaInfo) {
        Haptics.tick(this)
        dev.searchlight.lookout.system.MediaHandoff.openSource(this, m)
    }

    /**
     * The media card was collapsed into the pill. Playback is untouched (same session, nothing
     * re-bound). If the source app is in front and supports PiP, go Home so it moves its video
     * into picture-in-picture; otherwise the pill simply carries the audio + metadata.
     */
    fun onMediaCollapsed(m: dev.searchlight.lookout.live.MediaInfo) {
        val fg = _env.value.foregroundPkg
        val pipCapable = dev.searchlight.lookout.system.MediaHandoff.supportsPip(this, m.pkg)
        val doPip = LookoutApp.prefs.pipOnCollapse && fg == m.pkg && pipCapable
        Diag.info("Media card collapsed: source=${m.pkg} front=$fg pipCapable=$pipCapable → ${if (doPip) "Home (source enters PiP)" else "pill keeps audio + metadata"}")
        if (doPip) dev.searchlight.lookout.system.MediaHandoff.goHomeForPip(this)
    }

    fun islandStatus(): IslandStatus? = pill?.status()
    fun pokeIsland() { pill?.poke() }

    fun juiceStatus(): JuiceStatus? = juice?.status()
    fun forceShowJuice(ms: Long) { juice?.forceShow(ms) }
    fun resetJuicePosition() { juice?.resetPosition() }

    fun toggleSearch() { if (search != null) closeSearch() else openSearch() }

    fun openSearch() {
        if (search != null) return
        if (phase.value != OverlayPhase.RUNNING) { dev.searchlight.lookout.SummonActivity.openFallback(this); return }
        Haptics.open(this)
        _env.update { it.copy(searchOpen = true) }
        search = Diag.guard(Step.SEARCH) { SearchWindow(this).also { it.attach() } }
        if (search == null) {
            _env.update { it.copy(searchOpen = false) }
            dev.searchlight.lookout.SummonActivity.openFallback(this)
        }
    }

    fun closeSearch() { search?.close() }

    /** The top-six apps panel, peeling out of Juice at ([xDp], [yDp]). A second call closes it. */
    fun toggleTopSix(xDp: Float, yDp: Float) {
        topSix?.let { it.close(); return }
        if (phase.value != OverlayPhase.RUNNING) return
        search?.close()
        Haptics.open(this)
        topSix = Diag.guard(Step.SEARCH) { TopSixWindow(this, dev.searchlight.lookout.ui.TopSixAnchor(xDp, yDp)).also { it.attach() } }
        Diag.info(if (topSix != null) "Top six opened from Juice" else "Top six failed to open")
    }

    internal fun onTopSixClosed() { topSix = null }

    internal fun onSearchClosed() {
        search = null
        _env.update { it.copy(searchOpen = false) }
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        Diag.info("Service unbound")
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
        phase.value = OverlayPhase.STARTING
        destroyOverlays()
        runCatching { getSystemService(DisplayManager::class.java).unregisterDisplayListener(displayListener) }
        buttonCallback?.let { cb -> runCatching { accessibilityButtonController.unregisterAccessibilityButtonCallback(cb) } }
        buttonCallback = null
        button.value = ButtonState.NOT_CLAIMED
        runCatching { monitors?.stop() }
        Diag.clearOverlayStart()
        scope.cancel()
    }
}
