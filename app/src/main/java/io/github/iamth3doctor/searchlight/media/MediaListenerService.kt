package io.github.iamth3doctor.searchlight.media

import android.app.Notification
import android.os.Handler
import android.os.HandlerThread
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import io.github.iamth3doctor.searchlight.apps.BadgeCounts
import io.github.iamth3doctor.searchlight.apps.Badges
import io.github.iamth3doctor.searchlight.island.IslandFeed

/**
 * Android only lets an app see other apps' media sessions (for the Music card) if it has an
 * enabled notification listener: this is it. It also keeps the unread badges ([Badges]): how
 * many notifications each app has posted (package names and counts only); and it feeds home's
 * island ([IslandFeed]): calls, alarms, timers, navigation, live updates and new notifications,
 * with their titles, text, actions and reply boxes so the island can show and answer them.
 * That's read on the phone only, shown only in the island while home is open, and never
 * stored or sent anywhere. Island notifications can be turned off, or muted per app, in the
 * Widget Center.
 */
class MediaListenerService : NotificationListenerService() {

    override fun onListenerConnected() {
        IslandFeed.connected = true
        // Used only by IslandFeed.dismiss: an explicit dismiss in the island.
        IslandFeed.canceller = { key -> try { cancelNotification(key) } catch (e: Exception) { /* gone */ } }
        IslandFeed.refresh = { recountSoon(null) } // the island turned back on: what's in the shade now
        recountSoon(null) // everything already in the shade, not only what comes next
    }

    override fun onListenerDisconnected() {
        IslandFeed.connected = false
        IslandFeed.canceller = null
        IslandFeed.refresh = null
        Badges.update(emptyMap())
        IslandFeed.clear()
        // Ask to be bound again (Android drops listeners now and then, and on app updates).
        rebind(this)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) = recountSoon(sbn)

    override fun onNotificationRemoved(sbn: StatusBarNotification?) = recountSoon(null)

    // These callbacks arrive on the main thread, the one home draws with. Reading the whole
    // shade back ([activeNotifications]) is a blocking call to the system that carries every
    // notification's pictures, and players repost theirs on every change: so it happens on a
    // thread of its own, and a burst of posts makes one read. The results reach the island
    // and the badges on the main thread, as before.
    private val worker: HandlerThread by lazy { HandlerThread("notification-listener").apply { start() } }
    private val work: Handler by lazy { Handler(worker.looper) }
    private val lock = Any()
    private var pendingPosted: StatusBarNotification? = null
    private var scheduled = false

    private fun recountSoon(posted: StatusBarNotification?) {
        synchronized(lock) {
            if (posted != null) pendingPosted = posted
            if (scheduled) return
            scheduled = true
        }
        work.post {
            val p = synchronized(lock) {
                scheduled = false
                pendingPosted.also { pendingPosted = null }
            }
            try {
                recount(p)
            } catch (e: Throwable) {
                io.github.iamth3doctor.searchlight.diag.UiLog.error("Notification read failed", e)
            }
        }
    }

    override fun onDestroy() {
        try { worker.quitSafely() } catch (e: Exception) { /* never started */ }
        super.onDestroy()
    }

    private fun recount(posted: StatusBarNotification?) {
        val active = try { activeNotifications } catch (e: Exception) { null } ?: return
        Badges.update(BadgeCounts.count(active.map { sbn ->
            BadgeCounts.Posted(
                sbn.packageName,
                ongoing = sbn.isOngoing || sbn.notification.flags and Notification.FLAG_FOREGROUND_SERVICE != 0,
                groupSummary = sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0,
            )
        }))
        // The island is off: nothing to read for it (the badges above still count).
        if (IslandFeed.enabled) IslandFeed.update(active.toList(), posted, packageName)
    }

    companion object {
        /** Asks Android to bind the listener again, when access is on but it isn't connected. */
        fun rebind(c: android.content.Context) {
            try {
                requestRebind(android.content.ComponentName(c, MediaListenerService::class.java))
            } catch (e: Exception) { /* no access: nothing to rebind */ }
        }
    }
}
