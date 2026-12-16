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
 * Used only for the island's live activities (music, calls, timers…), its notification queue
 * (with buttons, inline reply and an explicit dismiss, the only thing that ever cancels one) and
 * reading a weather app's notification. Nothing is stored or sent anywhere.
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
        // The queue is the shade: populate from everything already there.
        runCatching {
            LiveStore.clearNotifications()
            activeNotifications?.sortedBy { it.postTime }?.forEach { process(it, initial = true) }
            dev.searchlight.lookout.system.Diag.info("Notification listener connected: ${LiveStore.peeks.value.size} notifications queued from the shade")
        }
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

    private val navApps = setOf(
        "com.google.android.apps.maps", "com.waze", "com.here.app.maps", "net.osmand", "net.osmand.plus",
        "com.sygic.aura", "app.organicmaps", "com.mapbox.navigation", "com.citymapper.app.release",
    )
    private val scoreApps = listOf(
        "com.espn.score_center", "com.fivemobile.thescore", "com.yahoo.mobile.client.android.sportacular",
        "com.mobilefootie.wc2010", "com.mobilefootie.fotmob", "de.motain.iliga", "com.bbc.sport", "com.cbs.sports",
        "com.foxsports.android", "com.nbaimd.gametime.nba2011", "com.bamnetworks.mobile.android.gameday.atbat",
        "com.livescore", "com.sofascore.results", "com.google.android.apps.sports",
    )
    private val quietCategories = setOf(
        Notification.CATEGORY_SERVICE, Notification.CATEGORY_STATUS, Notification.CATEGORY_SYSTEM,
        Notification.CATEGORY_PROGRESS, Notification.CATEGORY_TRANSPORT, Notification.CATEGORY_RECOMMENDATION,
    )
    private val FLAG_PROMOTED_ONGOING = 0x00040000 // Notification.FLAG_PROMOTED_ONGOING (Android 16)
    private val recordingText = Regex("(screen ?record|recording screen|screen capture|recording\\s*[0-9:]+)", RegexOption.IGNORE_CASE)

    private fun actionsOf(n: Notification): List<NotifAction> =
        (n.actions ?: emptyArray()).mapNotNull { a ->
            val pi = a.actionIntent ?: return@mapNotNull null
            val title = a.title?.toString()?.trim().orEmpty()
            if (title.isEmpty()) return@mapNotNull null
            NotifAction(title, pi, a.remoteInputs?.firstOrNull { it.allowFreeFormInput })
        }

    private fun largeImage(n: Notification): androidx.compose.ui.graphics.ImageBitmap? = runCatching {
        val ic = n.getLargeIcon() ?: return@runCatching null
        val d = ic.loadDrawable(this) ?: return@runCatching null
        val w = d.intrinsicWidth.takeIf { it > 0 } ?: 96
        val h = d.intrinsicHeight.takeIf { it > 0 } ?: 96
        val scale = 128f / maxOf(w, h)
        val bmp = Bitmap.createBitmap(maxOf(1, (w * minOf(1f, scale)).toInt()), maxOf(1, (h * minOf(1f, scale)).toInt()), Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(bmp)
        d.setBounds(0, 0, bmp.width, bmp.height); d.draw(c)
        bmp.asImageBitmap()
    }.getOrNull()

    private fun process(sbn: StatusBarNotification, initial: Boolean) {
        val pkg = sbn.packageName ?: return
        if (pkg == packageName) return
        val n = sbn.notification ?: return
        val ex = n.extras
        val prefs = LookoutApp.prefs
        val title = (ex.getCharSequence(Notification.EXTRA_TITLE_BIG) ?: ex.getCharSequence(Notification.EXTRA_TITLE))?.toString()?.trim()
        val text = (ex.getCharSequence(Notification.EXTRA_TEXT) ?: ex.getCharSequence(Notification.EXTRA_SUB_TEXT))?.toString()?.trim()
        val ongoing = sbn.isOngoing || (n.flags and Notification.FLAG_ONGOING_EVENT) != 0
        val isMedia = ex.containsKey(Notification.EXTRA_MEDIA_SESSION)
        val chrono = ex.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER)
        val countDown = ex.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN)
        val pMax = ex.getInt(Notification.EXTRA_PROGRESS_MAX, 0)
        val progress = if (pMax > 0 && !ex.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE)) ex.getInt(Notification.EXTRA_PROGRESS, 0).toFloat() / pMax else null

        if (isWeatherSource(pkg)) parseWeather(pkg, listOfNotNull(title, text, ex.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()).joinToString(" "))

        fun activity(kind: IslandKind, t: String, ringing: Boolean = false) = LiveActivity(
            sbn.key, kind, pkg, t, text, if (chrono) n.`when` else null, countDown,
            largeImage(n), progress, actionsOf(n), n.contentIntent, sbn.postTime, ringing,
        )

        // Calls
        if (n.category == Notification.CATEGORY_CALL && (ongoing || n.fullScreenIntent != null)) {
            if (!prefs.live(LiveKind.CALL)) { LiveStore.remove(sbn.key); return }
            val person = runCatching {
                ex.getParcelable(Notification.EXTRA_CALL_PERSON, android.app.Person::class.java)?.name?.toString()
            }.getOrNull()
            val ringing = n.fullScreenIntent != null && !chrono
            LiveStore.putActivity(activity(IslandKind.CALL, person ?: title ?: "Call", ringing).copy(text = if (ringing) "Incoming call" else text))
            return
        }
        // Alarms (ringing or snoozed); a chronometer in the clock app is a timer instead.
        if (n.category == Notification.CATEGORY_ALARM && !chrono &&
            (n.fullScreenIntent != null || text?.contains("snooz", true) == true || title?.contains("snooz", true) == true)
        ) {
            if (!prefs.live(LiveKind.ALARM)) { LiveStore.remove(sbn.key); return }
            LiveStore.putActivity(activity(IslandKind.ALARM, title ?: "Alarm", ringing = n.fullScreenIntent != null))
            return
        }
        // Screen recording
        if (ongoing && !isMedia && (pkg.contains("screenrecord", true) ||
                recordingText.containsMatchIn(listOfNotNull(title, text).joinToString(" ")))
        ) {
            if (!prefs.live(LiveKind.RECORDING)) { LiveStore.remove(sbn.key); return }
            LiveStore.putActivity(activity(IslandKind.RECORDING, title ?: "Recording screen"))
            return
        }
        // Navigation
        if (ongoing && !isMedia && (n.category == Notification.CATEGORY_NAVIGATION || pkg in navApps)) {
            if (!prefs.live(LiveKind.NAVIGATION)) { LiveStore.remove(sbn.key); return }
            LiveStore.putActivity(activity(IslandKind.NAV, title ?: "Navigating"))
            return
        }
        // Live updates (Android 16 promoted ongoing) and live scores from sports apps
        if (ongoing && !isMedia && ((n.flags and FLAG_PROMOTED_ONGOING) != 0 || ex.getBoolean("android.requestPromotedOngoing") ||
                scoreApps.any { pkg.startsWith(it) })
        ) {
            if (!prefs.live(LiveKind.LIVE)) { LiveStore.remove(sbn.key); return }
            val critical = ex.getCharSequence("android.shortCriticalText")?.toString()
            LiveStore.putActivity(activity(IslandKind.LIVE, title ?: LookoutApp.apps.packageLabel(pkg)).copy(text = listOfNotNull(critical, text).joinToString(" · ").ifEmpty { null }))
            return
        }
        // Timers & stopwatches
        val clocky = pkg.contains("clock") || n.category == Notification.CATEGORY_STOPWATCH ||
            n.category == Notification.CATEGORY_ALARM && ongoing
        if (ongoing && !isMedia && (chrono || clocky)) {
            if (!prefs.live(LiveKind.TIMER)) { LiveStore.remove(sbn.key); return }
            LiveStore.putActivity(activity(IslandKind.TIMER, title ?: "Timer").copy(text = if (chrono) text else text))
            return
        }
        // Not (or no longer) a live activity. Nothing here ever cancels a notification.
        LiveStore.remove(sbn.key)

        // Notifications: every one in the shade the island may show is queued (also those already
        // there when the listener connects); only a fresh, alerting one gets the heads-up.
        if (ongoing || isMedia) return
        if ((n.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return
        if ((n.flags and Notification.FLAG_FOREGROUND_SERVICE) != 0) return
        if (n.category in quietCategories) return
        if (!prefs.live(LiveKind.NOTIFICATIONS)) return
        if (title.isNullOrEmpty() && text.isNullOrEmpty()) return
        val ranking = Ranking()
        val importance = if (currentRanking?.getRanking(sbn.key, ranking) == true) ranking.importance else android.app.NotificationManager.IMPORTANCE_DEFAULT
        if (importance <= android.app.NotificationManager.IMPORTANCE_MIN) return
        val now = System.currentTimeMillis()
        val alerting = !initial && importance >= android.app.NotificationManager.IMPORTANCE_DEFAULT &&
            !((n.flags and Notification.FLAG_ONLY_ALERT_ONCE) != 0 && alertedKeys.containsKey(sbn.key)) &&
            OverlayService.instance?.env?.value?.foregroundPkg != pkg && pkg !in prefs.notifBlocked
        alertedKeys[sbn.key] = now
        if (alertedKeys.size > 64) alertedKeys.remove(alertedKeys.keys.first())
        // Messaging style: show the latest message rather than the summary line.
        val lastMsg = runCatching {
            val msgs = ex.getParcelableArray(Notification.EXTRA_MESSAGES, android.os.Parcelable::class.java)
            msgs?.lastOrNull()?.let { (it as android.os.Bundle).getCharSequence("text")?.toString() }
        }.getOrNull()
        val app = LookoutApp.apps.packageLabel(pkg)
        val sender = runCatching {
            val msgs = ex.getParcelableArray(Notification.EXTRA_MESSAGES, android.os.Parcelable::class.java)
            msgs?.lastOrNull()?.let { (it as android.os.Bundle).getCharSequence("sender")?.toString() }
        }.getOrNull()
        val body = lastMsg?.let { if (!sender.isNullOrBlank() && sender != title) "$sender: $it" else it }
            ?: ex.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim() ?: text
        LiveStore.putPeek(NotifPeek(sbn.key, pkg, app, title ?: app, body,
            largeImage(n) ?: LookoutApp.apps.packageIcon(pkg), actionsOf(n), n.contentIntent ?: n.fullScreenIntent, sbn.postTime,
            clearable = sbn.isClearable, color = n.color))
        if (alerting) LiveStore.headsUp.value = sbn.key
    }

    // ---- weather (only from the app the user picked, or well-known weather apps when unset)
    private fun isWeatherSource(pkg: String): Boolean {
        val chosen = LookoutApp.prefs.weatherPkg
        return if (chosen != null) pkg == chosen else knownWeather.any { pkg.lowercase().contains(it) }
    }

    private fun parseWeather(pkg: String, s: String) {
        if (s.isBlank()) return
        val low = s.lowercase()
        val t = Regex("(-?\\d{1,3})\\s*°\\s*([cf])?").find(low)
        var tempC: Int? = null
        if (t != null) {
            val v = t.groupValues[1].toInt()
            val f = t.groupValues[2] == "f" || (t.groupValues[2].isEmpty() && java.util.Locale.getDefault().country == "US")
            tempC = if (f) ((v - 32) * 5 / 9) else v
        }
        // Rain only when it's falling now — not "rain later", "40% chance of showers", "storm tonight".
        val forecast = Regex("later|chance|likely|expected|possible|tonight|tomorrow|starting|from \\d|in \\d+ ?min|until|ending|stops")
        val rainWord = listOf("rain", "shower", "drizzle", "storm", "thunder").any { low.contains(it) }
        val cond = when {
            rainWord && !forecast.containsMatchIn(low) -> Weather.RAIN
            rainWord -> Weather.CLOUDY
            listOf("snow", "sleet", "ice", "frost", "freez").any { low.contains(it) } -> Weather.COLD
            listOf("clear", "sunny", "sun ").any { low.contains(it) } -> Weather.CLEAR
            listOf("cloud", "overcast", "fog", "mist").any { low.contains(it) } -> Weather.CLOUDY
            else -> null
        }
        if (cond == null && tempC == null) return
        val prev = LiveStore.weather.value
        LiveStore.weather.value = WeatherInfo(cond ?: prev.condition, tempC ?: prev.tempC, System.currentTimeMillis(), pkg, s.take(80))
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
    private var lastArtLarge: androidx.compose.ui.graphics.ImageBitmap? = null
    private val customIcons = HashMap<String, androidx.compose.ui.graphics.ImageBitmap?>()

    private fun customActions(c: MediaController): List<MediaCustomAction> =
        c.playbackState?.customActions.orEmpty().take(4).map { ca ->
            val k = "${c.packageName}:${ca.icon}"
            val icon = customIcons.getOrPut(k) {
                runCatching {
                    val res = packageManager.getResourcesForApplication(c.packageName)
                    val d = res.getDrawable(ca.icon, null)
                    val bmp = Bitmap.createBitmap(72, 72, Bitmap.Config.ARGB_8888)
                    d.setBounds(0, 0, 72, 72); d.draw(android.graphics.Canvas(bmp))
                    bmp.asImageBitmap()
                }.getOrNull()
            }
            MediaCustomAction(ca.action, ca.name?.toString().orEmpty(), icon)
        }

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
            lastArtLarge = bmp?.let { b ->
                runCatching {
                    val sc = 480f / maxOf(b.width, b.height)
                    (if (sc < 1f) Bitmap.createScaledBitmap(b, (b.width * sc).toInt().coerceAtLeast(1), (b.height * sc).toInt().coerceAtLeast(1), true) else b).asImageBitmap()
                }.getOrNull()
            }
        }
        val prev = LiveStore.media.value
        val duration = md?.getLong(MediaMetadata.METADATA_KEY_DURATION)?.takeIf { it > 0 } ?: 0L
        val canSeek = (c.playbackState?.actions ?: 0L) and PlaybackState.ACTION_SEEK_TO != 0L
        val info = MediaInfo(title, artist, lastArt, playing, c.packageName, c, duration, canSeek,
            runCatching { customActions(c) }.getOrDefault(emptyList()), lastArtLarge)
        LiveStore.media.value = if (title.isEmpty() && !playing) null else info
        if (playing && title.isNotEmpty() && (prev?.title != title || prev.playing != true) &&
            LookoutApp.prefs.live(LiveKind.MUSIC)
        ) {
            LiveStore.emit(PillEvent(LiveKind.MUSIC, AccentSlot.MUSIC, title, artist.ifEmpty { null },
                icon = Icons.Rounded.MusicNote, image = lastArt, durationMs = 2600))
        }
    }
}
