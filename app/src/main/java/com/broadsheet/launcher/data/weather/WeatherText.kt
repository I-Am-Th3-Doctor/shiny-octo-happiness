package com.broadsheet.launcher.data.weather

import java.util.Locale
import kotlin.math.roundToInt

/**
 * The weather page's words: values in the user's units, and each detail's one-line explainer.
 * Pure; JVM-tested. [f] = Fahrenheit side (°F, mph, inHg, miles), else °C, km/h, hPa, km.
 */
object WeatherText {
    fun temp(c: Double, f: Boolean): String = "${(if (f) c * 9 / 5 + 32 else c).roundToInt()}°"

    private val POINTS = listOf("N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE", "S", "SSW", "SW", "WSW", "W", "WNW", "NW", "NNW")
    private val NAMES = mapOf(
        "N" to "north", "NNE" to "north-northeast", "NE" to "northeast", "ENE" to "east-northeast", "E" to "east",
        "ESE" to "east-southeast", "SE" to "southeast", "SSE" to "south-southeast", "S" to "south", "SSW" to "south-southwest",
        "SW" to "southwest", "WSW" to "west-southwest", "W" to "west", "WNW" to "west-northwest", "NW" to "northwest", "NNW" to "north-northwest",
    )

    fun compass(deg: Double): String = POINTS[(((deg % 360 + 360) % 360) / 22.5 + 0.5).toInt() % 16]

    fun wind(mph: Double, fromDeg: Double?, f: Boolean): String {
        val v = if (f) mph.roundToInt() else (mph * 1.609344).roundToInt()
        if (mph < 1) return "Calm"
        return "$v ${if (f) "mph" else "km/h"}" + (fromDeg?.let { " ${compass(it)}" } ?: "")
    }

    /** Beaufort, in plain words. */
    fun windWords(mph: Double): String = when {
        mph < 1 -> "Calm"
        mph < 8 -> "A light breeze"
        mph < 13 -> "A gentle breeze"
        mph < 19 -> "A moderate breeze"
        mph < 25 -> "A fresh breeze"
        mph < 32 -> "A strong breeze"
        mph < 47 -> "A gale"
        else -> "A storm-force wind"
    }

    fun windExplainer(mph: Double, fromDeg: Double?): String =
        if (mph < 1) "The air is still." else windWords(mph) + (fromDeg?.let { " from the ${NAMES[compass(it)]}." } ?: ".")

    fun humidityExplainer(dewPointC: Double?, f: Boolean): String {
        dewPointC ?: return "How much moisture is in the air."
        val dewF = dewPointC * 9 / 5 + 32
        val feel = when {
            dewF < 50 -> "dry and comfortable"
            dewF < 60 -> "comfortable"
            dewF < 65 -> "a little sticky"
            dewF < 70 -> "muggy"
            else -> "oppressive"
        }
        return "Dew point ${temp(dewPointC, f)}: the air feels $feel."
    }

    fun pressure(hpa: Double, f: Boolean): String =
        if (f) String.format(Locale.US, "%.2f inHg", hpa * 0.0295299830714) else "${hpa.roundToInt()} hPa"

    /** The trend over the next three hours: rising, falling or steady (±1 hPa). */
    fun pressureExplainer(nowHpa: Double, in3hHpa: Double?): String {
        val d = in3hHpa?.minus(nowHpa) ?: return "Air pressure at sea level."
        return when {
            d >= 1.0 -> "Rising: clearing or settling weather."
            d <= -1.0 -> "Falling: unsettled weather may be on the way."
            else -> "Steady: little change on the way."
        }
    }

    fun visibility(m: Double, f: Boolean): String {
        val v = if (f) m / 1609.344 else m / 1000
        val unit = if (f) "mi" else "km"
        return if (v < 1) String.format(Locale.US, "%.1f %s", v, unit) else "${v.roundToInt()} $unit"
    }

    fun visibilityExplainer(m: Double): String {
        val mi = m / 1609.344
        return when {
            mi >= 6 -> "Clear: you can see a long way."
            mi >= 3 -> "A little hazy."
            mi >= 1 -> "Hazy: distant things fade out."
            else -> "Poor: fog, heavy rain or smoke."
        }
    }

    fun uvExplainer(uv: Double, day: Boolean): String = when {
        !day || uv < 0.5 -> "No sunburn risk now."
        uv < 3 -> "Low: no protection needed."
        uv < 6 -> "Moderate: sunscreen if you're out for long."
        uv < 8 -> "High: cover up and use sunscreen."
        uv < 11 -> "Very high: avoid the midday sun."
        else -> "Extreme: stay in the shade."
    }

    /** "9 h 40 m" */
    fun duration(ms: Long): String {
        val m = (ms / 60_000).coerceAtLeast(0)
        return if (m >= 60) "${m / 60} h ${(m % 60).toString().padStart(2, '0')} m" else "$m m"
    }

    fun moonExplainer(lit: Double, phase: Moon.Phase): String {
        val pct = (lit * 100).roundToInt()
        val way = when (phase) {
            Moon.Phase.NEW -> "dark tonight"
            Moon.Phase.FULL -> "full tonight"
            Moon.Phase.WAXING_CRESCENT, Moon.Phase.FIRST_QUARTER, Moon.Phase.WAXING_GIBBOUS -> "growing"
            else -> "shrinking"
        }
        return "$pct% lit, $way."
    }

    /**
     * The rain line: "Raining now", or "Rain expected around 6 PM" for the soonest wet hour in the
     * next 6 hours; null (no line) when it stays dry. [hourLabel] formats the hour.
     */
    fun rainLine(f: Forecast, nowMs: Long, hourLabel: (Long) -> String): String? {
        val h = Precip.nextWet(f, nowMs) ?: return null
        val snow = WeatherCodes.isSnow(h.code)
        val word = if (snow) "Snow" else "Rain"
        return if (h.time <= nowMs) (if (snow) "Snowing now" else "Raining now") else "$word expected around ${hourLabel(h.time)}"
    }
}
