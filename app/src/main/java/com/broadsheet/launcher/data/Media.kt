package com.broadsheet.launcher.data

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.app.NotificationManager
import android.provider.Settings
import android.service.notification.NotificationListenerService
import com.broadsheet.launcher.service.MediaListenerService
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf

data class NowPlaying(
    val title: String?,
    val artist: String?,
    val playing: Boolean,
    val appPackage: String?,
)

/**
 * Follows whichever app owns the active media session. Android only shares media sessions
 * with apps that have notification-listener access; Broadsheet's listener ignores every
 * notification and exists only so this works.
 */
class MediaRepository(private val context: Context) {
    /** Must be exactly the service declared in the manifest (".service.MediaListenerService"). */
    val listener = ComponentName(context.packageName, MediaListenerService::class.java.name)
    private val msm = context.getSystemService(MediaSessionManager::class.java)
    private val nm = context.getSystemService(NotificationManager::class.java)
    private var current: MediaController? = null

    private val _access = MutableStateFlow(checkAccess())
    /**
     * Whether notification-listener access is granted right now. Never cached for long:
     * re-checked on every resume of the home screen and whenever Android connects or
     * disconnects the listener (see [refreshAccess]).
     */
    val access: StateFlow<Boolean> = _access

    /** Re-reads the system's answer and publishes it. Returns the current state. */
    fun refreshAccess(): Boolean {
        val granted = checkAccess()
        _access.value = granted
        return granted
    }

    /** Fresh check, nothing cached. */
    fun hasAccess(): Boolean = refreshAccess()

    private fun checkAccess(): Boolean {
        // Public API, exact component match.
        val viaApi = try { nm?.isNotificationListenerAccessGranted(listener) == true } catch (_: Exception) { false }
        if (viaApi) return true
        // Fallback: the same list Settings writes to.
        return try {
            val enabled = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners") ?: return false
            enabled.split(':').any { ComponentName.unflattenFromString(it.trim()) == listener }
        } catch (_: Exception) { false }
    }

    /**
     * Some phones don't bind a newly allowed listener until asked. Harmless when it is
     * already bound.
     */
    fun requestRebindIfGranted() {
        if (_access.value) try { NotificationListenerService.requestRebind(listener) } catch (_: Exception) {}
    }

    /**
     * What's playing. Follows [access]: with no access it emits null (the "allow" state);
     * once access is granted it attaches to the media sessions and emits a [NowPlaying]
     * (title null = nothing playing). Revoking access drops back to null.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun nowPlaying(): Flow<NowPlaying?> = access.flatMapLatest { granted ->
        if (granted) sessions() else flowOf(null)
    }.distinctUntilChanged()

    private fun sessions(): Flow<NowPlaying?> = callbackFlow {
        val handler = Handler(Looper.getMainLooper())
        val cb = object : MediaController.Callback() {
            override fun onPlaybackStateChanged(state: PlaybackState?) { trySend(snapshot()) }
            override fun onMetadataChanged(metadata: MediaMetadata?) { trySend(snapshot()) }
            override fun onSessionDestroyed() { trySend(snapshot()) }
        }
        fun attach(list: List<MediaController>?) {
            current?.unregisterCallback(cb)
            current = list?.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: list?.firstOrNull()
            current?.registerCallback(cb, handler)
            trySend(snapshot())
        }
        val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { attach(it) }
        try {
            msm.addOnActiveSessionsChangedListener(sessionsListener, listener, handler)
            attach(msm.getActiveSessions(listener))
        } catch (_: SecurityException) {
            // Access just changed under us; re-check so the tile shows the right state.
            if (!refreshAccess()) trySend(null) else trySend(NowPlaying(null, null, false, null))
        }
        awaitClose {
            current?.unregisterCallback(cb)
            current = null
            runCatching { msm.removeOnActiveSessionsChangedListener(sessionsListener) }
        }
    }

    private fun snapshot(): NowPlaying? {
        val c = current ?: return NowPlaying(null, null, false, null)
        val md = c.metadata
        return NowPlaying(
            title = md?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: md?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE),
            artist = md?.getString(MediaMetadata.METADATA_KEY_ARTIST),
            playing = c.playbackState?.state == PlaybackState.STATE_PLAYING,
            appPackage = c.packageName,
        )
    }

    fun playPause() {
        val c = current ?: return
        if (c.playbackState?.state == PlaybackState.STATE_PLAYING) c.transportControls.pause() else c.transportControls.play()
    }

    fun next() { current?.transportControls?.skipToNext() }
    fun previous() { current?.transportControls?.skipToPrevious() }

    fun openPlayer() {
        val pkg = current?.packageName ?: return
        context.packageManager.getLaunchIntentForPackage(pkg)?.let {
            context.startActivity(it.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}
