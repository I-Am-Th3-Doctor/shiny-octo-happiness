package io.github.iamth3doctor.searchlight.island

import android.app.Notification
import android.app.PendingIntent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.service.notification.StatusBarNotification

/**
 * The island's calls and timers, read by the notification listener (the same one the Music
 * tile and the badges use). Only a notification's category, call type, chronometer flags and
 * time, and the intent that opens it are looked at: never its title, text or who is calling.
 */
object IslandAlerts {

    class Alert(val call: IslandModel.Call?, val timer: IslandModel.Timer?, val open: PendingIntent?)

    @Volatile var alerts: List<Alert> = emptyList()
        private set

    private val listeners = LinkedHashSet<() -> Unit>()
    private val main = Handler(Looper.getMainLooper())

    fun addListener(l: () -> Unit) { listeners += l }
    fun removeListener(l: () -> Unit) { listeners -= l }

    fun update(active: List<StatusBarNotification>, now: Long = System.currentTimeMillis()) {
        val next = active.mapNotNull { from(it, now) }
        main.post {
            alerts = next
            listeners.toList().forEach { it() }
        }
    }

    fun clear() = main.post { alerts = emptyList(); listeners.toList().forEach { it() } }

    val call: Alert? get() = alerts.firstOrNull { it.call != null }
    /** The timer ending soonest. */
    val timer: Alert? get() = alerts.filter { it.timer != null }.minByOrNull { it.timer!!.endsAt }

    private fun from(sbn: StatusBarNotification, now: Long): Alert? {
        val n = sbn.notification
        val extras = n.extras
        if (n.category == Notification.CATEGORY_CALL) {
            // Android 12+ says which kind of call; before, a full-screen intent means it's ringing.
            val type = if (Build.VERSION.SDK_INT >= 31) extras.getInt(Notification.EXTRA_CALL_TYPE, 0) else 0
            val incoming = type == CALL_TYPE_INCOMING || (type == 0 && n.fullScreenIntent != null)
            return if (incoming) Alert(IslandModel.Call(sbn.packageName), null, n.contentIntent ?: n.fullScreenIntent) else null
        }
        // A running countdown: the clock's timer shows its end as a counting-down chronometer.
        val chrono = extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER)
        val down = extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN)
        if (chrono && down && n.`when` > now) return Alert(null, IslandModel.Timer(sbn.packageName, n.`when`), n.contentIntent)
        return null
    }

    private const val CALL_TYPE_INCOMING = 1 // Notification.CallStyle.CALL_TYPE_INCOMING
}
