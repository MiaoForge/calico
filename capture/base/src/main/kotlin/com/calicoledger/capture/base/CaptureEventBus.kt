package com.calicoledger.capture.base

import android.util.Log
import com.calicoledger.core.model.RawCaptureEvent
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class CaptureEventBus @Inject constructor() {
    private val _events = MutableSharedFlow<RawCaptureEvent>(
        replay = 0,
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    val events: SharedFlow<RawCaptureEvent> = _events.asSharedFlow()

    suspend fun emit(event: RawCaptureEvent) {
        logEmit(event, ok = true)
        _events.emit(event)
    }

    fun tryEmit(event: RawCaptureEvent): Boolean {
        val ok = _events.tryEmit(event)
        logEmit(event, ok = ok)
        return ok
    }

    private fun logEmit(event: RawCaptureEvent, ok: Boolean) {
        // Privacy-safe metadata only; never log event.rawText or event.title.
        runCatching {
            Log.i(LOG_TAG, "bus emit source=${event.source.name} id=${event.id} ok=$ok")
        }
    }

    private companion object {
        const val LOG_TAG = "CalicoCapture"
    }
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface CaptureEventBusEntryPoint {
    fun captureEventBus(): CaptureEventBus
    fun pendingCheckoutDraftStore(): PendingCheckoutDraftStore
}
