package dev.searchlight.lookout.overlay

import android.hardware.display.DisplayManager
import android.view.Display
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import dev.searchlight.lookout.search.SearchController
import dev.searchlight.lookout.system.Haptics
import dev.searchlight.lookout.ui.LookoutTheme
import dev.searchlight.lookout.ui.PillAnchor
import dev.searchlight.lookout.ui.SearchScreen
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow

/** Full-screen focusable window that hosts the peel-open search card. */
class SearchWindow(
    private val svc: OverlayService,
    private val from: PillAnchor? = null,
    /** On-screen search for this session (opt-in), discarded when search closes. */
    private val screen: dev.searchlight.lookout.screen.ScreenSession? = null,
) {
    private val owner = OverlayOwner()
    private val scope = MainScope()
    private val root = OverlayRoot(svc) { close() }
    private val compose = ComposeView(svc)
    private val closing = MutableStateFlow(false)
    private var attached = false
    private val controller = SearchController(svc, scope, { svc.env.value.foregroundPkg }, { close(haptic = false) },
        screen, { svc.pendingScreenAction = it })

    private val params = overlayParams(focusable = true).apply {
        width = WindowManager.LayoutParams.MATCH_PARENT
        height = WindowManager.LayoutParams.MATCH_PARENT
        softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING or
            WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
        preferHighRefresh(svc.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY))
    }

    fun attach() {
        val d = svc.env.value.density
        val r = svc.pillRectPx()
        val pill = PillAnchor(r[0] / d, r[1] / d, r[2] / d, r[3] / d)
        // From the bubble: start at the bubble and settle where search normally sits.
        val anchor = from?.copy(settleTop = pill.top) ?: pill
        root.addView(compose, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        owner.start(root)
        compose.setContent {
            LookoutTheme {
                val c by closing.collectAsState()
                SearchScreen(anchor, controller, c, onRequestClose = { close() }, onClosed = ::finish)
            }
        }
        try {
            svc.addOverlayWindow(root, params)
        } catch (t: Throwable) {
            owner.destroy()
            scope.cancel()
            throw t
        }
        attached = true
    }

    fun close(haptic: Boolean = true) {
        if (closing.value) return
        if (haptic) Haptics.close(svc)
        closing.value = true
    }

    private fun finish() {
        destroy()
        svc.onSearchClosed()
    }

    fun destroy() {
        if (!attached) return
        attached = false
        screen?.discard() // nothing read from the screen outlives the search
        runCatching { svc.wm.removeViewImmediate(root) }
        owner.destroy()
        scope.cancel()
    }
}
