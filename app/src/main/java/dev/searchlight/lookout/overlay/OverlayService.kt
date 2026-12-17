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
    val topSixOpen: Boolean = false,
    val paused: Boolean = false,
    val density: Float = 3f,
    val imeVisible: Boolean = false,
    val displayId: Int = Display.DEFAULT_DISPLAY,
)

/** One window's report of the status bar and keyboard, tied to the app in front when it came. */
data class InsetReport(val status: Boolean, val ime: Boolean, val fg: String?, val at: Long) {
    companion object {
        /**
         * (status bar shown, keyboard up) for the app now in front. Only reports made while that
         * app was in front count; with none, assume shown/down (fail open: a visible bubble over a
         * video beats a bubble that never comes back). Status bar counts as hidden only if every
         * fresh report agrees; the keyboard is up if any fresh report says so.
         */
        fun combine(reports: Collection<InsetReport>, fg: String?): Pair<Boolean, Boolean> {
            val fresh = reports.filter { it.fg == fg }
            return (fresh.isEmpty() || fresh.any { it.status }) to fresh.any { it.ime }
        }
    }
}

/** Where the overlay is in its start-up, for the Setup screen. */
enum class OverlayPhase { STARTING, WAITING_FOR_PERMISSION, RUNNING, SAFE_MODE, FAILED }

