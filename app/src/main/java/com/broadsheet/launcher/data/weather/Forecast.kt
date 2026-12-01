package com.broadsheet.launcher.data.weather

import kotlinx.serialization.Serializable
import org.json.JSONArray
import org.json.JSONObject
import java.time.OffsetDateTime
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/*
 * The weather detail page's data: one Open-Meteo request (three models, split by [ModelBlend]) plus
 * the National Weather Service's active alerts. Pure (no Android); JVM-tested. Temperatures stay
 * Celsius; the page converts for display. Parsing follows Searchlight's, so both apps agree.
 */

/** One hour ([time] epoch ms). */
@Serializable
data class HourPoint(
    val time: Long,
    val tempC: Double,
    val code: Int,
    val isDay: Boolean,
    val precipMm: Double? = null,
    val precipProb: Int? = null,
    val windMph: Double? = null,
    val windFromDeg: Double? = null,
    val pressureHpa: Double? = null,
)

/** One day: [date] is its local midnight (epoch ms); sun times epoch ms. */
@Serializable
data class DayPoint(
    val date: Long,
    val highC: Double,
    val lowC: Double,
    val code: Int,
    val precipPct: Int? = null,
    val sunrise: Long? = null,
    val sunset: Long? = null,
    val precipMm: Double? = null,
    val uvMax: Double? = null,
)

/** One NWS alert (warning, watch, advisory, statement); times epoch ms. */
@Serializable
data class WeatherAlert(
    val id: String,
    val event: String,
    val headline: String,
    val severity: String,
    val effective: Long? = null,
    val expires: Long? = null,
    val description: String = "",
    val instruction: String = "",
    val sender: String = "",
)

@Serializable
data class Forecast(
    val place: String,
    val latitude: Double,
    val longitude: Double,
    val fetchedAt: Long,
    /** The place's offset from UTC: its times read as local there. */
    val utcOffsetSec: Int = 0,
    val temperatureC: Double,
    val code: Int,
    val isDay: Boolean = true,
    val feelsLikeC: Double? = null,
    val humidity: Int? = null,
    val dewPointC: Double? = null,
    val pressureHpa: Double? = null,
    val visibilityM: Double? = null,
    val windMph: Double? = null,
    val windFromDeg: Double? = null,
    val uvIndex: Double? = null,
    /** Precipitation now (mm), as reported. */
    val precipMm: Double? = null,
    val hourly: List<HourPoint> = emptyList(),
    val daily: List<DayPoint> = emptyList(),
    /** NWS alerts in effect when fetched (empty: none; null: never fetched / outside the US). */
    val alerts: List<WeatherAlert>? = null,
) {
    val condition: String get() = WeatherCodes.describe(code)
}

object WeatherCodes {
    fun describe(code: Int): String = when (code) {
        0 -> "Clear"
        1 -> "Mostly clear"
        2 -> "Partly cloudy"
        3 -> "Overcast"
        45, 48 -> "Fog"
        51 -> "Light drizzle"
        53 -> "Drizzle"
        55 -> "Heavy drizzle"
        56, 57 -> "Freezing drizzle"
        61 -> "Light rain"
        63 -> "Rain"
        65 -> "Heavy rain"
        66, 67 -> "Freezing rain"
        71 -> "Light snow"
        73 -> "Snow"
        75 -> "Heavy snow"
        77 -> "Snow grains"
        80 -> "Light showers"
        81 -> "Showers"
        82 -> "Heavy showers"
        85, 86 -> "Snow showers"
        95 -> "Thunderstorm"
        96, 99 -> "Thunderstorm, hail"
        else -> "—"
    }

    fun isWet(code: Int) = code in setOf(51, 53, 55, 56, 57, 61, 63, 65, 66, 67, 80, 81, 82, 95, 96, 99)
    fun isSnow(code: Int) = code in setOf(71, 73, 75, 77, 85, 86)
}

