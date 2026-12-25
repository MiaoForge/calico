package com.calicoledger.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class ParserSource {
    REGEX_FALLBACK,
    AI_BYOK,
}

@Serializable
data class ParsedExpense(
    val merchant: String,
    val originalAmountMinor: Long,
    val originalCurrency: CurrencyCode,
    val category: TransactionCategory,
    val account: String,
    val confidence: Float,
    val isExpense: Boolean,
    val parserSource: ParserSource,
) {
    init {
        require(merchant.isNotBlank()) { "ParsedExpense merchant must not be blank" }
        require(originalAmountMinor > 0L) { "ParsedExpense originalAmountMinor must be positive" }
        require(confidence in 0f..1f) { "ParsedExpense confidence must be within [0.0, 1.0]: $confidence" }
    }

    val originalAmount: MoneyAmount
        get() = MoneyAmount(minorUnits = originalAmountMinor, currency = originalCurrency)
}
