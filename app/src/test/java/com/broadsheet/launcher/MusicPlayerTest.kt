package com.broadsheet.launcher

import android.app.NotificationManager
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.ResolveInfo
import android.content.pm.ServiceInfo
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import com.broadsheet.launcher.data.LauncherState
import com.broadsheet.launcher.ui.HomeActivity
import com.broadsheet.launcher.ui.tiles.MusicTileFlags
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
abstract class MusicPlayerTestBase {
    @get:Rule val rule = createAndroidComposeRule<HomeActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BroadsheetApp>()
    private val youtube = "com.google.android.youtube"
    private val spotify = "com.spotify.music"

    /** A media app as the picker finds it: a MediaBrowserService, a launcher activity, a label. */
    private fun installMediaApp(pkg: String, label: String) {
        val pm = shadowOf(app.packageManager)
        val appInfo = ApplicationInfo().apply { packageName = pkg; nonLocalizedLabel = label; name = label }
        pm.installPackage(PackageInfo().apply { packageName = pkg; applicationInfo = appInfo })
        pm.addResolveInfoForIntent(Intent("android.media.browse.MediaBrowserService"),
            ResolveInfo().apply { serviceInfo = ServiceInfo().apply { packageName = pkg; name = "$pkg.Browser"; applicationInfo = appInfo } })
        pm.addResolveInfoForIntent(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(pkg),
            ResolveInfo().apply { activityInfo = ActivityInfo().apply { packageName = pkg; name = "$pkg.Main"; applicationInfo = appInfo; exported = true } })
    }

    @Before fun setUp() {
        MusicTileFlags.marquee = false
        installMediaApp(youtube, "YouTube")
        installMediaApp(spotify, "Spotify")
        app.store.replaceAll(LauncherState())
        shadowOf(app.getSystemService(NotificationManager::class.java)).setNotificationListenerAccessGranted(app.media.listener, true)
        app.media.refreshAccess()
        rule.waitForIdle()
        while (shadowOf(app).nextStartedActivity != null) Unit
    }

    @After fun tearDown() { MusicTileFlags.marquee = true }

    private fun nextStartedPackage(): String? {
        val i = shadowOf(app).nextStartedActivity ?: return null
        return i.component?.packageName ?: i.`package`
    }

    @Test fun pickOpensAtOnceThenTheTileOpensItDirectly() {
        rule.onNodeWithText("NOTHING PLAYING").assertExists()
        rule.onNodeWithText("Choose a player").assertExists()
        // Tap the idle tile: the picker (nothing chosen yet).
        rule.onNodeWithText("Choose a player").performClick(); rule.waitForIdle()
        rule.onNodeWithText("MUSIC PLAYER").assertExists()
        // Pick YouTube: saved, and opened straight away.
        rule.onNodeWithText("YouTube").performClick(); rule.waitForIdle()
        assertEquals(youtube, nextStartedPackage())
        assertEquals(youtube, app.store.state.value.settings.musicPlayer)
        rule.onNodeWithText("MUSIC PLAYER").assertDoesNotExist()
        rule.onNodeWithText("YouTube").assertExists()                       // "Nothing playing — YouTube"
        // Tap the idle tile again: YouTube opens directly, no picker.
        rule.onNodeWithText("YouTube").performClick(); rule.waitForIdle()
        assertEquals(youtube, nextStartedPackage())
        rule.onNodeWithText("MUSIC PLAYER").assertDoesNotExist()
        // The OPEN button does the same.
        rule.onNodeWithContentDescription("Open YouTube").performClick(); rule.waitForIdle()
        assertEquals(youtube, nextStartedPackage())
    }

    @Test fun longPressChangesThePlayerAndOpensTheNewOne() {
        app.store.updateSettings { it.copy(musicPlayer = youtube) }; rule.waitForIdle()
        rule.onNodeWithText("YouTube").performTouchInput { longClick() }; rule.waitForIdle()
        rule.onNodeWithText("MUSIC PLAYER").assertExists()
        rule.onNodeWithText("Spotify").performClick(); rule.waitForIdle()
        assertEquals(spotify, nextStartedPackage())
        rule.onNodeWithText("Spotify").assertExists()
        rule.onNodeWithText("YouTube").assertDoesNotExist()
        // Kept across a restart of the launcher.
        rule.activityRule.scenario.recreate(); rule.waitForIdle()
        rule.onNodeWithText("Spotify").assertExists().performClick(); rule.waitForIdle()
        assertEquals(spotify, nextStartedPackage())
    }

    @Test fun tileOptionsAreStillReachable() {
        rule.onNodeWithText("Choose a player").performTouchInput { longClick() }; rule.waitForIdle()
        rule.onNodeWithText("Tile options", substring = true).performClick(); rule.waitForIdle()
        rule.onNodeWithText("Remove tile").assertExists()
    }

    @Test fun playingStateIsUnchanged() {
        app.store.updateSettings { it.copy(musicPlayer = youtube) }; rule.waitForIdle()
        val session = MediaSession(app, "t").apply { isActive = true }
        val c = session.controller
        shadowOf(c).setMetadata(MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, "Week 12 Takeaways").build())
        shadowOf(c).setPlaybackState(PlaybackState.Builder().setState(PlaybackState.STATE_PLAYING, 0, 1f).build())
        shadowOf(app.getSystemService(MediaSessionManager::class.java)).addController(c)
        rule.waitForIdle()
        rule.onNodeWithText("Week 12 Takeaways").assertExists()
        rule.onNodeWithContentDescription("Pause").assertExists()
        rule.onNodeWithText("NOTHING PLAYING").assertDoesNotExist()
        session.release()
    }

    @Test fun noneAsksEachTime() {
        app.store.updateSettings { it.copy(musicPlayer = youtube) }; rule.waitForIdle()
        rule.onNodeWithText("YouTube").performTouchInput { longClick() }; rule.waitForIdle()
        rule.onNodeWithText("None: ask each time").performClick(); rule.waitForIdle()
        assertNull(app.store.state.value.settings.musicPlayer)
        rule.onNodeWithText("Choose a player").assertExists()
    }
}

@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class MusicPlayerFoldedTest : MusicPlayerTestBase()

@Config(sdk = [34], qualifiers = "w720dp-h820dp-xhdpi")
class MusicPlayerUnfoldedTest : MusicPlayerTestBase()
