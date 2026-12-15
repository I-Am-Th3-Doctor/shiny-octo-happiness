package dev.searchlight.lookout.live

import android.app.Notification
import android.content.ComponentName
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.ui.graphics.asImageBitmap
import dev.searchlight.lookout.LookoutApp
import dev.searchlight.lookout.data.AccentSlot
import dev.searchlight.lookout.data.LiveKind
import dev.searchlight.lookout.overlay.OverlayService

/**
 * Used only for the pill's live activities (music, calls, timers), notification peeks and
 * reading a weather app's notification for Juice's outfit. Nothing is stored or sent anywhere.
 */
class LookoutNotificationListener : NotificationListenerService() {
    companion object {
        @Volatile var instance: LookoutNotificationListener? = null
            private set

        private val knownWeather = listOf("weather", "accuweather", "wetter", "meteo", "breezy", "overdrop")
    }

    private val handler = Handler(Looper.getMainLooper())
    private var msm: MediaSessionManager? = null
    private var controllers: List<MediaController> = emptyList()
    private val alertedKeys = LinkedHashMap<String, Long>()

    override fun onListenerConnected() {
        instance = this
        LiveStore.listenerConnected.value = true
        runCatching { setupMedia() }.onFailure { dev.searchlight.lookout.system.Diag.error("setupMedia", it) }
        runCatching { activeNotifications?.forEach { process(it, initial = true) } }
    }

    override fun onListenerDisconnected() {
        instance = null
        LiveStore.listenerConnected.value = false
        runCatching { msm?.removeOnActiveSessionsChangedListener(sessionsListener) }
        controllers.forEach { runCatching { it.unregisterCallback(mediaCallback) } }
        controllers = emptyList()
        LiveStore.media.value = null
        LiveStore.clearNotifications()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        runCatching { process(sbn, initial = false) }.onFailure { dev.searchlight.lookout.system.Diag.error("onNotificationPosted", it) }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        LiveStore.remove(sbn.key)
    }

