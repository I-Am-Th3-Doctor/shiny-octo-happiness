package com.broadsheet.launcher.detail

import android.content.Intent
import android.os.BatteryManager
import android.provider.Settings
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.broadsheet.launcher.BroadsheetApp
import com.broadsheet.launcher.data.LauncherState
import com.broadsheet.launcher.data.NightMode
import com.broadsheet.launcher.data.SavedLocation
import com.broadsheet.launcher.data.battery.BatteryLog
import com.broadsheet.launcher.data.battery.BatteryReading
import com.broadsheet.launcher.data.battery.BatteryUsage
import com.broadsheet.launcher.data.battery.LevelPoint
import com.broadsheet.launcher.data.battery.ScreenEvent
import com.broadsheet.launcher.data.weather.NwsAlerts
import com.broadsheet.launcher.data.weather.OpenMeteo
import com.broadsheet.launcher.data.weather.WeatherText
import com.broadsheet.launcher.ui.detail.BatteryActivity
import com.broadsheet.launcher.ui.detail.WeatherActivity
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
abstract class DetailPagesTestBase(private val tag: String) {
    @get:Rule val rule = createEmptyComposeRule()
    private val app get() = ApplicationProvider.getApplicationContext<BroadsheetApp>()
    private val now = System.currentTimeMillis()
    private val hour = FakeWeather.HOUR

    @Before fun setUp() {
        val place = SavedLocation("Tacoma", 47.25, -122.44)
        app.store.replaceAll(LauncherState().let { it.copy(settings = it.settings.copy(manualLocation = place, nightMode = NightMode.OFF)) })
        app.weather.httpForTest = { url, _ -> if ("weather.gov" in url) FakeWeather.alerts(System.currentTimeMillis()) else FakeWeather.json(System.currentTimeMillis()) }
    }

    @After fun tearDown() {
        app.weather.httpForTest = null
        BatteryReading.override = null
        BatteryUsage.accessOverride = null
    }

    private fun forecast() = OpenMeteo.parseForecast(FakeWeather.json(now), "Tacoma", 47.25, -122.44, now)
        .let { it.copy(alerts = NwsAlerts.parse(FakeWeather.alerts(now), now)) }

    private fun openWeather(failed: Boolean = false): ActivityScenario<WeatherActivity> {
        val f = forecast()
        app.weather.setForecastForTest(f, failed)
        // Fresh, so opening the page doesn't refetch.
        app.store.update { it.copy(weather = com.broadsheet.launcher.data.WeatherCache(f.temperatureC, f.code, f.place, f.latitude, f.longitude, System.currentTimeMillis())) }
        val sc = ActivityScenario.launch(WeatherActivity::class.java)
        rule.waitForIdle()
        return sc
    }

    @Test fun weatherPageSectionsInOrderAndAgreeWithTheTile() {
        openWeather()
        val f = app.weather.forecast.value!!
        // Now: the same temperature as the tile shows (°F by default).
        rule.onNodeWithText(WeatherText.temp(f.temperatureC, true) + "F").assertExists()
        rule.onNodeWithText("Feels like", substring = true).assertExists()
        rule.onNodeWithText("TACOMA").assertExists()
        listOf("NEXT 48 HOURS", "7 DAYS", "PRECIPITATION, NEXT 24 HOURS", "DETAILS", "ALERTS").forEach {
            rule.onNodeWithText(it).performScrollTo().assertExists()
        }
        rule.onNodeWithText("Rain expected around", substring = true).performScrollTo().assertExists()
        rule.onNodeWithText("WIND ADVISORY").performScrollTo().assertExists()
        rule.onNodeWithText("Secure outdoor objects.").performScrollTo().assertExists()
        rule.onNodeWithText("Couldn't refresh", substring = true).assertDoesNotExist()
        // Details each with a plain explainer.
        rule.onNodeWithText("A gentle breeze from the southwest.").performScrollTo().assertExists()
        rule.onNodeWithText("Dew point", substring = true).performScrollTo().assertExists()
        rule.onNodeWithText("of daylight today", substring = true).performScrollTo().assertExists()
    }

    @Test fun tapADayForItsHours() {
        openWeather()
        rule.onNodeWithContentDescription("Day Today").performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("% chance", substring = true).assertExists()
        rule.onNodeWithText("Light rain").assertExists()   // the +3 h wet hour is in today's (or tomorrow's) list
    }

    @Test fun failedRefreshKeepsDataAndSaysSo() {
        openWeather(failed = true)
        rule.onNodeWithText("Couldn't refresh — showing last data").assertExists()
        rule.onNodeWithText("NEXT 48 HOURS").performScrollTo().assertExists()
    }

    @Test fun refreshUpdatesTheTime() {
        openWeather()
        val before = app.weather.forecast.value!!.fetchedAt
        Thread.sleep(5)
        rule.onNodeWithContentDescription("Refresh").performClick()
        rule.waitUntil(5_000) { (app.weather.forecast.value?.fetchedAt ?: 0) > before }
        assertTrue(app.weather.forecast.value!!.fetchedAt > before)
    }

    @Test fun backReturnsHome() {
        val sc = openWeather()
        rule.onNodeWithContentDescription("Back").performClick()
        rule.waitForIdle()
        sc.onActivity { assertTrue(it.isFinishing) }
    }

