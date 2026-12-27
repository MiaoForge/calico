package com.calicoledger.app

import com.calicoledger.app.capture.NoOpScreenSnapshotCapturer
import com.calicoledger.capture.base.ScreenSnapshotResult
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NoOpScreenSnapshotCapturerTest {

    @Test
    fun storeCompliantCapturerIsDisabledAndUnsupported() = runTest {
        val capturer = NoOpScreenSnapshotCapturer()
        assertFalse(capturer.isSupported)
        assertFalse(capturer.isReady())
        assertFalse(capturer.dismissNotificationShade())
        assertTrue(capturer.captureScreen() is ScreenSnapshotResult.UnsupportedOs)
    }
}
