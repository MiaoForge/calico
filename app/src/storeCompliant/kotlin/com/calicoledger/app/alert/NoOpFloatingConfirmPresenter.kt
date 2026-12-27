package com.calicoledger.app.alert

import com.calicoledger.app.data.PendingCapturePreview
import com.calicoledger.app.data.ScreenEnrichOutcome
import com.calicoledger.core.model.TransactionCategory
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class NoOpFloatingConfirmPresenter @Inject constructor() : FloatingConfirmPresenter {
    override val isFeatureSupported: Boolean = false

    override fun canDrawOverlay(): Boolean = false

    override fun show(
        preview: PendingCapturePreview,
        onConfirm: (transactionId: String, category: TransactionCategory) -> Unit,
        onDismiss: (transactionId: String) -> Unit,
        onOpenDetail: (transactionId: String) -> Unit,
        onTimeoutWithoutAction: (PendingCapturePreview) -> Unit,
        canSilentScreenshot: Boolean,
        onTriggerScreenEnrich: ((transactionId: String, onResult: (ScreenEnrichOutcome) -> Unit) -> Unit)?,
    ): Boolean = false

    override fun dismiss(transactionId: String?) = Unit
}
