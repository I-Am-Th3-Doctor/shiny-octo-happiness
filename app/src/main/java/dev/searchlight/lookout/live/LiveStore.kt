package dev.searchlight.lookout.live

import android.app.PendingIntent
import android.app.RemoteInput
import android.media.session.MediaController
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import dev.searchlight.lookout.data.AccentSlot
import dev.searchlight.lookout.data.LiveKind
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

data class ChargeInfo(val level: Int, val charging: Boolean, val full: Boolean, val plug: String = "", val minutesToFull: Int? = null)

/** A media app's own extra button (like, shuffle, 10 s back…), from its PlaybackState. */
class MediaCustomAction(val action: String, val name: String, val icon: ImageBitmap?)

class MediaInfo(
    val title: String,
    val artist: String,
    val art: ImageBitmap?,
    val playing: Boolean,
    val pkg: String,
    val controller: MediaController?,
    val durationMs: Long = 0L,
    val canSeek: Boolean = false,
    val custom: List<MediaCustomAction> = emptyList(),
    /** The full-resolution art for the blurred backdrop of the expanded card. */
    val artLarge: ImageBitmap? = null,
) {
    /**
     * Live playback position, read from the same session's current PlaybackState (no polling of
     * the app, no rebind): position at the last update, advanced by elapsed time × speed.
     */
    fun positionMs(): Long {
        val ps = controller?.playbackState ?: return 0L
        var pos = ps.position
        if (ps.state == android.media.session.PlaybackState.STATE_PLAYING && ps.lastPositionUpdateTime > 0) {
            pos += ((android.os.SystemClock.elapsedRealtime() - ps.lastPositionUpdateTime) * ps.playbackSpeed).toLong()
        }
        return if (durationMs > 0) pos.coerceIn(0L, durationMs) else pos.coerceAtLeast(0L)
    }
}

/** Island slots in priority order: call > timer > media > navigation > charging > notification. */
enum class IslandKind(val priority: Int, val sticky: Boolean, val accent: AccentSlot) {
    CALL(100, true, AccentSlot.CALL),
    ALARM(95, true, AccentSlot.ALARM),
    TIMER(90, true, AccentSlot.TIMER),
    RECORDING(85, true, AccentSlot.RECORD),
    MEDIA(80, true, AccentSlot.MUSIC),
    NAV(70, true, AccentSlot.NAV),
    /** Android 16 live updates (promoted ongoing notifications) and score apps' ongoing scores. */
    LIVE(65, true, AccentSlot.NAV),
    CHARGING(60, true, AccentSlot.CHARGING),
    DEVICE(55, false, AccentSlot.DEVICE),
    NOTIFICATION(50, false, AccentSlot.NOTIFY),
    WEATHER(10, false, AccentSlot.IDLE),
}

/** One button of a notification. [reply] set = inline reply (free-form RemoteInput). */
class NotifAction(val title: String, val intent: PendingIntent, val reply: RemoteInput?)

/** An ongoing activity read from a notification: call, timer/stopwatch, alarm, navigation, screen recording. */
data class LiveActivity(
    val key: String,
    val kind: IslandKind,
    val pkg: String,
    val title: String,
    val text: String?,
    val chronoBase: Long?,      // wall-clock base for a ticking chronometer, null if static
    val countDown: Boolean,
    val image: ImageBitmap?,    // caller photo, turn arrow…
    val progress: Float?,       // 0..1 when the notification has a progress bar
    val actions: List<NotifAction>,
    val contentIntent: PendingIntent?,
    val postedAt: Long,
    val ringing: Boolean = false,
)

/**
 * A notification in the shade that the island may show: each is its own stop on the carousel.
 * The shade is the source of truth: it's here from the moment the listener connects and stays
 * until it leaves the shade or is dismissed in the island.
 */
data class NotifPeek(
    val key: String,
    val pkg: String,
    val app: String,
    val title: String,
    val text: String?,
    val image: ImageBitmap?,
    val actions: List<NotifAction>,
    val contentIntent: PendingIntent?,
    val postedAt: Long,
    /** Can be cleared from the shade (not ongoing, not a foreground service). */
    val clearable: Boolean = true,
    /** The app's own accent for this notification; 0 for none. */
    val color: Int = 0,
)

