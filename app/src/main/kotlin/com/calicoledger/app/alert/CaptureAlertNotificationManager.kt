package com.calicoledger.app.alert

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.calicoledger.app.MainActivity
import com.calicoledger.app.R
import com.calicoledger.app.data.PendingCapturePreview
import com.calicoledger.core.model.MoneyAmount
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class CaptureAlertNotificationManager @Inject constructor(
    @param:ApplicationContext private val context: Context,
) {
    private val notificationManager = NotificationManagerCompat.from(context)

    fun ensureChannel() {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            CHANNEL_NAME,
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "自动识别到新账单时弹出确认提醒"
            enableVibration(true)
        }
        manager.createNotificationChannel(channel)
    }

    fun areNotificationsPermitted(): Boolean {
        if (!notificationManager.areNotificationsEnabled()) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        }
        return true
    }

    fun showPendingCapture(preview: PendingCapturePreview): Boolean {
        if (!areNotificationsPermitted()) return false
        ensureChannel()

        val txn = preview.transaction
        val notifId = notificationIdFor(txn.id)
        val signedPrimary = "${if (txn.isExpense) "-" else "+"}${txn.primaryAmount.toDisplayString()}"
        val title = when {
            preview.isMerged -> "已自动合并去重"
            txn.isExpense -> "小三花帮你叼回一笔消费"
            else -> "小三花帮你记下一笔入账"
        }
        val body = buildString {
            append(txn.merchant)
            append(" ")
            append(signedPrimary)
            if (txn.originalCurrency != txn.primaryCurrency) {
                val originalDisplay = MoneyAmount(txn.originalAmountMinor, txn.originalCurrency).toDisplayString()
                append("（原币 ")
                append(originalDisplay)
                append("）")
            }
        }

        val contentIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_PENDING_TXN_ID, txn.id)
        }
        val contentPendingIntent = PendingIntent.getActivity(
            context,
            notifId,
            contentIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val confirmIntent = Intent(context, CaptureNotificationActionReceiver::class.java).apply {
            action = CaptureNotificationActionReceiver.ACTION_CONFIRM
            putExtra(CaptureNotificationActionReceiver.EXTRA_TXN_ID, txn.id)
            putExtra(CaptureNotificationActionReceiver.EXTRA_NOTIF_ID, notifId)
        }
        val confirmPendingIntent = PendingIntent.getBroadcast(
            context,
            notifId + 1,
            confirmIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val dismissIntent = Intent(context, CaptureNotificationActionReceiver::class.java).apply {
            action = CaptureNotificationActionReceiver.ACTION_DISMISS
            putExtra(CaptureNotificationActionReceiver.EXTRA_TXN_ID, txn.id)
            putExtra(CaptureNotificationActionReceiver.EXTRA_NOTIF_ID, notifId)
        }
        val dismissPendingIntent = PendingIntent.getBroadcast(
            context,
            notifId + 2,
            dismissIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_calico)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setAutoCancel(true)
            .setContentIntent(contentPendingIntent)
            .addAction(0, "确认入账", confirmPendingIntent)
            .addAction(0, "放过这笔", dismissPendingIntent)
            .build()

        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS,
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                return false
            }
            notificationManager.notify(notifId, notification)
            true
        } catch (_: SecurityException) {
            false
        }
    }

    fun cancel(transactionId: String) {
        runCatching {
            notificationManager.cancel(notificationIdFor(transactionId))
        }
    }

    fun notificationIdFor(transactionId: String): Int =
        10_000 + (transactionId.hashCode() and 0x3FFF_FFF0)

    companion object {
        const val CHANNEL_ID = "calico_capture_alert"
        const val CHANNEL_NAME = "自动记账提醒"
        const val EXTRA_PENDING_TXN_ID = "com.calicoledger.app.EXTRA_PENDING_TXN_ID"
    }
}
