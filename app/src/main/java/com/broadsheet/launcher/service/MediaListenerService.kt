package com.broadsheet.launcher.service

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Exists only because Android requires notification-listener access before an app may see
 * media sessions (for the music tile). Every notification is ignored: nothing is read,
 * stored, counted or shown.
 */
class MediaListenerService : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification?) = Unit
    override fun onNotificationRemoved(sbn: StatusBarNotification?) = Unit
}
