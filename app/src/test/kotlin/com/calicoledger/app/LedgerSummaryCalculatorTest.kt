package com.calicoledger.app

import com.calicoledger.app.ui.ledger.LedgerFilter
import com.calicoledger.app.ui.ledger.LedgerSummaryCalculator
import com.calicoledger.core.model.CaptureSource
import com.calicoledger.core.model.CurrencyCode
import com.calicoledger.core.model.CurrencyConverter
import com.calicoledger.core.model.CurrencyRate
import com.calicoledger.core.model.Transaction
import com.calicoledger.core.model.TransactionCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class LedgerSummaryCalculatorTest {

    private val zone = ZoneId.of("Asia/Shanghai")
    private val nowMs = LocalDate.of(2026, 12, 20).atStartOfDay(zone).toInstant().toEpochMilli()
    private val converter = CurrencyConverter(
        listOf(
            CurrencyRate(CurrencyCode.HKD, CurrencyCode.CNY, "0.9235", updatedAtEpochMs = 1_000L),
            CurrencyRate(CurrencyCode.USD, CurrencyCode.CNY, "7.2000", updatedAtEpochMs = 1_000L),
        ),
    )

    private fun tx(
        id: String,
        timestampMs: Long = nowMs,
        originalMinor: Long = 4250L,
        originalCurrency: CurrencyCode = CurrencyCode.CNY,
        fxRate: String = "1",
        primaryMinor: Long = 4250L,
        category: TransactionCategory = TransactionCategory.FOOD,
        sources: List<CaptureSource> = listOf(CaptureSource.WECHAT_NOTIFICATION),
        isExpense: Boolean = true,
    ) = Transaction(
        id = id,
        originalAmountMinor = originalMinor,
        originalCurrency = originalCurrency,
        fxRateSnapshot = fxRate,
        primaryAmountMinor = primaryMinor,
        primaryCurrency = CurrencyCode.CNY,
        merchant = "测试商户-$id",
        category = category,
        account = "测试账户",
        mergedSources = sources,
        timestampEpochMs = timestampMs,
        isConfirmed = true,
        isExpense = isExpense,
    )

    @Test
    fun calculatesHeroSummaryWithDualCurrencyAndBudgetProgress() {
        val prevMonthMs = LocalDate.of(2026, 11, 15).atStartOfDay(zone).toInstant().toEpochMilli()
        val transactions = listOf(
            tx("c1", primaryMinor = 4000L, originalMinor = 4000L, category = TransactionCategory.FOOD),
            tx(
                "c2",
                originalMinor = 6800L,
                originalCurrency = CurrencyCode.HKD,
                fxRate = "0.9235",
                primaryMinor = 6280L,
                sources = listOf(CaptureSource.WECHAT_NOTIFICATION, CaptureSource.BANK_SMS),
            ),
            // Income and previous-month expenses must be excluded from current month total.
            tx("income", primaryMinor = 500000L, isExpense = false),
            tx("prev", timestampMs = prevMonthMs, primaryMinor = 99900L),
        )

        val hero = LedgerSummaryCalculator.calculateHeroState(
            confirmedTransactions = transactions,
            primaryCurrency = CurrencyCode.CNY,
            secondaryCurrency = CurrencyCode.HKD,
            monthlyBudgetMinor = 100_000L,
            converter = converter,
            nowEpochMs = nowMs,
            zoneId = zone,
        )

        assertEquals("12月总支出", hero.monthLabel)
        assertEquals(10280L, hero.totalExpenseMinor)
        assertEquals(89720L, hero.budgetLeftMinor)
        assertTrue(hero.secondaryTotalDisplay.contains("HK$"))
        assertTrue(hero.fxHintText.contains("1 HKD ≈ 0.924 CNY"))
        assertEquals(514L, hero.dailyAvgMinor) // 10280 / 20 = 514
    }

    @Test
    fun filtersByForeignMergedAndCategory() {
        val items = listOf(
            tx("local", originalCurrency = CurrencyCode.CNY, category = TransactionCategory.TRANSPORT),
            tx(
                "hkd",
                originalCurrency = CurrencyCode.HKD,
                originalMinor = 6800L,
                primaryMinor = 6280L,
                fxRate = "0.9235",
                category = TransactionCategory.FOOD,
                sources = listOf(CaptureSource.WECHAT_NOTIFICATION, CaptureSource.BANK_SMS),
            ),
        )

        assertEquals(2, LedgerSummaryCalculator.filterTransactions(items, LedgerFilter.ALL, CurrencyCode.CNY).size)
        assertEquals(listOf("hkd"), LedgerSummaryCalculator.filterTransactions(items, LedgerFilter.FOREIGN, CurrencyCode.CNY).map { it.id })
        assertEquals(listOf("hkd"), LedgerSummaryCalculator.filterTransactions(items, LedgerFilter.MERGED, CurrencyCode.CNY).map { it.id })
        assertEquals(listOf("local"), LedgerSummaryCalculator.filterTransactions(items, LedgerFilter.TRANSPORT, CurrencyCode.CNY).map { it.id })
    }
}
