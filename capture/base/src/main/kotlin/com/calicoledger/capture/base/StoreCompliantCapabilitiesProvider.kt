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

    override fun getChannelDescriptors(): List<CaptureChannelDescriptor> = listOf(
        CaptureChannelDescriptor(
            type = CaptureChannelType.NOTIFICATION,
            displayNameZh = "通知监听",
            descriptionZh = "自动识别微信、支付宝与银行 App 动账通知",
            isAvailableInFlavor = true,
            isPermissionGranted = isNotificationListenerEnabled(),
            requiresRestrictedSettingsHint = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU,
        ),
        CaptureChannelDescriptor(
            type = CaptureChannelType.ACCESSIBILITY,
            displayNameZh = "无障碍支付识别",
            descriptionZh = "当前商店合规版本不包含无障碍能力",
            isAvailableInFlavor = false,
            isPermissionGranted = false,
        ),
        CaptureChannelDescriptor(
            type = CaptureChannelType.BANK_SMS,
            displayNameZh = "银行短信捕获",
            descriptionZh = "当前商店合规版本不包含短信权限",
            isAvailableInFlavor = false,
            isPermissionGranted = false,
        ),
        CaptureChannelDescriptor(
            type = CaptureChannelType.EMAIL_BILL,
            displayNameZh = "邮件账单导入",
            descriptionZh = "解析银行信用卡与电子账单邮件内容",
            isAvailableInFlavor = true,
            isPermissionGranted = true,
        ),
        CaptureChannelDescriptor(
            type = CaptureChannelType.CSV_IMPORT,
            displayNameZh = "CSV 账单导入",
            descriptionZh = "导入微信支付、支付宝或三花标准双币 CSV",
            isAvailableInFlavor = true,
            isPermissionGranted = true,
        ),
    )

    override fun isChannelGranted(type: CaptureChannelType): Boolean = when (type) {
        CaptureChannelType.NOTIFICATION -> isNotificationListenerEnabled()
        CaptureChannelType.EMAIL_BILL, CaptureChannelType.CSV_IMPORT -> true
        CaptureChannelType.ACCESSIBILITY, CaptureChannelType.BANK_SMS -> false
    }

    override fun createPermissionSettingsIntent(type: CaptureChannelType): Intent? = when (type) {
        CaptureChannelType.NOTIFICATION -> createNotificationListenerIntent()
        CaptureChannelType.ACCESSIBILITY,
        CaptureChannelType.BANK_SMS,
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
