package com.calicoledger.capture.privileged

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import com.calicoledger.capture.base.CaptureEventBusEntryPoint
import dagger.hilt.android.EntryPointAccessors

class BankSmsBroadcastReceiver : BroadcastReceiver() {

    private val smsFilter = BankSmsFilter()

    override fun onReceive(context: Context?, intent: Intent?) {
        val ctx = context ?: return
        val receivedIntent = intent ?: return
        if (receivedIntent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return

        val messages = runCatching {
            Telephony.Sms.Intents.getMessagesFromIntent(receivedIntent)
        }.getOrNull()
        if (messages.isNullOrEmpty()) return

        // Concatenate multipart SMS segments into a single message body per sender.
        val groupedBySender = messages.groupBy { it.displayOriginatingAddress.orEmpty() }
        val entryPoint = runCatching {
            EntryPointAccessors.fromApplication(
                ctx.applicationContext,
                CaptureEventBusEntryPoint::class.java,
            )
        }.getOrNull() ?: return
        val eventBus = entryPoint.captureEventBus()
        val diagRecorder = entryPoint.captureDiagRecorder()

        for ((sender, segments) in groupedBySender) {
            val fullBody = segments.joinToString(separator = "") { it.messageBody.orEmpty() }
            val timestampMs = segments.minOfOrNull { it.timestampMillis } ?: System.currentTimeMillis()
            val event = smsFilter.filter(
                sender = sender,
                body = fullBody,
                timestampEpochMs = timestampMs,
            )
            // Privacy-safe metadata only; never log sender, SMS body, card digits, or amounts.
            diagRecorder.record("sms received matched=${event != null}")
            if (event != null) {
                eventBus.tryEmit(event)
            }
        }
    }
}
