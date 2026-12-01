package com.broadsheet.launcher.data.weather

import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tan

/** Where the sun really is: altitude and azimuth (degrees; azimuth 0 = north, 90 = east). Pure. */
object Sun {
    private const val RAD = PI / 180

    fun position(ms: Long, lat: Double, lon: Double): Pair<Double, Double> {
        val d = ms / 86_400_000.0 + 2440587.5 - 2451545.0
        val g = RAD * norm(357.529 + 0.98560028 * d)
        val q = norm(280.459 + 0.98564736 * d)
        val l = RAD * norm(q + 1.915 * sin(g) + 0.020 * sin(2 * g))
        val e = RAD * (23.439 - 0.00000036 * d)
        val ra = atan2(cos(e) * sin(l), cos(l))
        val dec = asin(sin(e) * sin(l))
        val gmst = norm((18.697374558 + 24.06570982441908 * d) * 15)
        val h = RAD * norm(gmst + lon) - ra
        val phi = RAD * lat
        val alt = asin(sin(phi) * sin(dec) + cos(phi) * cos(dec) * cos(h))
        val az = atan2(-sin(h), tan(dec) * cos(phi) - sin(phi) * cos(h))
        return alt / RAD to norm(az / RAD)
    }

    private fun norm(deg: Double) = ((deg % 360) + 360) % 360
}

/**
 * The living engraving's state: what the picture tile's landscape shows right now. Worked out
 * from the forecast the weather tile shows (same place, same hour, same condition) and on-device
 * sun and moon. Positions are fractions of the 3:2 scene (x across, y down). Pure; JVM-tested.
 */
