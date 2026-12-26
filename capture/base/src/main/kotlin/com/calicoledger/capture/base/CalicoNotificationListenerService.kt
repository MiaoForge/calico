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

        val entryPoint = runCatching {
            EntryPointAccessors.fromApplication(
                applicationContext,
                CaptureEventBusEntryPoint::class.java,
            )
        }.getOrNull()

        val sourceGroup = CheckoutSourceGroup.fromPackage(pkg)
        var emittedEvent = diagnostic.event
        var effectiveReason = diagnostic.reason
        var consumedDraft = false

        if (emittedEvent != null) {
            if (sourceGroup != null) {
                entryPoint?.pendingCheckoutDraftStore()?.clearGroup(sourceGroup)
            }
        } else if (!statusBarNotification.isOngoing &&
            sourceGroup != null &&
            filter.isPaymentCompletionReceiptWithoutAmount(pkg, title, combinedBody)
        ) {
            val draft = entryPoint?.pendingCheckoutDraftStore()?.consumeMatchingDraft(
                sourceGroup = sourceGroup,
                nowEpochMs = System.currentTimeMillis(),
            )
            if (draft != null) {
                emittedEvent = draft.toRawCaptureEvent(
                    packageName = pkg,
                    title = title?.trim()?.takeIf { it.isNotEmpty() },
                    timestampEpochMs = statusBarNotification.postTime,
                )
                effectiveReason = "DRAFT_CONSUMED"
                consumedDraft = true
            } else {
                effectiveReason = "RECEIPT_NO_DRAFT"
            }
        }

        // Privacy-safe structured diagnostics at INFO level for OEM ROMs (e.g. log.tag=I).
        // Never log raw notification text, titles, or amount digits.
        runCatching {
            Log.i(
                LOG_TAG,
                "notif pkg=$pkg hasLines=$hasLines groupSummary=$isGroupSummary " +
                    "ongoing=${statusBarNotification.isOngoing} reason=$effectiveReason " +
                    "pay=${diagnostic.hasTransactionVerb} amt=${diagnostic.hasAmountMarker} " +
                    "hasDraft=$consumedDraft",
            )
        }

        val eventToEmit = emittedEvent ?: return
        entryPoint?.captureEventBus()?.tryEmit(eventToEmit)
    }

    private companion object {
        const val LOG_TAG = "CalicoCapture"
    }
}
