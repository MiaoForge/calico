package com.calicoledger.capture.base

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import dagger.hilt.android.EntryPointAccessors

class CalicoNotificationListenerService : NotificationListenerService() {

    private val filter = PaymentNotificationFilter()

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val statusBarNotification = sbn ?: return
        val notification = statusBarNotification.notification ?: return
        val extras = notification.extras ?: return

        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        val body = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
            ?: extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
            ?: extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()

        val isGroupSummary = (notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0
        val event = filter.filter(
            packageName = statusBarNotification.packageName,
            title = title,
            body = body,
            timestampEpochMs = statusBarNotification.postTime,
            isOngoing = statusBarNotification.isOngoing,
            isGroupSummary = isGroupSummary,
        ) ?: return

        val eventBus = runCatching {
            EntryPointAccessors.fromApplication(
                applicationContext,
                CaptureEventBusEntryPoint::class.java,
            ).captureEventBus()
        }.getOrNull() ?: return

        eventBus.tryEmit(event)
    }
}