    private fun process(sbn: StatusBarNotification, initial: Boolean) {
        val pkg = sbn.packageName ?: return
        if (pkg == packageName) return
        val n = sbn.notification ?: return
        val ex = n.extras
        val title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim()
        val text = ex.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim()
        val ongoing = sbn.isOngoing || (n.flags and Notification.FLAG_ONGOING_EVENT) != 0
        val isMedia = ex.containsKey(Notification.EXTRA_MEDIA_SESSION)
        val chrono = ex.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER)
        val countDown = ex.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN)

        if (isWeatherSource(pkg)) parseWeather(listOfNotNull(title, text, ex.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()).joinToString(" "))

        // Calls
        if (n.category == Notification.CATEGORY_CALL && (ongoing || n.fullScreenIntent != null)) {
            val ringing = n.fullScreenIntent != null && !chrono
            LiveStore.putCall(Chrono(sbn.key, pkg, title ?: "Call", if (chrono) n.`when` else null, false,
                if (ringing) "Incoming" else text, sbn.postTime))
            return
        }
        // Timers & stopwatches
        val clocky = pkg.contains("clock") || n.category == Notification.CATEGORY_STOPWATCH ||
            n.category == Notification.CATEGORY_ALARM && ongoing
        if (ongoing && !isMedia && (chrono || clocky)) {
            if (!clocky && n.category == Notification.CATEGORY_NAVIGATION) return
            LiveStore.putTimer(Chrono(sbn.key, pkg, title ?: "Timer", if (chrono) n.`when` else null, countDown,
                if (chrono) null else text, sbn.postTime))
            return
        }
        LiveStore.remove(sbn.key)

        // Peeks
        if (initial || ongoing || isMedia) return
        if ((n.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return
        val prefs = LookoutApp.prefs
        if (!prefs.live(LiveKind.NOTIFICATIONS)) return
        val ranking = Ranking()
        if (currentRanking?.getRanking(sbn.key, ranking) == true &&
            ranking.importance < android.app.NotificationManager.IMPORTANCE_DEFAULT) return
        val now = System.currentTimeMillis()
        if ((n.flags and Notification.FLAG_ONLY_ALERT_ONCE) != 0 && alertedKeys.containsKey(sbn.key)) return
        alertedKeys[sbn.key] = now
        if (alertedKeys.size > 64) alertedKeys.remove(alertedKeys.keys.first())
        if (OverlayService.instance?.env?.value?.foregroundPkg == pkg) return
        if (title.isNullOrEmpty() && text.isNullOrEmpty()) return
        val icon = LookoutApp.apps.packageIcon(pkg)
        LiveStore.emit(
            PillEvent(LiveKind.NOTIFICATIONS, AccentSlot.NOTIFY,
                title ?: LookoutApp.apps.packageLabel(pkg), text, image = icon, durationMs = 3200)
        )
    }

    // ---- weather (only from the app the user picked, or well-known weather apps when unset)
    private fun isWeatherSource(pkg: String): Boolean {
        val chosen = LookoutApp.prefs.weatherPkg
        return if (chosen != null) pkg == chosen else knownWeather.any { pkg.lowercase().contains(it) }
    }

    private fun parseWeather(s: String) {
        if (s.isBlank()) return
        val low = s.lowercase()
        val t = Regex("(-?\\d{1,3})\\s*°\\s*([cf])?").find(low)
        var tempC: Int? = null
        if (t != null) {
            val v = t.groupValues[1].toInt()
            val f = t.groupValues[2] == "f" || (t.groupValues[2].isEmpty() && java.util.Locale.getDefault().country == "US")
            tempC = if (f) ((v - 32) * 5 / 9) else v
        }
        val cond = when {
            listOf("rain", "shower", "drizzle", "storm", "thunder").any { low.contains(it) } -> Weather.RAIN
            listOf("snow", "sleet", "ice", "frost", "freez").any { low.contains(it) } -> Weather.COLD
            listOf("clear", "sunny", "sun ").any { low.contains(it) } -> Weather.CLEAR
            listOf("cloud", "overcast", "fog", "mist").any { low.contains(it) } -> Weather.CLOUDY
            else -> null
        }
        if (cond == null && tempC == null) return
        val prev = LiveStore.weather.value
        LiveStore.weather.value = WeatherInfo(cond ?: prev.condition, tempC ?: prev.tempC, System.currentTimeMillis())
    }

    // ---- media sessions
    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { list ->
        runCatching { updateControllers(list ?: emptyList()) }.onFailure { dev.searchlight.lookout.system.Diag.error("sessionsChanged", it) }
    }

    private val mediaCallback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) = safePublish()
        override fun onMetadataChanged(metadata: MediaMetadata?) = safePublish()
        override fun onSessionDestroyed() = safePublish()
    }

    private fun setupMedia() {
        val m = getSystemService(MediaSessionManager::class.java) ?: return
        msm = m
        val comp = ComponentName(this, LookoutNotificationListener::class.java)
        runCatching {
            m.addOnActiveSessionsChangedListener(sessionsListener, comp, handler)
            updateControllers(m.getActiveSessions(comp))
        }
    }

    private fun updateControllers(list: List<MediaController>) {
        controllers.forEach { runCatching { it.unregisterCallback(mediaCallback) } }
        controllers = list
        list.forEach { runCatching { it.registerCallback(mediaCallback, handler) } }
        publishMedia()
    }

    private fun safePublish() {
        runCatching { publishMedia() }.onFailure { dev.searchlight.lookout.system.Diag.error("publishMedia", it) }
    }

    private var lastArtKey: String? = null
    private var lastArt: androidx.compose.ui.graphics.ImageBitmap? = null

    private fun publishMedia() {
        val c = controllers.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
            ?: controllers.firstOrNull()
        if (c == null) { LiveStore.media.value = null; return }
        val md = c.metadata
        val title = md?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: md?.description?.title?.toString() ?: ""
        val artist = md?.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: md?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST) ?: md?.description?.subtitle?.toString() ?: ""
        val playing = c.playbackState?.state == PlaybackState.STATE_PLAYING
        val artKey = "${c.packageName}|$title|$artist"
        if (artKey != lastArtKey) {
            lastArtKey = artKey
            val bmp: Bitmap? = md?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                ?: md?.getBitmap(MediaMetadata.METADATA_KEY_ART)
                ?: md?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
            lastArt = bmp?.let { runCatching { Bitmap.createScaledBitmap(it, 160, 160, true).asImageBitmap() }.getOrNull() }
        }
        val prev = LiveStore.media.value
        val duration = md?.getLong(MediaMetadata.METADATA_KEY_DURATION)?.takeIf { it > 0 } ?: 0L
        val canSeek = (c.playbackState?.actions ?: 0L) and PlaybackState.ACTION_SEEK_TO != 0L
        val info = MediaInfo(title, artist, lastArt, playing, c.packageName, c, duration, canSeek)
        LiveStore.media.value = if (title.isEmpty() && !playing) null else info
        if (playing && title.isNotEmpty() && (prev?.title != title || prev.playing != true) &&
            LookoutApp.prefs.live(LiveKind.MUSIC)
        ) {
            LiveStore.emit(PillEvent(LiveKind.MUSIC, AccentSlot.MUSIC, title, artist.ifEmpty { null },
                icon = Icons.Rounded.MusicNote, image = lastArt, durationMs = 2600))
        }
    }
}
