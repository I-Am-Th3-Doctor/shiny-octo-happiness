package com.broadsheet.launcher.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import com.broadsheet.launcher.R

val PaperColor = Color(0xFFF6F1E6)
val InkColor = Color(0xFF191919)
val DefaultAccent = Color(0xFFB91C1C)
/** Night page: true black, with the paper tone used for type. */
val NightBg = Color(0xFF000000)

/**
 * The whole palette of the launcher: paper, ink, and one accent. [night] runs from 0 (day)
 * to 1 (night) and is animated, so the page fades rather than flips.
 */
@Immutable
data class Palette(
    val paper: Color,
    val ink: Color,
    val accent: Color,
    val night: Float,
) {
    /** A quieter ink for secondary lines (same hue, lower alpha — never a new colour). */
    val inkSoft get() = ink.copy(alpha = 0.62f)
    val rule get() = ink.copy(alpha = 0.85f)

    /** Maps a grey image (0 = ink, 255 = paper) onto this palette. */
    fun imageFilter(): ColorFilter = twoToneFilter(ink, paper)

    /** Removes colour from app icons and maps them onto ink/paper. */
    fun iconFilter(): ColorFilter = twoToneFilter(ink, paper)
}

/** Grey -> lerp(dark, light, grey). Works for colour input too (it uses luminance). */
fun twoToneFilter(dark: Color, light: Color): ColorFilter {
    val dr = light.red - dark.red
    val dg = light.green - dark.green
    val db = light.blue - dark.blue
    val l = floatArrayOf(0.299f, 0.587f, 0.114f)
    return ColorFilter.colorMatrix(
        ColorMatrix(
            floatArrayOf(
                dr * l[0], dr * l[1], dr * l[2], 0f, dark.red * 255f,
                dg * l[0], dg * l[1], dg * l[2], 0f, dark.green * 255f,
                db * l[0], db * l[1], db * l[2], 0f, dark.blue * 255f,
                0f, 0f, 0f, 1f, 0f,
            )
        )
    )
}

val LocalPalette = staticCompositionLocalOf { Palette(PaperColor, InkColor, DefaultAccent, 0f) }

@OptIn(ExperimentalTextApi::class)
object Fonts {
    /** Big, bold, condensed: the clock and every large number. */
    val condensed = FontFamily(
        Font(R.font.oswald, FontWeight.Bold, variationSettings = FontVariation.Settings(FontVariation.weight(700))),
        Font(R.font.oswald, FontWeight.SemiBold, variationSettings = FontVariation.Settings(FontVariation.weight(600))),
        Font(R.font.oswald, FontWeight.Medium, variationSettings = FontVariation.Settings(FontVariation.weight(500))),
        Font(R.font.oswald, FontWeight.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(400))),
    )

    /** A readable serif for dates, quotes and running text. */
    val serif = FontFamily(
        Font(R.font.source_serif, FontWeight.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(400))),
        Font(R.font.source_serif, FontWeight.SemiBold, variationSettings = FontVariation.Settings(FontVariation.weight(600))),
        Font(R.font.source_serif, FontWeight.Bold, variationSettings = FontVariation.Settings(FontVariation.weight(700))),
        Font(R.font.source_serif_italic, FontWeight.Normal, FontStyle.Italic, variationSettings = FontVariation.Settings(FontVariation.weight(400))),
    )
}

@Composable
fun BroadsheetTheme(accent: Color, night: Boolean, content: @Composable () -> Unit) {
    val spec = tween<Color>(durationMillis = 1600)
    val paper by animateColorAsState(if (night) NightBg else PaperColor, spec, label = "paper")
    val ink by animateColorAsState(if (night) PaperColor else InkColor, spec, label = "ink")
    val acc by animateColorAsState(accent, tween(400), label = "accent")
    val n by animateFloatAsState(if (night) 1f else 0f, tween(1600), label = "night")
    val palette = Palette(paper, ink, acc, n)
    CompositionLocalProvider(
        LocalPalette provides palette,
        LocalTextSelectionColors provides TextSelectionColors(acc, acc.copy(alpha = 0.3f)),
        content = content,
    )
}
