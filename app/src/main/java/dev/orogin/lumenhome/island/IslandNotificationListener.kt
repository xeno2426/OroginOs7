package dev.orogin.lumenhome.island

import android.service.notification.NotificationListenerService

/**
 * Bound strictly to allow MediaSessionManager.getActiveSessions().
 * Does not read, store, or log any notification content.
 */
class IslandNotificationListener : NotificationListenerService() {
    override fun onListenerConnected() {
        super.onListenerConnected()
        runCatching { IslandOverlayService.syncState(this) }
    }

    override fun onListenerDisconnected() {
        runCatching {
            IslandPrefs.addHideReason(this, "listener_disconnected")
            IslandOverlayService.syncState(this)
        }
        super.onListenerDisconnected()
    }
}
