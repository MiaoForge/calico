package com.calicoledger.app

import com.calicoledger.app.data.UserPreferences
import com.calicoledger.app.ui.components.CaptureChannelStatusCalculator
import com.calicoledger.app.ui.components.captureLogStatusDisplay
import com.calicoledger.app.ui.components.captureSourceDisplayNameZh
import com.calicoledger.capture.base.CaptureChannelDescriptor
import com.calicoledger.capture.base.CaptureChannelType
import com.calicoledger.core.database.entity.CaptureLogStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptureChannelStatusTest {

    private fun descriptor(
        type: CaptureChannelType,
        granted: Boolean,
        available: Boolean = true,
    ) = CaptureChannelDescriptor(
        type = type,
        displayNameZh = type.name,
        descriptionZh = "",
        isAvailableInFlavor = available,
        isPermissionGranted = granted,
    )

    @Test
    fun freshInstallPreferencesNeverEnableSensitiveChannelsAndStartWithOnboarding() {
        val defaults = UserPreferences()
        assertFalse(defaults.hasCompletedOnboarding)
        assertEquals(
            setOf(CaptureChannelType.EMAIL_BILL, CaptureChannelType.CSV_IMPORT),
            defaults.enabledChannels,
        )
        assertFalse(CaptureChannelType.NOTIFICATION in defaults.enabledChannels)
        assertFalse(CaptureChannelType.ACCESSIBILITY in defaults.enabledChannels)
        assertFalse(CaptureChannelType.BANK_SMS in defaults.enabledChannels)
    }

    @Test
    fun effectiveEnabledCountCountsOnlyEnabledAndGrantedChannels() {
        val channels = listOf(
            descriptor(CaptureChannelType.NOTIFICATION, granted = false),
            descriptor(CaptureChannelType.ACCESSIBILITY, granted = true),
            descriptor(CaptureChannelType.BANK_SMS, granted = true),
            descriptor(CaptureChannelType.EMAIL_BILL, granted = true),
            descriptor(CaptureChannelType.CSV_IMPORT, granted = true),
        )
        // Fresh install: only EMAIL_BILL + CSV_IMPORT count (2), even though ACCESSIBILITY/BANK_SMS are granted.
        assertEquals(
            2,
            CaptureChannelStatusCalculator.countEffectiveEnabled(
                channels = channels,
                enabledChannels = UserPreferences.DEFAULT_ENABLED_CHANNELS,
            ),
        )

        // Revoked NOTIFICATION permission must NOT count even if preference toggle was previously ON.
        val userEnabledWithRevokedNotif = setOf(
            CaptureChannelType.NOTIFICATION,
            CaptureChannelType.ACCESSIBILITY,
            CaptureChannelType.EMAIL_BILL,
        )
        assertEquals(
            2,
            CaptureChannelStatusCalculator.countEffectiveEnabled(
                channels = channels,
                enabledChannels = userEnabledWithRevokedNotif,
            ),
        )
        assertFalse(
            CaptureChannelStatusCalculator.isEffectivelyEnabled(
                descriptor = channels.first { it.type == CaptureChannelType.NOTIFICATION },
                enabledChannels = userEnabledWithRevokedNotif,
            ),
        )
        assertTrue(
            CaptureChannelStatusCalculator.isEffectivelyEnabled(
                descriptor = channels.first { it.type == CaptureChannelType.ACCESSIBILITY },
                enabledChannels = userEnabledWithRevokedNotif,
            ),
        )
    }

    @Test
    fun mapsInternalCaptureEnumsToCleanChineseLabels() {
        assertEquals("微信支付", captureSourceDisplayNameZh("WECHAT_NOTIFICATION"))
        assertEquals("银行短信", captureSourceDisplayNameZh("BANK_SMS"))
        assertEquals("自动识别", captureSourceDisplayNameZh("UNKNOWN"))

        assertEquals("已记账" to CaptureLogStatus.CAPTURED, captureLogStatusDisplay("CAPTURED"))
        assertEquals("已合并" to CaptureLogStatus.MERGED, captureLogStatusDisplay("MERGED"))
        assertEquals("已跳过" to CaptureLogStatus.IGNORED, captureLogStatusDisplay("IGNORED"))
        assertEquals("已忽略" to CaptureLogStatus.DISMISSED, captureLogStatusDisplay("DISMISSED"))
    }
}
