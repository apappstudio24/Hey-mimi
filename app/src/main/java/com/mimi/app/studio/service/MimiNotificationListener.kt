package com.mimi.app.studio.service

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import java.util.Collections

/**
 * Status-only listener. It keeps a small in-memory cache of recent notification
 * text and takes no actions. Replies and actions arrive in a later commit.
 */
class MimiNotificationListener : NotificationListenerService() {

    override fun onListenerConnected() {
        super.onListenerConnected()
        isConnected = true
    }

    override fun onListenerDisconnected() {
        isConnected = false
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        val extras = sbn.notification?.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val entry = CachedNotification(
            key = sbn.key ?: "${sbn.packageName}:${sbn.postTime}",
            packageName = sbn.packageName.orEmpty(),
            title = title,
            text = text,
            postedAt = sbn.postTime,
        )
        synchronized(cache) {
            cache.remove(entry.key)
            cache[entry.key] = entry
            while (cache.size > MAX_ENTRIES) {
                val first = cache.keys.firstOrNull() ?: break
                cache.remove(first)
            }
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        val key = sbn?.key ?: return
        synchronized(cache) { cache.remove(key) }
    }

    data class CachedNotification(
        val key: String,
        val packageName: String,
        val title: String,
        val text: String,
        val postedAt: Long,
    )

    companion object {
        private const val MAX_ENTRIES = 50

        @Volatile
        var isConnected: Boolean = false
            private set

        private val cache: MutableMap<String, CachedNotification> =
            Collections.synchronizedMap(LinkedHashMap())

        fun recent(): List<CachedNotification> = synchronized(cache) { cache.values.toList() }

        fun clearCache() = synchronized(cache) { cache.clear() }
    }
}
