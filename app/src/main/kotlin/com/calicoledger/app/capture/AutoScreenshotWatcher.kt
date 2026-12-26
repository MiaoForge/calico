package com.calicoledger.app.capture

import kotlinx.coroutines.CoroutineScope

interface AutoScreenshotWatcher {
    fun start(scope: CoroutineScope)
}
