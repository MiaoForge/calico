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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth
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
        merchant: String = "测试商户-$id",
        account: String = "测试账户",
        note: String? = null,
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
        merchant = merchant,
        category = category,
        account = account,
        mergedSources = sources,
        timestampEpochMs = timestampMs,
        note = note,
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

    @Test
    fun calculatesHistoricalMonthUsingFullMonthLengthAndCrossYearLabel() {
        val nov2025Ms = LocalDate.of(2025, 11, 10).atStartOfDay(zone).toInstant().toEpochMilli()
        val dec2026Ms = LocalDate.of(2026, 12, 5).atStartOfDay(zone).toInstant().toEpochMilli()
        val transactions = listOf(
            tx("old", timestampMs = nov2025Ms, originalMinor = 30000L, primaryMinor = 30000L),
            tx("curr", timestampMs = dec2026Ms, originalMinor = 99900L, primaryMinor = 99900L),
        )

        val hero = LedgerSummaryCalculator.calculateHeroState(
            confirmedTransactions = transactions,
            primaryCurrency = CurrencyCode.CNY,
            secondaryCurrency = CurrencyCode.HKD,
            monthlyBudgetMinor = 100_000L,
            converter = converter,
            nowEpochMs = nowMs,
            zoneId = zone,
            selectedMonth = YearMonth.of(2025, 11),
        )

        assertEquals("2025年11月总支出", hero.monthLabel)
        assertEquals(30000L, hero.totalExpenseMinor)
        assertEquals(1000L, hero.dailyAvgMinor) // 30000 / 30 days in November
    }

    @Test
    fun filtersByKeywordAcrossMerchantNoteAccountCategoryAndAllMonths() {
        val decMs = LocalDate.of(2026, 12, 10).atStartOfDay(zone).toInstant().toEpochMilli()
        val janMs = LocalDate.of(2026, 1, 15).atStartOfDay(zone).toInstant().toEpochMilli()
        val items = listOf(
            tx("dec-coffee", timestampMs = decMs, merchant = "Starbucks Reserve", note = "客户会议", category = TransactionCategory.FOOD),
            tx("jan-coffee", timestampMs = janMs, merchant = "starbucks airport", account = "招行信用卡", category = TransactionCategory.FOOD),
            tx("dec-taxi", timestampMs = decMs, merchant = "滴滴出行", note = "加班打车", category = TransactionCategory.TRANSPORT),
        )

        // Single-month keyword search (Dec 2026)
        val decMatches = LedgerSummaryCalculator.filterTransactions(
            transactions = items,
            filter = LedgerFilter.ALL,
            primaryCurrency = CurrencyCode.CNY,
            selectedMonth = YearMonth.of(2026, 12),
            searchQuery = "starbucks",
            searchAllMonths = false,
            zoneId = zone,
        )
        assertEquals(listOf("dec-coffee"), decMatches.map { it.id })

        // Cross-month keyword search
        val allMatches = LedgerSummaryCalculator.filterTransactions(
            transactions = items,
            filter = LedgerFilter.ALL,
            primaryCurrency = CurrencyCode.CNY,
            selectedMonth = YearMonth.of(2026, 12),
            searchQuery = "starbucks",
            searchAllMonths = true,
            zoneId = zone,
        )
        assertEquals(listOf("dec-coffee", "jan-coffee"), allMatches.map { it.id })

        // Matches note, account, and category display name
        assertEquals(
            listOf("dec-taxi"),
            LedgerSummaryCalculator.filterTransactions(items, LedgerFilter.ALL, CurrencyCode.CNY, searchQuery = "加班").map { it.id },
        )
        assertEquals(
            listOf("jan-coffee"),
            LedgerSummaryCalculator.filterTransactions(items, LedgerFilter.ALL, CurrencyCode.CNY, searchQuery = "招行").map { it.id },
        )
        assertEquals(
            listOf("dec-taxi"),
            LedgerSummaryCalculator.filterTransactions(items, LedgerFilter.ALL, CurrencyCode.CNY, searchQuery = "交通").map { it.id },
        )
    }

    @Test
    fun applyFullEditPreservesFxSnapshotUnlessAmountOrCurrencyChanges() {
        val original = tx(
            id = "fx-1",
            originalMinor = 10000L, // HK$ 100.00
            originalCurrency = CurrencyCode.HKD,
            fxRate = "0.8500", // Historical snapshot differs from current converter rate 0.9235
            primaryMinor = 8500L,
            merchant = "WeChat Pay",
            category = TransactionCategory.OTHER,
        )
        val newTimeMs = LocalDate.of(2026, 11, 2).atStartOfDay(zone).toInstant().toEpochMilli()

        // Editing merchant, category, note, timestamp, and direction keeps old FX snapshot intact!
        val metadataOnlyEdit = LedgerSummaryCalculator.applyFullEdit(
            existing = original,
            isExpense = false,
            amountText = "100.00",
            originalCurrency = CurrencyCode.HKD,
            merchant = "翠华茶餐厅",
            category = TransactionCategory.FOOD,
            note = "报销退款",
            timestampEpochMs = newTimeMs,
            converter = converter,
        )
        assertNotNull(metadataOnlyEdit)
        assertEquals("0.8500", metadataOnlyEdit!!.fxRateSnapshot)
        assertEquals(8500L, metadataOnlyEdit.primaryAmountMinor)
        assertEquals("翠华茶餐厅", metadataOnlyEdit.merchant)
        assertEquals(TransactionCategory.FOOD, metadataOnlyEdit.category)
        assertEquals("报销退款", metadataOnlyEdit.note)
        assertEquals(newTimeMs, metadataOnlyEdit.timestampEpochMs)
        assertEquals(false, metadataOnlyEdit.isExpense)

        // Changing amount recalculates using current converter rate (0.9235).
        val amountEdit = LedgerSummaryCalculator.applyFullEdit(
            existing = original,
            isExpense = true,
            amountText = "200.00",
            originalCurrency = CurrencyCode.HKD,
            merchant = "翠华茶餐厅",
            category = TransactionCategory.FOOD,
            note = null,
            timestampEpochMs = original.timestampEpochMs,
            converter = converter,
        )
        assertNotNull(amountEdit)
        assertEquals(20000L, amountEdit!!.originalAmountMinor)
        assertEquals("0.9235", amountEdit.fxRateSnapshot)
        assertEquals(18470L, amountEdit.primaryAmountMinor)

        // Changing currency recalculates using current converter rate (USD -> CNY 7.2000).
        val currencyEdit = LedgerSummaryCalculator.applyFullEdit(
            existing = original,
            isExpense = true,
            amountText = "100.00",
            originalCurrency = CurrencyCode.USD,
            merchant = "翠华茶餐厅",
            category = TransactionCategory.FOOD,
            note = null,
            timestampEpochMs = original.timestampEpochMs,
            converter = converter,
        )
        assertNotNull(currencyEdit)
        assertEquals(CurrencyCode.USD, currencyEdit!!.originalCurrency)
        assertEquals("7.2", currencyEdit.fxRateSnapshot)
        assertEquals(72000L, currencyEdit.primaryAmountMinor)

        // Invalid amount returns null.
        assertNull(
            LedgerSummaryCalculator.applyFullEdit(
                existing = original,
                isExpense = true,
                amountText = "0",
                originalCurrency = CurrencyCode.HKD,
                merchant = "翠华茶餐厅",
                category = TransactionCategory.FOOD,
                note = null,
                timestampEpochMs = original.timestampEpochMs,
                converter = converter,
            ),
        )
    }
}
