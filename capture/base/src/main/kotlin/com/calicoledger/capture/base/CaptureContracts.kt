package com.calicoledger.capture.base

import android.content.Intent

enum class CaptureChannelType {
    NOTIFICATION,
    ACCESSIBILITY,
    BANK_SMS,
    SCREENSHOT_AUTO,
    EMAIL_BILL,
    CSV_IMPORT,
}

data class CaptureChannelDescriptor(
    val type: CaptureChannelType,
    val displayNameZh: String,
    val descriptionZh: String,
    val isAvailableInFlavor: Boolean,
    val isPermissionGranted: Boolean,
    val requiresRestrictedSettingsHint: Boolean = false,
    val isServiceDisconnected: Boolean = false,
)

interface CaptureCapabilitiesProvider {
    val isStoreCompliant: Boolean

    fun getChannelDescriptors(): List<CaptureChannelDescriptor>

    fun isChannelGranted(type: CaptureChannelType): Boolean

    fun createPermissionSettingsIntent(type: CaptureChannelType): Intent?

    fun createFallbackPermissionSettingsIntent(type: CaptureChannelType): Intent? = null

    fun createAppDetailsSettingsIntent(): Intent
}
