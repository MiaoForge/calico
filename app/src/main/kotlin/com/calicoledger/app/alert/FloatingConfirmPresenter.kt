package com.calicoledger.app.alert

import com.calicoledger.app.data.PendingCapturePreview
import com.calicoledger.app.data.ScreenEnrichOutcome
import com.calicoledger.core.model.TransactionCategory

interface FloatingConfirmPresenter {
    val isFeatureSupported: Boolean

    fun canDrawOverlay(): Boolean

    fun show(
        preview: PendingCapturePreview,
        onConfirm: (transactionId: String, category: TransactionCategory) -> Unit,
        onDismiss: (transactionId: String) -> Unit,
        onOpenDetail: (transactionId: String) -> Unit,
        onTimeoutWithoutAction: (PendingCapturePreview) -> Unit,
        canSilentScreenshot: Boolean = false,
        onTriggerScreenEnrich: ((transactionId: String, onResult: (ScreenEnrichOutcome) -> Unit) -> Unit)? = null,
    ): Boolean

    fun dismiss(transactionId: String? = null)
}

enum class BackgroundCaptureAlertRoute {
    NONE,
    FLOATING_OVERLAY,
    HEADS_UP_NOTIFICATION,
}

object CaptureAlertRouter {
    const val STANDARD_OVERLAY_DISMISS_MS: Long = 15_000L
    const val GENERIC_MERCHANT_OVERLAY_DISMISS_MS: Long = 25_000L
    const val MINI_BUBBLE_EXPIRE_MS: Long = 3 * 60_000L

    fun resolveRoute(
        isForeground: Boolean,
        floatingSupported: Boolean,
        canDrawOverlay: Boolean,
        floatingEnabled: Boolean,
        bannerEnabled: Boolean,
    ): BackgroundCaptureAlertRoute {
        if (isForeground) return BackgroundCaptureAlertRoute.NONE
        if (floatingSupported && floatingEnabled && canDrawOverlay) {
            return BackgroundCaptureAlertRoute.FLOATING_OVERLAY
        }
        if (bannerEnabled) {
            return BackgroundCaptureAlertRoute.HEADS_UP_NOTIFICATION
        }
        return BackgroundCaptureAlertRoute.NONE
    }

    fun shouldShowSilentScreenshotActions(
        isGenericMerchant: Boolean,
        canSilentScreenshot: Boolean,
    ): Boolean = isGenericMerchant && canSilentScreenshot

    fun resolveOverlayAutoDismissMs(isGenericMerchant: Boolean): Long =
        if (isGenericMerchant) GENERIC_MERCHANT_OVERLAY_DISMISS_MS else STANDARD_OVERLAY_DISMISS_MS
}
