package io.github.iamth3doctor.labyrinth

import android.content.SharedPreferences
import io.github.iamth3doctor.labyrinth.maze.Density
import io.github.iamth3doctor.labyrinth.maze.Theme

/** Settings keys and their parsed values. Defaults match res/xml/preferences.xml. */
object Prefs {
    const val SPEED = "speed"
    const val THEME = "theme"
    const val DENSITY = "density"

    /** Cells per second. */
    fun speed(p: SharedPreferences): Double = when (p.getString(SPEED, "normal")) {
        "slow" -> 0.45
        "fast" -> 1.45
        else -> 0.85
    }

    fun theme(p: SharedPreferences): Theme = Theme.byKey(p.getString(THEME, "neon"))

    fun density(p: SharedPreferences): Density = when (p.getString(DENSITY, "normal")) {
        "sparse" -> Density.SPARSE
        "dense" -> Density.DENSE
        else -> Density.NORMAL
    }
}
