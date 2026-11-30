package io.github.iamth3doctor.searchlight.battery

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BatteryMathTest {

    @Test fun theChargesColour() {
        assertEquals(BatteryMath.GREEN, BatteryMath.levelColor(20))
        assertEquals(BatteryMath.AMBER, BatteryMath.levelColor(19))
        assertEquals(BatteryMath.AMBER, BatteryMath.levelColor(10))
        assertEquals(BatteryMath.RED, BatteryMath.levelColor(9))
    }

    @Test fun theCurrentInOneUnitAndOneDirection() {
        assertEquals(4_100_000, BatteryMath.microAmps(4_100_000, charging = true))
        assertEquals("a phone that reports charging as negative", 4_100_000, BatteryMath.microAmps(-4_100_000, charging = true))
        assertEquals(-650_000, BatteryMath.microAmps(650_000, charging = false))
        assertEquals("mA", -650_000, BatteryMath.microAmps(-650, charging = false))
        assertNull(BatteryMath.microAmps(Int.MIN_VALUE, charging = false))
        assertNull(BatteryMath.microAmps(0, charging = true))
    }

    @Test fun measuredWatts() {
        // Fast charging: 14.8 A into the cell at 4.4 V.
        val w = BatteryMath.watts(14_800_000, 4_400)!!
        assertEquals(65.12, w, 0.01)
        assertEquals("65W", BatteryMath.wattsText(w))
        assertEquals("7.5W", BatteryMath.wattsText(7.46))
        assertNull(BatteryMath.watts(null, 4_000))
        assertEquals("+3,100 mA", BatteryMath.milliAmpsText(3_100_000))
        assertEquals("−1,240 mA", BatteryMath.milliAmpsText(-1_240_000))
        assertEquals("4.12 V", BatteryMath.voltsText(4_120))
    }

    @Test fun fahrenheit() {
        assertEquals(98, BatteryMath.fahrenheit(367))
        assertEquals(77, BatteryMath.fahrenheit(250))
    }

    @Test fun healthOnlyFromRealNumbers() {
        // 3,680 mAh in it at 80%: it holds 4,600 of a 5,000 mAh design.
        assertEquals(92, BatteryMath.healthPercent(3_680_000, 80, 5000.0))
        assertNull("no design capacity", BatteryMath.healthPercent(3_680_000, 80, null))
        assertNull("too little charge to scale from", BatteryMath.healthPercent(500_000, 10, 5000.0))
        assertNull("nonsense counter (an emulator's)", BatteryMath.healthPercent(10_000, 50, 5000.0))
        assertEquals(4600, BatteryMath.fullMah(3_680_000, 80))
    }

    @Test fun durations() {
        assertEquals("3 h 05 m", BatteryMath.duration(185 * 60_000L))
        assertEquals("45 m", BatteryMath.duration(45 * 60_000L))
        assertEquals("under 1%", BatteryMath.drainText(0.2))
        assertEquals("12%", BatteryMath.drainText(11.6))
    }
}
