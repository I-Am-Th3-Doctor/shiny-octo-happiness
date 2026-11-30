package com.broadsheet.launcher.data

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.app.NotificationManager
import android.provider.Settings
import android.service.notification.NotificationListenerService
import com.broadsheet.launcher.service.MediaListenerService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn

data class NowPlaying(
    val title: String?,
    val artist: String?,
    val playing: Boolean,
    val appPackage: String?,
    /** The session this describes. The tile's buttons send their commands to exactly this one. */
    val controller: MediaController? = null,
)

/** States in which the session is (about to be) producing sound: show pause, not play. */
fun isActiveState(state: Int?): Boolean = when (state) {
    PlaybackState.STATE_PLAYING, PlaybackState.STATE_BUFFERING, PlaybackState.STATE_CONNECTING,
    PlaybackState.STATE_FAST_FORWARDING, PlaybackState.STATE_REWINDING,
    PlaybackState.STATE_SKIPPING_TO_NEXT, PlaybackState.STATE_SKIPPING_TO_PREVIOUS,
    PlaybackState.STATE_SKIPPING_TO_QUEUE_ITEM -> true
    else -> false
}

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
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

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
     * What's playing, shared by every collector (one session watcher at a time, so nothing
     * can unbind another's controller). Follows [access]: null with no access (the "allow"
     * state); with access, a [NowPlaying] whose title is null when nothing is playing.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    val nowPlaying: StateFlow<NowPlaying?> = access
        .flatMapLatest { granted -> if (granted) sessions() else flowOf(null) }
        .distinctUntilChanged()
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), null)

    /**
     * Watches every active media session, not just one, and binds to the one that most
     * recently started playing (so switching apps follows the new app). If nothing is
     * playing, it stays on the session it was showing, or the system's top session.
     */
    private fun sessions(): Flow<NowPlaying?> = callbackFlow {
        val handler = Handler(Looper.getMainLooper())
        val controllers = LinkedHashMap<MediaSession.Token, MediaController>()
        val callbacks = HashMap<MediaSession.Token, MediaController.Callback>()
        val becameActiveAt = HashMap<MediaSession.Token, Long>()
        var order: List<MediaSession.Token> = emptyList()
        var bound: MediaSession.Token? = null

        fun emitBound() {
            val active = order.filter { isActiveState(controllers[it]?.playbackState?.state) }
            val chosen = active.maxByOrNull { becameActiveAt[it] ?: 0L }
                ?: bound?.takeIf { it in controllers }
                ?: order.firstOrNull()
            bound = chosen
            trySend(snapshot(chosen?.let { controllers[it] }))
        }

        fun noteState(token: MediaSession.Token, state: PlaybackState?) {
            if (isActiveState(state?.state)) becameActiveAt.putIfAbsent(token, SystemClock.uptimeMillis())
            else becameActiveAt.remove(token)
        }

        fun sync(list: List<MediaController>?) {
            val now = list.orEmpty()
            val tokens = now.map { it.sessionToken }.toSet()
            for (t in controllers.keys.toList()) if (t !in tokens) {
                callbacks.remove(t)?.let { cb -> controllers[t]?.unregisterCallback(cb) }
                controllers.remove(t); becameActiveAt.remove(t)
            }
            for (c in now) {
                val t = c.sessionToken
                if (t in controllers) continue
                val cb = object : MediaController.Callback() {
                    override fun onPlaybackStateChanged(state: PlaybackState?) { noteState(t, state); emitBound() }
                    override fun onMetadataChanged(metadata: MediaMetadata?) { emitBound() }
                    override fun onSessionDestroyed() {
                        callbacks.remove(t)?.let { c.unregisterCallback(it) }
                        controllers.remove(t); becameActiveAt.remove(t)
                        order = order - t
                        emitBound()
                    }
                }
                c.registerCallback(cb, handler)
                controllers[t] = c; callbacks[t] = cb
                noteState(t, c.playbackState)
            }
            order = now.map { it.sessionToken }
            emitBound()
        }

        val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { sync(it) }
        try {
            msm.addOnActiveSessionsChangedListener(sessionsListener, listener, handler)
            sync(msm.getActiveSessions(listener))
        } catch (_: SecurityException) {
            // Access just changed under us; re-check so the tile shows the right state.
            if (!refreshAccess()) trySend(null) else trySend(NowPlaying(null, null, false, null))
        }
        awaitClose {
            for ((t, cb) in callbacks) controllers[t]?.unregisterCallback(cb)
            callbacks.clear(); controllers.clear()
            runCatching { msm.removeOnActiveSessionsChangedListener(sessionsListener) }
        }
    }

    private fun snapshot(c: MediaController?): NowPlaying {
        c ?: return NowPlaying(null, null, false, null)
        val md = c.metadata
        return NowPlaying(
            title = md?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: md?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE),
            artist = md?.getString(MediaMetadata.METADATA_KEY_ARTIST)
                ?: md?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
                ?: md?.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE),
            playing = isActiveState(c.playbackState?.state),
            appPackage = c.packageName,
            controller = c,
        )
    }

    private fun bound(): MediaController? = nowPlaying.value?.controller

    /** Pauses if the session is playing, otherwise plays. Reads the live state, not the drawn icon. */
    fun playPause() {
        val c = bound() ?: return
        val actions = c.playbackState?.actions ?: 0L
        if (isActiveState(c.playbackState?.state)) {
            if (actions.has(PlaybackState.ACTION_PAUSE) || !actions.has(PlaybackState.ACTION_PLAY_PAUSE)) c.transportControls.pause()
            else mediaKey(c, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
        } else {
            if (actions.has(PlaybackState.ACTION_PLAY) || !actions.has(PlaybackState.ACTION_PLAY_PAUSE)) c.transportControls.play()
            else mediaKey(c, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
        }
    }

    fun next() {
        val c = bound() ?: return
        if ((c.playbackState?.actions ?: 0L).has(PlaybackState.ACTION_SKIP_TO_NEXT)) c.transportControls.skipToNext()
        else mediaKey(c, KeyEvent.KEYCODE_MEDIA_NEXT)
    }

    /** Previous track, or back to the start of this one: whatever the playing app does for "previous". */
    fun previous() {
        val c = bound() ?: return
        if ((c.playbackState?.actions ?: 0L).has(PlaybackState.ACTION_SKIP_TO_PREVIOUS)) c.transportControls.skipToPrevious()
        else mediaKey(c, KeyEvent.KEYCODE_MEDIA_PREVIOUS)
    }

    /** For apps that don't advertise a transport action: send the same key a headset button would. */
    private fun mediaKey(c: MediaController, code: Int) {
        c.dispatchMediaButtonEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        c.dispatchMediaButtonEvent(KeyEvent(KeyEvent.ACTION_UP, code))
    }

    private fun Long.has(flag: Long) = this and flag != 0L

    fun openPlayer() {
        val pkg = bound()?.packageName ?: return
        context.packageManager.getLaunchIntentForPackage(pkg)?.let {
            context.startActivity(it.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}
