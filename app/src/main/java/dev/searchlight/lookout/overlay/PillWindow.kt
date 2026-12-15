package dev.searchlight.lookout.overlay

import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import dev.searchlight.lookout.LookoutApp
import dev.searchlight.lookout.system.Haptics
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

/**
 * The island window. It is only as big as the pill currently needs: it grows instantly when the
 * pill expands and shrinks shortly after it collapses, so it never blocks the notification shade.
 */
class PillWindow(private val svc: OverlayService) {
    private val owner = OverlayOwner()
    private val root = OverlayRoot(svc)
    private val compose = ComposeView(svc)
    private val params = overlayParams(focusable = false)
    private val geo = MutableStateFlow(PillGeo(112f, 34f, 400f))
    private val visible = MutableStateFlow(true)
    private var winW = 1
    private var winH = 1
    private var shrinkJob: Job? = null
    private var attached = false
    private val prefs get() = LookoutApp.prefs

    fun attach() {
        root.addView(compose, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        owner.start(root)
        // Full-screen detection: if the foreground app hides the status bar, so does our window's inset state.
        root.setOnApplyWindowInsetsListener { _, insets ->
            svc.setStatusBarVisible(insets.isVisible(WindowInsets.Type.statusBars()))
            insets
        }
        compose.setContent {
            LookoutTheme {
                val g by geo.collectAsState()
                val v by visible.collectAsState()
                val guide by UiFlags.alignGuide.collectAsState()
                PillHost(g, v, guide,
                    onTap = { svc.toggleSearch() },
                    onSize = ::requestSize,
                    onHaptic = { Haptics.tick(svc) },
                    onOpenSource = { svc.openMediaSource(it) },
                    onMediaCollapsed = { svc.onMediaCollapsed(it) },
                    onCardOpen = { open -> if (open) dev.searchlight.lookout.system.Diag.info("Media card opened") })
            }
        }
        params.width = winW
        params.height = winH
        try {
            svc.addOverlayWindow(root, params)
        } catch (t: Throwable) {
            owner.destroy()
            throw t
        }
        attached = true
        svc.scope.launch {
            combine(svc.env, prefs.version, UiFlags.alignGuide) { e, _, g -> e to g }.collect { (e, guide) -> update(e, guide) }
        }
    }

    private fun update(e: OverlayEnv, guide: Boolean) {
        val p = prefs
        geo.value = PillGeo(p.pillW(e.screen), p.pillH(e.screen), e.bounds.width() / e.density)
        val fg = e.foregroundPkg
        val show = guide || (p.pillEnabled && !e.paused && !e.searchOpen && !e.locked &&
            !(e.landscape && p.hidePillLandscape) &&
            !(p.hideFullscreen && !e.statusBarVisible) &&
            !(p.hideGames && LookoutApp.apps.isGame(fg)) &&
            fg !in p.hiddenPkgs)
        visible.value = show && !(guide && e.searchOpen)
        val flags = if (visible.value) params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        else params.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        params.flags = flags
        position()
    }

    private fun requestSize(wDp: Float, hDp: Float) {
        val d = svc.env.value.density
        // A little slack so the spring's overshoot isn't clipped by the window edge.
        val w = ceil((wDp + 14f) * d).toInt()
        val h = ceil((hDp + 8f) * d).toInt()
        shrinkJob?.cancel()
        val gw = maxOf(winW, w)
        val gh = maxOf(winH, h)
        if (gw != winW || gh != winH) { winW = gw; winH = gh; position() }
        if (w < winW || h < winH) shrinkJob = svc.scope.launch {
            delay(650)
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

    fun destroy() {
        if (!attached) return
        attached = false
        runCatching { svc.wm.removeViewImmediate(root) }
        owner.destroy()
    }
}
