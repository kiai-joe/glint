package com.edgelite.app

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

class EdgeListener : NotificationListenerService() {

    override fun onCreate() {
        super.onCreate()
        Store.init(this)
        GlowController.init(this)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val app = Store.byPkg(sbn.packageName) ?: return
        if (!app.enabled) return
        if (sbn.isOngoing) return
        val n: Notification = sbn.notification
        val ex = n.extras
        val title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: ""
        val text = ex.getCharSequence(Notification.EXTRA_TEXT)?.toString()
            ?: ex.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
            ?: ex.getCharSequence(Notification.EXTRA_SUMMARY_TEXT)?.toString()
            ?: ""
        NotifBuffer.push(
            NotifBuffer.Row(
                key = sbn.key ?: "${sbn.packageName}:${sbn.id}",
                pkg = sbn.packageName,
                title = title,
                text = text,
                at = sbn.postTime,
                pi = n.contentIntent
            )
        )
        GlowController.arrive(sbn.packageName)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        val key = sbn.key ?: "${sbn.packageName}:${sbn.id}"
        NotifBuffer.rows(sbn.packageName).firstOrNull { it.key == key }?.let { NotifBuffer.drop(it) }
    }
}
