package dev.searchlight.lookout.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp as lerpColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Where an anchored card sits once open, in px. [edge]: -1 left, 0 centred, 1 right. */
data class CardPlacement(val left: Float, val top: Float, val growsUp: Boolean, val edge: Int)

/**
 * Pure placement rule for a card that opens at an activation point (the bubble, a tap zone, the
 * island). All values in px.
 *
 *  - Horizontal: a bubble on the left/right third keeps the card's matching side on the bubble
 *    and grows inward; otherwise the card is centred on it. Always clamped inside [margin].
 *  - Vertical: in the upper part of the usable area the card opens just below the bubble and
 *    grows down; lower down it opens just above it and grows up — so the bubble itself stays
 *    visible (it's never covered by the card it opened). Either way it's clamped
 *    between [topSafe] and [bottomSafe] (the keyboard's top, when it's up), so it only moves away
 *    from the anchor as far as it must.
 */
object CardLayout {
    fun place(
        screenW: Float,
        anchorX: Float, anchorY: Float, anchorW: Float, anchorH: Float,
        cardW: Float, cardH: Float,
        margin: Float, topSafe: Float, bottomSafe: Float,
        /** Space between the bubble and the card. */
        gap: Float = 0f,
        /** The anchor's vertical centre that decides direction; defaults to the anchor itself. */
        decideY: Float = anchorY + anchorH / 2f,
        /** Usable height to decide direction against (screen minus bars, not minus keyboard). */
        decideTop: Float = topSafe, decideBottom: Float = bottomSafe,
    ): CardPlacement {
        val acx = anchorX + anchorW / 2f
        val edge = when {
            acx < screenW * 0.34f -> -1
            acx > screenW * 0.66f -> 1
            else -> 0
        }
        val rawLeft = when (edge) {
            -1 -> anchorX
            1 -> anchorX + anchorW - cardW
            else -> acx - cardW / 2f
        }
        val left = rawLeft.coerceIn(margin, max(margin, screenW - margin - cardW))
        val growsUp = decideY > decideTop + (decideBottom - decideTop) * 0.55f
        val rawTop = if (growsUp) anchorY - gap - cardH else anchorY + anchorH + gap
        val top = rawTop.coerceIn(topSafe, max(topSafe, bottomSafe - cardH))
        return CardPlacement(left, top, growsUp, edge)
    }

    /** Card width: ~85% of the screen, capped; on a narrow (cover) screen that's proportionally smaller. */
    fun cardWidth(screenW: Float, margin: Float, cap: Float): Float = min(min(screenW * 0.85f, cap), screenW - 2 * margin)
}

/** Shared between the two layout passes of [AnchoredCard] within one measure. */
private class Geom { var l = 0f; var t = 0f; var edge = 0; var up = false }

/**
 * A compact, fully rounded card that opens out of [anchor] (the bubble, zone or island) and
 * collapses back into it. [progress] 0 = the anchor's shape and colour, 1 = the open card.
 * The card's height wraps its content up to [maxHeight] (capped further by the room above the
 * keyboard); growth is animated by the content (animateContentSize), from the anchor side.
 * Tap outside, swipe the card toward the bubble/edge, or Back (handled by the window) to close.
 */
