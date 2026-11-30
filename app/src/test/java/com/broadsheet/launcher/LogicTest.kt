package com.broadsheet.launcher

import com.broadsheet.launcher.data.ActionType
import com.broadsheet.launcher.data.Gesture
import com.broadsheet.launcher.data.Grid
import com.broadsheet.launcher.data.LauncherState
import com.broadsheet.launcher.data.Page
import com.broadsheet.launcher.data.Quotes
import com.broadsheet.launcher.data.Tile
import com.broadsheet.launcher.data.TileType
import com.broadsheet.launcher.data.WeatherCache
import com.broadsheet.launcher.data.WeatherRepository
import com.broadsheet.launcher.data.WeekStart
import com.broadsheet.launcher.data.defaultPage
import com.broadsheet.launcher.data.BroadsheetJson
import com.broadsheet.launcher.ui.NBSP
import com.broadsheet.launcher.ui.reflow
import com.broadsheet.launcher.ui.tiles.monthWeeks
import com.broadsheet.launcher.ui.tiles.timeString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class LogicTest {
    @Test fun defaultLayoutFitsGrid() {
        val s = LauncherState()
        val page = s.pages.single()
        for (t in page.tiles) assertTrue("$t", Grid.fits(t, page.tiles, s.settings.columns, s.settings.rows))
        assertEquals(TileType.entries.size - 2, page.tiles.size) // all but search bar and app tiles
    }

    @Test fun defaultGestures() {
        val g = LauncherState().settings.gestures
        assertEquals(ActionType.DRAWER, g[Gesture.SWIPE_UP]!!.type)
        assertEquals(ActionType.LOCK, g[Gesture.DOUBLE_TAP]!!.type)
        Gesture.entries.filter { it != Gesture.SWIPE_UP && it != Gesture.DOUBLE_TAP }
            .forEach { assertEquals(ActionType.NONE, g[it]!!.type) }
    }

    @Test fun stateRoundTripsThroughJson() {
        val s = LauncherState().let { it.copy(settings = it.settings.copy(columns = 5)) }
        val back = BroadsheetJson.decodeFromString(LauncherState.serializer(), BroadsheetJson.encodeToString(LauncherState.serializer(), s))
        assertEquals(s, back)
    }

    @Test fun overlapAndBounds() {
        val a = Tile("a", TileType.APP, 0, 0, 2, 2)
        val b = Tile("b", TileType.APP, 1, 1, 1, 1)
        assertFalse(Grid.fits(b, listOf(a), 4, 4))
        assertTrue(Grid.fits(b.copy(col = 2), listOf(a), 4, 4))
        assertFalse(Grid.fits(b.copy(col = 4), listOf(a), 4, 4))
        assertEquals(2 to 0, Grid.findSpot(2, 2, Page(listOf(a)), 4, 4))
        assertEquals(0 to 0, Grid.findSpot(5, 1, Page(), 4, 4)) // clamped to grid width
        assertNull(Grid.findSpot(1, 1, Page(listOf(Tile("full", TileType.APP, 0, 0, 4, 4))), 4, 4))
    }

    @Test fun reflowKeepsEveryTile() {
        val s = LauncherState()
        val small = reflow(s, 3, 6)
        assertEquals(s.pages.sumOf { it.tiles.size }, small.pages.sumOf { it.tiles.size })
        for (pg in small.pages) for (t in pg.tiles) assertTrue("$t", Grid.fits(t, pg.tiles, 3, 6))
    }

    @Test fun monthGridStartsOnChosenDay() {
        val d = LocalDate.of(2026, 11, 30) // November 2026 begins on a Sunday
        val sun = monthWeeks(d, WeekStart.SUNDAY)
        assertEquals(1, sun[0][0]!!.dayOfMonth)
        val mon = monthWeeks(d, WeekStart.MONDAY)
        assertNull(mon[0][5]); assertEquals(1, mon[0][6]!!.dayOfMonth)
        val sat = monthWeeks(d, WeekStart.SATURDAY)
        assertEquals(1, sat[0][1]!!.dayOfMonth)
        for (wk in sun + mon + sat) assertEquals(7, wk.size)
        val all = mon.flatten().filterNotNull()
        assertEquals(30, all.size)
        assertEquals(DayOfWeek.MONDAY, mon.flatten().filterNotNull().first { mon.flatten().indexOf(it) % 7 == 0 }.dayOfWeek)
    }

    @Test fun timeAndAmPmNeverSplit() {
        val ms = ZonedDateTime.of(2026, 11, 30, 21, 41, 0, 0, ZoneId.systemDefault()).toInstant().toEpochMilli()
        assertEquals("9:41${NBSP}PM", timeString(ms, false))
        assertEquals("21:41", timeString(ms, true))
        assertFalse(timeString(ms, false).contains(' '))
    }

    @Test fun nightBetweenSunsetAndSunrise() {
        val day = 24 * 3600_000L
        val sunrise = 7 * 3600_000L; val sunset = 17 * 3600_000L
        val w = WeatherCache(10.0, 0, "X", 0.0, 0.0, 0,
            sunrises = listOf(sunrise, sunrise + day), sunsets = listOf(sunset, sunset + day))
        assertEquals(true, WeatherRepository.isNight(w, 3 * 3600_000L))       // before first sunrise
        assertEquals(false, WeatherRepository.isNight(w, 12 * 3600_000L))     // midday
        assertEquals(true, WeatherRepository.isNight(w, 22 * 3600_000L))      // evening
        assertEquals(false, WeatherRepository.isNight(w, day + 8 * 3600_000L))
        assertNull(WeatherRepository.isNight(null))
    }

    @Test fun quoteChangesDaily() {
        val a = Quotes.forToday(0, LocalDate.of(2026, 1, 1))
        val b = Quotes.forToday(0, LocalDate.of(2026, 1, 2))
        assertNotNull(a); assertTrue(a != b)
        assertTrue(Quotes.forToday(1, LocalDate.of(2026, 1, 1)) != a)
    }

    @Test fun defaultPageHasClockOnTop() {
        assertEquals(TileType.CLOCK, defaultPage().tiles.first { it.row == 0 && it.col == 0 }.type)
    }
}
