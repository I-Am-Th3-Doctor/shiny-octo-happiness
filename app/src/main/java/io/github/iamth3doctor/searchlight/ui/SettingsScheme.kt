package io.github.iamth3doctor.searchlight.ui

import android.content.Context
import android.content.res.Configuration
import android.os.Build
import kotlin.math.abs
import kotlin.math.cbrt
import kotlin.math.pow

/**
 * The Material 3 color roles the settings screens use, light or dark. From the wallpaper's
 * tonal palettes (Material You) when that's on and Android has them (12+); else built from a
 * seed color the same way M3 does: five tonal palettes, each role a fixed tone of one.
 */
data class SettingsScheme(
    val dark: Boolean,
    val surface: Int,
    val surfaceContainerLow: Int,
    val surfaceContainer: Int,
    val surfaceContainerHigh: Int,
    val surfaceContainerHighest: Int,
    val onSurface: Int,
    val onSurfaceVariant: Int,
    val outline: Int,
    val outlineVariant: Int,
    val primary: Int,
    val onPrimary: Int,
    val primaryContainer: Int,
    val onPrimaryContainer: Int,
    val secondaryContainer: Int,
    val onSecondaryContainer: Int,
    val error: Int,
) {
    /** A tonal palette: [tone] 0 (black) to 100 (white). */
    fun interface Palette { fun tone(t: Int): Int }

    /** A named seed for when dynamic color is off. */
    class Seed(val color: Int, val name: Int)

    companion object {
        /** Seeds offered when dynamic color is off; the first is Searchlight's own terracotta. */
        val SEEDS = listOf(
            Seed(0xFF9C4A2F.toInt(), io.github.iamth3doctor.searchlight.R.string.seed_terracotta),
            Seed(0xFF2B6CB0.toInt(), io.github.iamth3doctor.searchlight.R.string.seed_ocean),
            Seed(0xFF3B7A3B.toInt(), io.github.iamth3doctor.searchlight.R.string.seed_forest),
            Seed(0xFF6750A4.toInt(), io.github.iamth3doctor.searchlight.R.string.seed_violet),
            Seed(0xFFB0416E.toInt(), io.github.iamth3doctor.searchlight.R.string.seed_rose),
            Seed(0xFF8A6A00.toInt(), io.github.iamth3doctor.searchlight.R.string.seed_amber),
        )

        /** Dynamic color can come from the wallpaper (Android 12 and later). */
        val dynamicAvailable get() = Build.VERSION.SDK_INT >= 31

        fun isDark(context: Context) =
            (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

        fun of(context: Context, dynamic: Boolean, seedIndex: Int): SettingsScheme {
            val dark = isDark(context)
            if (dynamic && dynamicAvailable) {
                try { return build(dark, system(context, 1), system(context, 2), system(context, 3), system(context, 4)) }
                catch (e: Exception) { /* no palette: the seed's */ }
            }
            val seed = SEEDS.getOrElse(seedIndex) { SEEDS[0] }.color
            val (h, s) = hueSat(seed)
            return build(dark, hsl(h, s.coerceIn(0.35f, 0.75f)), hsl(h, s * 0.3f), hsl(h, 0.05f), hsl(h, 0.10f))
        }

        /** M3's tone assignments (light and dark schemes). */
        fun build(dark: Boolean, p: Palette, sec: Palette, n: Palette, nv: Palette) = if (dark) SettingsScheme(
            dark = true,
            surface = n.tone(6), surfaceContainerLow = n.tone(10), surfaceContainer = n.tone(12),
            surfaceContainerHigh = n.tone(17), surfaceContainerHighest = n.tone(22),
            onSurface = n.tone(90), onSurfaceVariant = nv.tone(80), outline = nv.tone(60), outlineVariant = nv.tone(30),
            primary = p.tone(80), onPrimary = p.tone(20), primaryContainer = p.tone(30), onPrimaryContainer = p.tone(90),
            secondaryContainer = sec.tone(30), onSecondaryContainer = sec.tone(90), error = 0xFFF2B8B5.toInt(),
        ) else SettingsScheme(
            dark = false,
            surface = n.tone(98), surfaceContainerLow = n.tone(96), surfaceContainer = n.tone(94),
            surfaceContainerHigh = n.tone(92), surfaceContainerHighest = n.tone(90),
            onSurface = n.tone(10), onSurfaceVariant = nv.tone(30), outline = nv.tone(50), outlineVariant = nv.tone(80),
            primary = p.tone(40), onPrimary = p.tone(100), primaryContainer = p.tone(90), onPrimaryContainer = p.tone(10),
            secondaryContainer = sec.tone(90), onSecondaryContainer = sec.tone(10), error = 0xFFB3261E.toInt(),
        )

        /**
         * One of the wallpaper's palettes ([which]: 1 accent1, 2 accent2, 3 neutral1, 4 neutral2),
         * from Android's 13 tones; the tones in between (98, 94, 17...) mixed from either side.
         */
        @androidx.annotation.RequiresApi(31)
        private fun system(context: Context, which: Int): Palette {
            val ids = when (which) {
                1 -> intArrayOf(android.R.color.system_accent1_1000, android.R.color.system_accent1_900, android.R.color.system_accent1_800,
                    android.R.color.system_accent1_700, android.R.color.system_accent1_600, android.R.color.system_accent1_500,
                    android.R.color.system_accent1_400, android.R.color.system_accent1_300, android.R.color.system_accent1_200,
                    android.R.color.system_accent1_100, android.R.color.system_accent1_50, android.R.color.system_accent1_10,
                    android.R.color.system_accent1_0)
                2 -> intArrayOf(android.R.color.system_accent2_1000, android.R.color.system_accent2_900, android.R.color.system_accent2_800,
                    android.R.color.system_accent2_700, android.R.color.system_accent2_600, android.R.color.system_accent2_500,
                    android.R.color.system_accent2_400, android.R.color.system_accent2_300, android.R.color.system_accent2_200,
                    android.R.color.system_accent2_100, android.R.color.system_accent2_50, android.R.color.system_accent2_10,
                    android.R.color.system_accent2_0)
                3 -> intArrayOf(android.R.color.system_neutral1_1000, android.R.color.system_neutral1_900, android.R.color.system_neutral1_800,
                    android.R.color.system_neutral1_700, android.R.color.system_neutral1_600, android.R.color.system_neutral1_500,
                    android.R.color.system_neutral1_400, android.R.color.system_neutral1_300, android.R.color.system_neutral1_200,
                    android.R.color.system_neutral1_100, android.R.color.system_neutral1_50, android.R.color.system_neutral1_10,
                    android.R.color.system_neutral1_0)
                else -> intArrayOf(android.R.color.system_neutral2_1000, android.R.color.system_neutral2_900, android.R.color.system_neutral2_800,
                    android.R.color.system_neutral2_700, android.R.color.system_neutral2_600, android.R.color.system_neutral2_500,
                    android.R.color.system_neutral2_400, android.R.color.system_neutral2_300, android.R.color.system_neutral2_200,
                    android.R.color.system_neutral2_100, android.R.color.system_neutral2_50, android.R.color.system_neutral2_10,
                    android.R.color.system_neutral2_0)
            }
            val colors = ids.map { context.getColor(it) }
            return Palette { t -> between(SYSTEM_TONES, colors, t) }
        }

        private val SYSTEM_TONES = intArrayOf(0, 10, 20, 30, 40, 50, 60, 70, 80, 90, 95, 99, 100)

        private fun between(tones: IntArray, colors: List<Int>, t: Int): Int {
            val tt = t.coerceIn(0, 100)
            for (i in 0 until tones.size - 1) {
                if (tt <= tones[i + 1]) {
                    val f = (tt - tones[i]).toFloat() / (tones[i + 1] - tones[i])
                    return mix(colors[i], colors[i + 1], f)
                }
            }
            return colors.last()
        }

        /** [a] → [b] by [t], channel by channel (opaque). */
        fun mix(a: Int, b: Int, t: Float): Int {
            fun ch(shift: Int) = (((a shr shift) and 0xFF) * (1 - t) + ((b shr shift) and 0xFF) * t).toInt().coerceIn(0, 255)
            return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
        }

        /** [color] at [alpha] (0..1). */
        fun alpha(color: Int, alpha: Float) = ((alpha * 255).toInt().coerceIn(0, 255) shl 24) or (color and 0xFFFFFF)

        private fun hueSat(color: Int): Pair<Float, Float> {
            val hsv = FloatArray(3)
            android.graphics.Color.colorToHSV(color, hsv)
            return hsv[0] to hsv[1]
        }

        /**
         * A palette of hue [h] and saturation [s]: each tone is the HSL color whose CIE L* is the
         * tone (found by halving), so tones read evenly light to dark like M3's.
         */
        private fun hsl(h: Float, s: Float): Palette {
            val cache = HashMap<Int, Int>()
            return Palette { t -> cache.getOrPut(t) { toneOf(h, s, t) } }
        }

        internal fun toneOf(h: Float, s: Float, t: Int): Int {
            if (t <= 0) return 0xFF000000.toInt()
            if (t >= 100) return 0xFFFFFFFF.toInt()
            var lo = 0f
            var hi = 1f
            var best = 0
            repeat(24) {
                val mid = (lo + hi) / 2
                val c = hslColor(h, s, mid)
                val l = lstar(c)
                best = c
                if (abs(l - t) < 0.05) return c
                if (l < t) lo = mid else hi = mid
            }
            return best
        }

        private fun hslColor(h: Float, s: Float, l: Float): Int {
            val c = (1 - abs(2 * l - 1)) * s
            val hp = (h / 60f) % 6f
            val x = c * (1 - abs(hp % 2 - 1))
            val (r1, g1, b1) = when {
                hp < 1 -> Triple(c, x, 0f)
                hp < 2 -> Triple(x, c, 0f)
                hp < 3 -> Triple(0f, c, x)
                hp < 4 -> Triple(0f, x, c)
                hp < 5 -> Triple(x, 0f, c)
                else -> Triple(c, 0f, x)
            }
            val m = l - c / 2
            fun ch(v: Float) = ((v + m) * 255f).toInt().coerceIn(0, 255)
            return (0xFF shl 24) or (ch(r1) shl 16) or (ch(g1) shl 8) or ch(b1)
        }

        /** CIE L* (0..100) of an sRGB color. */
        internal fun lstar(color: Int): Float {
            fun lin(v: Int): Double {
                val c = v / 255.0
                return if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
            }
            val y = 0.2126 * lin((color shr 16) and 0xFF) + 0.7152 * lin((color shr 8) and 0xFF) + 0.0722 * lin(color and 0xFF)
            val f = if (y > 216.0 / 24389.0) cbrt(y) else (24389.0 / 27.0 * y + 16) / 116
            return (116 * f - 16).toFloat()
        }
    }
}