object OpenMeteo {
    /**
     * One request for the three models ([ModelBlend.MODELS]); coordinates rounded to ~1 km before
     * they leave the phone. Hourly runs 8 days so the 7-day list can open any day hour by hour.
     */
    fun forecastUrl(latitude: Double, longitude: Double, models: Boolean = true): String = String.format(
        Locale.US,
        "https://api.open-meteo.com/v1/forecast?latitude=%.2f&longitude=%.2f" +
            "&current=temperature_2m,weather_code,is_day,apparent_temperature,relative_humidity_2m,dew_point_2m," +
            "pressure_msl,visibility,wind_speed_10m,wind_direction_10m,uv_index,precipitation" +
            "&daily=temperature_2m_max,temperature_2m_min,weather_code,precipitation_probability_max,sunrise,sunset,precipitation_sum,uv_index_max" +
            "&hourly=temperature_2m,weather_code,is_day,precipitation,precipitation_probability," +
            "wind_speed_10m,wind_direction_10m,pressure_msl" +
            "&temperature_unit=celsius&wind_speed_unit=mph&timezone=auto&timeformat=unixtime&forecast_days=8" +
            (if (models) "&models=" + ModelBlend.MODELS.joinToString(",") else ""),
        latitude, longitude,
    )

    /** Hours kept: from a day back (today from midnight) to 8 days ahead. */
    const val KEEP_BEFORE_MS = 24 * 3_600_000L
    const val KEEP_AFTER_MS = 8 * 24 * 3_600_000L

    fun parseForecast(json: String, place: String, latitude: Double, longitude: Double, now: Long): Forecast {
        val root = ModelBlend.blend(JSONObject(json), now)
        val current = root.optJSONObject("current") ?: JSONObject()
        val hj = root.optJSONObject("hourly")
        val dj = root.optJSONObject("daily")
        fun arr(o: JSONObject?, k: String): JSONArray? = o?.optJSONArray(k)
        fun dAt(a: JSONArray?, i: Int): Double? = a?.takeIf { i < it.length() && !it.isNull(i) }?.optDouble(i)?.takeIf { !it.isNaN() }
        fun lAt(a: JSONArray?, i: Int): Long? = a?.takeIf { i < it.length() && !it.isNull(i) }?.optLong(i)
        fun cur(k: String): Double? = if (current.has(k) && !current.isNull(k)) current.optDouble(k).takeIf { !it.isNaN() } else null

        val hours = ArrayList<HourPoint>()
        val ht = arr(hj, "time")
        if (ht != null) for (i in 0 until ht.length()) {
            val t = ht.getLong(i) * 1000L
            if (t < now - KEEP_BEFORE_MS || t > now + KEEP_AFTER_MS) continue
            val c = dAt(arr(hj, "temperature_2m"), i) ?: continue
            hours += HourPoint(
                t, c, dAt(arr(hj, "weather_code"), i)?.toInt() ?: 0, (dAt(arr(hj, "is_day"), i)?.toInt() ?: 1) == 1,
                precipMm = dAt(arr(hj, "precipitation"), i),
                precipProb = dAt(arr(hj, "precipitation_probability"), i)?.toInt(),
                windMph = dAt(arr(hj, "wind_speed_10m"), i),
                windFromDeg = dAt(arr(hj, "wind_direction_10m"), i),
                pressureHpa = dAt(arr(hj, "pressure_msl"), i),
            )
        }
        val days = ArrayList<DayPoint>()
        val dt = arr(dj, "time")
        if (dt != null) for (i in 0 until dt.length()) {
            val hi = dAt(arr(dj, "temperature_2m_max"), i) ?: continue
            val lo = dAt(arr(dj, "temperature_2m_min"), i) ?: continue
            days += DayPoint(
                date = dt.getLong(i) * 1000L, highC = hi, lowC = lo,
                code = dAt(arr(dj, "weather_code"), i)?.toInt() ?: 0,
                precipPct = dAt(arr(dj, "precipitation_probability_max"), i)?.toInt(),
                sunrise = lAt(arr(dj, "sunrise"), i)?.times(1000L),
                sunset = lAt(arr(dj, "sunset"), i)?.times(1000L),
                precipMm = dAt(arr(dj, "precipitation_sum"), i),
                uvMax = dAt(arr(dj, "uv_index_max"), i),
            )
        }
        val t = cur("temperature_2m") ?: hours.lastOrNull { it.time <= now }?.tempC ?: error("no temperature")
        return Forecast(
            place = place, latitude = latitude, longitude = longitude, fetchedAt = now,
            utcOffsetSec = root.optInt("utc_offset_seconds"),
            temperatureC = t,
            code = cur("weather_code")?.toInt() ?: 0,
            isDay = (cur("is_day")?.toInt() ?: 1) == 1,
            feelsLikeC = cur("apparent_temperature"),
            humidity = cur("relative_humidity_2m")?.toInt(),
            dewPointC = cur("dew_point_2m"),
            pressureHpa = cur("pressure_msl"),
            visibilityM = cur("visibility"),
            windMph = cur("wind_speed_10m"),
            windFromDeg = cur("wind_direction_10m"),
            uvIndex = cur("uv_index"),
            precipMm = cur("precipitation"),
            hourly = hours,
            daily = days,
        )
    }
}

