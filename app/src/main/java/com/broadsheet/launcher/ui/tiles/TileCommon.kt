package com.broadsheet.launcher.ui.tiles

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.broadsheet.launcher.data.Settings
import com.broadsheet.launcher.ui.LocalPalette
import kotlinx.coroutines.delay

/** True when an image wallpaper is behind the page: tiles are printed on solid paper so they stay readable. */
val LocalPaperTiles = staticCompositionLocalOf { false }

/** Settings every tile may need, provided once by the home screen. */
val LocalSettings = staticCompositionLocalOf { Settings() }

/** The current time, ticking on each minute (or [periodMs]) boundary. */
@Composable
fun rememberNow(periodMs: Long = 60_000L): State<Long> = produceState(System.currentTimeMillis(), periodMs) {
    while (true) {
        value = System.currentTimeMillis()
        delay(periodMs - (value % periodMs) + 20)
    }
}

/**
 * The frame every tile is printed in: a clean ink rule, the user's corner rounding,
 * tap for the tile's own action, long-press for the tile menu.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TileFrame(
    modifier: Modifier = Modifier,
    padding: Dp = 10.dp,
    border: Boolean = true,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    /**
     * For tiles with no tap action (the picture): taps pass through to the page, so double /
     * triple tap gestures work on them; only a long press is taken, for the tile menu.
     */
    passTaps: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(LocalSettings.current.cornerDp.dp)
    Box(
        modifier
            .fillMaxSize()
            .clip(shape)
            .then(if (LocalPaperTiles.current) Modifier.background(p.paper, shape) else Modifier)
            .then(if (border) Modifier.border(1.5.dp, p.ink, shape) else Modifier)
            .then(
                if (passTaps) Modifier.longPressOnly(onLongClick)
                else Modifier.combinedClickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { onClick?.invoke() },
                    onLongClick = onLongClick,
                )
            )
            .padding(padding),
        content = content,
    )
}

/**
 * Multi-line text (quotes, event titles) sized to fill its box. Words may wrap; numbers
 * never go through this — they use FitText.
 */
@Composable
fun FitParagraph(text: String, style: TextStyle, modifier: Modifier = Modifier, maxSp: Float = 64f, minSp: Float = 9f, maxLines: Int = 4, align: Alignment = Alignment.CenterStart) {
    val measurer = rememberTextMeasurer(4)
    val density = LocalDensity.current
    BoxWithConstraints(modifier, contentAlignment = align) {
        val w = constraints.maxWidth
        val h = constraints.maxHeight
        val size = remember(text, style, w, h) {
            var lo = minSp; var hi = maxSp
            fun fits(s: Float): Boolean {
                val r = measurer.measure(text, style.copy(fontSize = s.sp), maxLines = maxLines,
                    constraints = Constraints(maxWidth = w), density = density)
                return !r.hasVisualOverflow && r.size.height <= h
            }
            repeat(12) { val m = (lo + hi) / 2; if (fits(m)) lo = m else hi = m }
            lo
        }
        BasicText(text, style = style.copy(fontSize = size.sp, lineHeight = (size * 1.18f).sp), maxLines = maxLines)
    }
}

/** Long press without consuming taps or swipes: everything else reaches the page underneath. */
private fun Modifier.longPressOnly(onLongClick: (() -> Unit)?): Modifier =
    if (onLongClick == null) this else this.pointerInput(onLongClick) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val released = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                while (true) {
                    val ev = awaitPointerEvent()
                    val c = ev.changes.firstOrNull { it.id == down.id } ?: return@withTimeoutOrNull true
                    if (!c.pressed) return@withTimeoutOrNull true
                    if ((c.position - down.position).getDistance() > viewConfiguration.touchSlop) return@withTimeoutOrNull true
                }
                @Suppress("UNREACHABLE_CODE") true
            }
            if (released == null) {
                onLongClick()
                // Swallow the rest of this press so the release isn't read as a tap.
                while (true) {
                    val ev = awaitPointerEvent()
                    ev.changes.forEach { it.consume() }
                    if (ev.changes.none { it.pressed }) break
                }
            }
        }
    }