data class BtDevice(val address: String, val name: String, val level: Int?, val connectedAt: Long)

enum class Weather { UNKNOWN, CLEAR, CLOUDY, RAIN, COLD }

data class WeatherInfo(val condition: Weather, val tempC: Int?, val at: Long, val pkg: String? = null, val text: String? = null)

/** A short-lived expansion of the pill (ringer, headphones, plug-in…). */
data class PillEvent(
    val kind: LiveKind,
    val accent: AccentSlot,
    val title: String,
    val subtitle: String? = null,
    val icon: ImageVector? = null,
    val image: ImageBitmap? = null,
    val durationMs: Long = 2800,
)

/** Process-wide live state shared by the notification listener, system monitors and the overlay. */
object LiveStore {
    val charging = MutableStateFlow<ChargeInfo?>(null)
    val media = MutableStateFlow<MediaInfo?>(null)
    private val _activities = MutableStateFlow<Map<String, LiveActivity>>(emptyMap())
    val activities: StateFlow<Map<String, LiveActivity>> = _activities
    private val _peeks = MutableStateFlow<List<NotifPeek>>(emptyList())
    /** Every notification in the shade the island may show, newest first (before per-app filtering). */
    val peeks: StateFlow<List<NotifPeek>> = _peeks
    /** A notification that just arrived and alerts: shown big for a moment, then it shrinks to its icon. */
    val headsUp = MutableStateFlow<String?>(null)
    /** Dismissed in the island but can't be cleared: out of the island, still in the shade. */
    private val putAway = HashSet<String>()
    /** The last time the island cleared a notification: what asked, which app, when (diagnostics). */
    @Volatile var lastCancel: String? = null
    val bluetooth = MutableStateFlow<BtDevice?>(null)
    val headphones = MutableStateFlow(false)
    val weather = MutableStateFlow(WeatherInfo(Weather.UNKNOWN, null, 0))
    val listenerConnected = MutableStateFlow(false)
    val events = MutableSharedFlow<PillEvent>(extraBufferCapacity = 8)

    fun emit(e: PillEvent) { events.tryEmit(e) }

    fun putActivity(a: LiveActivity) = _activities.update { it + (a.key to a) }
    fun putPeek(p: NotifPeek) {
        if (p.key in putAway) return
        _peeks.update { list -> (list.filter { it.key != p.key } + p).sortedByDescending { it.postedAt }.take(MAX_NOTES) }
    }

    /** Gone from the shade (cleared anywhere, or the app withdrew it). */
    fun remove(key: String) {
        _activities.update { it - key }
        _peeks.update { list -> list.filter { it.key != key } }
        putAway -= key
        if (headsUp.value == key) headsUp.value = null
    }
    fun clearNotifications() { _activities.value = emptyMap(); _peeks.value = emptyList(); putAway.clear(); headsUp.value = null }

    /** The heads-up moment is over (or it was opened): it stays in the queue. Never cancels. */
    fun headsUpDone(key: String? = null) { if (key == null || headsUp.value == key) headsUp.value = null }

    /**
     * The one place the island clears a notification, and only for an explicit dismiss ([why]:
     * the X, a swipe down, a long swipe). Cleared from the shade for real when it can be
     * (NotificationListenerService.cancelNotification); one that can't is only put away from the island.
     */
    fun dismiss(p: NotifPeek, why: String) {
        val l = LookoutNotificationListener.instance
        if (p.clearable && l != null) {
            runCatching { l.cancelNotification(p.key) }
                .onFailure { dev.searchlight.lookout.system.Diag.error("cancelNotification", it) }
            lastCancel = "$why · ${p.pkg} · ${java.text.DateFormat.getTimeInstance().format(java.util.Date())}"
            dev.searchlight.lookout.system.Diag.info("Island dismissed ${p.pkg} ($why): cleared from the shade")
        } else {
            putAway += p.key
            dev.searchlight.lookout.system.Diag.info("Island put away ${p.pkg} ($why): can't be cleared, still in the shade")
        }
        // Out of the island now; the shade's own removal confirms it a moment later.
        _peeks.update { list -> list.filter { it.key != p.key } }
        if (headsUp.value == p.key) headsUp.value = null
    }

    const val MAX_NOTES = 24
}
