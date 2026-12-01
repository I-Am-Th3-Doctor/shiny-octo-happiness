package io.github.iamth3doctor.ashen

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SceneTest {
    private fun scene(): Scene = Scene(density = 2.75f, seed = 3).apply {
        resize(1080, 2400)
        // A synthetic band of "cracks" across the cheeks.
        particles.crackPoints = FloatArray(400) { i -> if (i % 2 == 0) 0.3f + (i % 40) * 0.01f else 0.45f }
    }

    @Test
    fun particleCountsFollowMotion() {
        val s = scene()
        for (m in Motion.entries) {
            s.motion = m
            repeat(200) { s.step(1 / 30f) }
            assertEquals(m.ash, s.particles.ashCount)
            assertTrue(s.particles.emberCount in 1..m.embers)
        }
    }

    @Test
    fun glowOffMeansNoGlowAndNoAmbientEmbers() {
        val s = scene()
        s.glowEnabled = false
        repeat(30 * 20) { s.step(1 / 30f) }
        assertEquals(0f, s.glow)
        assertEquals(0, s.particles.emberCount)
    }

    @Test
    fun burstThickensSmokeThenSettles() {
        val s = scene()
        repeat(30) { s.step(1 / 30f) }
        val calm = s.smoke
        val embers = s.particles.emberCount
        s.requestBurst()
        s.step(1 / 30f)
        assertTrue(s.smoke > calm * 2f)
        assertTrue(s.particles.emberCount > embers + 20)
        repeat(30 * 20) { s.step(1 / 30f) }
        assertEquals(calm, s.smoke, 0.01f)
        assertTrue(s.particles.emberCount <= Motion.NORMAL.embers)
    }

    @Test
    fun batterySaverSlowsTheClock() {
        val a = scene(); val b = scene()
        b.slowFactor = 0.6f
        repeat(300) { a.step(1 / 30f); b.step(1 / 30f) }
        assertEquals(a.time * 0.6, b.time, 1e-3)
    }

    @Test
    fun glintOnlyWhileEyesOpenAndGlowRisesSlightly() {
        val s = scene()
        s.eyeFrequency = EyeFrequency.OFTEN
        var glintWhileClosed = false
        var sawGlint = false
        val closedGlow = s.glow
        var maxGlow = 0f
        repeat(30 * 120) {
            s.step(1 / 30f)
            if (s.glint > -0.5f) { sawGlint = true; if (s.open < 0.999f) glintWhileClosed = true }
            maxGlow = maxOf(maxGlow, s.glow)
        }
        assertTrue(sawGlint)
        assertTrue(!glintWhileClosed)
        assertTrue(maxGlow > closedGlow * 1.2f && maxGlow < closedGlow * 1.4f)
    }

    @Test
    fun parallaxFollowsScrollAndStaysBounded() {
        val s = scene()
        s.scrollX = 1f; s.tiltX = 1f; s.tiltY = -1f
        repeat(90) { s.step(1 / 30f) }
        assertTrue(s.shiftX > 0f && s.shiftX <= s.parallax)
        assertTrue(s.shiftY < 0f && -s.shiftY <= s.parallax)
        s.parallax = 0f
        s.step(1 / 30f)
        assertEquals(0f, s.parImageX)
    }

    @Test
    fun clockWrapsWithoutJumps() {
        val s = scene()
        val a = FloatArray(4); val b = FloatArray(4)
        // Run just past the wrap point and check the noise scroll moves smoothly across it.
        repeat((Scene.WRAP * 30).toInt() - 3) { s.step(1 / 30f) }
        s.flowA(a)
        repeat(6) { s.step(1 / 30f) }
        s.flowA(b)
        for (i in 0..3) {
            var d = kotlin.math.abs(b[i] - a[i]); if (d > 0.5f) d = 1f - d
            assertTrue("flow $i jumped by $d", d < 0.01f)
        }
    }

    @Test
    fun pointsFitTheBuffer() {
        val s = scene()
        s.motion = Motion.VIVID
        repeat(10) { s.requestBurst(); s.step(0.7f) }
        val out = FloatArray(Particles.MAX_POINTS * Particles.STRIDE)
        val n = s.particles.fill(out, s.crop, s.shiftX, s.shiftY, s.time.toFloat())
        assertTrue(n in 1..Particles.MAX_POINTS)
    }
}