/** Severe-weather alerts from the National Weather Service (api.weather.gov: free, no key; US only). */
object NwsAlerts {
    fun url(latitude: Double, longitude: Double): String =
        String.format(Locale.US, "https://api.weather.gov/alerts/active?point=%.4f,%.4f", latitude, longitude)

    private fun time(s: String?): Long? =
        s?.takeIf { it.isNotBlank() && it != "null" }?.let { runCatching { OffsetDateTime.parse(it).toInstant().toEpochMilli() }.getOrNull() }

    /** Real alerts still in effect at [nowMs], most severe first (no tests, drills or cancellations). */
    fun parse(json: String, nowMs: Long): List<WeatherAlert> {
        val features = JSONObject(json).optJSONArray("features") ?: return emptyList()
        val out = ArrayList<WeatherAlert>()
        for (i in 0 until features.length()) {
            val p = features.getJSONObject(i).optJSONObject("properties") ?: continue
            if (p.optString("status") != "Actual") continue
            if (p.optString("messageType") == "Cancel") continue
            val expires = time(p.optString("ends").takeIf { it.isNotBlank() && it != "null" } ?: p.optString("expires"))
            if (expires != null && expires <= nowMs) continue
            fun str(k: String) = if (p.isNull(k)) "" else p.optString(k).trim()
            out += WeatherAlert(
                id = str("id").ifBlank { str("@id") },
                event = str("event"),
                headline = str("headline"),
                severity = str("severity"),
                effective = time(p.optString("onset").takeIf { it.isNotBlank() && it != "null" } ?: p.optString("effective")),
                expires = expires,
                description = str("description"),
                instruction = str("instruction"),
                sender = str("senderName"),
            )
        }
        return out.distinctBy { it.id }.sortedBy { rank(it.severity) }
    }

    private fun rank(s: String) = when (s) { "Extreme" -> 0; "Severe" -> 1; "Moderate" -> 2; "Minor" -> 3; else -> 4 }

    /** The alerts in effect at [t]. */
    fun active(alerts: List<WeatherAlert>?, t: Long): List<WeatherAlert> =
        alerts.orEmpty().filter { (it.expires == null || t < it.expires) }
}

/**
 * Rain: one rule for the hourly strip's icon, the precipitation graph and the "Rain expected
 * around…" line, so they can't disagree. An hour is wet with a rain/shower/snow condition, any
 * amount, or a 50%+ chance.
 */
object Precip {
    private const val HOUR = 3_600_000L

    fun wet(h: HourPoint) = WeatherCodes.isWet(h.code) || WeatherCodes.isSnow(h.code) ||
        (h.precipProb ?: 0) >= 50 || (h.precipMm ?: 0.0) > 0.0

    /** The soonest wet hour within [withinMs] (the current hour if it's wet now); null if dry. */
    fun nextWet(f: Forecast, nowMs: Long, withinMs: Long = 6 * HOUR): HourPoint? =
        f.hourly.firstOrNull { it.time + HOUR > nowMs && it.time < nowMs + withinMs && wet(it) }

    /** The hours from the one holding [nowMs], [count] of them. */
    fun ahead(f: Forecast, nowMs: Long, count: Int): List<HourPoint> =
        f.hourly.filter { it.time + HOUR > nowMs }.take(count)

    /** Snow if the wet hours are snow (and none rain), else rain. */
    fun isSnowy(hours: List<HourPoint>): Boolean {
        val w = hours.filter { wet(it) }
        return w.isNotEmpty() && w.any { WeatherCodes.isSnow(it.code) } && w.none { WeatherCodes.isWet(it.code) }
    }

    fun inches(mm: Double) = mm / 25.4
}

/**
 * Day or night at a moment: from that day's own sunrise and sunset in the forecast (never the
 * hourly flag, which a blend can leave unset); outside the forecast's days, the hour's flag.
 */
