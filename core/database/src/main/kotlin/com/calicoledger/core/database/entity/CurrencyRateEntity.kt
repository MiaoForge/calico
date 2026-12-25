package com.calicoledger.core.database.entity

import androidx.room.Entity

@Entity(
    tableName = "currency_rates",
    primaryKeys = ["baseCurrency", "quoteCurrency"],
)
data class CurrencyRateEntity(
    val baseCurrency: String,
    val quoteCurrency: String,
    val rateDecimal: String,
    val updatedAtEpochMs: Long,
    val isManualOverride: Boolean,
)
