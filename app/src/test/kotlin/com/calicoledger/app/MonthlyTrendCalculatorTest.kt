package com.calicoledger.app

import com.calicoledger.app.ui.insights.MonthlyTrendCalculator
import com.calicoledger.core.model.CaptureSource
import com.calicoledger.core.model.CurrencyCode
import com.calicoledger.core.model.CurrencyConverter
import com.calicoledger.core.model.CurrencyRate
import com.calicoledger.core.model.Transaction
import com.calicoledger.core.model.TransactionCategory
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

class MonthlyTrendCalculatorTest {

    private val zone = ZoneId.of("Asia/Shanghai")
    private val converter = CurrencyConverter(
        listOf(CurrencyRate(CurrencyCode.HKD, CurrencyCode.CNY, "0.9235", updatedAtEpochMs = 1_000L)),
    )

    private fun tx(
        id: String,
        yearMonth: YearMonth,
        day: Int,
        primaryMinor: Long,
        isExpense: Boolean = true,
    ) = Transaction(
        id = id,
        originalAmountMinor = primaryMinor,
        originalCurrency = CurrencyCode.CNY,
        fxRateSnapshot = "1",
        primaryAmountMinor = primaryMinor,
        primaryCurrency = CurrencyCode.CNY,
        merchant = "商户-$id",
        category = TransactionCategory.FOOD,
        account = "微信零钱",
        mergedSources = listOf(CaptureSource.WECHAT_NOTIFICATION),
        timestampEpochMs = LocalDate.of(yearMonth.year, yearMonth.month, day)
            .atStartOfDay(zone)
            .toInstant()
            .toEpochMilli(),
        isConfirmed = true,
        isExpense = isExpense,
    )

    @Test
    fun buildsSixMonthExpenseTrendExcludingIncome() {
        val dec2026 = YearMonth.of(2026, 12)
        val transactions = listOf(
            tx("jul", YearMonth.of(2026, 7), 10, 10000L),
            tx("nov", YearMonth.of(2026, 11), 15, 25000L),
            tx("dec-1", dec2026, 5, 4000L),
            tx("dec-2", dec2026, 18, 6000L),
            tx("dec-income", dec2026, 20, 500000L, isExpense = false),
            tx("jun-outside", YearMonth.of(2026, 6), 28, 99999L),
        )

        val points = MonthlyTrendCalculator.buildLastSixMonths(
            confirmedTransactions = transactions,
            currentMonth = dec2026,
            primaryCurrency = CurrencyCode.CNY,
            converter = converter,
            zoneId = zone,
        )

        assertEquals(6, points.size)
        assertEquals(listOf("7月", "8月", "9月", "10月", "11月", "12月"), points.map { it.label })
        assertEquals(listOf(10000L, 0L, 0L, 0L, 25000L, 10000L), points.map { it.expenseMinor })
    }
}
