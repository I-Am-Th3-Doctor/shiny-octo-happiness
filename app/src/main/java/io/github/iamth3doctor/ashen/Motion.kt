package io.github.iamth3doctor.ashen

/**
 * The Motion setting: how fast everything moves, how much ash and how many embers, glow strength,
 * and how often and how slowly the eyes open.
 */
enum class Motion(
    val key: String,
    val speed: Float,       // animation-time multiplier (smoke drift, ash fall, ember rise, pulses)
    val ash: Int,           // drifting ash flakes on screen
    val embers: Int,        // embers rising from the cracks at any moment
    val glow: Float,        // peak crack-glow strength
    val smoke: Float,       // smoke opacity
    val eyeWait: Float,     // multiplier on the time between eye openings
    val eyeTempo: Float,    // multiplier on how long the lids take to lift and fall
) {
    CALM("calm", 0.65f, 32, 5, 0.13f, 0.80f, 1.6f, 1.4f),
    NORMAL("normal", 1.0f, 55, 10, 0.20f, 1.0f, 1.0f, 1.0f),
    VIVID("vivid", 1.45f, 90, 18, 0.30f, 1.25f, 0.65f, 1.0f);

    companion object {
        fun byKey(key: String?) = entries.firstOrNull { it.key == key } ?: NORMAL
    }
}
