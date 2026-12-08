package io.github.iamth3doctor.searchlight.weatherapp

import io.github.iamth3doctor.searchlight.R

/**
 * A flat infographic skin for the whole weather app: one paper color, one ink, nothing else (no
 * gradients, no living scene, no frosted glass). Every flat screen ([GestaltHeroView],
 * [GestaltScreens]) draws only with these, so another flat style is just another skin.
 */
data class FlatSkin(
    /** The page. */
    val paper: Int,
    /** Type, ticks, bars, dots. */
    val ink: Int,
    /** Secondary type and the ring's unfilled ticks. */
    val inkDim: Int,
    /** A card's fill (null: no cards; boxes are ink outlines). */
    val card: Int? = null,
) {
    companion object {
        /** Gestalt: bold flat yellow, black. */
        val GESTALT_YELLOW = FlatSkin(paper = 0xFFFFD60A.toInt(), ink = 0xFF111111.toInt(), inkDim = 0x99111111.toInt())

        /** Juice-1: light grey, black type, white cards. */
        val JUICE_GREY = FlatSkin(paper = 0xFFEFEFF1.toInt(), ink = 0xFF111111.toInt(), inkDim = 0xFF8C8C92.toInt(), card = 0xFFFFFFFF.toInt())
    }
}

/**
 * The weather app's look, chosen under Locations > Front page: the living scene (the default) or a
 * flat skin over the same data. A new flat style is a new entry with its [FlatSkin].
 */
enum class HeroStyle(val key: String, val title: Int, val sub: Int?, val skin: FlatSkin?) {
    SCENE("scene", R.string.weather_front_scene, null, null),
    GESTALT("gestalt", R.string.weather_front_gestalt, R.string.weather_front_gestalt_sub, FlatSkin.GESTALT_YELLOW),
    JUICE("juice1", R.string.weather_front_juice, R.string.weather_front_juice_sub, FlatSkin.JUICE_GREY);

    companion object {
        fun of(key: String?): HeroStyle = entries.firstOrNull { it.key == key } ?: SCENE
    }
}
