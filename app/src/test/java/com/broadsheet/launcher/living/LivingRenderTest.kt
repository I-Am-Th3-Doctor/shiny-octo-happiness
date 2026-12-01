package com.broadsheet.launcher.living

import android.graphics.Bitmap
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import com.broadsheet.launcher.BroadsheetApp
import com.broadsheet.launcher.data.LauncherState
import com.broadsheet.launcher.data.NightMode
import com.broadsheet.launcher.data.WeatherCache
import com.broadsheet.launcher.data.weather.LivingScene
import com.broadsheet.launcher.ui.HomeActivity
import com.broadsheet.launcher.ui.LivingEngraving
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
abstract class LivingRenderTestBase(private val tag: String) {
    @get:Rule val rule = createAndroidComposeRule<HomeActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BroadsheetApp>()

    private fun scene(dl: Double = 1.0, sun: Boolean = true, moon: Boolean = false, cover: Double = 0.0, dark: Double = 0.0, rain: Int = 0) =
        LivingScene(dl, sun, 0.62, 0.18, moon, 0.35, 0.22, 150.0, cover, dark, rain, 0, false)

    /** Share of ink pixels in the sky band (rows 20%..35%, away from sun and moon). */
    private fun skyInk(b: Bitmap): Double {
        var ink = 0; var n = 0
        for (y in (b.height * 0.20).toInt() until (b.height * 0.35).toInt()) for (x in (b.width * 0.48).toInt() until (b.width * 0.56).toInt()) {
            n++; if ((b.getPixel(x, y) and 0xFF) < 128) ink++
        }
        return ink.toDouble() / n
    }

    @Test fun printsMatchDayNightAndWeather() {
        val ctx = app
        val nightScene = scene(dl = 0.0, sun = false, moon = true)
        val dayPrintAtNight = LivingEngraving.render(ctx, nightScene, 600, 400, lightInk = false)
        val nightPrint = LivingEngraving.render(ctx, nightScene, 600, 400, lightInk = true)
        assertTrue("day page after sunset: dark hatched sky", skyInk(dayPrintAtNight) > 0.5)
        assertTrue("night page: few (light) lines, so the sky shows dark", skyInk(nightPrint) < 0.35)
        // The moon is solid in the night print (shows pale) and paper in the day print.
        assertEquals(0, LivingEngraving.render(ctx, nightScene, 600, 400, true).getPixel((0.35 * 600).toInt() + 6, (0.22 * 400).toInt()) and 0xFF)
        // The sun disc is paper.
        val day = LivingEngraving.render(ctx, scene(), 600, 400, lightInk = false)
        assertEquals(255, day.getPixel((0.62 * 600).toInt(), (0.18 * 400).toInt()) and 0xFF)
        // Rain adds engraved lines over the same sky.
        val overcast = LivingEngraving.render(ctx, scene(sun = false, cover = 0.97, dark = 0.6), 600, 400, false)
        val rain = LivingEngraving.render(ctx, scene(sun = false, cover = 0.97, dark = 0.6, rain = 3), 600, 400, false)
        assertTrue(skyInk(rain) > skyInk(overcast))
    }

    /** Waits until no print is being made (the first layout can size the tile twice). */
    private fun settle() {
        repeat(60) {
            val a = LivingEngraving.renders
            Thread.sleep(300); rule.mainClock.advanceTimeBy(50); rule.waitForIdle()
            if (LivingEngraving.renders == a && LivingEngraving.inFlight.get() == 0) return
        }
    }

    @Test fun theTileIsLivingRendersOnlyOnChangesAndAPhotoStaysStill() {
        val app = app
        val now = System.currentTimeMillis()
        app.store.replaceAll(LauncherState().copy(weather = WeatherCache(12.0, 0, "Tacoma", 47.25, -122.44, now)))
        rule.waitForIdle()
        settle()
        rule.onNodeWithContentDescription("Living engraving").assertExists()
        val after = LivingEngraving.renders
        // Nothing animates or re-renders while the scene stands (no loop: the page goes idle).
        rule.mainClock.advanceTimeBy(5 * 60_000L); rule.waitForIdle()
        Thread.sleep(300)
        assertEquals(after, LivingEngraving.renders)
        // The weather refreshes to rain: one new pair of prints.
        app.store.update { it.copy(weather = it.weather!!.copy(code = 63)) }
        settle()
        assertEquals("one new pair of prints", after + 2, LivingEngraving.renders)
        rule.mainClock.advanceTimeBy(2000); rule.waitForIdle()
        rule.onRoot().captureRoboImage("build/outputs/roborazzi/${tag}_living_rain.png")
        // A user's photo: a still print, not the living one.
        app.store.update { it.copy(customPicture = true) }
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Living engraving").assertDoesNotExist()
    }

    @Test fun nightPageShowsTheNightPrint() {
        val now = System.currentTimeMillis()
        app.store.replaceAll(LauncherState().let { s -> s.copy(weather = WeatherCache(4.0, 0, "Tacoma", 47.25, -122.44, now),
            settings = s.settings.copy(nightMode = NightMode.ALWAYS)) })
        rule.waitForIdle()
        val before = LivingEngraving.renders
        rule.waitUntil(10_000) { LivingEngraving.renders >= before + 2 || LivingEngraving.renders >= 2 }
        Thread.sleep(500); rule.mainClock.advanceTimeBy(2500); rule.waitForIdle()
        rule.onRoot().captureRoboImage("build/outputs/roborazzi/${tag}_living_nightpage.png")
    }
}

@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class LivingRenderFoldedTest : LivingRenderTestBase("folded")

@Config(sdk = [34], qualifiers = "w720dp-h820dp-xhdpi")
class LivingRenderUnfoldedTest : LivingRenderTestBase("unfolded")
