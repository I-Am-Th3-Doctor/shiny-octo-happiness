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
        assertEquals(ActionType.TOP_SIX, g[Gesture.TRIPLE_TAP]!!.type)
        Gesture.entries.filter { it != Gesture.SWIPE_UP && it != Gesture.DOUBLE_TAP && it != Gesture.TRIPLE_TAP }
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

    /** The layout a v1 install saved: 4 columns, 9 rows, no app tiles, triple tap unassigned. */
    private fun v1State(): LauncherState {
        fun t(id: String, type: TileType, c: Int, r: Int, w: Int, h: Int) = Tile(id, type, c, r, w, h)
        val v1 = Page(listOf(
            t("a", TileType.CLOCK, 0, 0, 4, 2), t("b", TileType.CALENDAR, 0, 2, 2, 2), t("c", TileType.WEATHER, 2, 2, 2, 2),
            t("d", TileType.QUOTE, 0, 4, 4, 1), t("e", TileType.BATTERY, 0, 5, 2, 1), t("f", TileType.SIGNAL, 2, 5, 2, 1),
            t("g", TileType.MUSIC, 0, 6, 2, 1), t("h", TileType.STORAGE, 2, 6, 2, 1), t("i", TileType.PICTURE, 0, 7, 4, 2),
        ))
        val base = LauncherState()
        val gestures = base.settings.gestures + (Gesture.TRIPLE_TAP to com.broadsheet.launcher.data.GestureAction(ActionType.NONE))
        return base.copy(version = 1, pages = listOf(v1), defaultAppsPlaced = true,
            settings = base.settings.copy(columns = 4, rows = 9, gestures = gestures))
    }

    @Test fun upgradeFromV1KeepsTheLookAndMakesRoomForApps() {
        val up = com.broadsheet.launcher.data.Migrations.upgrade(v1State())
        assertEquals(6, up.settings.columns); assertEquals(11, up.settings.rows)
        assertEquals(defaultPage().tiles.map { listOf(it.type, it.col, it.row, it.w, it.h) },
            up.pages[0].tiles.map { listOf(it.type, it.col, it.row, it.w, it.h) })
        assertEquals(ActionType.TOP_SIX, up.settings.gestures[Gesture.TRIPLE_TAP]!!.type)
        assertFalse(up.defaultAppsPlaced)  // the six tiles get placed once the app list is known
        assertEquals(com.broadsheet.launcher.data.CURRENT_VERSION, up.version)
    }

    @Test fun upgradeKeepsAnExistingTripleTapChoice() {
        val v1 = v1State().let { it.copy(settings = it.settings.copy(gestures = it.settings.gestures + (Gesture.TRIPLE_TAP to com.broadsheet.launcher.data.GestureAction(ActionType.CALENDAR)))) }
        assertEquals(ActionType.CALENDAR, com.broadsheet.launcher.data.Migrations.upgrade(v1).settings.gestures[Gesture.TRIPLE_TAP]!!.type)
    }

    @Test fun v1BackupJsonUpgradesOnLoad() {
        val json = BroadsheetJson.encodeToString(LauncherState.serializer(), v1State())
        val decoded = BroadsheetJson.decodeFromString(LauncherState.serializer(), json)
        assertEquals(1, decoded.version)
        assertEquals(6, com.broadsheet.launcher.data.Migrations.upgrade(decoded).settings.columns)
    }

    @Test fun placeFillsTheFootIn3x2() {
        val s = LauncherState()
        val picked = com.broadsheet.launcher.data.AppRole.entries.associateWith { "pkg.${it.name}/A#0" }
        val placed = com.broadsheet.launcher.data.DefaultApps.place(s, picked)
        val apps = placed.pages[0].tiles.filter { it.type == TileType.APP }.sortedWith(compareBy({ it.row }, { it.col }))
        assertEquals(listOf(0 to 9, 2 to 9, 4 to 9, 0 to 10, 2 to 10, 4 to 10), apps.map { it.col to it.row })
        for (t in placed.pages[0].tiles) assertTrue(Grid.fits(t, placed.pages[0].tiles, 6, 11))
        assertEquals(com.broadsheet.launcher.data.AppRole.entries, placed.topSix.map { it?.role })
        assertEquals((0..5).toList(), placed.pages[0].tiles.filter { it.type == TileType.APP }.sortedWith(compareBy({ it.row }, { it.col })).map { it.slot })
        assertTrue(placed.defaultAppsPlaced)
        // A role the phone doesn't have leaves its cell empty.
        val partial = com.broadsheet.launcher.data.DefaultApps.place(s, picked - com.broadsheet.launcher.data.AppRole.PHOTOS)
        assertEquals(5, partial.topSix.filterNotNull().size)
        assertEquals(null, partial.topSix[com.broadsheet.launcher.data.AppRole.PHOTOS.ordinal])
    }

    @Test fun upgradeFromV2BindsTheSixTilesToSlots() {
        val picked = com.broadsheet.launcher.data.AppRole.entries.associateWith { "pkg.${it.name}/A#0" }
        val v2 = com.broadsheet.launcher.data.DefaultApps.place(LauncherState(), picked).let { s ->
            s.copy(version = 2, topSix = s.topSix.filterNotNull(),
                pages = s.pages.map { pg -> pg.copy(tiles = pg.tiles.map { it.copy(slot = null) }) })
        }
        val up = com.broadsheet.launcher.data.Migrations.upgrade(v2)
        assertEquals(3, up.version)
        assertEquals(6, up.topSix.size)
        val apps = up.pages[0].tiles.filter { it.type == TileType.APP }
        assertEquals(apps.map { it.role!!.ordinal }, apps.map { it.slot })
    }

    @Test fun defaultPageHasClockOnTop() {
        assertEquals(TileType.CLOCK, defaultPage().tiles.first { it.row == 0 && it.col == 0 }.type)
    }
}
