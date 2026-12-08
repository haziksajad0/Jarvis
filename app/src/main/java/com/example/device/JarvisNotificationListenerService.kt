package com.example.device

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class CapturedNotification(
    val key: String,
    val appLabel: String,
    val title: String,
    val text: String,
    val postedAt: Long
)

object NotificationInboxStore {
    private const val MAX_ITEMS = 20

    private val _notifications = MutableStateFlow<List<CapturedNotification>>(emptyList())
    val notifications: StateFlow<List<CapturedNotification>> = _notifications.asStateFlow()

    fun addOrUpdate(item: CapturedNotification) {
        val updated = (_notifications.value.filterNot { it.key == item.key } + item)
            .sortedByDescending { it.postedAt }
            .take(MAX_ITEMS)
        _notifications.value = updated
    }

    fun removeByKey(key: String) {
        _notifications.value = _notifications.value.filterNot { it.key == key }
    }

    fun clear() {
        _notifications.value = emptyList()
    }
}

class JarvisNotificationListenerService : NotificationListenerService() {

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        if (sbn.packageName == packageName) return
        if (sbn.isOngoing) return

        val extras = sbn.notification?.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        if (title.isBlank() && text.isBlank()) return

        val appLabel = runCatching {
            val ai = packageManager.getApplicationInfo(sbn.packageName, 0)
            packageManager.getApplicationLabel(ai).toString()
        }.getOrDefault(sbn.packageName.substringAfterLast('.'))

        NotificationInboxStore.addOrUpdate(
            CapturedNotification(
                key = sbn.key,
                appLabel = appLabel,
                title = title.ifBlank { appLabel },
                text = text,
                postedAt = sbn.postTime
            )
        )
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        if (sbn != null) {
            NotificationInboxStore.removeByKey(sbn.key)
        }
    }
}