/**
 * Accessibility service used for these things only:
 *  1. hosting overlay windows (pill, bubble, tap zones, search) over every app;
 *  2. the package name from TYPE_WINDOW_STATE_CHANGED, for hide rules and "already open";
 *  3. opt-in only (off by default): the system accessibility button as a search trigger;
 *  4. opt-in only: two-finger double/triple tap via onGesture (needs touch exploration);
 *  5. opt-in only (off by default): on-screen search — reads the visible text of the app underneath
 *     when search opens, in memory for that search only (see screen/ScreenSearch.kt guardrails),
 *     and clicks/scrolls to a result you tap. It never performs gestures (canPerformGestures=false).
 * canRetrieveWindowContent is declared because Android only grants it statically; Lookout's code
 * never asks for window content unless on-screen search is switched on.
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
        val button = MutableStateFlow(ButtonState.OFF)

        /** The last search / top-six open: what asked, what happened, whether it drew, how it closed. */
        val surface = MutableStateFlow<SurfaceStatus?>(null)

        /** Two-finger gesture state, for Setup & diagnostics. */
        val gestures = MutableStateFlow(GestureStatus())
    }

    /**
     * [requested]: Lookout asked for multi-finger gestures (setting on, or a test running).
     * [touchExploration]: the system reports touch exploration is now on (gestures need it).
     * [lastGesture]/[lastAt]/[lastDisplay]: the last gesture the system actually delivered — the
     * only proof it works on this phone. [note] explains any failure.
     */
    data class GestureStatus(
        val requested: Boolean = false,
        val testing: Boolean = false,
        val touchExploration: Boolean = false,
        val lastGesture: String? = null,
        val lastAt: Long = 0L,
        val lastDisplay: Int = -1,
        val note: String = "off",
    )

    enum class ButtonState { OFF, NOT_CLAIMED, CLAIMED_HIDDEN, CLAIMED_AVAILABLE }

    /** For Setup: one search or top-six opening, start to finish. */
    data class SurfaceStatus(
        val what: String,            // "search" / "top six"
        val from: String,            // "bubble", "island", "tap zone", "no tap point → bubble"…
        val requestedAt: Long,
        val outcome: String,         // "opened" / "failed: …" / "fallback screen"
        val anchor: String = "",     // where it was anchored (dp)
        val drawnAt: Long = 0L,      // first frame of its window
        val closedAt: Long = 0L,
        val closedBy: String = "",
    )

    internal fun surfaceDrawn() { surface.value = surface.value?.copy(drawnAt = System.currentTimeMillis()) }
    internal fun surfaceClosed(by: String) {
        val s = surface.value ?: return
        if (s.closedAt == 0L) surface.value = s.copy(closedAt = System.currentTimeMillis(), closedBy = by)
    }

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
    private var zones: TapZones? = null
    /** A tapped "On this screen" result, run once search's window is gone. */
    internal var pendingScreenAction: dev.searchlight.lookout.screen.PendingScreenAction? = null
    private var twoFingerTestUntil = 0L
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
            dev.searchlight.lookout.system.ServiceLog.log(true, "Android started the service")
            wm = getSystemService(WindowManager::class.java)
            ignored = buildSet {
                add(packageName); add("com.android.systemui"); add("android")
                runCatching { getSystemService(InputMethodManager::class.java).inputMethodList.forEach { add(it.packageName) } }
            }
            Diag.guard(Step.METRICS) { updateMetrics() }
            runCatching { getSystemService(DisplayManager::class.java).registerDisplayListener(displayListener, null) }
            scope.launch { LookoutApp.prefs.version.collect { runCatching { applyButtonMode() }.onFailure { Diag.error("accessibility button", it) } } }
            scope.launch { LookoutApp.prefs.version.collect { runCatching { applyGestureMode() }.onFailure { Diag.error("gesture mode", it) } } }
            scope.launch { LookoutApp.prefs.version.collect { runCatching { applyScreenFlags() }.onFailure { Diag.error("screen flags", it) } } }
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
    private fun applyButtonMode() {
        val want = LookoutApp.prefs.a11yButtonEnabled
        val info = serviceInfo ?: return
        val has = info.flags and AccessibilityServiceInfo.FLAG_REQUEST_ACCESSIBILITY_BUTTON != 0
        if (want == has && (want == (buttonCallback != null))) return
        if (want) {
            info.flags = info.flags or AccessibilityServiceInfo.FLAG_REQUEST_ACCESSIBILITY_BUTTON
            serviceInfo = info
            Diag.guard(Step.A11Y_BUTTON) { claimAccessibilityButton() }
        } else {
            buttonCallback?.let { cb -> runCatching { accessibilityButtonController.unregisterAccessibilityButtonCallback(cb) } }
            buttonCallback = null
            info.flags = info.flags and AccessibilityServiceInfo.FLAG_REQUEST_ACCESSIBILITY_BUTTON.inv()
            serviceInfo = info
            button.value = ButtonState.OFF
            Diag.step(Step.A11Y_BUTTON, State.OK, "off — Lookout doesn't use the system accessibility button (opt-in in Bubble & summon)")
        }
    }

    /**
     * Is Lookout still assigned to Android's accessibility shortcut (floating button, nav-bar
     * button, or volume keys)? That's a system setting only the user can change; while it's set,
     * Android keeps drawing its floating button with Lookout's icon. null = couldn't read it.
     */
    fun shortcutAssigned(): Boolean? {
        val me = android.content.ComponentName(this, OverlayService::class.java)
        val names = setOf(me.flattenToString(), me.flattenToShortString())
        return runCatching {
            listOf("accessibility_button_targets", "accessibility_shortcut_target_service").any { key ->
                val v = android.provider.Settings.Secure.getString(contentResolver, key).orEmpty()
                v.split(':').any { it in names }
            }
        }.getOrNull()
    }

    private fun claimAccessibilityButton() {
        val controller = accessibilityButtonController
        val cb = object : AccessibilityButtonController.AccessibilityButtonCallback() {
            override fun onClicked(controller: AccessibilityButtonController) {
                dev.searchlight.lookout.system.Triggers.fired(dev.searchlight.lookout.system.Trigger.A11Y_BUTTON, "button tap", "toggle search")
                try { dev.searchlight.lookout.system.Triggers.result(dev.searchlight.lookout.system.Trigger.A11Y_BUTTON, toggleSearch()) } catch (t: Throwable) {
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

    /**
     * Two-finger double/triple tap anywhere. Android only delivers multi-finger gestures to a
     * service that also turns on touch exploration — the TalkBack-style mode where one finger
     * explores and a double tap activates. That changes how the whole phone responds to touch,
     * so it's opt-in, explained in Settings, and testable for 30 s before committing.
     */
    private fun applyGestureMode() {
        val testing = System.currentTimeMillis() < twoFingerTestUntil
        val want = LookoutApp.prefs.twoFingerEnabled || testing
        val bits = AccessibilityServiceInfo.FLAG_REQUEST_TOUCH_EXPLORATION_MODE or
            AccessibilityServiceInfo.FLAG_REQUEST_MULTI_FINGER_GESTURES or
            AccessibilityServiceInfo.FLAG_REQUEST_2_FINGER_PASSTHROUGH
        val info = serviceInfo
        if (info == null) {
            gestures.value = gestures.value.copy(requested = want, testing = testing, note = "service info unavailable")
            return
        }
        val flags = if (want) info.flags or bits else info.flags and bits.inv()
        if (flags != info.flags) {
            info.flags = flags
            serviceInfo = info
            Diag.info(if (want) "Requested touch exploration + multi-finger gestures" else "Released touch exploration")
        }
        scope.launch {
            delay(400) // the system applies the new flags asynchronously
            val am = getSystemService(android.view.accessibility.AccessibilityManager::class.java)
            val te = am?.isTouchExplorationEnabled == true
            val cur = gestures.value
            val note = when {
                !want -> "off"
                !te -> "requested, but the system did not turn on touch exploration — this build doesn't let Lookout use multi-finger gestures"
                cur.lastGesture == null -> "touch exploration on — waiting for a two-finger tap. If none is detected, this phone doesn't deliver multi-finger gestures to Lookout"
                else -> "working"
            }
            gestures.value = cur.copy(requested = want, testing = testing, touchExploration = te, note = note)
        }
    }

    /**
     * On-screen search needs view ids (to recognise private/incognito browser windows) and the
     * window list (to find the app's window when the active one is Lookout's). Requested only
     * while the setting is on.
     */
    private fun applyScreenFlags() {
        val on = LookoutApp.prefs.screenSearch
        dev.searchlight.lookout.screen.ScreenReader.setEnabledFlag(on)
        val bits = AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        val info = serviceInfo ?: return
        val flags = if (on) info.flags or bits else info.flags and bits.inv()
        if (flags != info.flags) { info.flags = flags; serviceInfo = info; Diag.info("On-screen search ${if (on) "enabled" else "disabled"}") }
    }

    /** Turn the two-finger gesture on for [ms] only, to see whether this phone delivers it. */
    fun testTwoFinger(ms: Long) {
        twoFingerTestUntil = System.currentTimeMillis() + ms
        applyGestureMode()
        scope.launch { delay(ms + 50); applyGestureMode() }
    }

    override fun onGesture(gestureEvent: android.accessibilityservice.AccessibilityGestureEvent): Boolean {
        return try {
            val id = gestureEvent.gestureId
            val name = android.accessibilityservice.AccessibilityGestureEvent.gestureIdToString(id)
            gestures.value = gestures.value.copy(lastGesture = name, lastAt = System.currentTimeMillis(),
                lastDisplay = gestureEvent.displayId, note = "working")
            val p = LookoutApp.prefs
            val action = when (id) {
                GESTURE_2_FINGER_DOUBLE_TAP -> p.twoFingerDouble to "two-finger double tap"
                GESTURE_2_FINGER_TRIPLE_TAP -> p.twoFingerTriple to "two-finger triple tap"
                else -> null
            }
            if (action == null) {
                Diag.info("Gesture $name (display ${gestureEvent.displayId}) — not assigned")
                return false
            }
            val (a, saw) = action
            dev.searchlight.lookout.system.Triggers.fired(dev.searchlight.lookout.system.Trigger.TWO_FINGER, saw, a.title.lowercase())
            val e = _env.value
            when (a) {
                dev.searchlight.lookout.data.SummonAction.SEARCH ->
                    dev.searchlight.lookout.system.Triggers.result(dev.searchlight.lookout.system.Trigger.TWO_FINGER, toggleSearch())
                dev.searchlight.lookout.data.SummonAction.TOP_SIX ->
                    dev.searchlight.lookout.system.Triggers.result(dev.searchlight.lookout.system.Trigger.TWO_FINGER, toggleTopSix())
                dev.searchlight.lookout.data.SummonAction.NONE -> return false
            }
            true
        } catch (t: Throwable) {
            Diag.error("onGesture", t); false
        }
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
        juice = attachBubble()
        if (juice == null) retryBubble()
        startWatchdog()
        zones = runCatching { TapZones(this).also { it.start() } }.onFailure { Diag.error("tap zones", it) }.getOrNull()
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

    /** The last error adding the bubble's window, verbatim (null = attached fine). */
    @Volatile var bubbleError: String? = null
        private set
    private var bubbleRetry: Job? = null
    private var watchdog: Job? = null

    private fun attachBubble(): JuiceWindow? = try {
        JuiceWindow(this).also { it.attach() }.also {
            bubbleError = null
            Diag.step(Step.JUICE, State.OK, "type=${typeName()}")
        }
    } catch (t: Throwable) {
        bubbleError = "${t.javaClass.simpleName}: ${t.message ?: "(no message)"} — window type ${typeName()}"
        Diag.error("bubble window", t)
        Diag.step(Step.JUICE, State.FAILED, bubbleError!!)
        null
    }

    /** Window add failed: try again at 1, 3, 10 and 30 s, recording each error. */
    private fun retryBubble() {
        bubbleRetry?.cancel()
        bubbleRetry = scope.launch {
            for ((i, d) in longArrayOf(1000, 3000, 10_000, 30_000).withIndex()) {
                delay(d)
                if (juice != null) return@launch
                Diag.info("Retrying the bubble window (attempt ${i + 2})")
                juice = attachBubble()
                if (juice != null) { if (phase.value == OverlayPhase.FAILED) phase.value = OverlayPhase.RUNNING; return@launch }
            }
        }
    }

    /**
     * While the bubble is hidden by a rule that depends on live state (full-screen, keyboard,
     * lock), re-check that state every 2 s instead of trusting the last callback.
     */
    private fun startWatchdog() {
        watchdog?.cancel()
        watchdog = scope.launch {
            while (true) {
                delay(2000)
                val j = juice ?: continue
                if (j.hiddenByLiveRule()) refreshInsets()
            }
        }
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
        bubbleRetry?.cancel(); watchdog?.cancel()
        runCatching { juice?.destroy() }; juice = null
        runCatching { zones?.destroy() }; zones = null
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
                // New app in front: the old app's full-screen/keyboard state no longer applies.
                applyInsetReports()
                refreshSoon()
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

    /**
     * Status bar / keyboard state, as last reported by each of Lookout's always-on windows (island,
     * bubble). Combined so neither can stick the other: the status bar counts as hidden only if
     * every window that reported says so, the keyboard as up if any fresh report says so. Reports
     * are tied to the app in front when they arrived and dropped when it changes, so a hide rule
     * can't outlive the full-screen app or keyboard that caused it.
     */
    private val insetReports = HashMap<String, InsetReport>()
    /** For Setup: the raw reports behind the full-screen and keyboard rules. */
    fun insetReportsText(): String = synchronized(insetReports) {
        if (insetReports.isEmpty()) "no reports since the app in front changed"
        else insetReports.entries.joinToString(" · ") { (k, r) ->
            "$k: status bar ${if (r.status) "shown" else "hidden"}, keyboard ${if (r.ime) "up" else "down"} (${(System.currentTimeMillis() - r.at) / 1000}s ago)"
        }
    }

    fun reportInsets(source: String, insets: WindowInsets?) {
        insets ?: return
        val r = InsetReport(insets.isVisible(WindowInsets.Type.statusBars()), insets.isVisible(WindowInsets.Type.ime()),
            _env.value.foregroundPkg, System.currentTimeMillis())
        synchronized(insetReports) { insetReports[source] = r }
        applyInsetReports()
    }

    private fun applyInsetReports() {
        val fg = _env.value.foregroundPkg
        val (status, ime) = InsetReport.combine(synchronized(insetReports) { insetReports.values.toList() }, fg)
        if (_env.value.statusBarVisible != status || _env.value.imeVisible != ime) {
            _env.update { it.copy(statusBarVisible = status, imeVisible = ime) }
        }
    }

    /** Re-read the live insets of the island and bubble windows (not waiting for a callback). */
    fun refreshInsets() {
        runCatching { pill?.insetsNow()?.let { reportInsets("island", it) } }
        runCatching { juice?.insetsNow()?.let { reportInsets("bubble", it) } }
        runCatching { monitors?.updateLocked() }
    }

    private fun refreshSoon() {
        scope.launch { for (d in longArrayOf(150, 600, 1500)) { delay(d); refreshInsets() } }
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
    fun zoneStatus(): List<ZoneStatus> = zones?.status().orEmpty()
    fun showZoneOutlines(ms: Long) { zones?.showOutlines(ms) }

    /**
     * [from]: where search opens (the bubble, a zone, the island); null = no tap point (opens at
     * the bubble, or the island if the bubble is hidden). Returns what happened, for diagnostics.
     */
    fun toggleSearch(from: dev.searchlight.lookout.ui.PillAnchor? = null): String =
        if (search != null) { closeSearch(); surfaceClosed("same trigger again"); "closed search" } else openSearch(from)

    fun openSearch(from: dev.searchlight.lookout.ui.PillAnchor? = null): String {
        if (search != null) return "search already open"
        val anchor = from ?: summonAnchor()
        val src = describe(anchor, from == null)
        if (phase.value != OverlayPhase.RUNNING) {
            dev.searchlight.lookout.SummonActivity.openFallback(this)
            surface.value = SurfaceStatus("search", src, System.currentTimeMillis(), "fallback screen (overlay ${phase.value.name.lowercase()})")
            return "opened the fallback search screen (overlay not running)"
        }
        topSix?.close()
        Haptics.open(this)
        _env.update { it.copy(searchOpen = true) }
        // On-screen search reads the app underneath *before* search takes focus, and only if enabled.
        val screen = runCatching { dev.searchlight.lookout.screen.ScreenReader.begin(this) }
            .onFailure { Diag.error("on-screen search", it) }.getOrNull()
        var err: Throwable? = null
        search = try { SearchWindow(this, anchor, screen).also { it.attach() } } catch (t: Throwable) { err = t; Diag.error("search window", t); null }
        val at = "${anchor.centerX.toInt()},${anchor.top.toInt()} dp"
        if (search == null) {
            screen?.discard()
            _env.update { it.copy(searchOpen = false) }
            dev.searchlight.lookout.SummonActivity.openFallback(this)
            val why = "failed: ${err?.javaClass?.simpleName}: ${err?.message ?: ""}".take(160)
            surface.value = SurfaceStatus("search", src, System.currentTimeMillis(), "$why — opened the fallback screen", at)
            return "search window $why"
        }
        surface.value = SurfaceStatus("search", src, System.currentTimeMillis(), "opened", at)
        return "search opened at the $src"
    }

    private fun describe(a: dev.searchlight.lookout.ui.PillAnchor, noTapPoint: Boolean): String {
        val base = when (a.source) {
            dev.searchlight.lookout.ui.AnchorSource.BUBBLE -> LookoutApp.prefs.bubbleCharacter.title.lowercase().let { "bubble ($it)" }
            dev.searchlight.lookout.ui.AnchorSource.ISLAND -> "island"
            dev.searchlight.lookout.ui.AnchorSource.OTHER -> "tap zone"
        }
        return if (noTapPoint) "$base (trigger has no tap point)" else base
    }

    fun closeSearch() { search?.close() }

    /** The island's rect as an anchor (dp). */
    fun pillAnchor(): dev.searchlight.lookout.ui.PillAnchor {
        val d = _env.value.density
        val r = pillRectPx()
        return dev.searchlight.lookout.ui.PillAnchor(r[0] / d, r[1] / d, r[2] / d, r[3] / d, source = dev.searchlight.lookout.ui.AnchorSource.ISLAND)
    }

    /** For triggers with no tap point (QS tile, accessibility button, assistant, two-finger): the bubble if it's showing, else the island. */
    fun summonAnchor(): dev.searchlight.lookout.ui.PillAnchor = juice?.anchorIfShown() ?: pillAnchor()

    fun reanchor(src: dev.searchlight.lookout.ui.AnchorSource): dev.searchlight.lookout.ui.PillAnchor =
        if (src == dev.searchlight.lookout.ui.AnchorSource.ISLAND) pillAnchor() else summonAnchor()

    /** The top-six panel, opening as a compact card at [from] (default: the bubble). A second call closes it. */
    fun toggleTopSix(from: dev.searchlight.lookout.ui.PillAnchor? = null): String {
        topSix?.let { it.close(); surfaceClosed("same trigger again"); return "closed top six" }
        if (phase.value != OverlayPhase.RUNNING) return "not opened: overlay ${phase.value.name.lowercase()}"
        search?.close()
        Haptics.open(this)
        val anchor = from ?: summonAnchor()
        val src = describe(anchor, from == null)
        var err: Throwable? = null
        topSix = try { TopSixWindow(this, anchor).also { it.attach() } } catch (t: Throwable) { err = t; Diag.error("top six window", t); null }
        val at = "${anchor.centerX.toInt()},${anchor.top.toInt()} dp"
        return if (topSix != null) {
            _env.update { it.copy(topSixOpen = true) }
            surface.value = SurfaceStatus("top six", src, System.currentTimeMillis(), "opened", at)
            "top six opened at the $src"
        } else {
            val why = "failed: ${err?.javaClass?.simpleName}: ${err?.message ?: ""}".take(160)
            surface.value = SurfaceStatus("top six", src, System.currentTimeMillis(), why, at)
            "top six $why"
        }
    }

    internal fun onTopSixClosed() { topSix = null; _env.update { it.copy(topSixOpen = false) } }

    internal fun onSearchClosed() {
        search = null
        _env.update { it.copy(searchOpen = false) }
        refreshSoon() // search's own keyboard must not leave the bubble hidden as "keyboard is up"
        pendingScreenAction?.let { a ->
            pendingScreenAction = null
            scope.launch { delay(80); a.run(this@OverlayService) }
        }
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        Diag.info("Service unbound")
        dev.searchlight.lookout.system.ServiceLog.log(false,
            "Android stopped the service — from the floating accessibility button, the volume-key shortcut, or Settings › Accessibility (Android doesn't say which)" +
                if (shortcutAssigned() == true) ". Lookout is assigned to the accessibility shortcut, so the floating button is the likely cause." else "")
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
        gestures.value = GestureStatus()
        button.value = ButtonState.OFF
        runCatching { monitors?.stop() }
        Diag.clearOverlayStart()
        scope.cancel()
    }
}
