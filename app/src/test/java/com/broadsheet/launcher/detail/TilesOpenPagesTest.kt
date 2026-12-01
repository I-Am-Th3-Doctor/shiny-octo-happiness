package com.broadsheet.launcher.detail

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.broadsheet.launcher.BroadsheetApp
import com.broadsheet.launcher.data.LauncherState
import com.broadsheet.launcher.data.WeatherCache
import com.broadsheet.launcher.ui.HomeActivity
import com.broadsheet.launcher.ui.detail.BatteryActivity
import com.broadsheet.launcher.ui.detail.WeatherActivity
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The tiles stay as they are; tapping them opens their pages. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class TilesOpenPagesTest {
    @get:Rule val rule = createAndroidComposeRule<HomeActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BroadsheetApp>()

    @Before fun setUp() {
        app.store.replaceAll(LauncherState().copy(weather = WeatherCache(7.0, 2, "Tacoma", 47.25, -122.44, System.currentTimeMillis())))
        rule.waitForIdle()
        while (shadowOf(app).nextStartedActivity != null) Unit
    }

    @Test fun weatherTileOpensTheWeatherPage() {
        rule.onNodeWithText("TACOMA").performClick()
        rule.waitForIdle()
        assertEquals(WeatherActivity::class.java.name, shadowOf(app).nextStartedActivity?.component?.className)
    }

    @Test fun batteryTileOpensTheBatteryPage() {
        rule.onNodeWithText("CHARGING", substring = true).performClick()
        rule.waitForIdle()
        assertEquals(BatteryActivity::class.java.name, shadowOf(app).nextStartedActivity?.component?.className)
    }
}
