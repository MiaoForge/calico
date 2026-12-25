package com.calicoledger.core.model

import kotlinx.serialization.Serializable

@Serializable
data class Transaction(
    val id: String,
    val originalAmountMinor: Long,
    val originalCurrency: CurrencyCode,
    val fxRateSnapshot: String,
    val primaryAmountMinor: Long,
    val primaryCurrency: CurrencyCode,
    val merchant: String,
    val category: TransactionCategory,
    val account: String,
    val mergedSources: List<CaptureSource>,
    val timestampEpochMs: Long,
    val note: String? = null,
    val isConfirmed: Boolean = false,
    val isExpense: Boolean = true,
) {
    init {
        require(id.isNotBlank()) { "Transaction id must not be blank" }
        require(originalAmountMinor >= 0L) { "originalAmountMinor must be non-negative" }
        require(primaryAmountMinor >= 0L) { "primaryAmountMinor must be non-negative" }
        requireNotNull(CurrencyRate.parsePositiveRate(fxRateSnapshot)) {
            "fxRateSnapshot must be a positive decimal string: '$fxRateSnapshot'"
        }
        require(merchant.isNotBlank()) { "Transaction merchant must not be blank" }
        require(mergedSources.isNotEmpty()) { "Transaction mergedSources must not be empty" }
    }

    val originalAmount: MoneyAmount
        get() = MoneyAmount(minorUnits = originalAmountMinor, currency = originalCurrency)

    val primaryAmount: MoneyAmount
        get() = MoneyAmount(minorUnits = primaryAmountMinor, currency = primaryCurrency)
}
