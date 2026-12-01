package com.broadsheet.launcher.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import com.broadsheet.launcher.data.Gesture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * The measurements gestures depend on. Rebuilt whenever the display changes size or
 * density (e.g. folding / unfolding), so thresholds always match the screen in use.
 */
data class GestureMetrics(
    val size: IntSize,
    val density: Float,
    /** System gesture insets in px (left, top, right, bottom); swipes starting there belong to Android. */
    val sysLeft: Int, val sysTop: Int, val sysRight: Int, val sysBottom: Int,
) {
    private val minDim get() = min(size.width, size.height).toFloat()
    /** Distance a finger must travel to count as a swipe: 56dp, or 9% of the short side if larger. */
    val swipeDistance get() = max(56f * density, minDim * 0.09f)
    /** Or a quick flick: shorter travel but at least this fast (px/s). */
    val flickVelocity get() = 900f * density
    val flickMinDistance get() = 28f * density
    val touchSlop get() = 10f * density
    /** Taps further apart than this don't chain into double/triple taps. */
    val multiTapSlop get() = 48f * density

    fun inSystemZone(p: Offset) =
        p.x < sysLeft || p.x > size.width - sysRight || p.y < sysTop || p.y > size.height - sysBottom
}

data class GestureConfig(
    /** Which tap gestures have an action; we only wait for a 2nd/3rd tap when needed. */
    val doubleTap: Boolean,
    val tripleTap: Boolean,
    val longPress: Boolean,
    val enabled: Boolean,
)

/**
 * Home-screen gesture detector. Taps and long press only fire on empty space (a tile that
 * consumed the touch wins); swipes are measured against [metrics].
 */
fun Modifier.homeGestures(
    metrics: GestureMetrics,
    config: GestureConfig,
    scope: CoroutineScope,
    longPressTimeoutMs: Long,
    doubleTapTimeoutMs: Long,
    /**
     * What's under a point: null on empty paper, else the tile's name. [forLongPress] = false
     * asks about taps: tiles with no tap action of their own (the picture) count as paper.
     */
    hitTest: (Offset, forLongPress: Boolean) -> String?,
    onGesture: (Gesture, Offset) -> Unit,
    onPlainTap: (Offset) -> Unit = {},
    onLog: (String) -> Unit = {},
): Modifier = this.pointerInput(metrics, config) {
    if (!config.enabled) return@pointerInput
    detect(metrics, config, scope, longPressTimeoutMs, doubleTapTimeoutMs, hitTest, onGesture, onPlainTap, onLog)
}

