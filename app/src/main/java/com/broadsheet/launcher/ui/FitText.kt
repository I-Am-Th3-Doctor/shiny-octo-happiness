package com.broadsheet.launcher.ui

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp

/** Non-breaking space: keeps "9:41" and "PM" (or "72" and "°F") on the same line. */
const val NBSP = ' '

fun tightStyle(family: FontFamily, weight: FontWeight, color: Color, style: FontStyle = FontStyle.Normal, letterSpacing: TextUnit = TextUnit.Unspecified) =
    TextStyle(
        fontFamily = family,
        fontWeight = weight,
        fontStyle = style,
        color = color,
        letterSpacing = letterSpacing,
        platformStyle = PlatformTextStyle(includeFontPadding = false),
        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both),
    )

/**
 * One line of text, sized as large as it can be inside the space it's given, and never
 * wrapped or split. Used for every time, number and headline so nothing breaks across lines.
 */
@Composable
fun FitText(
    text: AnnotatedString,
    style: TextStyle,
    modifier: Modifier = Modifier,
    maxSize: TextUnit = 260.sp,
    minSize: TextUnit = 6.sp,
    align: Alignment = Alignment.CenterStart,
    textAlign: TextAlign = TextAlign.Start,
) {
    val measurer = rememberTextMeasurer(cacheSize = 8)
    val density = LocalDensity.current
    BoxWithConstraints(modifier, contentAlignment = align) {
        val maxW = constraints.maxWidth
        val maxH = constraints.maxHeight
        val size = remember(text, style, maxW, maxH, density) {
            var lo = minSize.value
            var hi = maxSize.value
            fun fits(s: Float): Boolean {
                val r = measurer.measure(text, style.copy(fontSize = s.sp), softWrap = false, maxLines = 1,
                    constraints = Constraints(maxWidth = Constraints.Infinity), density = density)
                return r.size.width <= maxW && (maxH == Constraints.Infinity || r.size.height <= maxH)
            }
            if (!fits(lo)) lo else {
                repeat(14) {
                    val mid = (lo + hi) / 2
                    if (fits(mid)) lo = mid else hi = mid
                }
                lo
            }
        }
        BasicText(
            text = text,
            style = style.copy(fontSize = size.sp, textAlign = textAlign),
            softWrap = false,
            maxLines = 1,
            overflow = TextOverflow.Clip,
        )
    }
}

@Composable
fun FitText(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    maxSize: TextUnit = 260.sp,
    minSize: TextUnit = 6.sp,
    align: Alignment = Alignment.CenterStart,
) = FitText(AnnotatedString(text), style, modifier, maxSize, minSize, align)

/** Lays its content out sideways, reading top to bottom (rotated 90° clockwise). */
fun Modifier.vertical() = this.layout { measurable, constraints ->
    val p = measurable.measure(
        Constraints(
            minWidth = constraints.minHeight, maxWidth = constraints.maxHeight,
            minHeight = constraints.minWidth, maxHeight = constraints.maxWidth,
        )
    )
    layout(p.height, p.width) {
        p.placeWithLayer(-(p.width - p.height) / 2, (p.width - p.height) / 2) { rotationZ = 90f }
    }
}
