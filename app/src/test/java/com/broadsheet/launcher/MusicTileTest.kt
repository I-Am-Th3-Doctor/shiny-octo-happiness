package com.broadsheet.launcher

import android.app.NotificationManager
import android.content.pm.PackageManager
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.provider.Settings
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import com.broadsheet.launcher.data.LauncherState
import com.broadsheet.launcher.ui.HomeActivity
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

/** The phone sequence from the bug report: prompt → grant → controls → playing → revoke. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class MusicTileTest {
    @get:Rule val rule = createAndroidComposeRule<HomeActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BroadsheetApp>()
    private val nm get() = app.getSystemService(NotificationManager::class.java)

    @Before fun reset() {
        app.store.replaceAll(LauncherState())
        setAccess(false)
        rule.waitForIdle()
    }

    private fun setAccess(granted: Boolean) = shadowOf(nm).setNotificationListenerAccessGranted(app.media.listener, granted)

    /** Leave the launcher (e.g. to Settings) and come back: onPause → onResume. */
    private fun leaveAndReturn() {
        rule.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        rule.waitForIdle()
    }

    private fun nextStartedAction(): String? = shadowOf(app).nextStartedActivity?.action

    @Test fun listenerComponentMatchesManifest() {
        val info = app.packageManager.getServiceInfo(app.media.listener, PackageManager.GET_META_DATA)
        assertEquals("com.broadsheet.launcher.service.MediaListenerService", info.name)
        assertEquals(android.Manifest.permission.BIND_NOTIFICATION_LISTENER_SERVICE, info.permission)
    }

    private fun fullSequence() {
        // 1. No access: prompt; tap opens notification-access settings.
        rule.onNodeWithText("Tap to allow music controls").assertExists().performClick()
        rule.waitForIdle()
        assertEquals(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS, nextStartedAction())

        // 2. Grant in Settings, come back: idle controls, and a tap does not open Settings.
        setAccess(true)
        leaveAndReturn()
        rule.onNodeWithText("Tap to allow music controls").assertDoesNotExist()
        rule.onNodeWithText("Nothing playing").assertExists().performClick()
        rule.waitForIdle()
        val after = nextStartedAction()
        assertTrue("tap opened $after", after != Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)

        // 3. Something starts playing: title, artist, NOW PLAYING; play/pause and next reach the session.
        val session = MediaSession(app, "test")
        val meta = { title: String -> MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, title)
            .putString(MediaMetadata.METADATA_KEY_ARTIST, "The Podcast").build() }
        val playing = PlaybackState.Builder().setState(PlaybackState.STATE_PLAYING, 0, 1f)
            .setActions(PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_SKIP_TO_NEXT).build()
        session.isActive = true
        val controller = session.controller
        // Robolectric has no system media service, so the controller's view is set through its shadow.
        shadowOf(controller).setMetadata(meta("Week 12 Takeaways"))
        shadowOf(controller).setPlaybackState(playing)
        shadowOf(app.getSystemService(MediaSessionManager::class.java)).addController(controller)
        // Re-attach to the session list (on a phone, Android's sessions-changed callback does this).
        setAccess(false); app.media.refreshAccess(); rule.waitForIdle()
        setAccess(true); app.media.refreshAccess(); rule.waitForIdle()
        rule.onNodeWithText("Week 12 Takeaways").assertExists()
        rule.onNodeWithText("NOW PLAYING").assertExists()
        rule.onNodeWithText("THE PODCAST").assertExists()

        // Updates as playback changes: new track, then paused.
        shadowOf(controller).executeOnMetadataChanged(meta("Week 13 Preview")); rule.waitForIdle()
        rule.onNodeWithText("Week 13 Preview").assertExists()
        shadowOf(controller).executeOnPlaybackStateChanged(PlaybackState.Builder().setState(PlaybackState.STATE_PAUSED, 0, 0f).build()); rule.waitForIdle()
        rule.onNodeWithText("NOW PLAYING").assertDoesNotExist()
        rule.onNodeWithText("MUSIC").assertExists()

        // Play/pause and next aren't asserted: Robolectric has no media service to route
        // transport commands to a session. Check those on the phone.
        session.release()

        // 4. Revoke in Settings, come back: prompt again.
        setAccess(false)
        leaveAndReturn()
        rule.onNodeWithText("Tap to allow music controls").assertExists()
        rule.onNodeWithText("Week 13 Preview").assertDoesNotExist()
    }

    @Test @Config(qualifiers = "w412dp-h915dp-xxhdpi")
    fun permissionAndPlayback_folded() = fullSequence()

    @Test @Config(qualifiers = "w720dp-h820dp-xhdpi")
    fun permissionAndPlayback_unfolded() = fullSequence()
}
