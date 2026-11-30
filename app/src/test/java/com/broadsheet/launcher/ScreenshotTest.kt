package com.broadsheet.launcher

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import com.broadsheet.launcher.data.LauncherState
import com.broadsheet.launcher.data.NightMode
import com.broadsheet.launcher.data.WeatherCache
import com.broadsheet.launcher.ui.HomeActivity
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Renders the real home screen (no emulator needed) so the poster layout can be checked by eye.
 * Run: ./gradlew testDebugUnitTest --tests '*ScreenshotTest*' -Precord
 * Images land in app/build/outputs/roborazzi/.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class ScreenshotTest {
    @get:Rule val rule = createAndroidComposeRule<HomeActivity>()

    private fun seed(night: Boolean) {
        val app = ApplicationProvider.getApplicationContext<BroadsheetApp>()
        TestApps.install(app)
        val now = System.currentTimeMillis()
        val s = LauncherState()
        app.store.replaceAll(
            s.copy(
                settings = s.settings.copy(nightMode = if (night) NightMode.ALWAYS else NightMode.OFF),
                weather = WeatherCache(11.5, 2, "Portland", 45.5, -122.6, now - 4 * 60_000L),
            )
        )
        app.apps.reload()
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(2500)
        rule.waitForIdle()
    }

    @Test @Config(qualifiers = "w412dp-h915dp-xxhdpi")
    fun phoneDay() { seed(false); rule.onRoot().captureRoboImage("build/outputs/roborazzi/phone_day.png") }

    @Test @Config(qualifiers = "w412dp-h915dp-xxhdpi")
    fun phoneNight() { seed(true); rule.onRoot().captureRoboImage("build/outputs/roborazzi/phone_night.png") }

    @Test @Config(qualifiers = "w412dp-h915dp-xxhdpi")
    fun phoneTopSix() {
        seed(false)
        rule.onRoot().performTouchInput {
            val at = androidx.compose.ui.geometry.Offset(6f, height * 0.45f)
            click(at); advanceEventTime(90); click(at); advanceEventTime(90); click(at)
        }
        rule.mainClock.advanceTimeBy(600); rule.waitForIdle()
        rule.onRoot().captureRoboImage("build/outputs/roborazzi/phone_topsix.png")
    }

    @Test @Config(qualifiers = "w720dp-h820dp-xhdpi")
    fun unfoldedDay() { seed(false); rule.onRoot().captureRoboImage("build/outputs/roborazzi/unfolded_day.png") }
}
