package com.calicoledger.app.capture

import com.calicoledger.capture.base.ScreenSnapshotCapturer
import com.calicoledger.capture.base.ScreenSnapshotResult
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class NoOpScreenSnapshotCapturer @Inject constructor() : ScreenSnapshotCapturer {
    override val isSupported: Boolean = false

    override fun isReady(): Boolean = false

    override suspend fun captureScreen(): ScreenSnapshotResult =
        ScreenSnapshotResult.UnsupportedOs
}
