package com.broadsheet.launcher

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.broadsheet.launcher.data.LauncherState
import com.broadsheet.launcher.data.WallpaperChoice
import com.broadsheet.launcher.ui.WallpaperPreview
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The full-screen preview: day and night prints, home on top, Set as wallpaper. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class WallpaperPreviewTest {
    @get:Rule val rule = createComposeRule()

    @Test fun previewDayNightAndSet() {
        val app = ApplicationProvider.getApplicationContext<BroadsheetApp>()
        TestApps.install(app); app.store.replaceAll(LauncherState()); app.apps.reload()
        var set = false
        rule.setContent {
            WallpaperPreview(WallpaperChoice.ENGRAVING, startNight = false, busy = false, photoVersion = 0,
                onChoosePhoto = {}, onSet = { set = true }, onDismiss = {})
        }
        rule.waitForIdle(); rule.mainClock.advanceTimeBy(2000); rule.waitForIdle()
        captureScreenRoboImage("build/outputs/roborazzi/preview_day.png")
        rule.onNodeWithText("NIGHT").performClick()
        rule.mainClock.advanceTimeBy(2500); rule.waitForIdle()
        captureScreenRoboImage("build/outputs/roborazzi/preview_night.png")
        rule.onNodeWithText("WALLPAPER ONLY").performClick()
        rule.waitForIdle()
        captureScreenRoboImage("build/outputs/roborazzi/preview_night_only.png")
        rule.onNodeWithText("SET AS WALLPAPER").performClick()
        assertTrue(set)
    }
}
