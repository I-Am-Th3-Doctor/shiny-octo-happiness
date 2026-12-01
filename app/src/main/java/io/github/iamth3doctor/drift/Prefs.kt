package io.github.iamth3doctor.drift

import android.content.SharedPreferences

/** The two baked loop clips (see tools/make_assets.sh). */
enum class LoopMode(val key: String, val asset: String, val diveMs: Long) {
    /** Last 0.75 s dissolved into the start; the source's 0.75 s head is trimmed, so the dive (source 2.0 s) is at 1.25 s. */
    CROSSFADE("crossfade", "drift_crossfade.mp4", 1250L),

    /** Forward then reversed; the dive is at the source time. */
    PINGPONG("pingpong", "drift_pingpong.mp4", 2000L);

    val uri: String get() = "asset:///$asset"

    companion object {
        fun byKey(key: String?): LoopMode = entries.firstOrNull { it.key == key } ?: CROSSFADE
    }
}

/** Settings keys and their parsed values. Defaults match res/xml/preferences.xml. */
object Prefs {
    const val SPEED = "speed"
    const val LOOP_MODE = "loop_mode"
    const val RIPPLES = "ripples"
    const val TAP_DIVE = "tap_dive"

    fun speed(p: SharedPreferences): Float = when (p.getString(SPEED, "normal")) {
        "slow" -> 0.6f
        "fast" -> 1.6f
        else -> 1.0f
    }

    fun loopMode(p: SharedPreferences): LoopMode = LoopMode.byKey(p.getString(LOOP_MODE, "crossfade"))

    fun ripples(p: SharedPreferences): Boolean = p.getBoolean(RIPPLES, true)

    fun tapDive(p: SharedPreferences): Boolean = p.getBoolean(TAP_DIVE, true)
}
