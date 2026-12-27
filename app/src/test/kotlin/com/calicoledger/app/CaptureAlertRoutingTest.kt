package com.calicoledger.app

import com.calicoledger.app.alert.BackgroundCaptureAlertRoute
import com.calicoledger.app.alert.CaptureAlertRouter
import com.calicoledger.app.data.PendingCapturePreview
import com.calicoledger.app.data.ScreenEnrichOutcome
import com.calicoledger.app.data.ScreenEnrichRouter
import com.calicoledger.capture.base.ScreenshotRejectReason
import com.calicoledger.core.model.CaptureSource
import com.calicoledger.core.model.CurrencyCode
import com.calicoledger.core.model.Transaction
import com.calicoledger.core.model.TransactionCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptureAlertRoutingTest {

    private fun samplePreview(isMerged: Boolean): PendingCapturePreview = PendingCapturePreview(
        transaction = Transaction(
            id = "txn-1",
            originalAmountMinor = 663L,
            originalCurrency = CurrencyCode.HKD,
            fxRateSnapshot = "0.92",
            primaryAmountMinor = 610L,
            primaryCurrency = CurrencyCode.CNY,
            merchant = if (isMerged) "拼多多平台商户" else "WeChat Pay",
            category = TransactionCategory.SHOPPING,
            account = "中银香港 ****981",
            mergedSources = if (isMerged) {
                listOf(CaptureSource.BANK_SMS, CaptureSource.SCREENSHOT_OCR)
            } else {
                listOf(CaptureSource.BANK_SMS)
            },
            timestampEpochMs = 1_735_200_000_000L,
            isConfirmed = false,
            isExpense = true,
        ),
        sanitizedText = "sanitized",
        redactionCount = 1,
        usedFallbackParser = true,
        isMerged = isMerged,
    )

    @Test
    fun skipsAllBackgroundAlertsWhenAppIsInForeground() {
        assertEquals(
            BackgroundCaptureAlertRoute.NONE,
            CaptureAlertRouter.resolveRoute(
                isForeground = true,
                floatingSupported = true,
                canDrawOverlay = true,
                floatingEnabled = true,
                bannerEnabled = true,
            ),
        )
    }

    @Test
    fun prefersFloatingOverlayWhenBackgroundAndSupportedEnabledGranted() {
        assertEquals(
            BackgroundCaptureAlertRoute.FLOATING_OVERLAY,
            CaptureAlertRouter.resolveRoute(
                isForeground = false,
                floatingSupported = true,
                canDrawOverlay = true,
                floatingEnabled = true,
                bannerEnabled = true,
            ),
        )
    }

    @Test
    fun fallsBackToHeadsUpNotificationWhenOverlayUnavailableOrDisabled() {
        // storeCompliant (floatingSupported = false)
        assertEquals(
            BackgroundCaptureAlertRoute.HEADS_UP_NOTIFICATION,
            CaptureAlertRouter.resolveRoute(
                isForeground = false,
                floatingSupported = false,
                canDrawOverlay = false,
                floatingEnabled = true,
                bannerEnabled = true,
            ),
        )

        // Overlay permission not granted
        assertEquals(
            BackgroundCaptureAlertRoute.HEADS_UP_NOTIFICATION,
            CaptureAlertRouter.resolveRoute(
                isForeground = false,
                floatingSupported = true,
                canDrawOverlay = false,
                floatingEnabled = true,
                bannerEnabled = true,
            ),
        )

        // Overlay toggle turned off by user
        assertEquals(
            BackgroundCaptureAlertRoute.HEADS_UP_NOTIFICATION,
            CaptureAlertRouter.resolveRoute(
                isForeground = false,
                floatingSupported = true,
                canDrawOverlay = true,
                floatingEnabled = false,
                bannerEnabled = true,
            ),
        )
    }

    @Test
    fun returnsNoneWhenBannerAndOverlayAreBothDisabledOrUnavailable() {
        assertEquals(
            BackgroundCaptureAlertRoute.NONE,
            CaptureAlertRouter.resolveRoute(
                isForeground = false,
                floatingSupported = true,
                canDrawOverlay = false,
                floatingEnabled = true,
                bannerEnabled = false,
            ),
        )
    }

    @Test
    fun resolvesSilentScreenshotActionsAndExtendedTimeoutForGenericMerchants() {
        assertTrue(CaptureAlertRouter.shouldShowSilentScreenshotActions(isGenericMerchant = true, canSilentScreenshot = true))
        assertFalse(CaptureAlertRouter.shouldShowSilentScreenshotActions(isGenericMerchant = true, canSilentScreenshot = false))
        assertFalse(CaptureAlertRouter.shouldShowSilentScreenshotActions(isGenericMerchant = false, canSilentScreenshot = true))

        assertEquals(25_000L, CaptureAlertRouter.resolveOverlayAutoDismissMs(isGenericMerchant = true))
        assertEquals(15_000L, CaptureAlertRouter.resolveOverlayAutoDismissMs(isGenericMerchant = false))
        assertEquals(180_000L, CaptureAlertRouter.MINI_BUBBLE_EXPIRE_MS)
    }

    @Test
    fun routesScreenEnrichOutcomeFromPreview() {
        val noBill = ScreenEnrichRouter.resolveOutcomeFromPreview(null)
        assertTrue(noBill is ScreenEnrichOutcome.NoBillDetected)

        val enriched = ScreenEnrichRouter.resolveOutcomeFromPreview(samplePreview(isMerged = true))
        assertTrue(enriched is ScreenEnrichOutcome.Enriched)

        val capturedNew = ScreenEnrichRouter.resolveOutcomeFromPreview(samplePreview(isMerged = false))
        assertTrue(capturedNew is ScreenEnrichOutcome.CapturedNew)
    }

    @Test
    fun mapsEachScreenshotRejectReasonToSpecificChineseMessage() {
        val noText = ScreenEnrichRouter.resolveNoBillMessage(ScreenshotRejectReason.NO_OCR_TEXT)
        val chat = ScreenEnrichRouter.resolveNoBillMessage(ScreenshotRejectReason.CHAT_SCREEN_DETECTED)
        val unsupported = ScreenEnrichRouter.resolveNoBillMessage(ScreenshotRejectReason.UNSUPPORTED_PAGE_STYLE)
        val missingAmount = ScreenEnrichRouter.resolveNoBillMessage(ScreenshotRejectReason.MISSING_AMOUNT)
        val missingMerchant = ScreenEnrichRouter.resolveNoBillMessage(ScreenshotRejectReason.MISSING_MERCHANT)
        val ioError = ScreenEnrichRouter.resolveNoBillMessage(null, error = "decode failed")

        assertTrue(noText.contains("未识别到文字"))
        assertTrue(chat.contains("聊天界面"))
        assertTrue(unsupported.contains("不是支持的"))
        assertTrue(missingAmount.contains("未识别到交易金额"))
        assertTrue(missingMerchant.contains("未识别到商户名称"))
        assertTrue(ioError.contains("失败"))

        assertEquals(
            6,
            setOf(noText, chat, unsupported, missingAmount, missingMerchant, ioError).size,
        )

        assertEquals(
            ScreenshotRejectReason.MISSING_MERCHANT,
            ScreenEnrichRouter.pickMostInformativeRejectReason(
                listOf(
                    ScreenshotRejectReason.NO_OCR_TEXT,
                    ScreenshotRejectReason.UNSUPPORTED_PAGE_STYLE,
                    ScreenshotRejectReason.MISSING_MERCHANT,
                ),
            ),
        )
        assertEquals(
            ScreenshotRejectReason.MISSING_AMOUNT,
            ScreenEnrichRouter.pickMostInformativeRejectReason(
                listOf(
                    ScreenshotRejectReason.NO_OCR_TEXT,
                    ScreenshotRejectReason.MISSING_AMOUNT,
                ),
            ),
        )
    }
}