object Daylight {
    private const val DAY_MS = 86_400_000L
    fun isDay(f: Forecast, t: Long): Boolean {
        val day = f.daily.lastOrNull { it.date <= t && t < it.date + DAY_MS && it.sunrise != null && it.sunset != null }
        if (day != null) return t >= day.sunrise!! && t < day.sunset!!
        return f.hourly.lastOrNull { it.time <= t }?.isDay ?: f.isDay
    }
}

/** What to draw for a condition: from its code, its rain, and the sun. */
enum class ConditionArt {
    SUN, MOON, PARTLY_SUN, PARTLY_MOON, CLOUD, RAIN, SNOW, THUNDER, FOG;

    companion object {
        fun of(code: Int, isDay: Boolean, precipMm: Double? = null): ConditionArt = when {
            code in 95..99 -> THUNDER
            WeatherCodes.isSnow(code) -> SNOW
            WeatherCodes.isWet(code) || (precipMm ?: 0.0) >= 0.1 -> RAIN
            code == 45 || code == 48 -> FOG
            code == 3 -> CLOUD
            code == 1 || code == 2 -> if (isDay) PARTLY_SUN else PARTLY_MOON
            else -> if (isDay) SUN else MOON
        }
    }
}

/**
 * The moon's phase, from where it truly is against the sun (main terms of Meeus's lunar theory,
 * as in Searchlight): good to within a few hours of the almanac.
 */
object Moon {
    enum class Phase(val label: String) {
        NEW("New moon"), WAXING_CRESCENT("Waxing crescent"), FIRST_QUARTER("First quarter"), WAXING_GIBBOUS("Waxing gibbous"),
        FULL("Full moon"), WANING_GIBBOUS("Waning gibbous"), LAST_QUARTER("Last quarter"), WANING_CRESCENT("Waning crescent"),
    }

    private const val RAD = PI / 180
    private fun norm(d: Double) = ((d % 360) + 360) % 360
    private fun centuries(ms: Long) = (ms / 86_400_000.0 - 0.5 + 2440588.0 - 2451545.0) / 36525.0

    private fun moonLongitude(ms: Long): Double {
        val t = centuries(ms)
        val lp = 218.3164477 + 481267.88123421 * t
        val d = RAD * (297.8501921 + 445267.1114034 * t)
        val m = RAD * (357.5291092 + 35999.0502909 * t)
        val mp = RAD * (134.9633964 + 477198.8675055 * t)
        val f = RAD * (93.2720950 + 483202.0175233 * t)
        return norm(lp + 6.288774 * sin(mp) + 1.274027 * sin(2 * d - mp) + 0.658314 * sin(2 * d) +
            0.213618 * sin(2 * mp) - 0.185116 * sin(m) - 0.114332 * sin(2 * f) + 0.058793 * sin(2 * d - 2 * mp) +
            0.057066 * sin(2 * d - m - mp) + 0.053322 * sin(2 * d + mp) + 0.045758 * sin(2 * d - m) -
            0.040923 * sin(m - mp) - 0.034720 * sin(d) - 0.030383 * sin(m + mp))
    }

    private fun sunLongitude(ms: Long): Double {
        val t = centuries(ms)
        val m = RAD * (357.52911 + 35999.05029 * t)
        val c = (1.914602 - 0.004817 * t) * sin(m) + 0.019993 * sin(2 * m) + 0.000289 * sin(3 * m)
        return norm(280.46646 + 36000.76983 * t + c)
    }

    /** 0 new, 90 first quarter, 180 full, 270 last quarter. */
    fun elongation(ms: Long) = norm(moonLongitude(ms) - sunLongitude(ms))

    fun illumination(ms: Long) = (1 - cos(RAD * elongation(ms))) / 2

    fun phase(ms: Long): Phase {
        val e = elongation(ms)
        val d = 12.2
        return when {
            e < d / 2 || e > 360 - d / 2 -> Phase.NEW
            abs(e - 90) < d / 2 -> Phase.FIRST_QUARTER
            abs(e - 180) < d / 2 -> Phase.FULL
            abs(e - 270) < d / 2 -> Phase.LAST_QUARTER
            e < 90 -> Phase.WAXING_CRESCENT
            e < 180 -> Phase.WAXING_GIBBOUS
            e < 270 -> Phase.WANING_GIBBOUS
            else -> Phase.WANING_CRESCENT
        }
    }
}
