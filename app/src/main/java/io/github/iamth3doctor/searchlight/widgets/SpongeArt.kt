package io.github.iamth3doctor.searchlight.widgets

import io.github.iamth3doctor.searchlight.weather.ConditionVisual

/**
 * Which Sponge Weather picture shows a condition: every condition the other weather widgets draw
 * has one. By night the moon replaces the sun, and the clouds turn violet. Pure; JVM-tested.
 * The pictures are made by tools/sponge/make_sponge.py (res/drawable-nodpi/sponge_<name>.webp).
 */
object SpongeArt {

    fun name(visual: ConditionVisual, isDay: Boolean): String = when (visual) {
        ConditionVisual.CLEAR_DAY, ConditionVisual.CLEAR_NIGHT -> if (isDay) "clear_day" else "clear_night"
        ConditionVisual.PARTLY_DAY, ConditionVisual.PARTLY_NIGHT -> if (isDay) "partly_day" else "partly_night"
        ConditionVisual.CLOUDY -> if (isDay) "cloudy_day" else "cloudy_night"
        ConditionVisual.RAIN -> if (isDay) "rain_day" else "rain_night"
        ConditionVisual.SNOW -> if (isDay) "snow_day" else "snow_night"
        ConditionVisual.THUNDER -> if (isDay) "thunder_day" else "thunder_night"
        ConditionVisual.FOG -> if (isDay) "fog_day" else "fog_night"
    }

    /** Every picture there is. */
    val ALL = listOf(
        "clear_day", "clear_night", "partly_day", "partly_night", "cloudy_day", "cloudy_night",
        "rain_day", "rain_night", "snow_day", "snow_night", "thunder_day", "thunder_night", "fog_day", "fog_night",
    )
}
