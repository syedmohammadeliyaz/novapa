package com.nova.assistant.service

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Captures recent notifications so the assistant can give quick spoken overviews
 * ("you have 3 new WhatsApp messages") without opening each app. Gmail itself is
 * read through the Gmail API; this covers everything else.
 */
class NovaNotificationListener : NotificationListenerService() {

    override fun onListenerConnected() {
        instance = this
    }

    override fun onListenerDisconnected() {
        if (instance === this) instance = null
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) { /* cache on demand */ }

    data class NotePeek(val app: String, val title: String, val text: String)

    /** Snapshot of active notifications, newest first. */
    fun snapshot(limit: Int = 15): List<NotePeek> {
        val active = try { activeNotifications } catch (e: Exception) { null } ?: return emptyList()
        return active
            .sortedByDescending { it.postTime }
            .mapNotNull { sbn ->
                val extras = sbn.notification?.extras ?: return@mapNotNull null
                val title = extras.getCharSequence("android.title")?.toString().orEmpty()
                val text = extras.getCharSequence("android.text")?.toString().orEmpty()
                if (title.isBlank() && text.isBlank()) null
                else NotePeek(sbn.packageName ?: "", title, text)
            }
            .take(limit)
    }

    companion object {
        @Volatile
        var instance: NovaNotificationListener? = null
            private set
    }
}
