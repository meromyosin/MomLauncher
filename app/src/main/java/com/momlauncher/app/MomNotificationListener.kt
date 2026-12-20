package com.momlauncher.app

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class SimpleNotification(
    val key: String,
    val title: String,
    val text: String,
    val packageName: String
)

class MomNotificationListener : NotificationListenerService() {

    companion object {
        private val _notifications = MutableStateFlow<List<SimpleNotification>>(emptyList())
        val notifications: StateFlow<List<SimpleNotification>> = _notifications
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        refreshNotifications()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        refreshNotifications()
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        refreshNotifications()
    }

    private fun refreshNotifications() {
        val list = try {
            activeNotifications
                ?.filter { !it.isOngoing }
                ?.mapNotNull { sbn ->
                    val extras = sbn.notification?.extras ?: return@mapNotNull null
                    val title = extras.getCharSequence("android.title")?.toString()?.trim().orEmpty()
                    val text = extras.getCharSequence("android.text")?.toString()?.trim().orEmpty()
                    if (title.isEmpty() && text.isEmpty()) return@mapNotNull null
                    SimpleNotification(
                        key = sbn.key,
                        title = title.ifEmpty { sbn.packageName },
                        text = text,
                        packageName = sbn.packageName
                    )
                }
                ?.take(3)
                .orEmpty()
        } catch (_: Exception) {
            emptyList()
        }
        _notifications.value = list
    }
}
