package com.broadsheet.launcher.data

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import com.broadsheet.launcher.service.MediaListenerService
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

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
    private val listener = ComponentName(context, MediaListenerService::class.java)
    private val msm = context.getSystemService(MediaSessionManager::class.java)
    private var current: MediaController? = null

    fun hasAccess(): Boolean {
        val enabled = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners") ?: return false
        return enabled.split(":").any { ComponentName.unflattenFromString(it) == listener }
    }

    fun nowPlaying(): Flow<NowPlaying?> = callbackFlow {
        if (!hasAccess()) {
            trySend(null); awaitClose { }; return@callbackFlow
        }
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
            trySend(null)
        }
        awaitClose {
            current?.unregisterCallback(cb)
            runCatching { msm.removeOnActiveSessionsChangedListener(sessionsListener) }
        }
    }.distinctUntilChanged()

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
