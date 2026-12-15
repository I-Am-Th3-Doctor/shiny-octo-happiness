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

/** A recent alerting notification for heads-up, collapse-to-dot and inline reply. */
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
    /** Newest first. */
    val peeks: StateFlow<List<NotifPeek>> = _peeks
    val bluetooth = MutableStateFlow<BtDevice?>(null)
    val headphones = MutableStateFlow(false)
    val weather = MutableStateFlow(WeatherInfo(Weather.UNKNOWN, null, 0))
    val listenerConnected = MutableStateFlow(false)
    val events = MutableSharedFlow<PillEvent>(extraBufferCapacity = 8)

    fun emit(e: PillEvent) { events.tryEmit(e) }

    fun putActivity(a: LiveActivity) = _activities.update { it + (a.key to a) }
    fun putPeek(p: NotifPeek) = _peeks.update { list -> (listOf(p) + list.filter { it.key != p.key }).take(8) }
    fun dismissPeek(key: String) = _peeks.update { list -> list.filter { it.key != key } }
    fun remove(key: String) {
        _activities.update { it - key }
        _peeks.update { list -> list.filter { it.key != key } }
    }
    fun clearNotifications() { _activities.value = emptyMap(); _peeks.value = emptyList() }
}
