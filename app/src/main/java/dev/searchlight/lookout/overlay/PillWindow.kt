package dev.searchlight.lookout.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import dev.searchlight.lookout.LookoutApp
import dev.searchlight.lookout.system.Diag
import dev.searchlight.lookout.system.Haptics
import dev.searchlight.lookout.ui.IslandView
import dev.searchlight.lookout.ui.LookoutTheme
import dev.searchlight.lookout.ui.PillGeo
import dev.searchlight.lookout.ui.PillHost
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlin.math.ceil
import kotlin.math.roundToInt

/** Root of the island window: routes Back / outside taps to the island and records draws for Setup. */
@SuppressLint("ViewConstructor")
private class IslandRoot(ctx: Context, private val onBack: () -> Unit, private val onOutside: () -> Unit) : FrameLayout(ctx) {
    var lastDrawAt = 0L
        private set

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        lastDrawAt = System.currentTimeMillis()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BACK) {
            if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) onBack()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_OUTSIDE) { onOutside(); return true }
        return super.dispatchTouchEvent(ev)
    }
}

/** A snapshot of the island window for Setup's over-other-apps proof. */
data class IslandStatus(
    val attached: Boolean,
    val windowType: Int,
    val aboveStatusBar: Boolean,
    val shown: Boolean,
    val view: IslandView,
    val x: Int, val y: Int, val w: Int, val h: Int,
    val onScreenX: Int?, val onScreenY: Int?,
    val lastDrawAt: Long,
    val focusable: Boolean,
)

/**
 * The island window. It is only as big as the island currently needs: it grows instantly when the
 * island expands and shrinks shortly after it collapses, so it never blocks the notification shade.
 * It becomes focusable only while you type (inline reply, quick notes, calculator).
 */
class PillWindow(private val svc: OverlayService) {
    private val owner = OverlayOwner()
    private val back = MutableStateFlow(0)
    // A tap anywhere outside the island while a card is open puts the card away (the tap itself
    // still reaches the app underneath: the window is never touch-modal).
    private val root = IslandRoot(svc, onBack = { back.value++ }, onOutside = {
        if (wantsFocus || view == IslandView.EXPANDED || view == IslandView.STATUS || view == IslandView.MEDIA) back.value++
    })
    private val compose = ComposeView(svc)
    private val params = overlayParams(focusable = false).apply {
        flags = flags or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
    }
    private val geo = MutableStateFlow(PillGeo(112f, 34f, 400f))
    private val visible = MutableStateFlow(true)
    private var winW = 1
    private var winH = 1
    private var shrinkJob: Job? = null
    private var attached = false
    private var wantsFocus = false
    private var view = IslandView.IDLE
    private val jobs = mutableListOf<Job>()
    private val prefs get() = LookoutApp.prefs

