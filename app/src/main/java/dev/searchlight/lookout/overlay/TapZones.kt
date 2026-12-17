package dev.searchlight.lookout.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowManager
import dev.searchlight.lookout.LookoutApp
import dev.searchlight.lookout.data.SummonAction
import dev.searchlight.lookout.data.TapZone
import dev.searchlight.lookout.system.Diag
import dev.searchlight.lookout.system.Haptics
import dev.searchlight.lookout.system.Trigger
import dev.searchlight.lookout.system.Triggers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.hypot
import kotlin.math.roundToInt

/** A zone's state for Setup & diagnostics. */
data class ZoneStatus(
    val zone: TapZone,
    val attached: Boolean,
    val active: Boolean,
    val inactiveBecause: List<String>,
    val x: Int, val y: Int, val w: Int, val h: Int,
    val steppedAsideUntil: Long,
    val lastTouchAt: Long,
)

/**
 * Optional invisible tap zones (off by default). Each is a small transparent window that counts
 * taps: the assigned double or triple tap summons search or the top six.
 *
 * Platform limit, stated plainly in Settings: a window receives every touch inside its bounds and
 * cannot hand a touch back to the app below (that would need injecting input, which Lookout
 * never does). So a touch inside a zone is consumed. To keep the cost low, when a touch turns out
 * not to be the pattern (a drag, a long press, or too few taps) the zone steps aside for a couple
 * of seconds, so doing it again reaches the app.
 */
class TapZones(private val svc: OverlayService) {
    private val views = mutableMapOf<TapZone, ZoneView>()
    private val params = mutableMapOf<TapZone, WindowManager.LayoutParams>()
    private val reasons = mutableMapOf<TapZone, List<String>>()
    private var job: Job? = null
    private var tick: Job? = null
    private var outlineUntil = 0L
    private val prefs get() = LookoutApp.prefs

    fun start() {
        job = svc.scope.launch {
            kotlinx.coroutines.flow.combine(svc.env, prefs.version) { _, _ -> }.collect { sync() }
        }
    }

    /** Draw the zones' outlines for a while so you can see where they are. */
    fun showOutlines(ms: Long) {
        outlineUntil = System.currentTimeMillis() + ms
        views.values.forEach { it.invalidate() }
        tick?.cancel()
        tick = svc.scope.launch { delay(ms + 50); views.values.forEach { it.invalidate() } }
    }

    fun status(): List<ZoneStatus> = TapZone.entries.map { z ->
        val v = views[z]; val p = params[z]
        ZoneStatus(
            zone = z,
            attached = v?.isAttachedToWindow == true,
            active = v != null && p != null && p.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE == 0,
            inactiveBecause = reasons[z].orEmpty(),
            x = p?.x ?: 0, y = p?.y ?: 0, w = p?.width ?: 0, h = p?.height ?: 0,
            steppedAsideUntil = v?.asideUntil ?: 0L,
            lastTouchAt = v?.lastTouchAt ?: 0L,
        )
    }

    private fun sync() {
        val e = svc.env.value
        val p = prefs
        for (z in TapZone.entries) {
            val wanted = p.zonesEnabled && p.zoneOn(z)
            if (!wanted) { remove(z); reasons[z] = listOf(if (!p.zonesEnabled) "tap zones are off" else "this zone is off"); continue }
            val why = buildList {
                if (e.paused) add("Lookout is paused")
                if (e.locked) add("phone is locked")
                if (e.searchOpen) add("search is open")
                if (p.zonesHideFullscreen && !e.statusBarVisible) add("full-screen app")
                if (p.zonesHideKeyboard && e.imeVisible) add("keyboard is up")
            }
            reasons[z] = why
            val lp = params.getOrPut(z) { overlayParams(focusable = false).apply {
                flags = flags and WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS.inv()
                title = "Lookout tap zone ${z.key}"
            } }
            place(z, lp, e)
            val v = views[z]
            val aside = v != null && System.currentTimeMillis() < v.asideUntil
            val touchable = why.isEmpty() && !aside
            lp.flags = if (touchable) lp.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
            else lp.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            // Invisible either way; alpha 0 also means it never counts as obscuring the app.
            lp.alpha = if (touchable) 1f else 0f
            if (v == null) {
                val nv = ZoneView(svc, z, ::fire, ::stepAside) { System.currentTimeMillis() < outlineUntil }
                try {
                    svc.addOverlayWindow(nv, lp)
                    views[z] = nv
                    Diag.info("Tap zone ${z.title} added at ${lp.x},${lp.y} ${lp.width}×${lp.height}")
                } catch (t: Throwable) {
                    Diag.error("tap zone ${z.key}", t)
                }
            } else runCatching { svc.wm.updateViewLayout(v, lp) }
        }
    }

