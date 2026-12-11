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

    @Test
    fun theBuddyDressesForTheSky() {
        val mild = 12.0
        assertEquals(JuiceArt.Outfit(sunglasses = true), JuiceArt.outfit(Tone.SUN, mild, false))
        assertEquals(JuiceArt.Outfit(glow = true), JuiceArt.outfit(Tone.MOON, mild, false))
        assertEquals(JuiceArt.Outfit(), JuiceArt.outfit(Tone.PARTLY, mild, false))
        assertEquals(JuiceArt.Outfit(scarf = true), JuiceArt.outfit(Tone.FOG, mild, false))
        assertEquals(JuiceArt.Outfit(umbrella = true), JuiceArt.outfit(Tone.RAIN, mild, true))
        assertEquals(JuiceArt.Outfit(umbrella = true), JuiceArt.outfit(Tone.DRIZZLE, mild, true))
        // Snow and storm put the umbrella down, even with rain falling.
        assertEquals(JuiceArt.Outfit(earmuffs = true, scarf = true), JuiceArt.outfit(Tone.SNOW, -2.0, true))
        assertEquals(JuiceArt.Outfit(raincoat = true), JuiceArt.outfit(Tone.STORM, mild, true))
    }

    @Test
    fun belowFortyAddsTheScarfOnce() {
        val cold = 2.0 // about 36°F
        assertEquals(JuiceArt.Outfit(sunglasses = true, scarf = true), JuiceArt.outfit(Tone.SUN, cold, false))
        assertEquals(JuiceArt.Outfit(umbrella = true, scarf = true), JuiceArt.outfit(Tone.RAIN, cold, true))
        assertEquals(JuiceArt.Outfit(scarf = true), JuiceArt.outfit(Tone.FOG, cold, false))
        assertEquals(JuiceArt.Outfit(earmuffs = true, scarf = true), JuiceArt.outfit(Tone.SNOW, cold, false))
        // 40°F itself is not below 40.
        assertFalse(JuiceArt.outfit(Tone.SUN, JuiceArt.COLD_C, false).scarf)
    }

    @Test
    fun overcastRotatesByTheDay() {
        assertEquals(JuiceArt.Outfit(mug = true), JuiceArt.outfit(Tone.CLOUD, 12.0, false, dayOfYear = 342))
        assertEquals(JuiceArt.Outfit(shawl = true), JuiceArt.outfit(Tone.CLOUD, 12.0, false, dayOfYear = 343))
        assertEquals(JuiceArt.Outfit(furled = true), JuiceArt.outfit(Tone.CLOUD, 12.0, false, dayOfYear = 344))
        // Cold: the scarf joins the mug and the furled umbrella, never the shawl.
        assertEquals(JuiceArt.Outfit(mug = true, scarf = true), JuiceArt.outfit(Tone.CLOUD, 2.0, false, dayOfYear = 3))
        assertEquals(JuiceArt.Outfit(shawl = true), JuiceArt.outfit(Tone.CLOUD, 2.0, false, dayOfYear = 4))
        // Rain coming: the umbrella opens, as ever.
        assertEquals(JuiceArt.Outfit(umbrella = true), JuiceArt.outfit(Tone.CLOUD, 12.0, true, dayOfYear = 4))
    }

    @Test
    fun aChanceAloneIsNotRain() {
        // Dec 10, 5:51 PM: overcast (code 3), 51% now, 45%, 30%, 40% later, no amount: dry.
        val probs = listOf(51, 45, 30, 40) + List(21) { 10 }
        val hours = (0..24).map { i -> HourPoint(start + i * hour, 7.0, 3, false, precipMm = 0.0, precipProb = probs[i]) }
        assertNull(JuiceArt.rainWindow(hours, now))
        hours.forEach { assertFalse(Precip.falling(it)) }
        // The living scene's rule still counts the 51% hour.
        assertTrue(Precip.wet(hours[0]))
    }

    @Test
    fun rainFallingNowOrComingCounts() {
        // Falling now by amount alone (dry code).
        val now0 = (0..24).map { i -> HourPoint(start + i * hour, 7.0, 3, false, precipMm = if (i == 0) 0.3 else 0.0, precipProb = 40) }
        assertEquals(start, JuiceArt.rainWindow(now0, now)!!.start)
        // A rain code two hours ahead, chance-only before it.
        val later = (0..24).map { i -> HourPoint(start + i * hour, 7.0, if (i == 2) 61 else 3, true, precipMm = 0.0, precipProb = 45) }
        assertEquals(start + 2 * hour, JuiceArt.rainWindow(later, now)!!.start)
        // A trace under 0.1 mm with a dry code is not falling.
        assertFalse(Precip.falling(HourPoint(start, 7.0, 3, true, precipMm = 0.05, precipProb = 60)))
    }

    @Test
    fun theUmbrellaWaitsForRainToFall() {
        // 11:07 PM, overcast, rain due at midnight: the window hasn't started, so the umbrella stays
        // down and the overcast outfit shows; the window (the pill) is still there.
        val hours = (0..24).map { i -> HourPoint(start + i * hour, 7.0, if (i == 1) 61 else 3, false, precipMm = if (i == 1) 0.2 else 0.0, precipProb = 40) }
        val w = JuiceArt.rainWindow(hours, now)!!
        val rainNow = w.start <= now
        assertFalse(rainNow)
        assertEquals(JuiceArt.Outfit(furled = true), JuiceArt.outfit(Tone.CLOUD, 7.0, rainNow, dayOfYear = 344))
        // A clear day with rain two hours off: sunglasses, no umbrella.
        assertEquals(JuiceArt.Outfit(sunglasses = true), JuiceArt.outfit(Tone.SUN, 15.0, rainNow))
    }
}
