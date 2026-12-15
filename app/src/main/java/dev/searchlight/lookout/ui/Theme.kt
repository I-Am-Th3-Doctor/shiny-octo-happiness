package dev.searchlight.lookout.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import dev.searchlight.lookout.LookoutApp
import dev.searchlight.lookout.data.AccentSlot
import dev.searchlight.lookout.data.ThemeMode
import dev.searchlight.lookout.data.observe

@Immutable
data class PillColors(val bg: Color, val fg: Color, val sub: Color)

val LocalPillColors = staticCompositionLocalOf { PillColors(Color.Black, Color.White, Color(0xFFAAAAAA)) }

fun accentColor(slot: AccentSlot): Color = Color(LookoutApp.prefs.accent(slot))

val JuiceYellow = Color(0xFFFFC928)

private fun trueBlack(accent: Color) = darkColorScheme(
    primary = accent,
    onPrimary = Color.Black,
    primaryContainer = Color(0xFF3A3000),
    onPrimaryContainer = Color(0xFFFFE7A0),
    secondary = Color(0xFFD6C68F),
    secondaryContainer = Color(0xFF2A2410),
    onSecondaryContainer = Color(0xFFFFE7A0),
    background = Color.Black,
    onBackground = Color.White,
    surface = Color.Black,
    onSurface = Color.White,
    surfaceVariant = Color(0xFF1C1C1C),
    onSurfaceVariant = Color(0xFFB4B4B4),
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF0C0C0C),
    surfaceContainer = Color(0xFF121212),
    surfaceContainerHigh = Color(0xFF1A1A1A),
    surfaceContainerHighest = Color(0xFF222222),
    outline = Color(0xFF555555),
    outlineVariant = Color(0xFF2A2A2A),
)

private fun light(accent: Color) = lightColorScheme(
    primary = Color(0xFF7A5C00),
    onPrimary = Color.White,
    primaryContainer = accent.copy(alpha = 0.35f).compositeOver(Color.White),
    onPrimaryContainer = Color(0xFF261A00),
    secondaryContainer = Color(0xFFFFF1C7),
    onSecondaryContainer = Color(0xFF261A00),
    background = Color(0xFFFAF8F2),
    surface = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFF4F1EA),
    surfaceContainerHigh = Color(0xFFEEEBE3),
    surfaceContainerHighest = Color(0xFFE8E4DB),
)

private fun Color.compositeOver(bg: Color): Color {
    val a = alpha
    return Color(red * a + bg.red * (1 - a), green * a + bg.green * (1 - a), blue * a + bg.blue * (1 - a), 1f)
}

@Composable
fun lookoutScheme(): ColorScheme {
    val prefs = LookoutApp.prefs
    prefs.observe()
    val ctx = LocalContext.current
    val dark = isSystemInDarkTheme()
    val accent = accentColor(AccentSlot.SEARCH)
    return when (prefs.theme) {
        ThemeMode.BLACK -> trueBlack(accent)
        ThemeMode.YOU -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        ThemeMode.LIGHT -> light(accent)
    }
}

@Composable
fun LookoutTheme(content: @Composable () -> Unit) {
    val scheme = lookoutScheme()
    val prefs = LookoutApp.prefs
    val dark = isSystemInDarkTheme()
    val pill = when (prefs.theme) {
        ThemeMode.BLACK -> PillColors(Color.Black, Color.White, Color(0xFFA0A0A0))
        ThemeMode.YOU -> if (dark) PillColors(scheme.surfaceContainerLowest, scheme.onSurface, scheme.onSurfaceVariant)
        else PillColors(Color(0xFF101010), Color.White, Color(0xFFB0B0B0))
        ThemeMode.LIGHT -> PillColors(Color.White, Color(0xFF1A1A1A), Color(0xFF666666))
    }
    androidx.compose.runtime.CompositionLocalProvider(LocalPillColors provides pill) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}

val accentSwatches = listOf(
    0xFFFFD54A, 0xFFFFC928, 0xFFFF9F0A, 0xFFFF5E8A, 0xFFE040FB, 0xFF7C4DFF,
    0xFF64B5F6, 0xFF00BCD4, 0xFF4CD964, 0xFF34C759, 0xFFFFFFFF, 0xFFB0BEC5,
).map { it.toInt() }