    fun attach() {
        root.addView(compose, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        owner.start(root)
        // Full-screen / keyboard detection from our own window's inset state.
        root.setOnApplyWindowInsetsListener { _, insets ->
            svc.setStatusBarVisible(insets.isVisible(WindowInsets.Type.statusBars()))
            svc.setImeVisible(insets.isVisible(WindowInsets.Type.ime()))
            insets
        }
        compose.setContent {
            LookoutTheme {
                val g by geo.collectAsState()
                val v by visible.collectAsState()
                val guide by UiFlags.alignGuide.collectAsState()
                val b by back.collectAsState()
                PillHost(g, v, guide,
                    onTap = { svc.toggleSearch(svc.pillAnchor()) },
                    onSize = ::requestSize,
                    onHaptic = { Haptics.tick(svc) },
                    onOpenSource = { svc.openMediaSource(it) },
                    onMediaCollapsed = { svc.onMediaCollapsed(it) },
                    onCardOpen = { open -> if (open) Diag.info("Media card opened") },
                    onWantsFocus = ::setFocusable,
                    onView = { view = it },
                    backSignal = b)
            }
        }
        params.width = winW
        params.height = winH
        params.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
        try {
            svc.addOverlayWindow(root, params)
        } catch (t: Throwable) {
            owner.destroy()
            throw t
        }
        attached = true
        jobs += svc.scope.launch {
            combine(svc.env, prefs.version, UiFlags.alignGuide) { e, _, g -> e to g }.collect { (e, guide) -> update(e, guide) }
        }
    }

    private fun update(e: OverlayEnv, guide: Boolean) {
        val p = prefs
        geo.value = PillGeo(p.pillW(e.screen), p.pillH(e.screen), e.bounds.width() / e.density, e.bounds.height() / e.density)
        val fg = e.foregroundPkg
        val show = guide || (p.pillEnabled && !e.paused && !e.searchOpen && !e.locked &&
            !(e.landscape && p.hidePillLandscape) &&
            !(p.hideFullscreen && !e.statusBarVisible) &&
            // Our own reply/notes field raises the keyboard; only someone else's hides the island.
            !(p.hideKeyboard && e.imeVisible && !wantsFocus) &&
            !(p.hideGames && LookoutApp.apps.isGame(fg)) &&
            fg !in p.hiddenPkgs)
        visible.value = show && !(guide && e.searchOpen)
        params.flags = if (visible.value) params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        else params.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        position()
    }

    /** Focus only while typing; touches outside still go to the app underneath (NOT_TOUCH_MODAL). */
    private fun setFocusable(on: Boolean) {
        if (wantsFocus == on) return
        wantsFocus = on
        val f = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        params.flags = if (on) params.flags and f.inv() else params.flags or f
        Diag.info(if (on) "Island takes focus for typing" else "Island releases focus")
        position()
    }

    private fun requestSize(wDp: Float, hDp: Float) {
        val d = svc.env.value.density
        // Touches inside the window are the island's, so it hugs what's drawn: only a sliver of
        // slack for the soft shadow, none above (it's anchored at the top edge). Everything
        // else on screen gets its taps.
        val w = ceil((wDp + SLACK_W_DP) * d).toInt()
        val h = ceil((hDp + SLACK_H_DP) * d).toInt()
        shrinkJob?.cancel()
        val gw = maxOf(winW, w)
        val gh = maxOf(winH, h)
        if (gw != winW || gh != winH) { winW = gw; winH = gh; position() }
        if (w < winW || h < winH) shrinkJob = svc.scope.launch {
            delay(420)
            winW = w; winH = h
            position()
        }
    }

    private fun position() {
        if (!attached) return
        val r = svc.pillRectPx()
        params.width = winW
        params.height = winH
        params.x = (r[0] - winW / 2f).roundToInt()
        params.y = r[1].roundToInt()
        runCatching { svc.wm.updateViewLayout(root, params) }
    }

    /** Force a frame (the proof check then sees whether one was produced). */
    fun poke() { root.invalidate(); compose.invalidate() }

    fun status(): IslandStatus {
        val loc = IntArray(2)
        val laid = root.isAttachedToWindow
        if (laid) root.getLocationOnScreen(loc)
        return IslandStatus(
            attached = attached && laid,
            windowType = params.type,
            aboveStatusBar = params.type == WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            shown = visible.value,
            view = view,
            x = params.x, y = params.y, w = root.width, h = root.height,
            onScreenX = if (laid) loc[0] else null, onScreenY = if (laid) loc[1] else null,
            lastDrawAt = root.lastDrawAt,
            focusable = wantsFocus,
        )
    }

    companion object {
        const val SLACK_W_DP = 8f
        const val SLACK_H_DP = 5f
    }

    fun destroy() {
        if (!attached) return
        attached = false
        jobs.forEach { it.cancel() }; jobs.clear()
        shrinkJob?.cancel()
        runCatching { svc.wm.removeViewImmediate(root) }
        owner.destroy()
    }
}
