package com.calicoledger.core.database.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "ai_insights")
data class AiInsightEntity(
    @PrimaryKey
    val monthKey: String,
    val summaryText: String,
    val monthlyReportJson: String?,
    val updatedAtEpochMs: Long,
)
