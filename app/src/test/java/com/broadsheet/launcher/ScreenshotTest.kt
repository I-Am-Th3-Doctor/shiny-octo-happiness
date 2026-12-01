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

    @Test @Config(qualifiers = "w412dp-h915dp-xxhdpi")
    fun phoneMusicPlaying() {
        val app = ApplicationProvider.getApplicationContext<BroadsheetApp>()
        com.broadsheet.launcher.ui.tiles.MusicTileFlags.marquee = false
        org.robolectric.Shadows.shadowOf(app.getSystemService(android.app.NotificationManager::class.java))
            .setNotificationListenerAccessGranted(app.media.listener, true)
        app.media.refreshAccess()
        seed(false)
        val session = android.media.session.MediaSession(app, "shot").apply { isActive = true }
        val c = session.controller
        org.robolectric.Shadows.shadowOf(c).setMetadata(android.media.MediaMetadata.Builder()
            .putString(android.media.MediaMetadata.METADATA_KEY_TITLE, "The STUG Bulletin, Week 12")
            .putString(android.media.MediaMetadata.METADATA_KEY_ARTIST, "The Podcast").build())
        org.robolectric.Shadows.shadowOf(c).setPlaybackState(android.media.session.PlaybackState.Builder()
            .setState(android.media.session.PlaybackState.STATE_PLAYING, 0, 1f).build())
        org.robolectric.Shadows.shadowOf(app.getSystemService(android.media.session.MediaSessionManager::class.java)).addController(c)
        rule.waitForIdle()
        rule.onRoot().captureRoboImage("build/outputs/roborazzi/phone_music.png")
        session.release()
        com.broadsheet.launcher.ui.tiles.MusicTileFlags.marquee = true
    }

    @Test @Config(qualifiers = "w412dp-h915dp-xxhdpi")
    fun phoneGestureLog() {
        seed(false)
        val app = ApplicationProvider.getApplicationContext<BroadsheetApp>()
        app.store.updateSettings { it.copy(showGestureLog = true, gestures = it.gestures +
            (com.broadsheet.launcher.data.Gesture.DOUBLE_TAP to com.broadsheet.launcher.data.GestureAction(com.broadsheet.launcher.data.ActionType.TOP_SIX))) }
        rule.waitForIdle()
        rule.onRoot().performTouchInput {
            val tile = androidx.compose.ui.geometry.Offset(width * 0.75f, height * 0.30f)
            click(tile); advanceEventTime(90); click(tile)
        }
        rule.mainClock.advanceTimeBy(600); rule.waitForIdle()
        rule.onRoot().performTouchInput {
            val pic = androidx.compose.ui.geometry.Offset(width * 0.5f, height * 0.72f)
            click(pic); advanceEventTime(90); click(pic)
        }
        rule.mainClock.advanceTimeBy(600); rule.waitForIdle()
        rule.onRoot().captureRoboImage("build/outputs/roborazzi/phone_gesture_log.png")
    }

    private fun withWallpaper(night: Boolean, name: String) {
        seed(night)
        val app = ApplicationProvider.getApplicationContext<BroadsheetApp>()
        app.store.update { it.copy(wallpaper = it.wallpaper.copy(applied = com.broadsheet.launcher.data.WallpaperChoice.ENGRAVING, appliedNight = night)) }
        rule.waitForIdle(); rule.mainClock.advanceTimeBy(2500); rule.waitForIdle()
        Thread.sleep(4000)   // the wallpaper art is decoded on a background thread
        rule.mainClock.advanceTimeBy(100); rule.waitForIdle()
        rule.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
    }

    @Test @Config(qualifiers = "w412dp-h915dp-xxhdpi")
    fun phoneWallpaperDay() = withWallpaper(false, "phone_wallpaper_day")

    @Test @Config(qualifiers = "w412dp-h915dp-xxhdpi")
    fun phoneWallpaperNight() = withWallpaper(true, "phone_wallpaper_night")

    @Test @Config(qualifiers = "w720dp-h820dp-xhdpi")
    fun unfoldedWallpaperDay() = withWallpaper(false, "unfolded_wallpaper_day")

    @Test @Config(qualifiers = "w720dp-h820dp-xhdpi")
    fun unfoldedDay() { seed(false); rule.onRoot().captureRoboImage("build/outputs/roborazzi/unfolded_day.png") }
}
