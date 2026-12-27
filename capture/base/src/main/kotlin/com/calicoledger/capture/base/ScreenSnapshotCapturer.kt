package com.calicoledger.capture.base

import android.graphics.Bitmap

sealed interface ScreenSnapshotResult {
    data class Success(val bitmap: Bitmap) : ScreenSnapshotResult
    data object ServiceNotReady : ScreenSnapshotResult
    data object UnsupportedOs : ScreenSnapshotResult
    data class Failed(val errorCode: Int) : ScreenSnapshotResult
}

interface ScreenSnapshotCapturer {
    val isSupported: Boolean

    fun isReady(): Boolean

    suspend fun captureScreen(): ScreenSnapshotResult

    fun dismissNotificationShade(): Boolean = false
}
