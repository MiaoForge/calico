package com.calicoledger.app.alert

import com.calicoledger.app.data.PendingCapturePreview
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
    ): Boolean

    fun dismiss(transactionId: String? = null)
}

enum class BackgroundCaptureAlertRoute {
    NONE,
    FLOATING_OVERLAY,
    HEADS_UP_NOTIFICATION,
}

object CaptureAlertRouter {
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
}