    private fun place(z: TapZone, lp: WindowManager.LayoutParams, e: OverlayEnv) {
        val d = e.density
        val b = e.bounds
        val side = (prefs.zoneSize * d).roundToInt().coerceIn((32 * d).roundToInt(), (120 * d).roundToInt())
        val nav = runCatching {
            svc.wm.currentWindowMetrics.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars()).bottom
        }.getOrDefault(0)
        when (z) {
            TapZone.BOTTOM_LEFT, TapZone.BOTTOM_RIGHT -> {
                lp.width = side; lp.height = side
                lp.x = if (z == TapZone.BOTTOM_LEFT) 0 else b.width() - side
                lp.y = (b.height() - nav - side).coerceAtLeast(0)
            }
            TapZone.STATUS_STRIP -> {
                val pill = svc.pillRectPx()
                val pillLeft = (pill[0] - pill[2] / 2f - 8 * d).roundToInt()
                lp.width = pillLeft.coerceIn((48 * d).roundToInt(), b.width() / 2)
                lp.height = (if (e.statusBarHeight > 0) e.statusBarHeight else (24 * d).roundToInt())
                lp.x = 0; lp.y = 0
            }
        }
    }

    private fun fire(z: TapZone, saw: String) {
        val a = prefs.zoneAction(z)
        val t = when (z) { TapZone.BOTTOM_LEFT -> Trigger.ZONE_BL; TapZone.BOTTOM_RIGHT -> Trigger.ZONE_BR; TapZone.STATUS_STRIP -> Trigger.ZONE_TOP }
        Triggers.fired(t, saw, a.title.lowercase())
        Haptics.tick(svc)
        val lp = params[z] ?: return
        val d = svc.env.value.density
        // Open right where the zone was tapped.
        val at = dev.searchlight.lookout.ui.PillAnchor((lp.x + lp.width / 2f) / d, lp.y / d, lp.width / d, lp.height / d)
        when (a) {
            SummonAction.SEARCH -> Triggers.result(t, svc.toggleSearch(at))
            SummonAction.TOP_SIX -> Triggers.result(t, svc.toggleTopSix(at))
            SummonAction.NONE -> {}
        }
    }

    private fun stepAside(z: TapZone) {
        svc.scope.launch {
            sync()
            delay(STEP_ASIDE_MS + 30)
            sync()
        }
    }

    private fun remove(z: TapZone) {
        views.remove(z)?.let { v -> runCatching { svc.wm.removeViewImmediate(v) } }
    }

    fun destroy() {
        job?.cancel(); tick?.cancel()
        TapZone.entries.forEach { remove(it) }
    }

    companion object { const val STEP_ASIDE_MS = 2500L }
}

/** Counts taps; anything that isn't the pattern makes the zone step aside so a repeat reaches the app. */
@SuppressLint("ViewConstructor")
private class ZoneView(
    ctx: Context,
    private val zone: TapZone,
    private val onPattern: (TapZone, String) -> Unit,
    private val onMiss: (TapZone) -> Unit,
    private val outlined: () -> Boolean,
) : View(ctx) {
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
    private val tapTimeout = ViewConfiguration.getTapTimeout() + 200L
    private var taps = 0
    private var downAt = 0L
    private var downX = 0f
    private var downY = 0f
    private var moved = false
    private var flashX = -1f
    private var flashY = -1f
    var asideUntil = 0L
        private set
    var lastTouchAt = 0L
        private set
    private val prefs get() = LookoutApp.prefs
    private val miss = Runnable { missed("too few taps") }
    private val clearFlash = Runnable { flashX = -1f; invalidate() }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 4f; color = Color.argb(200, 255, 213, 79) }
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(90, 255, 213, 79) }

    override fun onDraw(canvas: Canvas) {
        if (outlined()) canvas.drawRect(2f, 2f, width - 2f, height - 2f, ring)
        if (flashX >= 0f) canvas.drawCircle(flashX, flashY, minOf(width, height) * 0.35f, glow)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastTouchAt = System.currentTimeMillis()
                removeCallbacks(miss)
                downAt = ev.eventTime; downX = ev.x; downY = ev.y; moved = false
                // Immediate feedback: a soft glow where the finger landed.
                flashX = ev.x; flashY = ev.y; invalidate()
                removeCallbacks(clearFlash); postDelayed(clearFlash, 260)
            }
            MotionEvent.ACTION_MOVE -> if (!moved && hypot(ev.x - downX, ev.y - downY) > slop) { moved = true }
            MotionEvent.ACTION_POINTER_DOWN -> moved = true
            MotionEvent.ACTION_UP -> {
                when {
                    moved -> missed("drag")
                    ev.eventTime - downAt > tapTimeout -> missed("long press")
                    else -> {
                        taps++
                        val need = prefs.zoneTaps(zone).taps.coerceAtLeast(2)
                        if (taps >= need) {
                            taps = 0
                            onPattern(zone, if (need == 2) "double tap" else "triple tap")
                        } else postDelayed(miss, prefs.tapWindowMs.toLong().coerceIn(150L, 500L))
                    }
                }
            }
            MotionEvent.ACTION_CANCEL -> missed("cancelled")
        }
        return true
    }

    private fun missed(why: String) {
        removeCallbacks(miss)
        taps = 0
        asideUntil = System.currentTimeMillis() + TapZones.STEP_ASIDE_MS
        Diag.info("Tap zone ${zone.title}: not the pattern ($why) — stepping aside ${TapZones.STEP_ASIDE_MS / 1000.0}s")
        onMiss(zone)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(miss); removeCallbacks(clearFlash)
        super.onDetachedFromWindow()
    }
}
