package com.broadsheet.launcher.service

import android.service.notification.NotificationListenerService
import com.broadsheet.launcher.BroadsheetApp
import android.service.notification.StatusBarNotification

/**
 * Exists only because Android requires notification-listener access before an app may see
 * media sessions (for the music tile). Every notification is ignored: nothing is read,
 * stored, counted or shown.
 */
class MediaListenerService : NotificationListenerService() {
    // Tell the music tile straight away when Android connects or drops this listener
    // (i.e. access granted or revoked), even while the launcher is in the background.
    override fun onListenerConnected() { (applicationContext as BroadsheetApp).media.refreshAccess() }
    override fun onListenerDisconnected() { (applicationContext as BroadsheetApp).media.refreshAccess() }

    override fun onNotificationPosted(sbn: StatusBarNotification?) = Unit
    override fun onNotificationRemoved(sbn: StatusBarNotification?) = Unit
}
