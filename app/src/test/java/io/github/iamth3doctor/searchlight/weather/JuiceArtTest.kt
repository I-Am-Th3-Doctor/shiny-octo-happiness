package io.github.iamth3doctor.searchlight.weather

import io.github.iamth3doctor.searchlight.weather.JuiceArt.Tone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JuiceArtTest {

    private val hour = 3_600_000L
    private val now = 1_795_550_400_000L + 20 * 60_000L
    private val start = now / hour * hour

    @Test
    fun tonesFollowTheCondition() {
        assertEquals(Tone.SUN, JuiceArt.tone(0, day = true))
        assertEquals(Tone.MOON, JuiceArt.tone(0, day = false))
        assertEquals(Tone.PARTLY, JuiceArt.tone(2, day = true))
        assertEquals(Tone.CLOUD, JuiceArt.tone(3, day = true))
        assertEquals(Tone.FOG, JuiceArt.tone(45, day = true))
        assertEquals(Tone.DRIZZLE, JuiceArt.tone(53, day = true))
        assertEquals(Tone.RAIN, JuiceArt.tone(63, day = true))
        assertEquals(Tone.SNOW, JuiceArt.tone(73, day = true))
        assertEquals(Tone.STORM, JuiceArt.tone(95, day = true))
    }

    @Test
    fun theNextStretchOfRain() {
        // Dry now, rain 3 to 5 hours from now (three wet hours), dry again, rain later.
        val hours = (0..24).map { i ->
            val wet = i in 3..5 || i in 10..11
            HourPoint(start + i * hour, 9.0, if (wet) 61 else 3, true, precipMm = if (wet) 1.0 else 0.0, precipProb = if (wet) 80 else 10)
        }
        val w = JuiceArt.rainWindow(hours, now)!!
        assertEquals(start + 3 * hour, w.start)
        assertEquals(start + 6 * hour, w.end)
        assertFalse(w.snow)
    }

    @Test
    fun rainingNowStartsNow() {
        val hours = (0..24).map { i -> HourPoint(start + i * hour, 1.0, if (i < 2) 73 else 3, true, precipMm = if (i < 2) 0.5 else 0.0) }
        val w = JuiceArt.rainWindow(hours, now)!!
        assertEquals(start, w.start)
        assertEquals(start + 2 * hour, w.end)
        assertTrue(w.snow)
    }

    @Test
    fun dryIsNull() {
        val hours = (0..24).map { i -> HourPoint(start + i * hour, 9.0, 1, true, precipMm = 0.0, precipProb = 5) }
        assertNull(JuiceArt.rainWindow(hours, now))
    }
}
