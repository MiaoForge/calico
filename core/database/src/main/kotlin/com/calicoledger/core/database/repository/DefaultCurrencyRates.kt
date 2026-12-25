package com.calicoledger.core.database.repository

import com.calicoledger.core.model.CurrencyCode
import com.calicoledger.core.model.CurrencyRate

object DefaultCurrencyRates {
    fun seedRates(updatedAtEpochMs: Long): List<CurrencyRate> = listOf(
        CurrencyRate(
            baseCurrency = CurrencyCode.HKD,
            quoteCurrency = CurrencyCode.CNY,
            rateDecimal = "0.9235",
            updatedAtEpochMs = updatedAtEpochMs,
            isManualOverride = false,
        ),
        CurrencyRate(
            baseCurrency = CurrencyCode.USD,
            quoteCurrency = CurrencyCode.CNY,
            rateDecimal = "7.2000",
            updatedAtEpochMs = updatedAtEpochMs,
            isManualOverride = false,
        ),
        CurrencyRate(
            baseCurrency = CurrencyCode.JPY,
            quoteCurrency = CurrencyCode.CNY,
            rateDecimal = "0.0472",
            updatedAtEpochMs = updatedAtEpochMs,
            isManualOverride = false,
        ),
        CurrencyRate(
            baseCurrency = CurrencyCode.EUR,
            quoteCurrency = CurrencyCode.CNY,
            rateDecimal = "7.8500",
            updatedAtEpochMs = updatedAtEpochMs,
            isManualOverride = false,
        ),
    )
}
