package com.calicoledger.app.ui.components

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

enum class CalicoToastTone(val defaultDurationMs: Long) {
    INFO(2_800L),
    SUCCESS(2_800L),
    WARNING(3_800L),
    ERROR(4_500L),
}

data class CalicoToastMessage(
    val id: Long,
    val message: String,
    val tone: CalicoToastTone,
    val durationMs: Long = tone.defaultDurationMs,
)

@Singleton
class CalicoToastManager @Inject constructor() {

    private val idGenerator = AtomicLong(1L)
    private val _messages = MutableStateFlow<List<CalicoToastMessage>>(emptyList())
    val messages: StateFlow<List<CalicoToastMessage>> = _messages.asStateFlow()

    fun show(
        message: String,
        tone: CalicoToastTone = CalicoToastTone.INFO,
        durationMs: Long = tone.defaultDurationMs,
    ): Long? {
        val clean = message.trim().takeIf { it.isNotEmpty() } ?: return null
        val id = idGenerator.getAndIncrement()
        val toast = CalicoToastMessage(
            id = id,
            message = clean,
            tone = tone,
            durationMs = durationMs.coerceAtLeast(500L),
        )
        _messages.update { current ->
            val deduplicated = current.filterNot { it.message == clean && it.tone == tone }
            (deduplicated + toast).takeLast(MAX_VISIBLE)
        }
        return id
    }

    fun showInfo(message: String, durationMs: Long = CalicoToastTone.INFO.defaultDurationMs): Long? =
        show(message, CalicoToastTone.INFO, durationMs)

    fun showSuccess(message: String, durationMs: Long = CalicoToastTone.SUCCESS.defaultDurationMs): Long? =
        show(message, CalicoToastTone.SUCCESS, durationMs)

    fun showWarning(message: String, durationMs: Long = CalicoToastTone.WARNING.defaultDurationMs): Long? =
        show(message, CalicoToastTone.WARNING, durationMs)

    fun showError(message: String, durationMs: Long = CalicoToastTone.ERROR.defaultDurationMs): Long? =
        show(message, CalicoToastTone.ERROR, durationMs)

    fun dismiss(id: Long) {
        _messages.update { current -> current.filterNot { it.id == id } }
    }

    fun clearAll() {
        _messages.value = emptyList()
    }

    companion object {
        const val MAX_VISIBLE = 3
    }
}
