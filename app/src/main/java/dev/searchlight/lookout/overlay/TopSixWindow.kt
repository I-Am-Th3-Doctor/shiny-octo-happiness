package dev.searchlight.lookout.overlay

import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import dev.searchlight.lookout.LookoutApp
import dev.searchlight.lookout.system.Diag
import dev.searchlight.lookout.system.Haptics
import dev.searchlight.lookout.ui.LookoutTheme
import dev.searchlight.lookout.ui.PillAnchor
import dev.searchlight.lookout.ui.TopSixPanel
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Window for the top-six card (it spans the screen only so a tap outside closes it), over other apps like search. Focusable only so Back
 * closes it (it has no text field, so no keyboard comes up).
 */
class TopSixWindow(private val svc: OverlayService, private val anchor: PillAnchor) {
    private val owner = OverlayOwner()
    private val root = OverlayRoot(svc) { close(by = "back") }
    private val compose = ComposeView(svc)
    private val closing = MutableStateFlow(false)
    private var attached = false

    private val params = overlayParams(focusable = true).apply {
        width = WindowManager.LayoutParams.MATCH_PARENT
        height = WindowManager.LayoutParams.MATCH_PARENT
        softInputMode = WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
    }

    fun attach() {
        root.addView(compose, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        owner.start(root)
        root.onFirstDraw = { svc.surfaceDrawn() }
        compose.setContent {
            LookoutTheme {
                val c by closing.collectAsState()
                TopSixPanel(anchor, c, onRequestClose = { close() }, onClosed = ::finish, onLaunch = { a ->
                    Haptics.tick(svc)
                    LookoutApp.prefs.recordLaunch(a.pkg)
                    runCatching { svc.startActivity(LookoutApp.apps.launchIntent(a)) }
                        .onFailure { Diag.error("topSixLaunch", it) }
                    close(haptic = false, by = "opened an app")
                })
            }
        }
        try {
            svc.addOverlayWindow(root, params)
        } catch (t: Throwable) {
            owner.destroy()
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
        svc.onTopSixClosed()
    }

    fun destroy() {
        if (!attached) return
        attached = false
        runCatching { svc.wm.removeViewImmediate(root) }
        owner.destroy()
    }
}
