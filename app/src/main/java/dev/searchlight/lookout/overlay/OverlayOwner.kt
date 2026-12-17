package dev.searchlight.lookout.overlay

import android.content.Context
import android.graphics.PixelFormat
import android.view.Display
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner

/** Gives a ComposeView living in a bare overlay window the lifecycle owners Compose expects. */
class OverlayOwner : LifecycleOwner, SavedStateRegistryOwner, ViewModelStoreOwner {
    private val registry = LifecycleRegistry(this)
    private val saved = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = registry
    override val savedStateRegistry: SavedStateRegistry get() = saved.savedStateRegistry
    override val viewModelStore = ViewModelStore()

    fun start(view: View) {
        saved.performRestore(null)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        view.setViewTreeLifecycleOwner(this)
        view.setViewTreeSavedStateRegistryOwner(this)
        view.setViewTreeViewModelStoreOwner(this)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
    }

    fun destroy() {
        if (registry.currentState == Lifecycle.State.DESTROYED) return
        registry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        viewModelStore.clear()
    }
}

/** Root view for overlay windows; routes the back key to [onBack]. */
class OverlayRoot(ctx: Context, private val onBack: (() -> Unit)? = null) : FrameLayout(ctx) {
    /** Called once, on the window's first drawn frame (diagnostics: "the card actually drew"). */
    var onFirstDraw: (() -> Unit)? = null
    override fun dispatchDraw(canvas: android.graphics.Canvas) {
        super.dispatchDraw(canvas)
        onFirstDraw?.let { onFirstDraw = null; it() }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (onBack != null && event.keyCode == KeyEvent.KEYCODE_BACK) {
            if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) onBack.invoke()
            return true
        }
        return super.dispatchKeyEvent(event)
    }
}

fun overlayParams(focusable: Boolean, type: Int = WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY): WindowManager.LayoutParams {
    var flags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
        WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
    if (!focusable) flags = flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
        WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
    // Never FLAG_SECURE: every Lookout window (bubble, island, search, top six) shows up in
    // screenshots and screen recordings, so bug reports can capture it.
    flags = flags and WindowManager.LayoutParams.FLAG_SECURE.inv()
    return WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        type,
        flags,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = android.view.Gravity.TOP or android.view.Gravity.START
        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        fitInsetsTypes = 0
        title = "Lookout"
    }
}

/** Ask for the panel's highest refresh rate at the current resolution (120 Hz on the Razr). */
fun WindowManager.LayoutParams.preferHighRefresh(display: Display?) {
    val d = display ?: return
    val cur = d.mode
    val best = d.supportedModes
        .filter { it.physicalWidth == cur.physicalWidth && it.physicalHeight == cur.physicalHeight }
        .maxByOrNull { it.refreshRate } ?: return
    preferredDisplayModeId = best.modeId
    preferredRefreshRate = best.refreshRate
}

/**
 * Adds an overlay window. Tries the accessibility overlay type first (needs no extra permission
 * while the service is bound); if the system refuses it, falls back to TYPE_APPLICATION_OVERLAY,
 * which needs "Display over other apps". Throws if both fail, so callers can record the step.
 */
fun OverlayService.addOverlayWindow(view: View, params: WindowManager.LayoutParams) {
    params.type = preferredWindowType
    try {
        wm.addView(view, params)
    } catch (first: Throwable) {
        dev.searchlight.lookout.system.Diag.error("addView(type=${params.type})", first)
        if (params.type == WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY ||
            !android.provider.Settings.canDrawOverlays(this)) throw first
        runCatching { wm.removeViewImmediate(view) }
        params.type = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        wm.addView(view, params)
        preferredWindowType = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        dev.searchlight.lookout.system.Diag.info("Fell back to TYPE_APPLICATION_OVERLAY")
    }
}
