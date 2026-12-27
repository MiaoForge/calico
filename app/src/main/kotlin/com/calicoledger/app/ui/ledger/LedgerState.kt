package com.calicoledger.app.ui.ledger

import com.calicoledger.app.data.ManualAccountOptions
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

/**
 * Pure state holder for direction-aware category selection in manual entry and edit sheets.
 * Guarantees the selected category always matches [isExpense] while remembering the last
 * chosen expense/income category during the sheet session.
 */
data class DirectionCategorySelection(
    val isExpense: Boolean,
    val selectedCategory: TransactionCategory,
    val lastExpenseCategory: TransactionCategory,
    val lastIncomeCategory: TransactionCategory,
) {
    val availableCategories: List<TransactionCategory>
        get() = TransactionCategory.categoriesFor(isExpense)

    fun switchDirection(newIsExpense: Boolean): DirectionCategorySelection {
        if (newIsExpense == isExpense) return this
        val restored = if (newIsExpense) lastExpenseCategory else lastIncomeCategory
        val resolved = TransactionCategory.resolveForDirection(restored, isExpense = newIsExpense)
        return copy(
            isExpense = newIsExpense,
            selectedCategory = resolved,
            lastExpenseCategory = if (newIsExpense) resolved else lastExpenseCategory,
            lastIncomeCategory = if (!newIsExpense) resolved else lastIncomeCategory,
        )
    }

    fun selectCategory(category: TransactionCategory): DirectionCategorySelection {
        val resolved = TransactionCategory.resolveForDirection(category, isExpense = isExpense)
        return copy(
            selectedCategory = resolved,
            lastExpenseCategory = if (isExpense) resolved else lastExpenseCategory,
            lastIncomeCategory = if (!isExpense) resolved else lastIncomeCategory,
        )
    }

    companion object {
        fun initial(
            isExpense: Boolean = true,
            initialCategory: TransactionCategory = TransactionCategory.defaultFor(isExpense),
        ): DirectionCategorySelection {
            val resolved = TransactionCategory.resolveForDirection(initialCategory, isExpense = isExpense)
            return DirectionCategorySelection(
                isExpense = isExpense,
                selectedCategory = resolved,
                lastExpenseCategory = if (isExpense) resolved else TransactionCategory.defaultFor(isExpense = true),
                lastIncomeCategory = if (!isExpense) resolved else TransactionCategory.defaultFor(isExpense = false),
            )
        }

        fun fromExisting(
            isExpense: Boolean,
            existingCategory: TransactionCategory,
        ): DirectionCategorySelection {
            val normalized = TransactionCategory.normalizeExistingForDirection(
                current = existingCategory,
                isExpense = isExpense,
            )
            return DirectionCategorySelection(
                isExpense = isExpense,
                selectedCategory = normalized,
                lastExpenseCategory = if (isExpense) normalized else TransactionCategory.defaultFor(isExpense = true),
                lastIncomeCategory = if (!isExpense) normalized else TransactionCategory.defaultFor(isExpense = false),
            )
        }
    }
}

