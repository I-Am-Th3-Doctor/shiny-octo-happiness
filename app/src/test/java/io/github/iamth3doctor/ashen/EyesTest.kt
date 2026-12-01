package io.github.iamth3doctor.ashen

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EyesTest {
    private val dt = 1 / 30f

    /** One recorded opening: when it started, and how long it took to open, hold and close. */
    private data class Opening(val start: Float, val opening: Float, val hold: Float, val closing: Float)

    private fun run(
        seconds: Float, freq: EyeFrequency = EyeFrequency.OCCASIONAL, motion: Motion = Motion.NORMAL,
        seed: Int = 1, eyes: Eyes = Eyes(seed),
    ): List<Opening> {
        val out = ArrayList<Opening>()
        var t = 0f
        var start = -1f; var full = -1f; var leave = -1f
        var prev = 0f
        while (t < seconds) {
            eyes.step(dt, true, freq, motion)
            t += dt
            val o = eyes.open
            // Smooth: never jumps more than a smootherstep allows in one frame.
            assertTrue("jump ${o - prev}", kotlin.math.abs(o - prev) < 1.9f * dt / Eyes.OPEN_S + 1e-4f)
            if (prev == 0f && o > 0f) start = t
            if (prev < 1f && o == 1f) full = t
            if (prev == 1f && o < 1f) leave = t
            if (prev > 0f && o == 0f) out.add(Opening(start, full - start, leave - full, t - leave))
            prev = o
        }
        return out
    }

    @Test
    fun opensSlowlyHoldsThenCloses() {
        val all = run(1800f)
        assertTrue(all.isNotEmpty())
        for (o in all) {
            assertEquals(2f, o.opening, 0.1f)
            assertTrue("hold ${o.hold}", o.hold in 2.95f..5.1f)
            assertEquals(2f, o.closing, 0.1f)
        }
    }

    @Test
    fun occasionalIsRoughlyEveryOneToTwoMinutesWithoutAFixedRhythm() {
        val all = run(3600f)
        val gaps = all.zipWithNext { a, b -> b.start - a.start }
        // 60-120 s wait plus ~9 s of opening.
        assertTrue(gaps.all { it in 65f..135f })
        assertTrue("varied: $gaps", gaps.max() - gaps.min() > 25f)
        // The first one comes well within the first couple of minutes.
        assertTrue(all.first().start < 100f)
    }

    @Test
    fun frequencyAndMotionChangeHowOften() {
        val rare = run(3600f, EyeFrequency.RARE).size
        val occasional = run(3600f, EyeFrequency.OCCASIONAL).size
        val often = run(3600f, EyeFrequency.OFTEN).size
        assertTrue("$rare < $occasional < $often", rare < occasional && occasional < often)
        assertTrue(rare in 10..25 && often in 55..110)

        val calm = run(3600f, motion = Motion.CALM)
        val vivid = run(3600f, motion = Motion.VIVID)
        assertTrue(calm.size < occasional && vivid.size > occasional)
        // Calm is slower, too.
        assertEquals(2.8f, calm.first().opening, 0.15f)
    }

    @Test
    fun switchedOffStaysClosedAndClosesSmoothlyIfOpen() {
        val e = Eyes(3)
        repeat(30 * 600) { e.step(dt, false, EyeFrequency.OFTEN, Motion.NORMAL); assertEquals(0f, e.open) }
        // Get it to mid-opening, then switch off: it must close, smoothly, and stay closed.
        while (e.open < 0.5f) e.step(dt, true, EyeFrequency.OFTEN, Motion.NORMAL)
        var prev = e.open
        repeat(30 * 300) {
            e.step(dt, false, EyeFrequency.OFTEN, Motion.NORMAL)
            assertTrue(e.open <= prev && prev - e.open < 0.06f)
            prev = e.open
        }
        assertEquals(0f, e.open)
        assertTrue(e.isWaiting)
    }

    @Test
    fun pausedWhileHiddenThenCarriesOn() {
        // Hidden = no steps at all: the state just freezes, and on return it finishes normally.
        val e = Eyes(5)
        while (e.open < 0.4f) e.step(dt, true, EyeFrequency.OFTEN, Motion.NORMAL)
        val frozen = e.open
        e.step(0.1f, true, EyeFrequency.OFTEN, Motion.NORMAL)   // first frame back: dt is clamped
        assertTrue(e.open - frozen < 0.1f)
        repeat(30 * 15) { e.step(dt, true, EyeFrequency.OFTEN, Motion.NORMAL) }
        assertEquals(0f, e.open)
    }
}
