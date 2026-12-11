package io.github.iamth3doctor.searchlight.weatherapp

import android.content.Context
import io.github.iamth3doctor.searchlight.R
import io.github.iamth3doctor.searchlight.weather.GestaltArt
import io.github.iamth3doctor.searchlight.weather.HeroReadings
import io.github.iamth3doctor.searchlight.weather.MetricArt
import io.github.iamth3doctor.searchlight.weather.Moon
import io.github.iamth3doctor.searchlight.weather.Precip
import io.github.iamth3doctor.searchlight.weather.SceneConditions
import io.github.iamth3doctor.searchlight.weather.SceneModel
import io.github.iamth3doctor.searchlight.weather.WeatherCodes
import io.github.iamth3doctor.searchlight.weather.WeatherData
import io.github.iamth3doctor.searchlight.weather.WeatherText
import java.time.Instant
import java.time.ZoneOffset
import kotlin.math.roundToInt

/**
 * One conditions reading for a themed screen: its label, value, a second line, where a dial's bold
 * tick and fill sit (degrees; null: none), and how it works (the living scene's explainer).
 */
class ThemeMetric(val key: String, val label: String, val value: String, val sub: String?,
                  val angle: Double?, val fill: Double?, val note: String)

/**
 * The readings every themed style shows, worded as the living scene words them: the metrics with
 * their explainers, and when rain is coming. One source, so every style shows the same values.
 */
class ThemeReadings(private val context: Context) {
    private fun deg(c: Double) = "${WeatherText.f(c)}°"
    private fun zone(data: WeatherData) = ZoneOffset.ofTotalSeconds(data.detail?.utcOffsetSec ?: 0)
    fun hour(data: WeatherData, t: Long): String = WeatherFormat.hour(context).format(Instant.ofEpochMilli(t).atOffset(zone(data)))
    fun time(data: WeatherData, t: Long?): String? = t?.let { WeatherFormat.time(context).format(Instant.ofEpochMilli(it).atOffset(zone(data))) }
    private val none get() = context.getString(R.string.weather_detail_none)

    /**
     * When rain or snow is next expected: the same words as the living scene's precip card. With
     * [falling] (Juice-1), only rain or snow actually falling counts ([Precip.nextFalling]), not a
     * chance alone; otherwise the living scene's rule ([Precip.nextWet]).
     */
    fun rainNote(data: WeatherData, now: Long, dryToo: Boolean, falling: Boolean = false): String? {
        val next = if (falling) Precip.nextFalling(data, now) else Precip.nextWet(data, now)
        return when {
            next == null -> if (dryToo) context.getString(R.string.weather_precip_dry) else null
            next.time <= now -> context.getString(if (SceneModel.isSnow(next.code)) R.string.weather_precip_snow_now else R.string.weather_precip_rain_now)
            else -> context.getString(if (SceneModel.isSnow(next.code)) R.string.weather_precip_snow_around else R.string.weather_precip_rain_around,
                hour(data, next.time))
        }
    }

