package io.github.iamth3doctor.ashen

/**
 * Single-tap detection for the ember burst. A tap is one finger, down and up quickly without
 * moving: page swipes, long-presses and pinches never count. Taps can reach the wallpaper twice
 * (the raw touch stream and the launcher's "tap" command), and a launcher's own double-tap (e.g.
 * double-tap to lock) is two taps in quick succession; [accept] lets only one burst through per
 * [cooldownMs], so neither produces a second burst. Double-tap itself means nothing here.
 */
class TapDetector(
    private val slopPx: Float,
    private val maxTapMs: Long = 300,
    private val cooldownMs: Long = 450,
) {
    private var downAt = -1L
    private var downX = 0f
    private var downY = 0f
    private var lastAccepted = -1_000_000L

    /** Feeds one touch event; returns true if it completes a tap. */
    fun onTouch(action: Int, x: Float, y: Float, timeMs: Long, pointers: Int): Boolean {
        when (action) {
            DOWN -> { downAt = timeMs; downX = x; downY = y }
            MOVE -> if (downAt >= 0 && (pointers > 1 || moved(x, y))) downAt = -1
            POINTER_DOWN, CANCEL -> downAt = -1
            UP -> {
                val tap = downAt >= 0 && timeMs - downAt <= maxTapMs && !moved(x, y)
                downAt = -1
                return tap
            }
        }
        return false
    }

    /** True if a tap at [timeMs] should fire a burst (at most one per cooldown). */
    fun accept(timeMs: Long): Boolean {
        if (timeMs - lastAccepted < cooldownMs) return false
        lastAccepted = timeMs
        return true
    }

    private fun moved(x: Float, y: Float) =
        (x - downX) * (x - downX) + (y - downY) * (y - downY) > slopPx * slopPx

    companion object {
        // MotionEvent action codes, mirrored so this class stays testable on the JVM.
        const val DOWN = 0
        const val UP = 1
        const val MOVE = 2
        const val CANCEL = 3
        const val POINTER_DOWN = 5
    }
}
