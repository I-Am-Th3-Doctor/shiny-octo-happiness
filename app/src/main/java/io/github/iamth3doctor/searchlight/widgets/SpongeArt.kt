package io.github.iamth3doctor.searchlight.widgets

import io.github.iamth3doctor.searchlight.weather.Daylight
import io.github.iamth3doctor.searchlight.weather.SceneModel
import io.github.iamth3doctor.searchlight.weather.WeatherData

/**
 * Which Sponge Weather picture shows now: one picture per condition, never mixed.
 * Rain and snow only when the weather screen shows them ([SceneModel.sky]: some measured, or a
 * 50%+ chance), so a rain code with nothing falling is plain cloud. By day the sun, the sun
 * behind a white cloud, or a white cloud. By night the moon alone, or the moon with a violet
 * cloud (the violet cloud only ever with the moon). Rain, snow, thunder and fog: the white
 * cloud, day or night. Pure; JVM-tested.
 * The pictures are made by tools/sponge/make_sponge.py (res/drawable-nodpi/sponge_<name>.webp).
 */
object SpongeArt {

    /** The picture for [data] at [now], from the same reading and rules as the weather screen. */
    fun of(data: WeatherData, now: Long): String {
        val c = SceneModel.at(data, now, live = true)
        return name(c.code, c.sky, c.thunder, Daylight.isDay(data, now))
    }

    fun name(code: Int, sky: SceneModel.Sky, thunder: Boolean, isDay: Boolean): String = when {
        thunder -> "thunder"
        sky == SceneModel.Sky.SNOW -> "snow"
        sky == SceneModel.Sky.RAIN -> "rain"
        code == 45 || code == 48 -> "fog"
        code == 0 -> if (isDay) "clear_day" else "clear_night"
        code == 1 || code == 2 -> if (isDay) "partly_day" else "partly_night"
        else -> if (isDay) "cloudy_day" else "cloudy_night"
    }

    /** Every picture there is. */
    val ALL = listOf(
        "clear_day", "clear_night", "partly_day", "partly_night", "cloudy_day", "cloudy_night",
        "rain", "snow", "thunder", "fog",
    )
}
