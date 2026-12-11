package io.github.iamth3doctor.searchlight.weather

/**
 * The Juice-1 style's pictures, as numbers: each condition's tone (which card color and icon), and
 * the stretch of rain or snow coming (for the pill: "Rain 3–5pm"). Pure; JVM-tested.
 */
object JuiceArt {

    /** A card's tone: its color and its icon. */
    enum class Tone { SUN, MOON, PARTLY, CLOUD, FOG, DRIZZLE, RAIN, SNOW, STORM }

    /** The tone of WMO [code], by day or night. */
    fun tone(code: Int, day: Boolean): Tone = when {
        SceneModel.isThunder(code) -> Tone.STORM
        SceneModel.isSnow(code) -> Tone.SNOW
        code in 51..57 || code == 80 -> Tone.DRIZZLE
        SceneModel.isWet(code) -> Tone.RAIN
        code in 45..48 -> Tone.FOG
        code == 3 -> Tone.CLOUD
        code in 1..2 -> Tone.PARTLY
        else -> if (day) Tone.SUN else Tone.MOON
    }

    /** A stretch of rain (or snow): from the start of its first hour to the end of its last. */
    data class Window(val start: Long, val end: Long, val snow: Boolean)

    private const val HOUR = 3_600_000L

    /**
     * The next stretch of hours with rain or snow falling ([Precip.falling]: an amount or a wet
     * code; a chance alone isn't rain), replacing the living scene's [Precip.wet] rule ("expected
     * around") within [withinMs]: the hour falling now counts. Null when dry.
     */
    fun rainWindow(hourly: List<HourPoint>, now: Long, withinMs: Long = 24 * HOUR): Window? {
        val ahead = hourly.filter { it.time + HOUR > now && it.time < now + withinMs }.sortedBy { it.time }
        val first = ahead.indexOfFirst { Precip.falling(it) }
        if (first < 0) return null
        var last = first
        while (last + 1 < ahead.size && Precip.falling(ahead[last + 1]) && ahead[last + 1].time - ahead[last].time <= HOUR) last++
        val run = ahead.subList(first, last + 1)
        val snowy = run.count { SceneModel.isSnow(it.code) } * 2 > run.size
        return Window(run.first().time, run.last().time + HOUR, snowy)
    }

    /**
     * What the hero buddy wears: one prop set by its [tone], plus a scarf below 40°F. [rainNow]
     * is the umbrella rule: rain or snow falling in the current hour (rain still to come leaves the
     * umbrella down; the pill and onset line announce it). Snow and storm
     * put the umbrella down (the winter outfit, the raincoat), and with the umbrella up no other
     * tone prop is worn with it (only the cold scarf). Overcast rotates by [dayOfYear] mod 3: a
     * hot drink, a shawl, a furled umbrella; the shawl stands in for the cold scarf.
     */
    data class Outfit(
        val sunglasses: Boolean = false,
        val glow: Boolean = false,
        val scarf: Boolean = false,
        val earmuffs: Boolean = false,
        val raincoat: Boolean = false,
        val umbrella: Boolean = false,
        val mug: Boolean = false,
        val shawl: Boolean = false,
        val furled: Boolean = false,
    )

    /** Below this (40°F), a scarf, whatever the sky. */
    const val COLD_C = (40.0 - 32.0) * 5.0 / 9.0

    fun outfit(tone: Tone, tempC: Double?, rainNow: Boolean, dayOfYear: Int = 0): Outfit {
        val cold = tempC != null && tempC < COLD_C
        val base = when (tone) {
            Tone.STORM -> Outfit(raincoat = true)
            Tone.SNOW -> Outfit(earmuffs = true, scarf = true)
            Tone.DRIZZLE, Tone.RAIN -> Outfit(umbrella = rainNow)
            else -> if (rainNow) Outfit(umbrella = true) else when (tone) {
                Tone.SUN -> Outfit(sunglasses = true)
                Tone.FOG -> Outfit(scarf = true)
                Tone.CLOUD -> when (Math.floorMod(dayOfYear, 3)) {
                    0 -> Outfit(mug = true)
                    1 -> Outfit(shawl = true)
                    else -> Outfit(furled = true)
                }
                else -> Outfit()
            }
        }
        // Clear night: the lamp glows (not a prop; it stays under an umbrella too).
        return base.copy(glow = tone == Tone.MOON, scarf = base.scarf || (cold && !base.shawl))
    }
}
