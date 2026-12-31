package com.calicoledger.capture.privileged

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.calicoledger.capture.base.CaptureCapabilitiesProvider
import com.calicoledger.capture.base.CaptureChannelDescriptor
import com.calicoledger.capture.base.CaptureChannelType
import com.calicoledger.capture.base.StoreCompliantCapabilitiesProvider
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PrivilegedCapabilitiesProvider @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val baseProvider: StoreCompliantCapabilitiesProvider,
) : CaptureCapabilitiesProvider {

    override val isStoreCompliant: Boolean = false

    override fun getChannelDescriptors(): List<CaptureChannelDescriptor> {
        val restrictedHint = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
        return baseProvider.getChannelDescriptors().map { descriptor ->
            when (descriptor.type) {
                CaptureChannelType.ACCESSIBILITY -> {
                    val accessibilityGranted = isAccessibilityServiceEnabled()
                    val accessibilityDisconnected = accessibilityGranted && !WeChatPaymentAccessibilityService.isServiceReady()
                    descriptor.copy(
                        descriptionZh = if (accessibilityDisconnected) {
                            "已授权但系统后台已断开无障碍，点击重新开关即可恢复"
                        } else {
                            "仅识别微信与支付宝支付页，不读聊天"
                        },
                        isAvailableInFlavor = true,
                        isPermissionGranted = accessibilityGranted,
                        requiresRestrictedSettingsHint = restrictedHint,
                        isServiceDisconnected = accessibilityDisconnected,
                    )
                }

                CaptureChannelType.BANK_SMS -> descriptor.copy(
                    descriptionZh = "实时识别银行动账短信，不读历史消息",
                    isAvailableInFlavor = true,
                    isPermissionGranted = isReceiveSmsGranted(),
                    requiresRestrictedSettingsHint = restrictedHint,
                )

                CaptureChannelType.SCREENSHOT_AUTO -> descriptor.copy(
                    descriptionZh = "截屏支付回单时自动离线识别，非账单静默跳过",
                    isAvailableInFlavor = true,
                    isPermissionGranted = isScreenshotPermissionGranted(),
                    requiresRestrictedSettingsHint = false,
                )

                else -> descriptor
            }
        }
    }

    override fun isChannelGranted(type: CaptureChannelType): Boolean = when (type) {
        CaptureChannelType.ACCESSIBILITY -> isAccessibilityServiceEnabled()
        CaptureChannelType.BANK_SMS -> isReceiveSmsGranted()
        CaptureChannelType.SCREENSHOT_AUTO -> isScreenshotPermissionGranted()
        else -> baseProvider.isChannelGranted(type)
    }

    override fun createPermissionSettingsIntent(type: CaptureChannelType): Intent? = when (type) {
        CaptureChannelType.ACCESSIBILITY -> Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
        CaptureChannelType.BANK_SMS, CaptureChannelType.SCREENSHOT_AUTO -> createAppDetailsSettingsIntent()
        else -> baseProvider.createPermissionSettingsIntent(type)
    }

    override fun createFallbackPermissionSettingsIntent(type: CaptureChannelType): Intent? = when (type) {
        CaptureChannelType.ACCESSIBILITY,
        CaptureChannelType.BANK_SMS,
        CaptureChannelType.SCREENSHOT_AUTO,
        -> createAppDetailsSettingsIntent()
        else -> baseProvider.createFallbackPermissionSettingsIntent(type)
    }

    override fun createAppDetailsSettingsIntent(): Intent =
        baseProvider.createAppDetailsSettingsIntent()

    fun isReceiveSmsGranted(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECEIVE_SMS) ==
            PackageManager.PERMISSION_GRANTED

    fun isScreenshotPermissionGranted(): Boolean {
        val permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_IMAGES
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        return ContextCompat.checkSelfPermission(context, permission) ==
            PackageManager.PERMISSION_GRANTED
    }

    fun isAccessibilityServiceEnabled(): Boolean {
        val enabledServices = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        ) ?: return false
        val expectedComponent = ComponentName(context, WeChatPaymentAccessibilityService::class.java)
            .flattenToString()
        val expectedShort = ComponentName(context, WeChatPaymentAccessibilityService::class.java)
            .flattenToShortString()
        return enabledServices
            .split(':')
            .any { it.equals(expectedComponent, ignoreCase = true) || it.equals(expectedShort, ignoreCase = true) }
    }
}
