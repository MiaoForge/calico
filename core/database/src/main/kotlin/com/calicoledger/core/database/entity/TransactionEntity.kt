package com.calicoledger.core.database.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "transactions",
    indices = [
        Index(value = ["timestampEpochMs"]),
        Index(value = ["isConfirmed"]),
        Index(value = ["category"]),
    ],
)
data class TransactionEntity(
    @PrimaryKey
    val id: String,
    val originalAmountMinor: Long,
    val originalCurrency: String,
    val fxRateSnapshot: String,
    val primaryAmountMinor: Long,
    val primaryCurrency: String,
    val merchant: String,
    val category: String,
    val account: String,
    val mergedSourcesJson: String,
    val timestampEpochMs: Long,
    val note: String?,
    val isConfirmed: Boolean,
    val isExpense: Boolean,
)
