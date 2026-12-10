package com.jarvis.assistant.service

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.jarvis.assistant.security.SecurePrefsManager

class JarvisNotificationService : NotificationListenerService() {

    companion object {
        private val buffer = ArrayDeque<String>()

        fun getRecentNotifications(): String {
            synchronized(buffer) {
                return if (buffer.isEmpty()) "No recent notifications."
                else buffer.joinToString("\n")
            }
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        sbn ?: return
        val prefs = SecurePrefsManager(applicationContext)
        if (prefs.isKillSwitchEnabled()) return

        val extras = sbn.notification?.extras ?: return
        val title = extras.getCharSequence("android.title")?.toString() ?: ""
        val text = extras.getCharSequence("android.text")?.toString() ?: ""
        if (title.isBlank() && text.isBlank()) return

        val entry = "[${sbn.packageName}] $title:$text"
        synchronized(buffer) {
            if (buffer.size >= 15) buffer.removeFirst()
            buffer.addLast(entry)
        }
    }
}