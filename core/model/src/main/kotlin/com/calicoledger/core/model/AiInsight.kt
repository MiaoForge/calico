package com.calicoledger.core.model

import kotlinx.serialization.Serializable

@Serializable
data class AiInsight(
    val summary: String,
    val primaryCurrency: CurrencyCode,
    val totalExpenseMinor: Long,
    val totalIncomeMinor: Long,
    val topCategory: TransactionCategory? = null,
    val generatedAtEpochMs: Long,
    val isFallback: Boolean = false,
)

@Serializable
data class MonthComparison(
    val currentMonthMinor: Long,
    val previousMonthMinor: Long,
    val deltaMinor: Long,
    val deltaPercentDecimal: String? = null,
)

@Serializable
data class CategoryBreakdown(
    val category: TransactionCategory,
    val totalAmountMinor: Long,
    val sharePercentDecimal: String,
)

@Serializable
data class ForeignCurrencySpend(
    val currency: CurrencyCode,
    val originalTotalMinor: Long,
    val primaryTotalMinor: Long,
    val transactionCount: Int,
)

@Serializable
data class MerchantSummary(
    val merchant: String,
    val totalPrimaryMinor: Long,
    val transactionCount: Int,
)

@Serializable
data class LargeExpenseAlert(
    val transactionId: String,
    val merchant: String,
    val primaryAmountMinor: Long,
    val reason: String,
)

@Serializable
data class MonthlyReport(
    val yearMonth: String,
    val primaryCurrency: CurrencyCode,
    val summary: String,
    val comparison: MonthComparison,
    val categoryBreakdowns: List<CategoryBreakdown>,
    val foreignCurrencySpends: List<ForeignCurrencySpend>,
    val topMerchants: List<MerchantSummary>,
    val largeExpenseAlerts: List<LargeExpenseAlert>,
    val savingSuggestions: List<String>,
    val generatedAtEpochMs: Long,
)
