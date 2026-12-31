package com.calicoledger.capture.base

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class StoreCompliantCapabilitiesProvider @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : CaptureCapabilitiesProvider {

    override val isStoreCompliant: Boolean = true

    override fun getChannelDescriptors(): List<CaptureChannelDescriptor> {
        val notificationGranted = isNotificationListenerEnabled()
        val notificationDisconnected = notificationGranted && !CalicoNotificationListenerService.isListenerConnected()
        return listOf(
            CaptureChannelDescriptor(
                type = CaptureChannelType.NOTIFICATION,
                displayNameZh = "通知监听",
                descriptionZh = if (notificationDisconnected) {
                    "已授权但系统后台已断开监听，点击重新开关通知使用权即可恢复"
                } else {
                    "识别微信、支付宝与银行动账通知"
                },
                isAvailableInFlavor = true,
                isPermissionGranted = notificationGranted,
                requiresRestrictedSettingsHint = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU,
                isServiceDisconnected = notificationDisconnected,
            ),
        CaptureChannelDescriptor(
            type = CaptureChannelType.ACCESSIBILITY,
            displayNameZh = "无障碍支付识别",
            descriptionZh = "仅识别微信支付完成页，不读聊天",
            isAvailableInFlavor = false,
            isPermissionGranted = false,
        ),
        CaptureChannelDescriptor(
            type = CaptureChannelType.BANK_SMS,
            displayNameZh = "银行短信捕获",
            descriptionZh = "实时识别银行动账短信，不读历史消息",
            isAvailableInFlavor = false,
            isPermissionGranted = false,
        ),
        CaptureChannelDescriptor(
            type = CaptureChannelType.SCREENSHOT_AUTO,
            displayNameZh = "截屏自动识别",
            descriptionZh = "截屏支付回单时自动离线识别，非账单静默跳过",
            isAvailableInFlavor = false,
            isPermissionGranted = false,
        ),
        CaptureChannelDescriptor(
            type = CaptureChannelType.EMAIL_BILL,
            displayNameZh = "邮件账单导入",
            descriptionZh = "粘贴或解析银行电子账单邮件",
            isAvailableInFlavor = true,
            isPermissionGranted = true,
        ),
            CaptureChannelDescriptor(
                type = CaptureChannelType.CSV_IMPORT,
                displayNameZh = "账单 CSV 导入",
                descriptionZh = "支持微信、支付宝及双币标准账单",
                isAvailableInFlavor = true,
                isPermissionGranted = true,
            ),
        )
    }

    override fun isChannelGranted(type: CaptureChannelType): Boolean = when (type) {
        CaptureChannelType.NOTIFICATION -> isNotificationListenerEnabled()
        CaptureChannelType.EMAIL_BILL, CaptureChannelType.CSV_IMPORT -> true
        CaptureChannelType.ACCESSIBILITY,
        CaptureChannelType.BANK_SMS,
        CaptureChannelType.SCREENSHOT_AUTO,
        -> false
    }

    override fun createPermissionSettingsIntent(type: CaptureChannelType): Intent? = when (type) {
        CaptureChannelType.NOTIFICATION -> createNotificationListenerIntent()
        CaptureChannelType.ACCESSIBILITY,
        CaptureChannelType.BANK_SMS,
        CaptureChannelType.SCREENSHOT_AUTO,
        CaptureChannelType.EMAIL_BILL,
        CaptureChannelType.CSV_IMPORT,
        -> null
    }

    override fun createFallbackPermissionSettingsIntent(type: CaptureChannelType): Intent? = when (type) {
        CaptureChannelType.NOTIFICATION -> Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        else -> null
    }

    override fun createAppDetailsSettingsIntent(): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
        }

    private fun createNotificationListenerIntent(): Intent =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val componentName = ComponentName(context, CalicoNotificationListenerService::class.java)
                .flattenToString()
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).apply {
                putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, componentName)
            }
        } else {
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        }

    fun isNotificationListenerEnabled(): Boolean =
        NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)
}