data class LivingScene(
    /** 1 in full day, 0 in full night; between at dawn and dusk (sun from -6° to +6°). */
    val daylight: Double,
    val sunVisible: Boolean,
    val sunX: Double,
    val sunY: Double,
    val moonVisible: Boolean,
    val moonX: Double,
    val moonY: Double,
    /** Moon's elongation (degrees): 0 new, 90 first quarter, 180 full, 270 last quarter. */
    val moonElongation: Double,
    /** Sky covered by cloud, 0..1; [cloudDark] how heavy (0 light fair-weather cloud, 1 storm). */
    val cover: Double,
    val cloudDark: Double,
    /** 0 none, 1 light, 2 moderate, 3 heavy. */
    val rain: Int,
    val snow: Int,
    val fog: Boolean,
    /** Sun and moon size: 1 on a tile showing the whole sky, smaller on a thin strip. */
    val discScale: Double = 1.0,
) {
    val starsVisible: Boolean get() = daylight < 0.35 && cover < 0.9

    companion object {
        /** The horizon on the scene (the far mountains' foot): the sun sets behind them. */
        const val HORIZON_Y = 0.42
        const val TOP_Y = 0.09
        private const val STEP_MS = 15 * 60_000L

        /**
         * The slice of the scene a tile [tileW] x [tileH] shows: (top, height) as fractions of the
         * 3:2 scene. A wide tile gets a horizontal band, placed so at least a good third of it is
         * sky above the horizon (room for the sun and moon); never higher than a centred crop.
         */
        fun window(tileW: Int, tileH: Int): Pair<Double, Double> {
            if (tileW <= 0 || tileH <= 0) return 0.0 to 1.0
            val span = (tileH * 1.5 / tileW).coerceIn(0.05, 1.0)
            val top = minOf((1 - span) / 2, HORIZON_Y - maxOf(0.35 * span, 0.13)).coerceAtLeast(0.0)
            return top to span
        }

        /** [now] rounded down to the 15-minute step: the scene changes at most that often. */
        fun step(now: Long) = now - Math.floorMod(now, STEP_MS)

        /** Sun and moon radii on a whole-sky tile, as fractions of the scene's height. */
        const val SUN_R = 0.065
        const val MOON_R = 0.05

        /**
         * [view]: the slice of the scene the tile shows ([window]); the sun and moon are sized and
         * placed to stay inside it.
         */
        fun of(
            code: Int, lat: Double, lon: Double, now: Long,
            sunrises: List<Long> = emptyList(), sunsets: List<Long> = emptyList(), view: Pair<Double, Double> = 0.0 to 1.0,
        ): LivingScene {
            val disc = (view.second / 0.6).coerceIn(0.45, 1.0)
            val viewTop = view.first
            val top = maxOf(TOP_Y, viewTop + 0.015 + SUN_R * disc).coerceAtMost(HORIZON_Y - 0.04)
            val t = step(now)
            val (alt, az) = Sun.position(t, lat, lon)
            val daylight = ((alt + 6) / 12).coerceIn(0.0, 1.0).let { it * it * (3 - 2 * it) }
            // Across the scene by the sun's real azimuth between today's rise and set (facing the sun's side of the sky).
            val dayStart = t - Math.floorMod(t, 86_400_000L)
            val rise = sunrises.lastOrNull { it <= t + 12 * 3_600_000L && it >= t - 24 * 3_600_000L }
            val set = sunsets.firstOrNull { rise != null && it > rise }
            val azRise = rise?.let { Sun.position(it, lat, lon).second } ?: if (lat >= 0) 110.0 else 70.0
            val azSet = set?.let { Sun.position(it, lat, lon).second } ?: if (lat >= 0) 250.0 else 290.0
            val southern = lat < 0
            val azFrac = if (!southern) (az - azRise) / (azSet - azRise) else ((azRise - az + 360) % 360) / ((azRise - azSet + 360) % 360)
            val sunX = 0.06 + 0.88 * azFrac.coerceIn(0.0, 1.0)
            // Up the sky by real altitude, scaled to today's highest so noon sits near the top.
            val noonAlt = (0 until 48).maxOf { Sun.position(dayStart + it * 1_800_000L, lat, lon).first }.coerceAtLeast(5.0)
            val sunY = HORIZON_Y - (alt / noonAlt).coerceIn(-0.2, 1.0) * (HORIZON_Y - top)

            val w = weather(code)
            val sunVisible = alt > -1.0 && w.cover < 0.9
            // The moon by night: across the sky from dusk to dawn, in its real phase.
            val elong = Moon.elongation(t)
            val nightFrac = nightProgress(t, sunrises, sunsets)
            val moonX = 0.14 + 0.72 * nightFrac
            // Low over the peaks at dusk and dawn, highest in the night; always inside the view.
            val moonHigh = (viewTop + 0.015 + MOON_R * disc).coerceAtMost(HORIZON_Y - 0.06)
            val moonLow = maxOf(moonHigh, HORIZON_Y - 0.14)
            val moonY = moonLow - (moonLow - moonHigh) * sin(PI * nightFrac)
            val moonVisible = daylight < 0.5 && w.cover < 0.9 && Moon.illumination(t) > 0.03
            return LivingScene(daylight, sunVisible, sunX, sunY, moonVisible, moonX, moonY, elong, w.cover, w.dark, w.rain, w.snow, w.fog, disc)
        }

        /** 0 at sunset, 1 at the next sunrise (0.5 without sun times). */
        private fun nightProgress(t: Long, rises: List<Long>, sets: List<Long>): Double {
            val set = sets.lastOrNull { it <= t } ?: return 0.5
            val rise = rises.firstOrNull { it > set } ?: return 0.5
            return ((t - set).toDouble() / (rise - set)).coerceIn(0.0, 1.0)
        }

        private data class Wx(val cover: Double, val dark: Double, val rain: Int, val snow: Int, val fog: Boolean)

        /** The condition the weather tile names, as sky, rain, snow and haze. */
        private fun weather(code: Int): Wx = when (code) {
            0 -> Wx(0.0, 0.0, 0, 0, false)
            1 -> Wx(0.18, 0.0, 0, 0, false)
            2 -> Wx(0.45, 0.2, 0, 0, false)
            3 -> Wx(0.97, 0.6, 0, 0, false)
            45, 48 -> Wx(0.0, 0.0, 0, 0, true)   // fog: haze, no cloud forms
            51, 56 -> Wx(0.95, 0.6, 1, 0, false)
            53, 55, 57 -> Wx(0.95, 0.65, 1, 0, false)
            61, 80 -> Wx(0.95, 0.65, 1, 0, false)
            63, 81, 66 -> Wx(0.97, 0.75, 2, 0, false)
            65, 82, 67 -> Wx(1.0, 0.85, 3, 0, false)
            71, 77, 85 -> Wx(0.95, 0.55, 0, 1, false)
            73 -> Wx(0.97, 0.6, 0, 2, false)
            75, 86 -> Wx(1.0, 0.7, 0, 3, false)
            95, 96, 99 -> Wx(1.0, 1.0, 3, 0, false)
            else -> Wx(0.5, 0.3, 0, 0, false)
        }

        /**
         * The share of the moon's disc that's lit at disc point (dx, dy) (fractions of the radius):
         * waxing lit on the right, waning on the left (as seen from the northern hemisphere).
         */
        fun moonLit(dx: Double, dy: Double, elongation: Double): Boolean {
            if (dx * dx + dy * dy > 1) return false
            val half = kotlin.math.sqrt(max(0.0, 1 - dy * dy))
            val k = cos(elongation * PI / 180)
            return if (elongation <= 180) dx > k * half else dx < -k * half
        }

        /** A key that changes only when what's drawn changes (for re-rendering and crossfading). */
        fun LivingScene.key(): String = listOf(
            (daylight * 20).roundToInt(), sunVisible, (sunX * 100).roundToInt(), (sunY * 100).roundToInt(),
            moonVisible, (moonX * 100).roundToInt(), (moonY * 100).roundToInt(), (moonElongation / 5).roundToInt(), (cover * 20).roundToInt(),
            (discScale * 20).roundToInt(),
            (cloudDark * 10).roundToInt(), rain, snow, fog,
        ).joinToString(",")
    }
}
