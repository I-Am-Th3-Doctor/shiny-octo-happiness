package io.github.iamth3doctor.searchlight.widgets

import io.github.iamth3doctor.searchlight.weather.HourPoint
import io.github.iamth3doctor.searchlight.weather.SceneModel
import io.github.iamth3doctor.searchlight.weather.WeatherData
import io.github.iamth3doctor.searchlight.weather.WeatherDetail
import io.github.iamth3doctor.searchlight.widgets.FloatingCondition.Kind
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/** The Weather widget's 2x2: one visual for the weather now, by the weather screen's rules. */
class FloatingConditionTest {

    private val tacoma = ZoneId.of("America/Los_Angeles")
    private fun at(h: Int) = ZonedDateTime.of(2026, 12, 7, h, 0, 0, 0, tacoma).toInstant().toEpochMilli()
    private val night = at(5)
    private val noon = at(12)

    private fun kind(code: Int, now: Long, precipMm: Double = 0.0, prob: Int = 10, tempC: Double = 7.8, cover: Int = 70): Kind {
        val hour = now - now % 3_600_000
        val hours = (0..2).map { HourPoint(hour + it * 3_600_000L, tempC, code, false, cloudPct = cover, precipMm = precipMm, precipProb = prob) }
        val detail = WeatherDetail(-28800, tempC, 90, 6.0, 1015.0, 16000.0, 4.0, 180.0, 0.0, hours, emptyList(), null, cloudPct = cover, precipMm = precipMm)
        val data = WeatherData("Tacoma", 47.25, -122.44, tempC, code, false, 9.0, 4.0, now, detail)
        return FloatingCondition.of(SceneModel.at(data, now, live = true))
    }

    @Test fun oneVisualForTheConditionNow() {
        assertEquals("sunny: the sun", Kind.SUN, kind(0, noon))
        assertEquals("clear night: the moon", Kind.MOON, kind(0, night))
        assertEquals("cloudy: one big cloud", Kind.CLOUD, kind(3, noon))
        assertEquals("cloudy at night: the cloud, with the moon", Kind.CLOUDY_MOON, kind(3, night))
        assertEquals(Kind.PARTLY_SUN, kind(2, noon))
        assertEquals(Kind.PARTLY_MOON, kind(2, night))
        assertEquals("rain: the rain cloud", Kind.RAIN, kind(61, noon, precipMm = 0.8))
        assertEquals(Kind.SNOW, kind(73, noon, precipMm = 0.5, tempC = -1.0))
        assertEquals(Kind.STORM, kind(95, noon, precipMm = 2.0))
        assertEquals(Kind.FOG, kind(45, noon))
    }

    @Test fun rainOnlyWhenItIsFalling() {
        // A rain or drizzle code with nothing measured and a low chance: just the cloud.
        for (code in listOf(51, 61, 80)) assertEquals("code $code", Kind.CLOUD, kind(code, noon))
        assertEquals("a likely chance is rain", Kind.RAIN, kind(63, noon, prob = 70))
    }

    @Test fun tonightsOvercastShowsTheMoonBesideTheCloud() {
        // Code 3 at about 70% cover after sunset: the big cloud, with the moon beside it.
        assertEquals(Kind.CLOUDY_MOON, kind(3, at(20), cover = 70))
        // The others as before.
        assertEquals("clear night: the moon alone", Kind.MOON, kind(0, at(20)))
        assertEquals("partly cloudy night: moon and the smaller cloud", Kind.PARTLY_MOON, kind(2, at(20)))
        assertEquals("overcast day: the cloud alone", Kind.CLOUD, kind(3, noon))
        // No moon with rain, snow, thunder or fog at night.
        assertEquals(Kind.RAIN, kind(61, at(20), precipMm = 0.8))
        assertEquals(Kind.SNOW, kind(73, at(20), precipMm = 0.5, tempC = -1.0))
        assertEquals(Kind.STORM, kind(95, at(20), precipMm = 2.0))
        assertEquals(Kind.FOG, kind(45, at(20)))
    }

    @Test fun overcastIsTheDeckCloudyIsTheCloud() {
        // Renton, Mon 7 Dec 2026: code 3, 100% cover. The deck by day, and at night with no moon.
        assertEquals(Kind.OVERCAST, kind(3, noon, cover = 100))
        assertEquals("a solid deck hides the moon", Kind.OVERCAST, kind(3, at(20), cover = 100))
        assertEquals("from 90% up", Kind.OVERCAST, kind(3, noon, cover = 90))
        // Code 3 at about 70%: the big cloud by day; at night with the moon beside it.
        assertEquals(Kind.CLOUD, kind(3, noon, cover = 70))
        assertEquals(Kind.CLOUD, kind(3, noon, cover = 89))
        assertEquals(Kind.CLOUDY_MOON, kind(3, at(20), cover = 70))
        // Partly cloudy and clear: unchanged, whatever the cover.
        assertEquals(Kind.PARTLY_SUN, kind(2, noon, cover = 100))
        assertEquals(Kind.PARTLY_MOON, kind(2, at(20), cover = 100))
        assertEquals(Kind.SUN, kind(0, noon, cover = 0))
        assertEquals(Kind.MOON, kind(0, at(20), cover = 0))
        // Rain, snow, thunder and fog under a full sky: unchanged.
        assertEquals(Kind.RAIN, kind(61, noon, precipMm = 0.8, cover = 100))
        assertEquals(Kind.SNOW, kind(73, at(20), precipMm = 0.5, tempC = -1.0, cover = 100))
        assertEquals(Kind.STORM, kind(95, noon, precipMm = 2.0, cover = 100))
        assertEquals(Kind.FOG, kind(45, at(20), cover = 100))
    }
}
