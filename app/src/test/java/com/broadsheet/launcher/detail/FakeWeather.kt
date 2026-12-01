package com.broadsheet.launcher.detail

import org.json.JSONArray
import org.json.JSONObject

/**
 * An Open-Meteo answer as the three-model request gets it, built around [now]: HRRR to +46 h
 * (7 °C), ECMWF IFS (12 °C), best_match (9 °C). Rain at +3 h (a 70% chance, 1.2 mm) in every
 * model; dry otherwise. UTC, so days start at UTC midnight. Daylight 08:00-16:30 UTC.
 */
object FakeWeather {
    const val HOUR = 3_600_000L
    fun json(now: Long, hrrrEndH: Int = 46, rainAtH: Int? = 3): String {
        val dayStart = now - Math.floorMod(now, 24 * HOUR)
        val times = (0 until 9 * 24).map { dayStart + it * HOUR }
        val days = (0 until 9).map { dayStart + it * 24 * HOUR }
        fun arr(vs: List<Any?>) = JSONArray().apply { vs.forEach { put(it ?: JSONObject.NULL) } }
        val nowHour = now - Math.floorMod(now, HOUR)
        fun rain(t: Long) = rainAtH != null && t == nowHour + rainAtH * HOUR
        fun hrrr(t: Long, v: Any?) = if (t > now + hrrrEndH * HOUR) null else v
        val h = JSONObject().put("time", arr(times.map { it / 1000 }))
        for ((m, temp) in listOf("gfs_hrrr" to 7.0, "ecmwf_ifs" to 12.0, "best_match" to 9.0)) {
            fun v(t: Long, x: Any?) = if (m == "gfs_hrrr") hrrr(t, x) else x
            h.put("temperature_2m_$m", arr(times.map { v(it, temp) }))
            h.put("weather_code_$m", arr(times.map { v(it, if (rain(it)) 61 else 2) }))
            h.put("is_day_$m", arr(times.map { v(it, 1) }))
            h.put("precipitation_$m", arr(times.map { v(it, if (rain(it)) 1.2 else 0.0) }))
            h.put("precipitation_probability_$m", arr(times.map { if (rain(it)) 70 else 5 }))
            h.put("wind_speed_10m_$m", arr(times.map { v(it, 9.0) }))
            h.put("wind_direction_10m_$m", arr(times.map { v(it, 225.0) }))
            h.put("pressure_msl_$m", arr(times.map { v(it, 1016.0) }))
        }
        val d = JSONObject().put("time", arr(days.map { it / 1000 }))
        for ((m, hi) in listOf("gfs_hrrr" to 8.0, "ecmwf_ifs" to 14.0, "best_match" to 11.0)) {
            fun v(i: Int, x: Any?) = if (m == "gfs_hrrr" && i >= 2) null else x
            d.put("temperature_2m_max_$m", arr(days.mapIndexed { i, _ -> v(i, hi) }))
            d.put("temperature_2m_min_$m", arr(days.mapIndexed { i, _ -> v(i, hi - 6) }))
            d.put("weather_code_$m", arr(days.mapIndexed { i, _ -> v(i, 3) }))
            d.put("precipitation_probability_max_$m", arr(days.mapIndexed { i, _ -> v(i, 40) }))
            d.put("precipitation_sum_$m", arr(days.mapIndexed { i, _ -> v(i, 1.2) }))
            d.put("sunrise_$m", arr(days.map { (it + 8 * HOUR) / 1000 }))
            d.put("sunset_$m", arr(days.map { (it + 16 * HOUR + HOUR / 2) / 1000 }))
            d.put("uv_index_max_$m", arr(days.map { 2.0 }))
        }
        val c = JSONObject().put("time", now / 1000).put("temperature_2m", 9.0).put("weather_code", 2).put("is_day", 1)
            .put("apparent_temperature", 6.5).put("relative_humidity_2m", 81).put("dew_point_2m", 5.8).put("pressure_msl", 1016.0)
            .put("visibility", 16000.0).put("wind_speed_10m", 9.0).put("wind_direction_10m", 225.0).put("uv_index", 1.0).put("precipitation", 0.0)
        return JSONObject().put("utc_offset_seconds", 0).put("current", c).put("hourly", h).put("daily", d).toString()
    }

    /** NWS GeoJSON with one active Wind Advisory. */
    fun alerts(now: Long): String {
        val iso = { t: Long -> java.time.Instant.ofEpochMilli(t).toString() }
        val p = JSONObject().put("status", "Actual").put("messageType", "Alert").put("id", "urn:a1").put("event", "Wind Advisory")
            .put("headline", "Wind Advisory until 6 PM").put("severity", "Moderate").put("onset", iso(now - HOUR)).put("ends", iso(now + 6 * HOUR))
            .put("description", "* WHAT...South winds 20 to 30 mph\nwith gusts to 45 mph.").put("instruction", "Secure outdoor objects.").put("senderName", "NWS Seattle WA")
        val test = JSONObject().put("status", "Test").put("event", "Test Message").put("id", "urn:t")
        return JSONObject().put("features", JSONArray().put(JSONObject().put("properties", p)).put(JSONObject().put("properties", test))).toString()
    }
}