@Composable
fun AnchoredCard(
    anchor: PillAnchor,
    progress: Float,
    maxWidth: Dp,
    maxHeight: (screenH: Dp) -> Dp,
    onRequestClose: () -> Unit,
    content: @Composable () -> Unit,
) {
    val pc = progress.coerceIn(0f, 1f)
    val scheme = androidx.compose.material3.MaterialTheme.colorScheme
    val pillColors = LocalPillColors.current
    val geom = remember { Geom() }
    val drag = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    val scope = rememberCoroutineScope()
    val ime = WindowInsets.ime
    val nav = WindowInsets.navigationBars
    val status = WindowInsets.statusBars
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val screenH = this.maxHeight
        val swPx = constraints.maxWidth.toFloat()
        val shPx = constraints.maxHeight.toFloat()
        val capH = maxHeight(screenH)
        // Light scrim: the app underneath stays visible. Tapping it closes.
        Box(
            Modifier.fillMaxSize()
                .background(Color.Black.copy(alpha = 0.10f * pc))
                .pointerInput(Unit) { detectTapGestures { onRequestClose() } },
        )
        val corner = lerpDp((min(anchor.w, anchor.h) / 2f).dp, 30.dp, pc)
        val shape = RoundedCornerShape(corner)
        val bg = lerpColor(anchor.startColor?.let { Color(it) } ?: pillColors.bg, scheme.surfaceContainer, pc)
        Box(
            Modifier
                // Outer pass: report the whole screen, put the card where the inner pass decided.
                .layout { m, c ->
                    val pl = m.measure(Constraints())
                    layout(c.maxWidth, c.maxHeight) { pl.place(geom.l.roundToInt(), geom.t.roundToInt()) }
                }
                .graphicsLayer {
                    translationX = drag.value.x; translationY = drag.value.y
                    shadowElevation = 14.dp.toPx() * pc
                    this.shape = shape
                    clip = true
                }
                .background(bg)
                .pointerInput(Unit) { detectTapGestures { } } // blank card areas don't reach the scrim
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragEnd = {
                            val d = drag.value
                            val toward = when (geom.edge) {
                                -1 -> -d.x
                                1 -> d.x
                                else -> if (geom.up) d.y else -d.y
                            }
                            if (toward > 56.dp.toPx()) onRequestClose()
                            else scope.launch { drag.animateTo(Offset.Zero, spring(dampingRatio = 0.7f, stiffness = 500f)) }
                        },
                        onDragCancel = { scope.launch { drag.animateTo(Offset.Zero) } },
                    ) { ch, d ->
                        ch.consume()
                        // Follow the finger only toward the bubble (and a little the other way).
                        val v = drag.value + when (geom.edge) {
                            -1, 1 -> Offset(d.x, 0f)
                            else -> Offset(0f, d.y)
                        }
                        val lim = 24.dp.toPx()
                        val clamped = when (geom.edge) {
                            -1 -> Offset(min(v.x, lim), 0f)
                            1 -> Offset(max(v.x, -lim), 0f)
                            else -> if (geom.up) Offset(0f, max(v.y, -lim)) else Offset(0f, min(v.y, lim))
                        }
                        scope.launch { drag.snapTo(clamped) }
                    }
                }
                // Inner pass: measure the content at card width, place it, and reveal it from the anchor.
                .layout { m, _ ->
                    val sw = swPx
                    val sh = shPx
                    val margin = 12.dp.toPx()
                    val imeB = ime.getBottom(this)
                    val navB = nav.getBottom(this)
                    val topSafe = status.getTop(this) + margin
                    val barsBottom = sh - navB - margin
                    val bottomSafe = sh - max(imeB, navB) - margin
                    val cw = CardLayout.cardWidth(sw, margin, maxWidth.toPx()).roundToInt()
                    val cap = min(capH.toPx(), bottomSafe - topSafe).coerceAtLeast(64.dp.toPx()).roundToInt()
                    val pl = m.measure(Constraints(minWidth = cw, maxWidth = cw, minHeight = 0, maxHeight = cap))
                    val ax = anchor.centerX.dp.toPx() - anchor.w.dp.toPx() / 2f
                    val ay = anchor.top.dp.toPx()
                    val aw = anchor.w.dp.toPx()
                    val ah = anchor.h.dp.toPx()
                    val place = CardLayout.place(sw, ax, ay, aw, ah, cw.toFloat(), pl.height.toFloat(), margin, topSafe, bottomSafe, gap = 8.dp.toPx(),
                        decideTop = topSafe, decideBottom = barsBottom)
                    val p = progress
                    val l = ax + (place.left - ax) * p
                    val t = ay + (place.top - ay) * p
                    val w = (aw + (cw - aw) * p).roundToInt().coerceAtLeast(1)
                    val h = (ah + (pl.height - ah) * p).roundToInt().coerceAtLeast(1)
                    // Keep the anchor side fixed while revealing: content stays in its final spot.
                    geom.l = l; geom.t = t; geom.edge = place.edge; geom.up = place.growsUp
                    layout(w, h) { pl.place((place.left - l).roundToInt(), (place.top - t).roundToInt()) }
                },
        ) {
            Box(Modifier.graphicsLayer { alpha = ((progress - 0.25f) / 0.75f).coerceIn(0f, 1f) }) { content() }
        }
    }
}

private fun lerpDp(a: Dp, b: Dp, t: Float): Dp = a + (b - a) * t