    // ------------------------------------------------------------------ battery

    private fun reading(level: Int = 84, charging: Boolean = true, policy: Int? = 4) = BatteryReading(
        level = level, status = if (charging) BatteryManager.BATTERY_STATUS_CHARGING else BatteryManager.BATTERY_STATUS_DISCHARGING,
        plugged = if (charging) BatteryManager.BATTERY_PLUGGED_AC else 0, health = BatteryManager.BATTERY_HEALTH_GOOD,
        tempTenthsC = 312, milliVolts = 4120, microAmps = if (charging) 2_100_000 else -420_000, technology = "Li-ion",
        chargeCounterUah = 3_780_000, designMah = 4500.0, cycleCount = 212, chargingPolicy = policy,
        untilFullMs = if (charging) 65 * 60_000L else null, untilEmptyMs = if (charging) null else 14 * 3_600_000L, saverOn = false,
    )

    private fun seedHistory() {
        val pts = ArrayList<LevelPoint>()
        // Down from 100% over 20 hours, then on the charger for the last 4.
        for (i in 0..80) pts += LevelPoint(now - 24 * hour + i * 15 * 60_000L, 100 - i / 2, false)
        for (i in 0..15) pts += LevelPoint(now - 4 * hour + i * 15 * 60_000L, 60 + i * 2, true)
        app.battery.replace(pts, listOf(ScreenEvent(now - 23 * hour, true), ScreenEvent(now - 21 * hour, false), ScreenEvent(now - 2 * hour, true)))
    }

    private fun openBattery(): ActivityScenario<BatteryActivity> {
        seedHistory()
        val sc = ActivityScenario.launch(BatteryActivity::class.java)
        // The page's first view is worked out off the main thread.
        rule.waitUntil(10_000) { rule.onAllNodesWithText("LAST 24 HOURS").fetchSemanticsNodes().isNotEmpty() }
        rule.waitForIdle()
        return sc
    }

    @Test fun batteryPageWithoutUsageAccessShowsThePhoneAsAWhole() {
        BatteryReading.override = reading()
        BatteryUsage.accessOverride = false
        openBattery()
        rule.onNodeWithText("84%").assertExists()
        rule.onNodeWithText("CHARGING").assertExists()
        rule.onNodeWithText("Wall charger", substring = true).assertExists()
        rule.onNodeWithText("Full in 1 h 05 m").assertExists()
        rule.onNodeWithText("LAST 24 HOURS").performScrollTo().assertExists()
        rule.onNodeWithContentDescription("Battery graph").assertExists()
        rule.onNodeWithText("Showing the phone as a whole", substring = true).performScrollTo().assertExists()
        rule.onNodeWithText("Screen on").performScrollTo().assertExists()
        rule.onNodeWithText("Charge limit on").performScrollTo().assertExists()
        rule.onNodeWithText("4.12 V").performScrollTo().assertExists()
        rule.onNodeWithText("+2,100 mA").performScrollTo().assertExists()
        rule.onNodeWithText("212 charge cycles", substring = true).performScrollTo().assertExists()
    }

    @Test fun batteryPageWithUsageAccessListsApps() {
        BatteryReading.override = reading(charging = false, policy = 1)
        BatteryUsage.accessOverride = true
        openBattery()
        rule.onNodeWithText("NOT CHARGING").assertExists()
        rule.onNodeWithText("About 14 h 00 m left").assertExists()
        rule.onNodeWithText("TOP DRAINING APPS · LAST 24 HOURS").performScrollTo().assertExists()
        rule.onNodeWithText("Showing the phone as a whole", substring = true).assertDoesNotExist()
        rule.onNodeWithText("Off").performScrollTo().assertExists()
    }

    @Test fun saverSwitchOpensAndroidsSettingWithoutThePermission() {
        BatteryReading.override = reading()
        openBattery()
        rule.onNodeWithText("Battery Saver").performScrollTo().performClick()
        rule.waitForIdle()
        val started = shadowOf(app).nextStartedActivity
        assertEquals(Settings.ACTION_BATTERY_SAVER_SETTINGS, started?.action)
    }

    @Test fun screenshots() {
        openWeather().close()
        BatteryReading.override = reading()
        BatteryUsage.accessOverride = false
        for (night in listOf(false, true)) {
            app.store.updateSettings { it.copy(nightMode = if (night) NightMode.ALWAYS else NightMode.OFF) }
            val w = openWeather()
            rule.mainClock.advanceTimeBy(2000); rule.waitForIdle()
            rule.onRoot().captureRoboImage("build/outputs/roborazzi/${tag}_weather_${if (night) "night" else "day"}.png")
            w.close()
            val b = openBattery()
            rule.mainClock.advanceTimeBy(2000); rule.waitForIdle()
            rule.onRoot().captureRoboImage("build/outputs/roborazzi/${tag}_battery_${if (night) "night" else "day"}.png")
            b.close()
        }
    }
}

@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class DetailPagesFoldedTest : DetailPagesTestBase("folded")

@Config(sdk = [34], qualifiers = "w720dp-h820dp-xhdpi")
class DetailPagesUnfoldedTest : DetailPagesTestBase("unfolded")
