package com.calicoledger.app.capture

import kotlinx.coroutines.CoroutineScope
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class NoOpAutoScreenshotWatcher @Inject constructor() : AutoScreenshotWatcher {
    override fun start(scope: CoroutineScope) = Unit
}
