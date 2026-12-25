package com.calicoledger.app.ui.ledger

import com.calicoledger.app.data.PendingCapturePreview
import com.calicoledger.core.model.CurrencyCode
import com.calicoledger.core.model.CurrencyConverter
import com.calicoledger.core.model.MoneyAmount
import com.calicoledger.core.model.Transaction
import com.calicoledger.core.model.TransactionCategory
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId

enum class LedgerFilter(val labelZh: String) {
    ALL("全部"),
    FOREIGN("外币"),
    MERGED("去重合并"),
    FOOD("餐饮"),
    TRANSPORT("交通"),
    SHOPPING("购物"),
    DAILY("日用"),
    ENTERTAINMENT("娱乐"),
}

data class LedgerUiState(
    val monthLabel: String = "本月",
    val primaryCurrency: CurrencyCode = CurrencyCode.CNY,
    val secondaryCurrency: CurrencyCode = CurrencyCode.HKD,
    val monthlyBudgetMinor: Long = 800_000L,
    val totalExpenseMinor: Long = 0L,
    val secondaryTotalDisplay: String = "",
    val fxHintText: String = "",
    val budgetLeftMinor: Long = 800_000L,
    val budgetProgress: Float = 0f,
    val dailyAvgMinor: Long = 0L,
    val selectedFilter: LedgerFilter = LedgerFilter.ALL,
    val filteredTransactions: List<Transaction> = emptyList(),
    val filteredExpenseTotalMinor: Long = 0L,
    val pendingTransactions: List<Transaction> = emptyList(),
    val activePendingPreview: PendingCapturePreview? = null,
    val selectedDetailTransaction: Transaction? = null,
    val showManualAddSheet: Boolean = false,
    val currencyConverter: CurrencyConverter = CurrencyConverter(emptyList()),
    val whisperIndex: Int = 0,
    val isSimulating: Boolean = false,
) {
    val currentWhisper: String
        get() = MASCOT_WHISPERS[whisperIndex % MASCOT_WHISPERS.size]

    companion object {
        val MASCOT_WHISPERS = listOf(
            "钱包鼓鼓的，今天也值得一杯好喝的～",
            "小三花竖着耳朵值班呢，放心花放心记喵！",
            "外币消费也会乖乖留住原币和汇率快照哦～",
            "点开任意账单就能查看不可变汇率凭证啦",
        )
    }
}

object LedgerSummaryCalculator {

    fun filterTransactions(
        transactions: List<Transaction>,
        filter: LedgerFilter,
        primaryCurrency: CurrencyCode,
    ): List<Transaction> = when (filter) {
        LedgerFilter.ALL -> transactions
        LedgerFilter.FOREIGN -> transactions.filter { it.originalCurrency != primaryCurrency }
        LedgerFilter.MERGED -> transactions.filter { it.mergedSources.size > 1 }
        LedgerFilter.FOOD -> transactions.filter { it.category == TransactionCategory.FOOD }
        LedgerFilter.TRANSPORT -> transactions.filter { it.category == TransactionCategory.TRANSPORT }
        LedgerFilter.SHOPPING -> transactions.filter { it.category == TransactionCategory.SHOPPING }
        LedgerFilter.DAILY -> transactions.filter { it.category == TransactionCategory.DAILY }
        LedgerFilter.ENTERTAINMENT -> transactions.filter { it.category == TransactionCategory.ENTERTAINMENT }
    }

    fun calculateHeroState(
        confirmedTransactions: List<Transaction>,
        primaryCurrency: CurrencyCode,
        secondaryCurrency: CurrencyCode,
        monthlyBudgetMinor: Long,
        converter: CurrencyConverter,
        nowEpochMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): HeroSummary {
        val currentMonth = YearMonth.from(Instant.ofEpochMilli(nowEpochMs).atZone(zoneId))
        val dayOfMonth = Instant.ofEpochMilli(nowEpochMs).atZone(zoneId).dayOfMonth.coerceAtLeast(1)

        val currentMonthExpenses = confirmedTransactions.filter { txn ->
            txn.isExpense && YearMonth.from(Instant.ofEpochMilli(txn.timestampEpochMs).atZone(zoneId)) == currentMonth
        }

        val totalExpenseMinor = currentMonthExpenses.fold(0L) { acc, txn ->
            val convertedMinor = if (txn.primaryCurrency == primaryCurrency) {
                txn.primaryAmountMinor
            } else {
                converter.convert(txn.originalAmount, primaryCurrency)?.primaryAmount?.minorUnits
                    ?: txn.primaryAmountMinor
            }
            Math.addExact(acc, convertedMinor)
        }

        val secondaryTotal = converter.convert(
            amount = MoneyAmount(totalExpenseMinor, primaryCurrency),
            targetCurrency = secondaryCurrency,
        )?.primaryAmount

        val secondaryDisplay = secondaryTotal?.let { "折合 ${it.toDisplayString()}" }
            ?: "暂无 ${secondaryCurrency.code} 汇率"

        val fxHint = if (secondaryCurrency != primaryCurrency) {
            converter.resolveRate(secondaryCurrency, primaryCurrency)?.let { rate ->
                val formatted = rate.setScale(3, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
                "1 ${secondaryCurrency.code} ≈ $formatted ${primaryCurrency.code}"
            } ?: "1 ${secondaryCurrency.code} ≈ --"
        } else {
            "单币展示"
        }

        val budgetLeftMinor = monthlyBudgetMinor - totalExpenseMinor
        val progress = if (monthlyBudgetMinor > 0L) {
            BigDecimal.valueOf(totalExpenseMinor)
                .divide(BigDecimal.valueOf(monthlyBudgetMinor), 4, RoundingMode.HALF_UP)
                .toFloat()
                .coerceIn(0f, 1f)
        } else {
            0f
        }
        val dailyAvgMinor = BigDecimal.valueOf(totalExpenseMinor)
            .divide(BigDecimal.valueOf(dayOfMonth.toLong()), 0, RoundingMode.HALF_UP)
            .longValueExact()

        return HeroSummary(
            monthLabel = "${currentMonth.monthValue}月总支出",
            totalExpenseMinor = totalExpenseMinor,
            secondaryTotalDisplay = secondaryDisplay,
            fxHintText = fxHint,
            budgetLeftMinor = budgetLeftMinor,
            budgetProgress = progress,
            dailyAvgMinor = dailyAvgMinor,
        )
    }

    data class HeroSummary(
        val monthLabel: String,
        val totalExpenseMinor: Long,
        val secondaryTotalDisplay: String,
        val fxHintText: String,
        val budgetLeftMinor: Long,
        val budgetProgress: Float,
        val dailyAvgMinor: Long,
    )
}
