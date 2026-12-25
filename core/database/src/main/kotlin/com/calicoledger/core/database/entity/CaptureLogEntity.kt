package com.calicoledger.core.database.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

enum class CaptureLogStatus {
    CAPTURED,
    MERGED,
    IGNORED,
    DISMISSED,
}

@Entity(
    tableName = "capture_logs",
    indices = [
        Index(value = ["timestampEpochMs"]),
    ],
)
data class CaptureLogEntity(
    @PrimaryKey
    val id: String,
    val source: String,
    val sanitizedPreview: String,
    val status: String,
    val linkedTransactionId: String?,
    val timestampEpochMs: Long,
)
