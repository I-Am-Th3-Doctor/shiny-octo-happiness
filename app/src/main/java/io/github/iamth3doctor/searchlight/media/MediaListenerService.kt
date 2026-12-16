package io.github.iamth3doctor.searchlight.media

import android.app.Notification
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
        recount(null) // everything already in the shade, not only what comes next
    }

    override fun onListenerDisconnected() {
        IslandFeed.connected = false
        IslandFeed.canceller = null
        Badges.update(emptyMap())
        IslandFeed.clear()
        // Ask to be bound again (Android drops listeners now and then, and on app updates).
        rebind(this)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) = recount(sbn)

    override fun onNotificationRemoved(sbn: StatusBarNotification?) = recount(null)

    private fun recount(posted: StatusBarNotification?) {
        val active = try { activeNotifications } catch (e: Exception) { null } ?: return
        Badges.update(BadgeCounts.count(active.map { sbn ->
            BadgeCounts.Posted(
                sbn.packageName,
                ongoing = sbn.isOngoing || sbn.notification.flags and Notification.FLAG_FOREGROUND_SERVICE != 0,
                groupSummary = sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0,
            )
        }))
        IslandFeed.update(active.toList(), posted, packageName)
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
