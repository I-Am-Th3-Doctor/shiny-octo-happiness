package io.github.iamth3doctor.ashen

import android.content.SharedPreferences

/** Settings keys and their parsed values. Defaults match res/xml/preferences.xml. */
object Prefs {
    const val MOTION = "motion"
    const val GLOW = "ember_glow"
    const val PARALLAX = "parallax"
    const val PARALLAX_STRENGTH = "parallax_strength"
    const val EYES = "eye_opening"
    const val TAP_BURST = "tap_burst"
    const val EYE_FREQUENCY = "eye_frequency"

    fun motion(p: SharedPreferences) = Motion.byKey(p.getString(MOTION, "normal"))

    fun glow(p: SharedPreferences) = p.getBoolean(GLOW, true)

    fun eyes(p: SharedPreferences) = p.getBoolean(EYES, true)

    fun tapBurst(p: SharedPreferences) = p.getBoolean(TAP_BURST, true)

    fun eyeFrequency(p: SharedPreferences) = EyeFrequency.byKey(p.getString(EYE_FREQUENCY, "occasional"))

    /** Parallax amplitude as a fraction of the screen (0 = off): strength 1..10 -> 0.6%..6%. */
    fun parallax(p: SharedPreferences): Float =
        if (!p.getBoolean(PARALLAX, true)) 0f
        else p.getInt(PARALLAX_STRENGTH, 5).coerceIn(1, 10) * 0.006f
}
