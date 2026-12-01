package com.broadsheet.launcher.detail

import androidx.test.core.app.ApplicationProvider
import com.broadsheet.launcher.BroadsheetApp
import com.broadsheet.launcher.data.LauncherState
import com.broadsheet.launcher.data.SavedLocation
import com.broadsheet.launcher.data.weather.ConditionArt
import com.broadsheet.launcher.data.weather.Moon
import com.broadsheet.launcher.data.weather.NwsAlerts
import com.broadsheet.launcher.data.weather.OpenMeteo
import com.broadsheet.launcher.data.weather.Precip
import com.broadsheet.launcher.data.weather.WeatherText
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WeatherDataTest {
    private val now = System.currentTimeMillis()
    private val hour = FakeWeather.HOUR
    private val label = { t: Long -> "H" + ((t - now) / hour) }

    @Test fun rainLineNamesTheSoonestWetHourWithinSixHours() {
        val f = OpenMeteo.parseForecast(FakeWeather.json(now, rainAtH = 3), "Tacoma", 47.25, -122.44, now)
        val line = WeatherText.rainLine(f, now) { t -> "around-" + ((t - (now - Math.floorMod(now, hour))) / hour) }
        assertEquals("Rain expected around around-3", line)
        // Graph and strip use the same hour: the wet hour is the one with the bar and the 70% line.
        val next24 = Precip.ahead(f, now, 24)
        val wetIdx = next24.indexOfFirst { Precip.wet(it) }
        assertEquals(70, next24[wetIdx].precipProb)
        assertEquals(1.2, next24[wetIdx].precipMm!!, 1e-9)
        assertEquals(ConditionArt.RAIN, ConditionArt.of(next24[wetIdx].code, true, next24[wetIdx].precipMm))
        // Every other hour is dry: no rain art, no bar.
        next24.filterIndexed { i, _ -> i != wetIdx }.forEach { assertFalse(Precip.wet(it)); assertTrue(ConditionArt.of(it.code, true, it.precipMm) != ConditionArt.RAIN) }
    }

    @Test fun noRainLineWhenDryOrRainIsFurtherOff() {
        assertNull(WeatherText.rainLine(OpenMeteo.parseForecast(FakeWeather.json(now, rainAtH = null), "T", 0.0, 0.0, now), now, label))
        assertNull(WeatherText.rainLine(OpenMeteo.parseForecast(FakeWeather.json(now, rainAtH = 9), "T", 0.0, 0.0, now), now, label))
        val nowWet = OpenMeteo.parseForecast(FakeWeather.json(now, rainAtH = 0), "T", 0.0, 0.0, now)
        assertEquals("Raining now", WeatherText.rainLine(nowWet, now, label))
    }

    @Test fun nightShowsTheMoonNeverTheSun() {
        assertEquals(ConditionArt.MOON, ConditionArt.of(0, isDay = false))
        assertEquals(ConditionArt.PARTLY_MOON, ConditionArt.of(2, isDay = false))
        assertEquals(ConditionArt.SUN, ConditionArt.of(0, isDay = true))
        // Dry condition: no rain art even with a high chance of rain later.
        assertEquals(ConditionArt.CLOUD, ConditionArt.of(3, true, 0.0))
    }

    @Test fun theSplitCarriesIntoTheParsedForecast() {
        val f = OpenMeteo.parseForecast(FakeWeather.json(now), "Tacoma", 47.25, -122.44, now)
        // First hours: HRRR (7 °C); after HRRR's run and its 6-hour fade, ECMWF (12 °C).
        assertEquals(7.0, f.hourly.first { it.time > now + 2 * hour }.tempC, 1e-9)
        assertEquals(12.0, f.hourly.first { it.time > now + 50 * hour }.tempC, 1e-9)
        // Across the hand-over the temperature moves smoothly, never jumping more than the fade step.
        val across = f.hourly.filter { it.time in (now + 36 * hour)..(now + 50 * hour) }.map { it.tempC }
        across.zipWithNext().forEach { (a, b) -> assertTrue("step ${b - a}", kotlin.math.abs(b - a) <= (12.0 - 7.0) / 6 + 1e-6) }
        // Days 3+ are ECMWF's.
        assertEquals(14.0, f.daily[4].highC, 1e-9)
    }

    @Test fun alertsInPlainWordsOnlyRealOnes() {
        val a = NwsAlerts.parse(FakeWeather.alerts(now), now)
        assertEquals(1, a.size)
        assertEquals("Wind Advisory", a[0].event)
        assertTrue(NwsAlerts.active(a, now + 7 * hour).isEmpty())
    }

    @Test fun explainers() {
        assertEquals("A light breeze from the southwest.", WeatherText.windExplainer(5.0, 225.0))
        assertEquals("Falling: unsettled weather may be on the way.", WeatherText.pressureExplainer(1016.0, 1013.0))
        assertEquals("Steady: little change on the way.", WeatherText.pressureExplainer(1016.0, 1016.4))
        assertEquals("No sunburn risk now.", WeatherText.uvExplainer(4.0, day = false))
        assertTrue(WeatherText.humidityExplainer(5.8, true).startsWith("Dew point 42°"))
        assertEquals("9 h 40 m", WeatherText.duration((9 * 60 + 40) * 60_000L))
    }

    @Test fun moonPhasesAgreeWithTheAlmanac() {
        // Full moon 2026-11-24 14:53 UTC; new moon 2026-11-09 07:02 UTC.
        assertEquals(Moon.Phase.FULL, Moon.phase(Instant.parse("2026-11-24T14:53:00Z").toEpochMilli()))
        assertEquals(Moon.Phase.NEW, Moon.phase(Instant.parse("2026-11-09T07:02:00Z").toEpochMilli()))
        assertTrue(Moon.illumination(Instant.parse("2026-11-24T14:53:00Z").toEpochMilli()) > 0.99)
    }

    @Test fun oneRefreshFeedsTileAndPageAndAFailureKeepsTheLastData() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<BroadsheetApp>()
        app.store.replaceAll(LauncherState().let { it.copy(settings = it.settings.copy(manualLocation = SavedLocation("Tacoma", 47.25, -122.44))) })
        val urls = mutableListOf<String>()
        app.weather.httpForTest = { url, _ -> urls += url; if ("weather.gov" in url) FakeWeather.alerts(System.currentTimeMillis()) else FakeWeather.json(System.currentTimeMillis()) }
        app.weather.refresh()
        val f = app.weather.forecast.value
        assertNotNull(f)
        assertTrue(urls.any { "models=best_match,gfs_hrrr,ecmwf_ifs" in it && "latitude=47.25" in it })
        // The tile reads the same blended now as the page.
        assertEquals(f!!.temperatureC, app.store.state.value.weather!!.tempC, 1e-9)
        assertEquals(f.code, app.store.state.value.weather!!.code)
        assertEquals("Wind Advisory", f.alerts!!.single().event)
        assertFalse(app.weather.lastRefreshFailed.value)

        // Offline: the last data stays, flagged.
        app.weather.httpForTest = { _, _ -> throw java.io.IOException("offline") }
        app.weather.refresh()
        assertTrue(app.weather.lastRefreshFailed.value)
        assertEquals(f, app.weather.forecast.value)
        app.weather.httpForTest = null
    }
}