    /** The metrics, with the living scene's explainers (the same notes as its details' cards). */
    fun metrics(data: WeatherData, c: SceneConditions, now: Long): List<ThemeMetric> {
        val d = data.detail
        val out = ArrayList<ThemeMetric>()
        val today = d?.daily?.firstOrNull()
        val NB = WeatherFormat.NBSP

        // Feels like and the temperature (°F round the ring, 0 to 100).
        val feelsC = d?.feelsLikeC
        val feelsF = feelsC?.let { WeatherText.f(it) } ?: HeroReadings.approxFeelsF(c)
        out += ThemeMetric("feels", context.getString(R.string.weather_gestalt_feels), "$feelsF°",
            context.getString(R.string.weather_gestalt_temp_is, deg(data.temperatureC)),
            feelsF.coerceIn(0, 100) * 3.6, feelsF.coerceIn(0, 100) * 3.6,
            context.getString(R.string.weather_gestalt_feels_note, "$feelsF°", deg(data.temperatureC)))

        // Wind: the bold tick where it comes from.
        val windNote = d?.windMph?.let { mph ->
            if (mph.roundToInt() < 1) context.getString(R.string.weather_metric_calm)
            else context.getString(R.string.weather_metric_wind, mph.roundToInt().toString(), WeatherText.compass(d?.windFromDeg ?: 0.0), MetricArt.windWord(mph))
        } ?: none
        out += ThemeMetric("wind", context.getString(R.string.weather_detail_wind), d?.windMph?.let { WeatherText.wind(it, d?.windFromDeg) } ?: none, null,
            d?.windMph?.takeIf { it >= 0.5 }?.let { GestaltArt.windAngle(d?.windFromDeg ?: 0.0) }, null, windNote)

        // Humidity and the dew point.
        val humNote = d?.dewPointC?.let { dew ->
            context.getString(R.string.weather_metric_dew, deg(dew), MetricArt.humidityNote(data.temperatureC, dew))
        } ?: none
        out += ThemeMetric("humidity", context.getString(R.string.weather_detail_humidity), d?.humidity?.let { "$it%" } ?: none,
            d?.dewPointC?.let { context.getString(R.string.weather_detail_dew, deg(it)) },
            d?.humidity?.let { GestaltArt.humidityAngle(it) }, d?.humidity?.let { GestaltArt.humidityAngle(it) } ?: 0.0, humNote)

        // Pressure, and which way it's going.
        val trend = d?.let { MetricArt.pressureTrend(it.hourly, now) }
        val presNote = d?.pressureHpa?.let { p ->
            (trend?.let { "${WeatherText.pressure(p)} ${it.arrow} ${it.note}\n" } ?: "") + MetricArt.pressureLevel(p)
        } ?: none
        val presF = d?.pressureHpa?.let { MetricArt.pressureFraction(it) * 360 }
        out += ThemeMetric("pressure", context.getString(R.string.weather_detail_pressure), d?.pressureHpa?.let { WeatherText.pressure(it) } ?: none,
            trend?.let { "${it.arrow} ${it.note}" }, presF, presF ?: 0.0, presNote)

        // Cloud cover: the hero's dots, here a share of the ring.
        val cloud = (c.cloudCover * 100).roundToInt()
        out += ThemeMetric("cloud", context.getString(R.string.weather_gestalt_cloud), "$cloud%", WeatherCodes.describe(c.code),
            cloud * 3.6, cloud * 3.6, context.getString(R.string.weather_gestalt_cloud_note, cloud, cloudWord(cloud)))

        // Precipitation: the chance and the amount this hour.
        val reading = Precip.now(data, now)
        out += ThemeMetric("precip", context.getString(R.string.weather_day_precip), reading.chance?.let { "$it%" } ?: none,
            Precip.format(reading.rateIn).lowercase().replace(" in", " in/h"),
            reading.chance?.let { it * 3.6 }, (reading.chance ?: 0) * 3.6, rainNote(data, now, dryToo = true) ?: none)

        // The sun: its place between sunrise and sunset.
        val rise = today?.sunrise
        val set = today?.sunset
        val sunNote = if (rise != null && set != null) {
            context.getString(R.string.weather_metric_daylight, MetricArt.duration(set - rise)) + " · " + when {
                now < rise -> context.getString(R.string.weather_metric_sun_before, MetricArt.duration(rise - now))
                now < set -> context.getString(R.string.weather_metric_sun_up, MetricArt.duration(set - now))
                else -> context.getString(R.string.weather_metric_sun_down)
            }
        } else none
        out += ThemeMetric("sun", context.getString(R.string.weather_detail_sun), "↑$NB${time(data, rise) ?: none}", "↓$NB${time(data, set) ?: none}",
            if (rise != null && set != null) GestaltArt.sunAngle(now, rise, set, d?.daily?.getOrNull(1)?.sunrise) else null, null, sunNote)

        // The moon: its phase, how lit, when it's up.
        val off = d?.utcOffsetSec ?: 0
        val dayStart = Moon.dayStart(now, off)
        val moon = Moon.times(dayStart, data.latitude, data.longitude)
        val moonDay = MetricArt.moonDay(dayStart, data.latitude, data.longitude)
        val lit = (Moon.illumination(now) * 100).roundToInt()
        val firstDark = moonDay.visible.indexOfFirst { it }
        val moonNote = Moon.phase(now).label + " · " + context.getString(R.string.weather_detail_lit, lit) + "\n" + when {
            !moonDay.upAtAll -> context.getString(R.string.weather_metric_moon_none)
            firstDark < 0 -> context.getString(R.string.weather_metric_moon_day)
            else -> {
                var end = firstDark
                while (end + 1 < moonDay.steps && moonDay.visible[end + 1]) end++
                fun step(k: Int) = dayStart + k * MetricArt.STEP_MIN * 60_000L
                context.getString(R.string.weather_metric_moon_dark, "${time(data, step(firstDark))}–${time(data, step(end + 1))}")
            }
        }
        out += ThemeMetric("moon", context.getString(R.string.weather_detail_moon), Moon.phase(now).label,
            "↑$NB${time(data, moon.rise) ?: context.getString(R.string.weather_detail_no_rise)}   ↓$NB${time(data, moon.set) ?: context.getString(R.string.weather_detail_no_set)}" +
                " · " + context.getString(R.string.weather_detail_lit, lit),
            null, lit * 3.6, moonNote)

        // UV, visibility, air quality.
        val uvNote = d?.uvIndex?.let { context.getString(R.string.weather_metric_uv, it.roundToInt().toString(), WeatherText.uvRating(it), MetricArt.uvAdvice(it)) } ?: none
        val uvF = d?.uvIndex?.let { (it / 11.0).coerceIn(0.0, 1.0) * 360 }
        out += ThemeMetric("uv", context.getString(R.string.weather_detail_uv), d?.uvIndex?.let { it.roundToInt().toString() } ?: none,
            listOfNotNull(d?.uvIndex?.let { WeatherText.uvRating(it) }, today?.uvMax?.let { "max ${it.roundToInt()}" }).joinToString(" · ").ifBlank { null },
            uvF, uvF ?: 0.0, uvNote)
        val visNote = d?.visibilityM?.let { context.getString(R.string.weather_metric_vis, WeatherText.visibility(it), WeatherText.visibilityRating(it)) } ?: none
        val visF = d?.visibilityM?.let { (WeatherText.miles(it) / 10.0).coerceIn(0.0, 1.0) * 360 }
        out += ThemeMetric("visibility", context.getString(R.string.weather_detail_visibility), d?.visibilityM?.let { WeatherText.visibility(it) } ?: none,
            d?.visibilityM?.let { WeatherText.visibilityRating(it) }, visF, visF ?: 0.0, visNote)
        val aqiNote = d?.aqi?.let { context.getString(R.string.weather_metric_aqi, it, WeatherText.aqiRating(it), MetricArt.aqiAdvice(it)) } ?: none
        val aqiF = d?.aqi?.let { (it / 300.0).coerceIn(0.0, 1.0) * 360 }
        out += ThemeMetric("aqi", context.getString(R.string.weather_detail_aqi), d?.aqi?.toString() ?: none,
            d?.aqi?.let { WeatherText.aqiRating(it) }, aqiF, aqiF ?: 0.0, aqiNote)
        return out
    }

    private fun cloudWord(pct: Int): String = context.getString(when {
        pct < 13 -> R.string.weather_gestalt_cloud_clear
        pct < 38 -> R.string.weather_gestalt_cloud_few
        pct < 63 -> R.string.weather_gestalt_cloud_partly
        pct < 88 -> R.string.weather_gestalt_cloud_mostly
        else -> R.string.weather_gestalt_cloud_overcast
    })
}
