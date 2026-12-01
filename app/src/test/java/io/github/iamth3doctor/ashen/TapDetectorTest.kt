package io.github.iamth3doctor.ashen

import io.github.iamth3doctor.ashen.TapDetector.Companion.CANCEL
import io.github.iamth3doctor.ashen.TapDetector.Companion.DOWN
import io.github.iamth3doctor.ashen.TapDetector.Companion.MOVE
import io.github.iamth3doctor.ashen.TapDetector.Companion.POINTER_DOWN
import io.github.iamth3doctor.ashen.TapDetector.Companion.UP
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TapDetectorTest {
    private fun d() = TapDetector(slopPx = 24f)

    private fun tap(t: TapDetector, at: Long, x: Float = 500f, y: Float = 900f): Boolean {
        t.onTouch(DOWN, x, y, at, 1)
        t.onTouch(MOVE, x + 3, y + 2, at + 40, 1)
        return t.onTouch(UP, x + 3, y + 2, at + 90, 1)
    }

    /** Taps detected and let through, as the engine does (detect, then accept). */
    private fun bursts(t: TapDetector, times: List<Long>) = times.count { tap(t, it) && t.accept(it + 90) }

    @Test
    fun singleTapFiresImmediately() {
        val t = d()
        assertTrue(tap(t, 1000))
        assertTrue(t.accept(1090))
    }

    @Test
    fun swipesLongPressesAndPinchesDont() {
        val t = d()
        // Page swipe.
        t.onTouch(DOWN, 800f, 900f, 0, 1)
        t.onTouch(MOVE, 700f, 905f, 50, 1)
        assertFalse(t.onTouch(UP, 400f, 910f, 120, 1))
        // Long-press.
        t.onTouch(DOWN, 500f, 900f, 1000, 1)
        assertFalse(t.onTouch(UP, 500f, 900f, 1700, 1))
        // Pinch.
        t.onTouch(DOWN, 500f, 900f, 3000, 1)
        t.onTouch(POINTER_DOWN, 600f, 1000f, 3020, 2)
        assertFalse(t.onTouch(UP, 500f, 900f, 3080, 1))
        // Cancelled (e.g. the launcher took over).
        t.onTouch(DOWN, 500f, 900f, 4000, 1)
        t.onTouch(CANCEL, 500f, 900f, 4030, 1)
        assertFalse(t.onTouch(UP, 500f, 900f, 4060, 1))
    }

    @Test
    fun doubleTapIsNotAGestureAndGivesAtMostOneBurst() {
        // A launcher double-tap (to lock) is two quick taps: the first may burst, the second doesn't.
        assertEquals(1, bursts(d(), listOf(0, 200)))
    }

    @Test
    fun aTapReportedTwiceFiresOnce() {
        // Same tap via the raw touches and the launcher's tap command.
        val t = d()
        assertTrue(tap(t, 0) && t.accept(90))
        assertFalse(t.accept(95))
    }

    @Test
    fun separateTapsEachBurst() {
        assertEquals(3, bursts(d(), listOf(0, 1000, 2000)))
    }
}
