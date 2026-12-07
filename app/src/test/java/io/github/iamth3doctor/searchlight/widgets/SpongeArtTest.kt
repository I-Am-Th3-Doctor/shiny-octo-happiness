package io.github.iamth3doctor.searchlight.widgets

import io.github.iamth3doctor.searchlight.weather.HourPoint
import io.github.iamth3doctor.searchlight.weather.SceneModel
import io.github.iamth3doctor.searchlight.weather.WeatherData
import io.github.iamth3doctor.searchlight.weather.WeatherDetail
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.ZonedDateTime
import java.time.ZoneId

class SpongeArtTest {

    private val tacoma = ZoneId.of("America/Los_Angeles")
    private fun at(h: Int, m: Int = 0) = ZonedDateTime.of(2026, 12, 7, h, m, 0, 0, tacoma).toInstant().toEpochMilli()
    /** Before sunrise (about 7:45 there in December). */
    private val beforeSunrise = at(6, 30)
    private val noon = at(12)

    /** Tacoma at [now]: [code], [precipMm] falling now and a [prob]% chance this hour. */
    private fun tacoma(code: Int, now: Long, precipMm: Double = 0.0, prob: Int = 10, tempC: Double = 7.8): WeatherData {
        val hour = now - now % 3_600_000
        val hours = (0..2).map { HourPoint(hour + it * 3_600_000L, tempC, code, false, cloudPct = 95, precipMm = precipMm, precipProb = prob) }
        val detail = WeatherDetail(-28800, tempC, 90, 6.0, 1015.0, 16000.0, 4.0, 180.0, 0.0, hours, emptyList(), null, cloudPct = 95, precipMm = precipMm)
        return WeatherData("Tacoma", 47.25, -122.44, tempC, code, false, 9.0, 4.0, now, detail)
    }

    @Test fun rightNowInTacomaCloudy46NoRainBeforeSunriseIsTheMoonWithAVioletCloud() {
        // 46°F, cloudy, nothing falling, before sunrise: no drops, the moon and the violet cloud.
        assertEquals("cloudy_night", SpongeArt.of(tacoma(3, beforeSunrise), beforeSunrise))
        // The same with a drizzle or rain code but nothing measured and a low chance: still no drops.
        for (code in listOf(51, 53, 61, 80)) assertEquals("code $code", "cloudy_night", SpongeArt.of(tacoma(code, beforeSunrise), beforeSunrise))
        // By day the same sky is the white cloud.
        assertEquals("cloudy_day", SpongeArt.of(tacoma(3, noon), noon))
    }

    @Test fun dropsOnlyWhenRainIsReportedAndTheRainCloudIsWhiteDayOrNight() {
        assertEquals("rain", SpongeArt.of(tacoma(61, beforeSunrise, precipMm = 0.6), beforeSunrise))
        assertEquals("rain", SpongeArt.of(tacoma(61, noon, precipMm = 0.6), noon))
        assertEquals("a likely chance is rain too", "rain", SpongeArt.of(tacoma(63, noon, prob = 70), noon))
        assertEquals("snow", SpongeArt.of(tacoma(73, beforeSunrise, precipMm = 0.4, tempC = -1.0), beforeSunrise))
        assertEquals("a snow code with nothing falling is cloud", "cloudy_day", SpongeArt.of(tacoma(73, noon, tempC = -1.0), noon))
    }

    @Test fun eachConditionItsOwnPicture() {
        val cloud = SceneModel.Sky.CLOUD
        assertEquals("clear_day", SpongeArt.name(0, SceneModel.Sky.SUN, false, true))
        assertEquals("clear_night", SpongeArt.name(0, SceneModel.Sky.SUN, false, false))
        assertEquals("partly_day", SpongeArt.name(1, SceneModel.Sky.SUN, false, true))
        assertEquals("partly_day", SpongeArt.name(2, cloud, false, true))
        assertEquals("partly_night", SpongeArt.name(2, cloud, false, false))
        assertEquals("cloudy_day", SpongeArt.name(3, cloud, false, true))
        assertEquals("cloudy_night", SpongeArt.name(3, cloud, false, false))
        assertEquals("fog", SpongeArt.name(45, cloud, false, false))
        assertEquals("thunder", SpongeArt.name(95, SceneModel.Sky.RAIN, true, false))
        for (code in 0..99) for (sky in SceneModel.Sky.entries) for (t in listOf(true, false)) for (day in listOf(true, false)) {
            assertTrue("$code $sky $t $day", SpongeArt.name(code, sky, t, day) in SpongeArt.ALL)
        }
    }

    @Test fun theVioletCloudOnlyEverWithTheMoon() {
        // The night pictures with a cloud are the moon-and-cloud ones; rain, snow, thunder and fog are the same white cloud day or night.
        for (code in listOf(45, 61, 73, 95)) for (sky in SceneModel.Sky.entries) {
            val name = SpongeArt.name(code, sky, code == 95, false)
            assertTrue("$code $sky: $name", name in listOf("rain", "snow", "thunder", "fog", "cloudy_night", "partly_night", "clear_night"))
        }
    }

    @Test fun everyPictureIsBundled() {
        val dir = listOf(File("src/main/res/drawable-nodpi"), File("app/src/main/res/drawable-nodpi")).first { it.isDirectory }
        for (n in SpongeArt.ALL) assertTrue(n, File(dir, "sponge_$n.webp").isFile)
        assertEquals(SpongeArt.ALL.size, SpongeArt.ALL.toSet().size)
        val bundled = dir.listFiles()!!.map { it.name }.filter { it.startsWith("sponge_") }.map { it.removePrefix("sponge_").removeSuffix(".webp") }.toSet()
        assertEquals("no stray pictures", SpongeArt.ALL.toSet(), bundled)
    }
}