data class LedgerUiState(
    val selectedMonth: YearMonth = YearMonth.now(),
    val canGoNextMonth: Boolean = false,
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
    val searchQuery: String = "",
    val isSearchOpen: Boolean = false,
    val searchAllMonths: Boolean = false,
    val filteredTransactions: List<Transaction> = emptyList(),
    val filteredExpenseTotalMinor: Long = 0L,
    val pendingTransactions: List<Transaction> = emptyList(),
    val activePendingPreview: PendingCapturePreview? = null,
    val selectedDetailTransaction: Transaction? = null,
    val showManualAddSheet: Boolean = false,
    val availableAccounts: List<String> = ManualAccountOptions.DEFAULT_ACCOUNTS,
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
        selectedMonth: YearMonth? = null,
        searchQuery: String = "",
        searchAllMonths: Boolean = false,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): List<Transaction> {
        val trimmedQuery = searchQuery.trim().lowercase()
        val applyMonthFilter = selectedMonth != null && !(trimmedQuery.isNotEmpty() && searchAllMonths)

        return transactions.filter { txn ->
            if (applyMonthFilter) {
                val txnMonth = YearMonth.from(Instant.ofEpochMilli(txn.timestampEpochMs).atZone(zoneId))
                if (txnMonth != selectedMonth) return@filter false
            }

            val passesChip = when (filter) {
                LedgerFilter.ALL -> true
                LedgerFilter.FOREIGN -> txn.originalCurrency != primaryCurrency
                LedgerFilter.MERGED -> txn.mergedSources.size > 1
                LedgerFilter.FOOD -> txn.category == TransactionCategory.FOOD
                LedgerFilter.TRANSPORT -> txn.category == TransactionCategory.TRANSPORT
                LedgerFilter.SHOPPING -> txn.category == TransactionCategory.SHOPPING
                LedgerFilter.DAILY -> txn.category == TransactionCategory.DAILY
                LedgerFilter.ENTERTAINMENT -> txn.category == TransactionCategory.ENTERTAINMENT
            }
            if (!passesChip) return@filter false

            if (trimmedQuery.isNotEmpty()) {
                val matchesMerchant = txn.merchant.lowercase().contains(trimmedQuery)
                val matchesNote = txn.note.orEmpty().lowercase().contains(trimmedQuery)
                val matchesAccount = txn.account.lowercase().contains(trimmedQuery)
                val matchesCategory = txn.category.displayNameZh.lowercase().contains(trimmedQuery)
                if (!matchesMerchant && !matchesNote && !matchesAccount && !matchesCategory) {
                    return@filter false
                }
            }

            true
        }
    }

    /**
     * Applies full transaction edits while keeping booking-time FX snapshots immutable
     * unless original amount or original currency actually changes.
     */
    fun applyFullEdit(
        existing: Transaction,
        isExpense: Boolean,
        amountText: String,
        originalCurrency: CurrencyCode,
        merchant: String,
        category: TransactionCategory,
        note: String?,
        timestampEpochMs: Long,
        converter: CurrencyConverter,
    ): Transaction? {
        val newOriginal = MoneyAmount.parse(amountText, originalCurrency) ?: return null
        if (newOriginal.minorUnits <= 0L) return null

        val cleanMerchant = merchant.trim().ifEmpty { existing.merchant }
        val cleanNote = note?.trim()?.takeIf { it.isNotEmpty() }

        val amountOrCurrencyChanged =
            newOriginal.minorUnits != existing.originalAmountMinor ||
                newOriginal.currency != existing.originalCurrency

        return if (amountOrCurrencyChanged) {
            val snapshot = converter.convert(newOriginal, existing.primaryCurrency) ?: return null
            existing.copy(
                originalAmountMinor = snapshot.originalAmount.minorUnits,
                originalCurrency = snapshot.originalAmount.currency,
                fxRateSnapshot = snapshot.fxRateSnapshot,
                primaryAmountMinor = snapshot.primaryAmount.minorUnits,
                primaryCurrency = snapshot.primaryAmount.currency,
                merchant = cleanMerchant,
                category = category,
                note = cleanNote,
                timestampEpochMs = timestampEpochMs,
                isExpense = isExpense,
            )
        } else {
            existing.copy(
                merchant = cleanMerchant,
                category = category,
                note = cleanNote,
                timestampEpochMs = timestampEpochMs,
                isExpense = isExpense,
            )
        }
    }

    fun calculateHeroState(
        confirmedTransactions: List<Transaction>,
        primaryCurrency: CurrencyCode,
        secondaryCurrency: CurrencyCode,
        monthlyBudgetMinor: Long,
        converter: CurrencyConverter,
        nowEpochMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault(),
        selectedMonth: YearMonth = YearMonth.from(Instant.ofEpochMilli(nowEpochMs).atZone(zoneId)),
    ): HeroSummary {
        val currentMonth = YearMonth.from(Instant.ofEpochMilli(nowEpochMs).atZone(zoneId))
        val dayDivisor = if (selectedMonth == currentMonth) {
            Instant.ofEpochMilli(nowEpochMs).atZone(zoneId).dayOfMonth.coerceAtLeast(1)
        } else {
            selectedMonth.lengthOfMonth().coerceAtLeast(1)
        }

        val monthExpenses = confirmedTransactions.filter { txn ->
            txn.isExpense && YearMonth.from(Instant.ofEpochMilli(txn.timestampEpochMs).atZone(zoneId)) == selectedMonth
        }

        val totalExpenseMinor = monthExpenses.fold(0L) { acc, txn ->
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
            .divide(BigDecimal.valueOf(dayDivisor.toLong()), 0, RoundingMode.HALF_UP)
            .longValueExact()

        val monthLabel = if (selectedMonth.year == currentMonth.year) {
            "${selectedMonth.monthValue}月总支出"
        } else {
            "${selectedMonth.year}年${selectedMonth.monthValue}月总支出"
        }

        return HeroSummary(
            monthLabel = monthLabel,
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
