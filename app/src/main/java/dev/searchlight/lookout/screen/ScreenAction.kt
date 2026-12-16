package dev.searchlight.lookout.screen

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import dev.searchlight.lookout.overlay.OverlayService
import dev.searchlight.lookout.overlay.addOverlayWindow
import dev.searchlight.lookout.overlay.overlayParams
import dev.searchlight.lookout.system.Diag
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * What to do with a tapped "On this screen" result, carried across search closing. Holds node
 * references only until it runs (or is dropped), then lets go of them.
 */
class PendingScreenAction internal constructor(
    val pkg: String?,
    private var node: AccessibilityNodeInfo?,
    private var target: AccessibilityNodeInfo?,
    private val kind: ItemKind,
    private val bounds: Rect,
) {
    /**
     * Controls (buttons, links, list rows) are clicked through their accessibility action. Text
     * is scrolled into view where the app supports it. Either way a brief frame marks the spot.
     */
    fun run(svc: OverlayService) {
        try {
            val n = node
            var where = Rect(bounds)
            var did = "highlighted"
            if (n != null && runCatching { n.refresh() }.getOrDefault(false)) {
                if (n.actionList.any { it.id == AccessibilityAction.ACTION_SHOW_ON_SCREEN.id }) {
                    n.performAction(AccessibilityAction.ACTION_SHOW_ON_SCREEN.id)
                    did = "scrolled into view + highlighted"
                }
                n.getBoundsInScreen(where)
            }
            ScreenHighlight.show(svc, where)
            val t = target
            if (kind == ItemKind.CONTROL && t != null) {
                svc.scope.launchDelayed(280) {
                    val ok = runCatching { t.refresh() && t.performAction(AccessibilityNodeInfo.ACTION_CLICK) }.getOrDefault(false)
                    ScreenReader.noteAction(pkg, if (ok) "clicked (accessibility action)" else "highlighted (click refused)")
                    target = null
                }
            } else ScreenReader.noteAction(pkg, did)
        } catch (t: Throwable) {
            Diag.error("on-screen action", t)
        } finally {
            node = null
            if (kind != ItemKind.CONTROL) target = null
        }
    }

    fun drop() { node = null; target = null }

    companion object {
        internal fun from(s: ScreenSession, id: Int): PendingScreenAction? {
            val it = s.take(id) ?: return null
            return PendingScreenAction(s.pkg, it.node, it.target, it.kind, Rect(it.bounds))
        }
    }
}

private fun kotlinx.coroutines.CoroutineScope.launchDelayed(ms: Long, f: () -> Unit) {
    launch { delay(ms); f() }
}

/** A short-lived, untouchable frame drawn over the matched element. */
object ScreenHighlight {
    private var current: View? = null

    @SuppressLint("ViewConstructor")
    private class Frame(ctx: Context, private val pad: Float) : View(ctx) {
        var a = 1f
        private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = pad * 0.6f; color = 0xFFFFB627.toInt() }
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x33FFC24D }
        override fun onDraw(c: Canvas) {
            val r = RectF(pad / 2, pad / 2, width - pad / 2, height - pad / 2)
            fill.alpha = (0x33 * a).toInt(); stroke.alpha = (255 * a).toInt()
            c.drawRoundRect(r, pad * 2, pad * 2, fill)
            c.drawRoundRect(r, pad * 2, pad * 2, stroke)
        }
    }

    fun show(svc: OverlayService, bounds: Rect) {
        if (bounds.isEmpty) return
        remove(svc)
        val d = svc.env.value.density
        val pad = 4 * d
        val v = Frame(svc, pad)
        val lp = overlayParams(focusable = false).apply {
            flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            x = (bounds.left - pad).toInt(); y = (bounds.top - pad).toInt()
            width = (bounds.width() + pad * 2).toInt(); height = (bounds.height() + pad * 2).toInt()
            title = "Lookout highlight"
        }
        runCatching { svc.addOverlayWindow(v, lp) }.onFailure { Diag.error("highlight", it); return }
        current = v
        ValueAnimator.ofFloat(1f, 1f, 0f).apply {
            duration = 1600
            addUpdateListener { v.a = it.animatedValue as Float; v.invalidate() }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) { if (current === v) remove(svc) }
            })
            start()
        }
    }

    fun remove(svc: OverlayService) {
        current?.let { runCatching { svc.wm.removeViewImmediate(it) } }
        current = null
    }
}
