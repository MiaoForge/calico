package com.calicoledger.core.model

import kotlinx.serialization.Serializable

@Serializable
data class RawCaptureEvent(
    val id: String,
    val source: CaptureSource,
    val packageName: String? = null,
    val title: String? = null,
    val rawText: String,
    val timestampEpochMs: Long,
)
