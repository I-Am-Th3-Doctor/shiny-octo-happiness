package com.broadsheet.launcher.living

import com.broadsheet.launcher.data.WeatherRepository
import com.broadsheet.launcher.data.weather.LivingScene
import com.broadsheet.launcher.data.weather.Moon
import com.broadsheet.launcher.data.weather.Sun
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import kotlin.math.cos

class LivingSceneTest {
    private fun t(s: String) = Instant.parse(s).toEpochMilli()
    private val tacoma = 47.25 to -122.44

    @Test fun theSunIsWhereTheAlmanacSays() {
        // Seattle, winter solstice 2026: solar noon ~12:12 PST at ~19.0°; sunrise 07:55 PST (-0.8°).
        assertEquals(19.0, Sun.position(t("2026-12-21T20:12:00Z"), 47.61, -122.33).first, 0.6)
        assertEquals(-0.8, Sun.position(t("2026-12-21T15:55:00Z"), 47.61, -122.33).first, 1.0)
        // Morning sun in the southeast, afternoon in the southwest.
        assertTrue(Sun.position(t("2026-12-21T17:30:00Z"), 47.61, -122.33).second in 120.0..180.0)
        assertTrue(Sun.position(t("2026-12-21T22:30:00Z"), 47.61, -122.33).second in 180.0..240.0)
    }

    private fun scene(code: Int, at: String, place: Pair<Double, Double> = tacoma) =
        LivingScene.of(code, place.first, place.second, t(at))

    @Test fun clearAfternoonSunUpAndWestCleanSky() {
        val s = scene(0, "2026-06-15T22:00:00Z")   // 3 PM PDT
        assertTrue(s.sunVisible); assertFalse(s.moonVisible)
        assertTrue("afternoon: right of centre", s.sunX > 0.5)
        assertTrue("high", s.sunY < LivingScene.HORIZON_Y - 0.15)
        assertEquals(0.0, s.cover, 0.0); assertEquals(0, s.rain)
    }

    @Test fun afterSunsetMoonInItsPhaseStarsNoSun() {
        val at = "2026-12-01T03:00:00Z"   // 7 PM PST
        val s = scene(0, at)
        assertEquals(0.0, s.daylight, 1e-9)
        assertFalse(s.sunVisible)
        assertTrue(s.moonVisible); assertTrue(s.starsVisible)
        assertEquals(Moon.elongation(LivingScene.step(t(at))), s.moonElongation, 1e-9)
    }

    @Test fun dawnLowSunInTheEast() {
        // Tacoma sunrise 2026-12-01 ~07:40 PST; 25 minutes later the sun is just clearing the hills.
        val s = scene(0, "2026-12-01T16:05:00Z")
        assertTrue("between night and day", s.daylight in 0.5..1.0)
        assertTrue(s.sunVisible)
        assertTrue("near the horizon", s.sunY > LivingScene.HORIZON_Y - 0.09)
        assertTrue("east (left)", s.sunX < 0.3)
    }

    @Test fun overcastNoSunDiscRainMatchesTheTile() {
        val o = scene(3, "2026-06-15T22:00:00Z")
        assertFalse(o.sunVisible); assertTrue(o.cover >= 0.9)
        val r = scene(63, "2026-06-15T22:00:00Z")
        assertEquals(2, r.rain)
        assertEquals("Rain", WeatherRepository.words(63))        // the tile's word at the same time
        assertTrue(scene(65, "2026-06-15T22:00:00Z").rain > r.rain)
        assertTrue(scene(73, "2026-06-15T22:00:00Z").snow > 0)
        assertTrue(scene(45, "2026-06-15T22:00:00Z").fog)
    }

    @Test fun followsTheLocation() {
        val at = "2026-06-15T16:00:00Z"   // 9 AM in Tacoma, 1 AM in Tokyo
        val tac = scene(0, at)
        val renton = scene(0, at, 47.48 to -122.21)
        val tokyo = scene(0, at, 35.68 to 139.69)
        assertTrue(tac.sunVisible && renton.sunVisible)
        assertTrue("Renton's sun is its own", tac.sunX != renton.sunX || tac.sunY != renton.sunY)
        assertTrue("night in Tokyo then", tokyo.daylight < 0.1)
    }

    @Test fun moonDiscLitShareMatchesItsPhase() {
        for (e in listOf(30.0, 90.0, 140.0, 180.0, 230.0, 270.0, 330.0)) {
            var lit = 0; var all = 0
            for (i in -100..100) for (j in -100..100) {
                val dx = i / 100.0; val dy = j / 100.0
                if (dx * dx + dy * dy > 1) continue
                all++; if (LivingScene.moonLit(dx, dy, e)) lit++
            }
            assertEquals("elongation $e", (1 - cos(Math.toRadians(e))) / 2, lit.toDouble() / all, 0.03)
        }
    }

    @Test fun changesOnlyOnTheQuarterHour() {
        val a = LivingScene.of(0, 47.25, -122.44, t("2026-06-15T22:01:00Z"))
        val b = LivingScene.of(0, 47.25, -122.44, t("2026-06-15T22:14:00Z"))
        assertEquals(a, b)
        assertTrue(a != LivingScene.of(0, 47.25, -122.44, t("2026-06-15T22:16:00Z")))
    }
}

class LivingSkyTopTest {
    @org.junit.Test fun sunAndMoonStayInTheSliceTheTileShows() {
        for ((w, h) in listOf(1140 to 440, 1440 to 280)) {     // folded tile ~2.6:1, unfolded ~5:1
            val (top, span) = LivingScene.window(w, h)
            org.junit.Assert.assertTrue("horizon inside", LivingScene.HORIZON_Y in top..(top + span))
            org.junit.Assert.assertTrue("a good share of sky", (LivingScene.HORIZON_Y - top) / span >= 0.34)
            val view = LivingScene.window(w, h)
            val noon = LivingScene.of(0, 47.25, -122.44, java.time.Instant.parse("2026-06-15T20:00:00Z").toEpochMilli(), view = view)
            val sunR = LivingScene.SUN_R * noon.discScale
            org.junit.Assert.assertTrue("whole sun inside ($w x $h)", noon.sunY - sunR >= top && noon.sunY <= LivingScene.HORIZON_Y)
            val night = LivingScene.of(0, 47.25, -122.44, java.time.Instant.parse("2026-12-01T09:00:00Z").toEpochMilli(),
                sunrises = listOf(java.time.Instant.parse("2026-12-01T15:40:00Z").toEpochMilli()),
                sunsets = listOf(java.time.Instant.parse("2026-12-01T00:20:00Z").toEpochMilli()), view = view)
            val moonR = LivingScene.MOON_R * night.discScale
            org.junit.Assert.assertTrue("whole moon inside ($w x $h)", night.moonY - moonR >= top && night.moonY + moonR <= LivingScene.HORIZON_Y)
        }
        // A 3:2 tile shows the whole scene.
        org.junit.Assert.assertEquals(0.0 to 1.0, LivingScene.window(900, 600).let { (a, b) -> Math.round(a * 100) / 100.0 to b })
    }
}
