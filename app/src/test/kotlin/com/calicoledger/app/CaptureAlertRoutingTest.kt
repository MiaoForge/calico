package com.calicoledger.app

import com.calicoledger.app.alert.BackgroundCaptureAlertRoute
import com.calicoledger.app.alert.CaptureAlertRouter
import org.junit.Assert.assertEquals
import org.junit.Test

class CaptureAlertRoutingTest {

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
}
