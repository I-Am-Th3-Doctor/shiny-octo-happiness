package com.broadsheet.launcher

import android.app.NotificationManager
import android.content.pm.PackageManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.provider.Settings
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import com.broadsheet.launcher.data.LauncherState
import com.broadsheet.launcher.ui.HomeActivity
import com.broadsheet.launcher.ui.tiles.MusicTileFlags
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
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowTransportControls

/** Permission states, live display, and the buttons driving the session. Folded and unfolded. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
abstract class MusicTileTestBase {
    @get:Rule val rule = createAndroidComposeRule<HomeActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BroadsheetApp>()
    private val nm get() = app.getSystemService(NotificationManager::class.java)
    private val msm get() = app.getSystemService(MediaSessionManager::class.java)
    private val sessions = mutableListOf<MediaSession>()

    @Before fun reset() {
        MusicTileFlags.marquee = false   // a scrolling title never lets the test clock go idle
        app.store.replaceAll(LauncherState())
        setAccess(false)
        rule.waitForIdle()
    }

    @After fun tearDown() { sessions.forEach { it.release() }; MusicTileFlags.marquee = true }

    private fun setAccess(granted: Boolean) = shadowOf(nm).setNotificationListenerAccessGranted(app.media.listener, granted)

    private fun leaveAndReturn() {
        rule.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        rule.waitForIdle()
    }

    private fun nextStartedAction(): String? = shadowOf(app).nextStartedActivity?.action

    private val allActions = PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
        PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS

    private fun state(s: Int) = PlaybackState.Builder().setState(s, 0, 1f).setActions(allActions).build()
    private fun meta(title: String, artist: String) = MediaMetadata.Builder()
        .putString(MediaMetadata.METADATA_KEY_TITLE, title).putString(MediaMetadata.METADATA_KEY_ARTIST, artist).build()

    /** A fake app's media session as Android would list it. */
    private fun startApp(title: String, artist: String, playing: Boolean): MediaController {
        val session = MediaSession(app, "test-$title").also { sessions += it; it.isActive = true }
        val c = session.controller
        shadowOf(c).setMetadata(meta(title, artist))
        shadowOf(c).setPlaybackState(state(if (playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED))
        shadowOf(msm).addController(c)   // notifies the active-sessions listener, as Android does
        rule.waitForIdle()
        return c
    }

    private fun lastCommand(c: MediaController) = Shadow.extract<ShadowTransportControls>(c.transportControls).lastPerformedAction
    private fun tap(desc: String) { rule.onNodeWithContentDescription(desc).performClick(); rule.waitForIdle() }

    @Test fun listenerComponentMatchesManifest() {
        val info = app.packageManager.getServiceInfo(app.media.listener, PackageManager.GET_META_DATA)
        assertEquals("com.broadsheet.launcher.service.MediaListenerService", info.name)
        assertEquals(android.Manifest.permission.BIND_NOTIFICATION_LISTENER_SERVICE, info.permission)
    }

    @Test fun permissionStates() {
        rule.onNodeWithText("Tap to allow music controls").assertExists().performClick()
        rule.waitForIdle()
        assertEquals(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS, nextStartedAction())

        setAccess(true); leaveAndReturn()
        rule.onNodeWithText("Tap to allow music controls").assertDoesNotExist()
        rule.onNodeWithText("NOTHING PLAYING").assertExists().performClick()
        rule.waitForIdle()
        assertTrue(nextStartedAction() != Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)

        setAccess(false); leaveAndReturn()
        rule.onNodeWithText("Tap to allow music controls").assertExists()
    }

    @Test fun buttonsDriveTheSessionAndFollowItsState() {
        setAccess(true); leaveAndReturn()
        val yt = startApp("The STUG Bulletin, Week 12", "The Podcast", playing = true)

        // Live display: full title, artist, pause icon while playing.
        rule.onNodeWithText("The STUG Bulletin, Week 12").assertExists()
        rule.onNodeWithText("THE PODCAST").assertExists()
        rule.onNodeWithText("NOW PLAYING").assertExists()
        rule.onNodeWithContentDescription("Pause").assertExists()

        // Pause -> the session is told to pause; when it reports paused, the button flips to play.
        tap("Pause")
        assertEquals(PlaybackState.ACTION_PAUSE, lastCommand(yt))
        shadowOf(yt).executeOnPlaybackStateChanged(state(PlaybackState.STATE_PAUSED)); rule.waitForIdle()
        rule.onNodeWithContentDescription("Play").assertExists()
        rule.onNodeWithContentDescription("Pause").assertDoesNotExist()

        // Play -> resumes; button flips back to pause.
        tap("Play")
        assertEquals(PlaybackState.ACTION_PLAY, lastCommand(yt))
        shadowOf(yt).executeOnPlaybackStateChanged(state(PlaybackState.STATE_PLAYING)); rule.waitForIdle()
        rule.onNodeWithContentDescription("Pause").assertExists()

        // Next / previous reach the session; the new track shows.
        tap("Next")
        assertEquals(PlaybackState.ACTION_SKIP_TO_NEXT, lastCommand(yt))
        shadowOf(yt).executeOnMetadataChanged(meta("Week 13 Preview", "The Podcast")); rule.waitForIdle()
        rule.onNodeWithText("Week 13 Preview").assertExists()
        tap("Previous")
        assertEquals(PlaybackState.ACTION_SKIP_TO_PREVIOUS, lastCommand(yt))

        // Buffering counts as playing (pause icon), not as paused.
        shadowOf(yt).executeOnPlaybackStateChanged(state(PlaybackState.STATE_BUFFERING)); rule.waitForIdle()
        rule.onNodeWithContentDescription("Pause").assertExists()
    }

    @Test fun pausingInTheAppFlipsTheButton() {
        setAccess(true); leaveAndReturn()
        val yt = startApp("Song A", "Artist A", playing = true)
        rule.onNodeWithContentDescription("Pause").assertExists()
        shadowOf(yt).executeOnPlaybackStateChanged(state(PlaybackState.STATE_PAUSED)); rule.waitForIdle()
        rule.onNodeWithContentDescription("Play").assertExists()
        rule.onNodeWithText("NOW PLAYING").assertDoesNotExist()
        rule.onNodeWithText("Song A").assertExists()   // still showing the paused session
    }

    @Test fun followsTheAppThatStartsPlaying() {
        setAccess(true); leaveAndReturn()
        val yt = startApp("Song A", "Artist A", playing = true)
        val other = startApp("Song B", "Artist B", playing = false)
        rule.onNodeWithText("Song A").assertExists()       // B is only paused: stay on A

        // B starts playing (A pauses, as audio focus makes it do): the tile follows B and commands go to B.
        shadowOf(yt).executeOnPlaybackStateChanged(state(PlaybackState.STATE_PAUSED))
        shadowOf(other).executeOnPlaybackStateChanged(state(PlaybackState.STATE_PLAYING)); rule.waitForIdle()
        rule.onNodeWithText("Song B").assertExists()
        rule.onNodeWithText("Song A").assertDoesNotExist()
        tap("Pause")
        assertEquals(PlaybackState.ACTION_PAUSE, lastCommand(other))
        assertTrue("A got no command", lastCommand(yt) != PlaybackState.ACTION_PAUSE)

        // B's session ends: back to A.
        shadowOf(msm).clearControllers(); shadowOf(msm).addController(yt); rule.waitForIdle()
        rule.onNodeWithText("Song A").assertExists()
    }

    @Test fun commandsStillWorkAfterTheTileIsRebuilt() {
        // The old bug: a second watcher's clean-up unbound the controller, so buttons did nothing.
        setAccess(true); leaveAndReturn()
        val yt = startApp("Song A", "Artist A", playing = true)
        rule.activityRule.scenario.recreate()
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(6_000); rule.waitForIdle()
        tap("Pause")
        assertEquals(PlaybackState.ACTION_PAUSE, lastCommand(yt))
    }
}

@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class MusicTileFoldedTest : MusicTileTestBase()

@Config(sdk = [34], qualifiers = "w720dp-h820dp-xhdpi")
class MusicTileUnfoldedTest : MusicTileTestBase()
