package io.github.iamth3doctor.ashen

import kotlin.random.Random

/** The Frequency setting: seconds between eye openings, picked at random in this range each time. */
enum class EyeFrequency(val key: String, val minWait: Float, val maxWait: Float) {
    RARE("rare", 150f, 300f),
    OCCASIONAL("occasional", 60f, 120f),
    OFTEN("often", 25f, 50f);

    companion object {
        fun byKey(key: String?) = entries.firstOrNull { it.key == key } ?: OCCASIONAL
    }
}

/**
 * The figure's eyes: closed stone lids that, every so often, slowly lift (~2 s), hold open for
 * 3-5 s while a glint crosses the eyes once, then slowly close (~2 s). Not a blink: an unhurried
 * waking. Pure state machine; it only advances while the wallpaper is drawing, so it costs nothing
 * (and never moves) while hidden.
 */
class Eyes(seed: Int = 1) {

    private enum class Phase { WAIT, OPENING, HOLD, CLOSING }

    private val rnd = Random(seed)
    private var phase = Phase.WAIT
    private var wait = -1f                 // seconds left before the next opening; <0 = not scheduled
    private var linear = 0f                // 0 closed .. 1 open, before easing
    private var holdT = 0f
    private var holdLen = 4f
    private var scheduledFor: Any? = null  // the settings the current wait was drawn for

    /** How open the eyes are, eased (slow start, slow finish): 0 closed, 1 open. */
    val open: Float get() = smootherstep(linear)

    /** Glint sweep position while it crosses the open eyes, else -1. */
    var glint = -1f; private set

    val isWaiting get() = phase == Phase.WAIT

    /**
     * Advances by [dt] seconds. [enabled] off keeps the eyes closed (closing them smoothly first if
     * they're open). [motion] makes openings rarer and slower on Calm, more frequent on Vivid.
     */
    fun step(dt: Float, enabled: Boolean, frequency: EyeFrequency, motion: Motion) {
        val tempo = motion.eyeTempo
        // A new wait whenever the settings change, so a new Frequency takes effect promptly.
        val key = Triple(enabled, frequency, motion)
        if (phase == Phase.WAIT && (wait < 0f || key != scheduledFor)) {
            val first = wait < 0f
            wait = nextWait(frequency, motion) * (if (first) rnd.nextFloat() * 0.5f + 0.25f else 1f)
            scheduledFor = key
        }

        when (phase) {
            Phase.WAIT -> if (enabled) {
                wait -= dt
                if (wait <= 0f) phase = Phase.OPENING
            }
            Phase.OPENING -> if (!enabled) {
                phase = Phase.CLOSING                        // switched off mid-way: close from here
            } else {
                linear = (linear + dt / (OPEN_S * tempo)).coerceAtMost(1f)
                if (linear >= 1f) {
                    phase = Phase.HOLD
                    holdT = 0f
                    holdLen = (HOLD_MIN + rnd.nextFloat() * (HOLD_MAX - HOLD_MIN)) * tempo.coerceAtLeast(1f)
                }
            }
            Phase.HOLD -> {
                holdT += dt
                if (!enabled || holdT >= holdLen) phase = Phase.CLOSING
            }
            Phase.CLOSING -> {
                linear = (linear - dt / (CLOSE_S * tempo)).coerceAtLeast(0f)
                if (linear <= 0f) {
                    phase = Phase.WAIT
                    wait = nextWait(frequency, motion)
                    scheduledFor = key
                }
            }
        }

        // One glint across the eyes, starting a moment after they're fully open.
        val g = holdT - GLINT_DELAY
        glint = if (phase == Phase.HOLD && g in 0f..GLINT_LEN) -0.3f + 1.8f * g / GLINT_LEN else -1f
    }

    private fun nextWait(f: EyeFrequency, m: Motion) =
        (f.minWait + rnd.nextFloat() * (f.maxWait - f.minWait)) * m.eyeWait

    companion object {
        const val OPEN_S = 2f
        const val CLOSE_S = 2f
        const val HOLD_MIN = 3f
        const val HOLD_MAX = 5f
        private const val GLINT_DELAY = 0.4f
        private const val GLINT_LEN = 2.0f

        fun smootherstep(x: Float): Float {
            val t = x.coerceIn(0f, 1f)
            return t * t * t * (t * (t * 6f - 15f) + 10f)
        }
    }
}
