package dev.searchlight.lookout.live

import android.media.session.MediaController
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import dev.searchlight.lookout.data.AccentSlot
import dev.searchlight.lookout.data.LiveKind
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

data class ChargeInfo(val level: Int, val charging: Boolean, val full: Boolean)

class MediaInfo(
    val title: String,
    val artist: String,
    val art: ImageBitmap?,
    val playing: Boolean,
    val pkg: String,
    val controller: MediaController?,
    val durationMs: Long = 0L,
    val canSeek: Boolean = false,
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

/** A ticking activity from a notification: call timer, countdown, stopwatch. */
data class Chrono(
    val key: String,
    val pkg: String,
    val label: String,
    val base: Long?,          // wall-clock base for a ticking chronometer, null if static
    val countDown: Boolean,
    val staticText: String?,  // e.g. "Paused" when not ticking
    val postedAt: Long,
)

enum class Weather { UNKNOWN, CLEAR, CLOUDY, RAIN, COLD }

data class WeatherInfo(val condition: Weather, val tempC: Int?, val at: Long)

/** A short-lived expansion of the pill. */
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
    private val _timers = MutableStateFlow<Map<String, Chrono>>(emptyMap())
    val timers: StateFlow<Map<String, Chrono>> = _timers
    private val _calls = MutableStateFlow<Map<String, Chrono>>(emptyMap())
    val calls: StateFlow<Map<String, Chrono>> = _calls
    val headphones = MutableStateFlow(false)
    val weather = MutableStateFlow(WeatherInfo(Weather.UNKNOWN, null, 0))
    val listenerConnected = MutableStateFlow(false)
    val events = MutableSharedFlow<PillEvent>(extraBufferCapacity = 8)

    fun emit(e: PillEvent) { events.tryEmit(e) }

    fun putTimer(c: Chrono) = _timers.update { it + (c.key to c) }
    fun putCall(c: Chrono) = _calls.update { it + (c.key to c) }
    fun remove(key: String) {
        _timers.update { it - key }
        _calls.update { it - key }
    }
    fun clearNotifications() { _timers.value = emptyMap(); _calls.value = emptyMap() }
}
