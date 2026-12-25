package com.calicoledger.core.database.entity

import com.calicoledger.core.model.CaptureSource
import com.calicoledger.core.model.CurrencyCode
import com.calicoledger.core.model.CurrencyRate
import com.calicoledger.core.model.MonthlyReport
import com.calicoledger.core.model.Transaction
import com.calicoledger.core.model.TransactionCategory
import kotlinx.serialization.json.Json

internal val DatabaseJson: Json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

fun Transaction.toEntity(): TransactionEntity = TransactionEntity(
    id = id,
    originalAmountMinor = originalAmountMinor,
    originalCurrency = originalCurrency.code,
    fxRateSnapshot = fxRateSnapshot,
    primaryAmountMinor = primaryAmountMinor,
    primaryCurrency = primaryCurrency.code,
    merchant = merchant,
    category = category.name,
    account = account,
    mergedSourcesJson = DatabaseJson.encodeToString(mergedSources),
    timestampEpochMs = timestampEpochMs,
    note = note,
    isConfirmed = isConfirmed,
    isExpense = isExpense,
)

fun TransactionEntity.toDomain(): Transaction {
    val parsedOriginalCurrency = requireNotNull(CurrencyCode.fromCodeOrNull(originalCurrency)) {
        "Unknown originalCurrency '$originalCurrency' in TransactionEntity '$id'"
    }
    val parsedPrimaryCurrency = requireNotNull(CurrencyCode.fromCodeOrNull(primaryCurrency)) {
        "Unknown primaryCurrency '$primaryCurrency' in TransactionEntity '$id'"
    }
    val parsedCategory = TransactionCategory.entries.firstOrNull { it.name == category }
        ?: TransactionCategory.OTHER
    val parsedSources = DatabaseJson.decodeFromString<List<CaptureSource>>(mergedSourcesJson)
    require(parsedSources.isNotEmpty()) {
        "TransactionEntity '$id' has empty mergedSourcesJson"
    }

    return Transaction(
        id = id,
        originalAmountMinor = originalAmountMinor,
        originalCurrency = parsedOriginalCurrency,
        fxRateSnapshot = fxRateSnapshot,
        primaryAmountMinor = primaryAmountMinor,
        primaryCurrency = parsedPrimaryCurrency,
        merchant = merchant,
        category = parsedCategory,
        account = account,
        mergedSources = parsedSources,
        timestampEpochMs = timestampEpochMs,
        note = note,
        isConfirmed = isConfirmed,
        isExpense = isExpense,
    )
}

fun CurrencyRate.toEntity(): CurrencyRateEntity = CurrencyRateEntity(
    baseCurrency = baseCurrency.code,
    quoteCurrency = quoteCurrency.code,
    rateDecimal = rateDecimal,
    updatedAtEpochMs = updatedAtEpochMs,
    isManualOverride = isManualOverride,
)

fun CurrencyRateEntity.toDomain(): CurrencyRate {
    val base = requireNotNull(CurrencyCode.fromCodeOrNull(baseCurrency)) {
        "Unknown baseCurrency '$baseCurrency' in CurrencyRateEntity"
    }
    val quote = requireNotNull(CurrencyCode.fromCodeOrNull(quoteCurrency)) {
        "Unknown quoteCurrency '$quoteCurrency' in CurrencyRateEntity"
    }
    return CurrencyRate(
        baseCurrency = base,
        quoteCurrency = quote,
        rateDecimal = rateDecimal,
        updatedAtEpochMs = updatedAtEpochMs,
        isManualOverride = isManualOverride,
    )
}

fun MonthlyReport.toInsightEntity(updatedAtEpochMs: Long = generatedAtEpochMs): AiInsightEntity =
    AiInsightEntity(
        monthKey = yearMonth,
        summaryText = summary,
        monthlyReportJson = DatabaseJson.encodeToString(this),
        updatedAtEpochMs = updatedAtEpochMs,
    )

fun AiInsightEntity.toMonthlyReportOrNull(): MonthlyReport? =
    monthlyReportJson
        ?.takeIf { it.isNotBlank() }
        ?.let { json -> DatabaseJson.decodeFromString<MonthlyReport>(json) }
