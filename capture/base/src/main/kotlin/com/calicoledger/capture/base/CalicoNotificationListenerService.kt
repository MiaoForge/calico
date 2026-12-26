package com.calicoledger.capture.base

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import dagger.hilt.android.EntryPointAccessors

class CalicoNotificationListenerService : NotificationListenerService() {

    private val filter = PaymentNotificationFilter()

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val statusBarNotification = sbn ?: return
        val pkg = statusBarNotification.packageName ?: return
        if (pkg !in PaymentNotificationFilter.PACKAGE_SOURCE_MAP) return

        val notification = statusBarNotification.notification ?: return
        val extras = notification.extras ?: return

        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
        val subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()
        val textLines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
            ?.mapNotNull { line -> line?.toString()?.trim()?.takeIf { it.isNotEmpty() } }
            .orEmpty()
        val hasLines = textLines.isNotEmpty()

        val bodySegments = linkedSetOf<String>()
        bigText?.trim()?.takeIf { it.isNotEmpty() }?.let(bodySegments::add)
        text?.trim()?.takeIf { it.isNotEmpty() }?.let(bodySegments::add)
        textLines.forEach(bodySegments::add)
        subText?.trim()?.takeIf { it.isNotEmpty() }?.let(bodySegments::add)
        val combinedBody = bodySegments.joinToString("\n")

        val isGroupSummary = (notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0
        val diagnostic = filter.filterWithDiagnostics(
            packageName = pkg,
            title = title,
            body = combinedBody,
            timestampEpochMs = statusBarNotification.postTime,
            isOngoing = statusBarNotification.isOngoing,
            isGroupSummary = isGroupSummary,
            hasTextLines = hasLines,
        )

        // Privacy-safe structured diagnostics only; never log raw notification text or titles.
        Log.d(
            LOG_TAG,
            "notif pkg=$pkg hasLines=$hasLines groupSummary=$isGroupSummary " +
                "ongoing=${statusBarNotification.isOngoing} reason=${diagnostic.reason} " +
                "pay=${diagnostic.hasTransactionVerb} amt=${diagnostic.hasAmountMarker}",
        )

        val event = diagnostic.event ?: return
        val eventBus = runCatching {
            EntryPointAccessors.fromApplication(
                applicationContext,
                CaptureEventBusEntryPoint::class.java,
            ).captureEventBus()
        }.getOrNull() ?: return

        eventBus.tryEmit(event)
    }

    private companion object {
        const val LOG_TAG = "CalicoCapture"
    }
}
