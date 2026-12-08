package io.github.iamth3doctor.searchlight.weather

import io.github.iamth3doctor.searchlight.weather.GestaltArt.Dial
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

class GestaltArtTest {

    private val hour = 3_600_000L
    private val off = -8 * 3600
    // 2026-11-18 10:20 PST
    private val now = 1_795_550_400_000L - 2 * hour + 20 * 60_000L

    @Test
    fun moreCloudMoreDots() {
        val clear = GestaltArt.cloudDots(0.0).size
        val half = GestaltArt.cloudDots(0.5).size
        val full = GestaltArt.cloudDots(1.0).size
        assertTrue("clear $clear < half $half", clear < half)
        assertTrue("half $half < full $full", half < full)
        assertTrue("a clear sky keeps an outline", clear > 0)
    }

    @Test
    fun fullCoverFillsTheWholeCloud() {
        var cells = 0
        val cell = 2f / GestaltArt.GRID
        for (j in 0 until GestaltArt.GRID) for (i in 0 until GestaltArt.GRID) {
            if (GestaltArt.inCloud(-1 + cell * (i + 0.5f), -1 + cell * (j + 0.5f))) cells++
        }
        assertEquals(cells, GestaltArt.cloudDots(1.0).size)
    }

    @Test
    fun theDotsDrawTheCloudInsideTheCircle() {
        val dots = GestaltArt.cloudDots(0.7)
        assertEquals(dots, GestaltArt.cloudDots(0.7))
        for (d in dots) {
            assertTrue(GestaltArt.inCloud(d.x, d.y))
            assertTrue(hypot(d.x, d.y) + d.r < 1f)
        }
        // Bigger dots along the shaded base than on top.
        val top = dots.minByOrNull { it.y }!!
        val base = dots.maxByOrNull { it.y }!!
        assertTrue(base.r > top.r)
    }

    @Test
    fun windTickPointsWhereTheWindComesFrom() {
        assertEquals(0.0, GestaltArt.windAngle(360.0), 1e-9)
        assertEquals(225.0, GestaltArt.windAngle(-135.0), 1e-9)
        assertEquals(45.0, GestaltArt.windAngle(45.0), 1e-9)
    }

    @Test
    fun sunTickRisesOnTheLeftAndSetsOnTheRight() {
        val rise = now - 3 * hour
        val set = now + 5 * hour
        assertEquals(270.0, GestaltArt.sunAngle(rise, rise, set), 1e-9)
        assertEquals(0.0, GestaltArt.sunAngle((rise + set) / 2, rise, set), 1e-9)
        assertEquals(90.0, GestaltArt.sunAngle(set, rise, set), 1e-9)
        // Night goes on round the bottom.
        val night = GestaltArt.sunAngle(set + 6 * hour, rise, set, rise + 24 * hour)
        assertTrue(night in 90.0..270.0)
        val early = GestaltArt.sunAngle(rise - hour, rise, set)
        assertTrue(early in 90.0..270.0)
    }

    @Test
    fun humidityGoesThePercentRound() {
        assertEquals(0.0, GestaltArt.humidityAngle(0), 1e-9)
        assertEquals(180.0, GestaltArt.humidityAngle(50), 1e-9)
        assertEquals(360.0, GestaltArt.humidityAngle(140), 1e-9)
    }

    @Test
    fun dialsCycle() {
        assertEquals(Dial.SUN, Dial.WIND.next())
        assertEquals(Dial.HUMIDITY, Dial.SUN.next())
        assertEquals(Dial.WIND, Dial.HUMIDITY.next())
        assertEquals(Dial.WIND, Dial.of(null))
        assertEquals(Dial.HUMIDITY, Dial.of("humidity"))
    }

    @Test
    fun stripIsNowThenTheHoursWithTheHighInBold() {
        val start = now / hour * hour
        // Warming to 3 PM (26°), then cooling.
        val hours = (-2..30).map { i -> HourPoint(start + i * hour, 26.0 - abs(5 - i).toDouble(), 2, true) }
        val bars = GestaltArt.strip(hours, now, 21.5, off)
        assertEquals(9, bars.size)
        assertTrue(bars[0].now)
        assertEquals(21.5, bars[0].tempC, 1e-9)
        assertEquals(start + hour, bars[1].time)
        val high = bars.filter { it.high }
        assertEquals(1, high.size)
        assertEquals(start + 5 * hour, high[0].time)
        assertFalse(bars[0].high)
    }

    @Test
    fun aftertheHighTheWarmestHourAheadIsBold() {
        val start = now / hour * hour
        // The day's high was an hour ago; it only cools from here.
        val hours = (-2..30).map { i -> HourPoint(start + i * hour, 20.0 - i, 2, true) }
        val bars = GestaltArt.strip(hours, now, 20.0, off)
        assertEquals(start + hour, bars.single { it.high }.time)
    }

    @Test
    fun noHoursJustNow() {
        val bars = GestaltArt.strip(emptyList(), now, 12.0, off)
        assertEquals(1, bars.size)
        assertTrue(bars[0].now)
    }

    @Test
    fun eachBarCarriesItsHoursRain() {
        val start = now / hour * hour
        val hours = (-2..30).map { i -> HourPoint(start + i * hour, 8.0, if (i in 0..2) 61 else 3, true, precipMm = if (i in 0..2) 0.8 else 0.0) }
        val bars = GestaltArt.strip(hours, now, 8.3, off)
        assertEquals(0.8, bars[0].precipMm, 1e-9)
        assertEquals(0.8, bars[2].precipMm, 1e-9)
        assertEquals(0.0, bars[3].precipMm, 1e-9)
    }

    private fun abs(i: Int) = kotlin.math.abs(i)
}
