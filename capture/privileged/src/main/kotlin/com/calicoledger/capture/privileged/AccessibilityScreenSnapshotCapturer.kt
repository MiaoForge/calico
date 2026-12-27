package com.calicoledger.capture.privileged

import com.calicoledger.capture.base.ScreenSnapshotCapturer
import com.calicoledger.capture.base.ScreenSnapshotResult
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AccessibilityScreenSnapshotCapturer @Inject constructor() : ScreenSnapshotCapturer {
    override val isSupported: Boolean = true

    override fun isReady(): Boolean = WeChatPaymentAccessibilityService.isServiceReady()

    override suspend fun captureScreen(): ScreenSnapshotResult =
        WeChatPaymentAccessibilityService.captureCurrentScreen()

    override fun dismissNotificationShade(): Boolean =
        WeChatPaymentAccessibilityService.dismissShade()
}
