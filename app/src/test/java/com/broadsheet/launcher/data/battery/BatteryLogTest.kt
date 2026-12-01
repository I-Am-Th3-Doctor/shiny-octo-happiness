package com.broadsheet.launcher.data.battery

import com.broadsheet.launcher.data.battery.BatteryLog.HOUR
import com.broadsheet.launcher.data.battery.BatteryLog.MINUTE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BatteryLogTest {

    private val t0 = 1_800_000_000_000L

    @Test fun aReadingIsKeptWhenSomethingChangesOrNowAndThenWhileSteady() {
        var pts = BatteryLog.append(emptyList(), LevelPoint(t0, 80, false))!!
        assertNull("same charge a minute later", BatteryLog.append(pts, LevelPoint(t0 + MINUTE, 80, false)))
        pts = BatteryLog.append(pts, LevelPoint(t0 + 2 * MINUTE, 79, false))!!
        pts = BatteryLog.append(pts, LevelPoint(t0 + 3 * MINUTE, 79, true))!!
        assertEquals(3, pts.size)
        pts = BatteryLog.append(pts, LevelPoint(t0 + 3 * MINUTE + BatteryLog.STEADY, 79, true))!!
        assertEquals("steady, but a quarter hour on", 4, pts.size)
        assertNull("out of order", BatteryLog.append(pts, LevelPoint(t0, 50, false)))
        // Two days are kept.
        val later = BatteryLog.append(pts, LevelPoint(t0 + 3 * BatteryLog.DAY, 60, false))!!
        assertEquals(listOf(60), later.map { it.level })
    }

    @Test fun theChargeBetweenReadingsAndTheWindow() {
        val pts = listOf(LevelPoint(t0, 100, false), LevelPoint(t0 + 10 * HOUR, 50, false))
        assertEquals(75.0, BatteryLog.levelAt(pts, t0 + 5 * HOUR)!!, 0.001)
        assertNull(BatteryLog.levelAt(pts, t0 - 1))
        val now = t0 + 40 * HOUR
        // The reading before the window comes too, so the line starts at its edge.
        assertEquals(listOf(50), BatteryLog.window(pts, now).map { it.level })
        assertEquals(2, BatteryLog.window(pts, t0 + 20 * HOUR).size)
    }

    @Test fun chargingSessionsAndTheLastFullCharge() {
        val pts = listOf(
            LevelPoint(t0, 30, false),
            LevelPoint(t0 + HOUR, 31, true),
            LevelPoint(t0 + 2 * HOUR, 100, true),
            LevelPoint(t0 + 3 * HOUR, 100, false),
            LevelPoint(t0 + 5 * HOUR, 80, false),
            LevelPoint(t0 + 6 * HOUR, 81, true),
        )
        val now = t0 + 7 * HOUR
        assertEquals(listOf(Span(t0 + HOUR, t0 + 3 * HOUR), Span(t0 + 6 * HOUR, now)), BatteryLog.chargingSessions(pts, now))
        assertEquals("off the charger after 100%", t0 + 3 * HOUR, BatteryLog.lastFullCharge(pts))
        assertNull(BatteryLog.lastFullCharge(pts.take(2)))
        assertEquals("still on it at 100%", t0 + 2 * HOUR, BatteryLog.lastFullCharge(pts.take(3)))
    }

    @Test fun screenOnTime() {
        val ev = listOf(ScreenEvent(t0, true), ScreenEvent(t0 + HOUR, false), ScreenEvent(t0 + 3 * HOUR, true))
        val spans = BatteryLog.screenOnSpans(ev, t0 - HOUR, t0 + 4 * HOUR)
        assertEquals(2 * HOUR, BatteryLog.total(spans))
        // On already before the window opens.
        assertEquals(HOUR / 2, BatteryLog.total(BatteryLog.screenOnSpans(ev, t0 + HOUR / 2, t0 + 2 * HOUR)))
        // The first event inside is an "off": it was on from the start.
        assertEquals(HOUR, BatteryLog.total(BatteryLog.screenOnSpans(listOf(ScreenEvent(t0 + HOUR, false)), t0, t0 + 2 * HOUR)))
        val off = BatteryLog.complement(spans, Span(t0 - HOUR, t0 + 4 * HOUR))
        assertEquals(3 * HOUR, BatteryLog.total(off))
    }

    @Test fun drainCountsFallsOffTheChargerOnly() {
        val pts = listOf(
            LevelPoint(t0, 100, false),
            LevelPoint(t0 + 2 * HOUR, 80, false),
            LevelPoint(t0 + 3 * HOUR, 80, true),
            LevelPoint(t0 + 4 * HOUR, 95, true),
            LevelPoint(t0 + 5 * HOUR, 95, false),
            LevelPoint(t0 + 6 * HOUR, 85, false),
        )
        assertEquals(30.0, BatteryLog.drainDuring(pts, listOf(Span(t0, t0 + 6 * HOUR))), 0.001)
        assertEquals("half of the first fall", 10.0, BatteryLog.drainDuring(pts, listOf(Span(t0, t0 + HOUR))), 0.001)
        assertEquals("charging adds nothing", 0.0, BatteryLog.drainDuring(pts, listOf(Span(t0 + 3 * HOUR, t0 + 4 * HOUR))), 0.001)
    }

    @Test fun theHeaviestAppsWhileOnScreen() {
        val pts = listOf(LevelPoint(t0, 100, false), LevelPoint(t0 + 10 * HOUR, 0, false)) // 10% an hour
        val moves = listOf(
            Triple(t0 + HOUR, "video", true), Triple(t0 + 3 * HOUR, "video", false),
            Triple(t0 + 4 * HOUR, "mail", true), Triple(t0 + 4 * HOUR + 30 * MINUTE, "mail", false),
            Triple(t0 + 5 * HOUR, "blink", true), Triple(t0 + 5 * HOUR + 10_000, "blink", false),
            Triple(t0 + 9 * HOUR, "maps", true),
        )
        val per = BatteryLog.foregroundSpans(moves, t0, t0 + 10 * HOUR)
        assertEquals(HOUR, BatteryLog.total(per.getValue("maps")))
        val top = BatteryLog.topDrain(pts, per)
        assertEquals(listOf("video", "maps", "mail"), top.map { it.packageName })
        assertEquals(20.0, top[0].drained, 0.001)
        assertTrue("under a minute on screen: left out", top.none { it.packageName == "blink" })
        // In front already when the window opens: from its start.
        val already = BatteryLog.foregroundSpans(listOf(Triple(t0 + HOUR, "notes", false)), t0, t0 + 2 * HOUR)
        assertEquals(HOUR, BatteryLog.total(already.getValue("notes")))
    }

    @Test fun theNearestReading() {
        val pts = listOf(LevelPoint(t0, 90, false), LevelPoint(t0 + HOUR, 85, false))
        assertEquals(85, BatteryLog.nearest(pts, t0 + 40 * MINUTE)!!.level)
    }
}

class BatteryEstimateTest {
    private val m = BatteryLog.MINUTE
    @org.junit.Test fun timeLeftFromTheRecentDrain() {
        val now = 10 * BatteryLog.HOUR
        // 80% -> 74% over 2 hours off the charger: 3% an hour, 74% left -> about 24.7 h.
        val pts = listOf(LevelPoint(now - 4 * BatteryLog.HOUR, 50, true), LevelPoint(now - 2 * BatteryLog.HOUR, 80, false),
            LevelPoint(now - BatteryLog.HOUR, 77, false), LevelPoint(now, 74, false))
        val ms = BatteryLog.estimateEmptyMs(pts, now)!!
        org.junit.Assert.assertEquals(74 / 3.0, ms / BatteryLog.HOUR.toDouble(), 0.05)
        // On the charger, or no steady drain: no estimate.
        org.junit.Assert.assertNull(BatteryLog.estimateEmptyMs(pts + LevelPoint(now + m, 74, true), now + m))
        org.junit.Assert.assertNull(BatteryLog.estimateEmptyMs(listOf(LevelPoint(now - 10 * m, 74, false), LevelPoint(now, 74, false)), now))
    }
}
