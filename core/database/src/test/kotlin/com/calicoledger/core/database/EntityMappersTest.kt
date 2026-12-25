package com.calicoledger.core.database

import com.calicoledger.core.database.entity.toDomain
import com.calicoledger.core.database.entity.toEntity
import com.calicoledger.core.database.entity.toInsightEntity
import com.calicoledger.core.database.entity.toMonthlyReportOrNull
import com.calicoledger.core.model.CaptureSource
import com.calicoledger.core.model.CategoryBreakdown
import com.calicoledger.core.model.CurrencyCode
import com.calicoledger.core.model.CurrencyRate
import com.calicoledger.core.model.ForeignCurrencySpend
import com.calicoledger.core.model.LargeExpenseAlert
import com.calicoledger.core.model.MerchantSummary
import com.calicoledger.core.model.MonthComparison
import com.calicoledger.core.model.MonthlyReport
import com.calicoledger.core.model.Transaction
import com.calicoledger.core.model.TransactionCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EntityMappersTest {

    @Test
    fun transactionEntityRoundTripsPreservingExactFxSnapshotAndSources() {
        val domain = Transaction(
            id = "txn-fx-1",
            originalAmountMinor = 6800L,
            originalCurrency = CurrencyCode.HKD,
            fxRateSnapshot = "0.923500",
            primaryAmountMinor = 6280L,
            primaryCurrency = CurrencyCode.CNY,
            merchant = "Pacific Coffee",
            category = TransactionCategory.FOOD,
            account = "汇丰银行信用卡 ****3319",
            mergedSources = listOf(CaptureSource.WECHAT_NOTIFICATION, CaptureSource.BANK_SMS),
            timestampEpochMs = 1_735_167_000_000L,
            note = "下午茶",
            isConfirmed = true,
            isExpense = true,
        )

        val entity = domain.toEntity()
        assertEquals("HKD", entity.originalCurrency)
        assertEquals("0.923500", entity.fxRateSnapshot)
        assertEquals("CNY", entity.primaryCurrency)
        assertEquals(6280L, entity.primaryAmountMinor)

        val restored = entity.toDomain()
        assertEquals(domain, restored)
    }

    @Test
    fun transactionMapperRejectsUnknownCurrencyAndEmptySources() {
        val valid = Transaction(
            id = "txn-1",
            originalAmountMinor = 1280L,
            originalCurrency = CurrencyCode.JPY,
            fxRateSnapshot = "0.0472",
            primaryAmountMinor = 6042L,
            primaryCurrency = CurrencyCode.CNY,
            merchant = "Lawson",
            category = TransactionCategory.DAILY,
            account = "中国银行信用卡 ****5566",
            mergedSources = listOf(CaptureSource.BANK_SMS),
            timestampEpochMs = 1_735_167_000_000L,
        ).toEntity()

        assertTrue(runCatching { valid.copy(originalCurrency = "ZZZ").toDomain() }.isFailure)
        assertTrue(runCatching { valid.copy(mergedSourcesJson = "[]").toDomain() }.isFailure)
    }

    @Test
    fun currencyRateAndMonthlyReportRoundTripLosslessly() {
        val rate = CurrencyRate(
            baseCurrency = CurrencyCode.HKD,
            quoteCurrency = CurrencyCode.CNY,
            rateDecimal = "0.9235",
            updatedAtEpochMs = 1_735_167_000_000L,
            isManualOverride = true,
        )
        assertEquals(rate, rate.toEntity().toDomain())

        val report = MonthlyReport(
            yearMonth = "2026-12",
            primaryCurrency = CurrencyCode.CNY,
            summary = "本月外币消费占比 12.5%",
            comparison = MonthComparison(200000L, 180000L, 20000L, "11.1"),
            categoryBreakdowns = listOf(CategoryBreakdown(TransactionCategory.FOOD, 80000L, "40.0")),
            foreignCurrencySpends = listOf(ForeignCurrencySpend(CurrencyCode.HKD, 6800L, 6280L, 1)),
            topMerchants = listOf(MerchantSummary("星巴克", 18000L, 5)),
            largeExpenseAlerts = listOf(LargeExpenseAlert("txn-9", "Apple Store", 799900L, "单笔大额")),
            savingSuggestions = listOf("合理控制高频咖啡消费"),
            generatedAtEpochMs = 1_735_167_000_000L,
        )
        val insightEntity = report.toInsightEntity()
        assertEquals("2026-12", insightEntity.monthKey)
        assertEquals(report, insightEntity.toMonthlyReportOrNull())
    }
}