private suspend fun PointerInputScope.detect(
    m: GestureMetrics,
    config: GestureConfig,
    scope: CoroutineScope,
    longPressMs: Long,
    multiTapMs: Long,
    hitTest: (Offset, Boolean) -> String?,
    onGesture: (Gesture, Offset) -> Unit,
    onPlainTap: (Offset) -> Unit,
    onLog: (String) -> Unit,
) {
    var tapCount = 0
    var lastTapPos = Offset.Zero
    var lastTapTime = 0L          // when the last counted tap was released
    var pendingTap: Job? = null   // fires the taps so far if no further tap comes
    var seq = 0                   // tap sequence id, so an old timer can't reset a newer sequence

    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Final)
        val start = down.position
        val inSysZone = m.inSystemZone(start)
        val tracker = VelocityTracker()
        tracker.addPosition(down.uptimeMillis, start)
        // Taps and long press only count on empty paper; a tile handles its own.
        val tileForTaps = hitTest(start, false)
        val tileForLongPress = hitTest(start, true)
        var consumedByChild = down.isConsumed || tileForTaps != null
        var moved = false
        var longPressed = false
        var lastPos = start
        var upTime = down.uptimeMillis

        // Android's rule: the next tap belongs to the sequence if it *touches down* within the
        // double-tap timeout of the previous release. Hold the pending double tap from this
        // moment, so a third tap still being pressed can't be beaten by the double-tap timer.
        val continues = pendingTap?.isActive == true &&
            down.uptimeMillis - lastTapTime <= multiTapMs &&
            (start - lastTapPos).getDistance() <= m.multiTapSlop &&
            tileForTaps == null && !down.isConsumed
        if (continues) pendingTap?.cancel()
        // If this press turns out not to be a tap, the taps before it still count.
        fun flushHeld() {
            if (continues && tapCount > 0) {
                val n = tapCount; tapCount = 0
                fire(n, lastTapPos, onGesture, onPlainTap)
            }
        }

        val longPressHere = config.longPress && tileForLongPress == null && !down.isConsumed
        val ended = withTimeoutOrNull(if (longPressHere) longPressMs else Long.MAX_VALUE / 4) {
            while (true) {
                val ev = awaitPointerEvent(PointerEventPass.Final)
                val c = ev.changes.firstOrNull { it.id == down.id } ?: return@withTimeoutOrNull true
                tracker.addPosition(c.uptimeMillis, c.position)
                lastPos = c.position
                if (c.isConsumed && !c.positionChange().let { abs(it.x) + abs(it.y) > 0f }) consumedByChild = true
                if ((c.position - start).getDistance() > m.touchSlop) moved = true
                if (!c.pressed) { upTime = c.uptimeMillis; return@withTimeoutOrNull true }
                if (moved) {
                    // A drag: keep tracking until release, without the long-press timeout.
                    while (true) {
                        val e2 = awaitPointerEvent(PointerEventPass.Final)
                        val c2 = e2.changes.firstOrNull { it.id == down.id } ?: return@withTimeoutOrNull true
                        tracker.addPosition(c2.uptimeMillis, c2.position)
                        lastPos = c2.position
                        if (!c2.pressed) return@withTimeoutOrNull true
                    }
                }
            }
            @Suppress("UNREACHABLE_CODE") true
        }

        if (ended == null) {
            flushHeld()
            // Held still past the long-press timeout.
            if (!moved && longPressHere && !inSysZone) {
                longPressed = true
                onGesture(Gesture.LONG_PRESS, start)
            }
            // Drain until release.
            while (true) {
                val ev = awaitPointerEvent(PointerEventPass.Final)
                val c = ev.changes.firstOrNull { it.id == down.id } ?: break
                if (!c.pressed) break
            }
            return@awaitEachGesture
        }
        if (longPressed) return@awaitEachGesture

        if (moved) {
            flushHeld()
            if (inSysZone) { onLog("Swipe started in Android's own gesture area: left to Android"); return@awaitEachGesture }
            val d = lastPos - start
            val v = tracker.calculateVelocity()
            val dist = hypot(d.x, d.y)
            val speed = hypot(v.x, v.y)
            val isSwipe = dist >= m.swipeDistance || (dist >= m.flickMinDistance && speed >= m.flickVelocity)
            if (!isSwipe) return@awaitEachGesture
            val g = if (abs(d.x) > abs(d.y) * 1.2f) {
                if (d.x > 0) Gesture.SWIPE_RIGHT else Gesture.SWIPE_LEFT
            } else if (abs(d.y) > abs(d.x) * 1.2f) {
                if (d.y > 0) Gesture.SWIPE_DOWN else Gesture.SWIPE_UP
            } else null
            if (g != null) onGesture(g, start)
            tapCount = 0
            return@awaitEachGesture
        }

        // A tap.
        if (consumedByChild) {
            flushHeld()
            onLog("Tap on the ${tileForTaps ?: "a"} tile: the tile handles it, so it isn't a gesture")
            tapCount = 0; return@awaitEachGesture
        }
        val chained = continues && tapCount > 0
        if (!chained) seq++
        tapCount = if (chained) tapCount + 1 else 1
        lastTapPos = start
        lastTapTime = upTime
        if (chained) pendingTap?.cancel()
        val count = tapCount
        val mySeq = seq
        val maxTaps = when {
            config.tripleTap -> 3
            config.doubleTap -> 2
            else -> 1
        }
        if (count >= maxTaps) {
            tapCount = 0
            fire(count, start, onGesture, onPlainTap)
        } else {
            pendingTap = scope.launch {
                delay(multiTapMs)
                if (seq == mySeq) tapCount = 0
                fire(count, start, onGesture, onPlainTap)
            }
        }
    }
}

private fun fire(count: Int, at: Offset, onGesture: (Gesture, Offset) -> Unit, onPlainTap: (Offset) -> Unit) {
    when (count) {
        1 -> onPlainTap(at)
        2 -> onGesture(Gesture.DOUBLE_TAP, at)
        else -> onGesture(Gesture.TRIPLE_TAP, at)
    }
}

fun metricsOf(size: IntSize, density: Density, l: Int, t: Int, r: Int, b: Int) =
    GestureMetrics(size, density.density, l, t, r, b)
