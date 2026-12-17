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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Focusable window that hosts the search card. The window spans the screen only so a tap outside
 * the card closes it and Back works; the card itself is compact and opens at the activation point.
 */
class SearchWindow(
    private val svc: OverlayService,
    private val from: PillAnchor? = null,
    /** On-screen search for this session (opt-in), discarded when search closes. */
    private val screen: dev.searchlight.lookout.screen.ScreenSession? = null,
) {
    private val owner = OverlayOwner()
    private val scope = MainScope()
    private val root = OverlayRoot(svc) { close(by = "back") }
    private val compose = ComposeView(svc)
    private val closing = MutableStateFlow(false)
    private var attached = false
    private val controller = SearchController(svc, scope, { svc.env.value.foregroundPkg }, { close(haptic = false, by = "opened a result") },
        screen, { svc.pendingScreenAction = it })

    private val params = overlayParams(focusable = true).apply {
        width = WindowManager.LayoutParams.MATCH_PARENT
        height = WindowManager.LayoutParams.MATCH_PARENT
        softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING or
            WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
        preferHighRefresh(svc.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY))
    }

    fun attach() {
        val anchor = MutableStateFlow(from ?: svc.summonAnchor())
        anchor.value.let { a ->
            dev.searchlight.lookout.system.Diag.info("Search opened at ${a.source.name.lowercase()} (${a.centerX.toInt()},${a.top.toInt()} dp) on ${svc.env.value.screen}")
        }
        // Fold/unfold or rotation: re-anchor to the same thing (bubble or island) on the new screen.
        scope.launch {
            svc.env.map { Triple(it.bounds, it.screen, it.displayId) }.distinctUntilChanged().drop(1).collect {
                delay(350) // let the bubble settle into its spot on the new screen first
                anchor.value = svc.reanchor(anchor.value.source)
            }
        }
        root.addView(compose, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        owner.start(root)
        root.onFirstDraw = { svc.surfaceDrawn() }
        compose.setContent {
            LookoutTheme {
                val c by closing.collectAsState()
                val a by anchor.collectAsState()
                SearchScreen(a, controller, c, onRequestClose = { close() }, onClosed = ::finish)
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

    fun close(haptic: Boolean = true, by: String = "tap outside or swipe toward the bubble") {
        if (closing.value) return
        svc.surfaceClosed(by)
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
