package com.calicoledger.core.ai

import com.calicoledger.core.model.AiInsight
import com.calicoledger.core.model.CategoryBreakdown
import com.calicoledger.core.model.CurrencyCode
import com.calicoledger.core.model.CurrencyConverter
import com.calicoledger.core.model.ForeignCurrencySpend
import com.calicoledger.core.model.LargeExpenseAlert
import com.calicoledger.core.model.MerchantSummary
import com.calicoledger.core.model.MoneyAmount
import com.calicoledger.core.model.MonthComparison
import com.calicoledger.core.model.MonthlyReport
import com.calicoledger.core.model.Transaction
import com.calicoledger.core.model.TransactionCategory
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale

data class LocalInsightSummary(
    val report: MonthlyReport,
    val insight: AiInsight,
    val totalExpenseMinor: Long,
    val totalIncomeMinor: Long,
    val secondaryTotalExpense: MoneyAmount?,
)

class LocalInsightsCalculator {

    fun calculateMonthlySummary(
        monthKey: String,
        currentMonthTxns: List<Transaction>,
        previousMonthTxns: List<Transaction>,
        primaryCurrency: CurrencyCode,
        secondaryCurrency: CurrencyCode? = null,
        converter: CurrencyConverter? = null,
        generatedAtEpochMs: Long,
    ): LocalInsightSummary {
        val currentExpenses = currentMonthTxns.filter { it.isExpense }
        val currentIncomes = currentMonthTxns.filter { !it.isExpense }
        val previousExpenses = previousMonthTxns.filter { it.isExpense }

        val totalExpenseMinor = currentExpenses.fold(0L) { acc, txn ->
            Math.addExact(acc, primaryMinorOf(txn, primaryCurrency, converter))
        }
        val totalIncomeMinor = currentIncomes.fold(0L) { acc, txn ->
            Math.addExact(acc, primaryMinorOf(txn, primaryCurrency, converter))
        }
        val previousExpenseMinor = previousExpenses.fold(0L) { acc, txn ->
            Math.addExact(acc, primaryMinorOf(txn, primaryCurrency, converter))
        }

        val deltaMinor = Math.subtractExact(totalExpenseMinor, previousExpenseMinor)
        val deltaPercent = if (previousExpenseMinor > 0L) {
            BigDecimal.valueOf(deltaMinor)
                .multiply(ONE_HUNDRED)
                .divide(BigDecimal.valueOf(previousExpenseMinor), 1, RoundingMode.HALF_UP)
                .toPlainString()
        } else {
            null
        }
        val comparison = MonthComparison(
            currentMonthMinor = totalExpenseMinor,
            previousMonthMinor = previousExpenseMinor,
            deltaMinor = deltaMinor,
            deltaPercentDecimal = deltaPercent,
        )

        val categoryTotals = currentExpenses
            .groupBy { it.category }
            .mapValues { (_, list) ->
                list.fold(0L) { acc, txn ->
                    Math.addExact(acc, primaryMinorOf(txn, primaryCurrency, converter))
                }
            }
            .entries
            .sortedByDescending { it.value }

        val categoryBreakdowns = categoryTotals.map { (category, amountMinor) ->
            val share = if (totalExpenseMinor > 0L) {
                BigDecimal.valueOf(amountMinor)
                    .multiply(ONE_HUNDRED)
                    .divide(BigDecimal.valueOf(totalExpenseMinor), 1, RoundingMode.HALF_UP)
                    .toPlainString()
            } else {
                "0.0"
            }
            CategoryBreakdown(
                category = category,
                totalAmountMinor = amountMinor,
                sharePercentDecimal = share,
            )
        }

        val foreignCurrencySpends = currentExpenses
            .filter { it.originalCurrency != primaryCurrency }
            .groupBy { it.originalCurrency }
            .map { (currency, list) ->
                ForeignCurrencySpend(
                    currency = currency,
                    originalTotalMinor = list.fold(0L) { acc, txn -> Math.addExact(acc, txn.originalAmountMinor) },
                    primaryTotalMinor = list.fold(0L) { acc, txn ->
                        Math.addExact(acc, primaryMinorOf(txn, primaryCurrency, converter))
                    },
                    transactionCount = list.size,
                )
            }
            .sortedByDescending { it.primaryTotalMinor }

        val topMerchants = currentExpenses
            .groupBy { it.merchant }
            .map { (merchant, list) ->
                MerchantSummary(
                    merchant = merchant,
                    totalPrimaryMinor = list.fold(0L) { acc, txn ->
                        Math.addExact(acc, primaryMinorOf(txn, primaryCurrency, converter))
                    },
                    transactionCount = list.size,
                )
            }
            .sortedWith(compareByDescending<MerchantSummary> { it.totalPrimaryMinor }.thenByDescending { it.transactionCount })
            .take(MAX_TOP_MERCHANTS)

        val largeExpenseAlerts = buildLargeExpenseAlerts(currentExpenses, totalExpenseMinor, primaryCurrency, converter)
        val topCategory = categoryBreakdowns.firstOrNull()?.category
        val secondaryTotalExpense = if (secondaryCurrency != null && converter != null && secondaryCurrency != primaryCurrency) {
            converter.convert(MoneyAmount(totalExpenseMinor, primaryCurrency), secondaryCurrency)?.primaryAmount
        } else {
            null
        }

        val summary = buildWarmSummary(
            totalExpenseMinor = totalExpenseMinor,
            primaryCurrency = primaryCurrency,
            comparison = comparison,
            topBreakdown = categoryBreakdowns.firstOrNull(),
        )
        val savingSuggestions = buildSavingSuggestions(
            topBreakdown = categoryBreakdowns.firstOrNull(),
            foreignSpends = foreignCurrencySpends,
            largeAlerts = largeExpenseAlerts,
            comparison = comparison,
        )

        val report = MonthlyReport(
            yearMonth = monthKey,
            primaryCurrency = primaryCurrency,
            summary = summary,
            comparison = comparison,
            categoryBreakdowns = categoryBreakdowns,
            foreignCurrencySpends = foreignCurrencySpends,
            topMerchants = topMerchants,
            largeExpenseAlerts = largeExpenseAlerts,
            savingSuggestions = savingSuggestions,
            generatedAtEpochMs = generatedAtEpochMs,
        )
        val insight = AiInsight(
            summary = summary,
            primaryCurrency = primaryCurrency,
            totalExpenseMinor = totalExpenseMinor,
            totalIncomeMinor = totalIncomeMinor,
            topCategory = topCategory,
            generatedAtEpochMs = generatedAtEpochMs,
            isFallback = true,
        )

        return LocalInsightSummary(
            report = report,
            insight = insight,
            totalExpenseMinor = totalExpenseMinor,
            totalIncomeMinor = totalIncomeMinor,
            secondaryTotalExpense = secondaryTotalExpense,
        )
    }

    fun answerLocally(
        question: String,
        transactions: List<Transaction>,
        primaryCurrency: CurrencyCode,
        converter: CurrencyConverter? = null,
    ): String {
        val normalized = question.trim().lowercase(Locale.ROOT)
        val expenses = transactions.filter { it.isExpense }
        val incomes = transactions.filter { !it.isExpense }

        if (expenses.isEmpty() && incomes.isEmpty()) {
            return "小三花暂时还没有看到这个周期的流水记录，记下几笔后我就能帮你分析啦。"
        }

        // 1. Specific currency inquiry (e.g., "这个月港币一共花了多少？")
        val askedCurrency = matchCurrency(normalized)
        if (askedCurrency != null && askedCurrency != primaryCurrency) {
            val matched = expenses.filter { it.originalCurrency == askedCurrency }
            if (matched.isEmpty()) {
                return "当前统计周期内没有${askedCurrency.displayNameZh}支出记录哦。"
            }
            val originalSum = matched.fold(0L) { acc, txn -> Math.addExact(acc, txn.originalAmountMinor) }
            val primarySum = matched.fold(0L) { acc, txn ->
                Math.addExact(acc, primaryMinorOf(txn, primaryCurrency, converter))
            }
            return "当前共记录 ${matched.size} 笔${askedCurrency.displayNameZh}支出，" +
                "原币合计 ${MoneyAmount(originalSum, askedCurrency).toDisplayString()}，" +
                "按入账快照折合 ${MoneyAmount(primarySum, primaryCurrency).toDisplayString()}。"
        }

        // 2. Largest single expense inquiry
        if (listOf("最大", "最高", "最贵", "大额", "单笔最多").any { normalized.contains(it) }) {
            val largest = expenses.maxByOrNull { primaryMinorOf(it, primaryCurrency, converter) }
                ?: return "当前统计周期内还没有支出记录哦。"
            val primaryMoney = MoneyAmount(primaryMinorOf(largest, primaryCurrency, converter), primaryCurrency)
            val originalHint = if (largest.originalCurrency != primaryCurrency) {
                "（原币 ${largest.originalAmount.toDisplayString()}）"
            } else {
                ""
            }
            return "最大的一笔支出是在「${largest.merchant}」，折合 ${primaryMoney.toDisplayString()}$originalHint。"
        }

        // 3. Specific category inquiry (checked before broad income keywords so e.g. "工资有多少" or
        //    "奖金收入有多少" resolves to that specific income category instead of aggregate income)
        val askedCategory = matchCategory(normalized)
        if (askedCategory != null) {
            if (askedCategory.isIncomeCategory) {
                val matched = incomes.filter { txn ->
                    txn.category == askedCategory ||
                        (askedCategory == TransactionCategory.OTHER_INCOME && txn.category == TransactionCategory.INCOME)
                }
                val totalIncome = incomes.fold(0L) { acc, txn ->
                    Math.addExact(acc, primaryMinorOf(txn, primaryCurrency, converter))
                }
                val categorySum = matched.fold(0L) { acc, txn ->
                    Math.addExact(acc, primaryMinorOf(txn, primaryCurrency, converter))
                }
                val percent = if (totalIncome > 0L) {
                    BigDecimal.valueOf(categorySum)
                        .multiply(ONE_HUNDRED)
                        .divide(BigDecimal.valueOf(totalIncome), 1, RoundingMode.HALF_UP)
                        .toPlainString()
                } else {
                    "0.0"
                }
                return "${askedCategory.displayNameZh}共收入 ${matched.size} 笔，" +
                    "合计 ${MoneyAmount(categorySum, primaryCurrency).toDisplayString()}（占总收入 $percent%）。"
            }
            val matched = expenses.filter { it.category == askedCategory }
            val totalExpense = expenses.fold(0L) { acc, txn ->
                Math.addExact(acc, primaryMinorOf(txn, primaryCurrency, converter))
            }
            val categorySum = matched.fold(0L) { acc, txn ->
                Math.addExact(acc, primaryMinorOf(txn, primaryCurrency, converter))
            }
            val percent = if (totalExpense > 0L) {
                BigDecimal.valueOf(categorySum)
                    .multiply(ONE_HUNDRED)
                    .divide(BigDecimal.valueOf(totalExpense), 1, RoundingMode.HALF_UP)
                    .toPlainString()
            } else {
                "0.0"
            }
            return "${askedCategory.displayNameZh}共支出 ${matched.size} 笔，" +
                "合计 ${MoneyAmount(categorySum, primaryCurrency).toDisplayString()}（占总支出 $percent%）。"
        }

        // 4. Broad aggregate income inquiry
        if (listOf("收入", "赚", "进账").any { normalized.contains(it) }) {
            val incomeSum = incomes.fold(0L) { acc, txn ->
                Math.addExact(acc, primaryMinorOf(txn, primaryCurrency, converter))
            }
            return "当前共记录 ${incomes.size} 笔收入，合计 ${MoneyAmount(incomeSum, primaryCurrency).toDisplayString()}。"
        }

        // 5. General total summary
        val totalExpense = expenses.fold(0L) { acc, txn ->
            Math.addExact(acc, primaryMinorOf(txn, primaryCurrency, converter))
        }
        val totalIncome = incomes.fold(0L) { acc, txn ->
            Math.addExact(acc, primaryMinorOf(txn, primaryCurrency, converter))
        }
        val topCategory = expenses
            .groupBy { it.category }
            .mapValues { (_, list) ->
                list.fold(0L) { acc, txn -> Math.addExact(acc, primaryMinorOf(txn, primaryCurrency, converter)) }
            }
            .maxByOrNull { it.value }

        val topHint = topCategory?.let { (cat, amount) ->
            "，最大分类是${cat.displayNameZh}（${MoneyAmount(amount, primaryCurrency).toDisplayString()}）"
        }.orEmpty()

        return "当前总支出 ${MoneyAmount(totalExpense, primaryCurrency).toDisplayString()}，" +
            "总收入 ${MoneyAmount(totalIncome, primaryCurrency).toDisplayString()}$topHint。"
    }

    private fun primaryMinorOf(
        txn: Transaction,
        targetPrimary: CurrencyCode,
        converter: CurrencyConverter?,
    ): Long {
        if (txn.primaryCurrency == targetPrimary) return txn.primaryAmountMinor
        return converter?.convert(txn.originalAmount, targetPrimary)?.primaryAmount?.minorUnits
            ?: txn.primaryAmountMinor
    }

    private fun buildLargeExpenseAlerts(
        expenses: List<Transaction>,
        totalExpenseMinor: Long,
        primaryCurrency: CurrencyCode,
        converter: CurrencyConverter?,
    ): List<LargeExpenseAlert> {
        if (expenses.size < 2 || totalExpenseMinor <= 0L) return emptyList()
        val average = BigDecimal.valueOf(totalExpenseMinor)
            .divide(BigDecimal.valueOf(expenses.size.toLong()), 2, RoundingMode.HALF_UP)
        val threshold = average.multiply(TWO)

        return expenses
            .map { txn -> txn to primaryMinorOf(txn, primaryCurrency, converter) }
            .filter { (_, amountMinor) -> BigDecimal.valueOf(amountMinor) >= threshold }
            .sortedByDescending { (_, amountMinor) -> amountMinor }
            .take(MAX_LARGE_ALERTS)
            .map { (txn, amountMinor) ->
                LargeExpenseAlert(
                    transactionId = txn.id,
                    merchant = txn.merchant,
                    primaryAmountMinor = amountMinor,
                    reason = "高于本月单笔均值的 2 倍",
                )
            }
    }

    private fun buildWarmSummary(
        totalExpenseMinor: Long,
        primaryCurrency: CurrencyCode,
        comparison: MonthComparison,
        topBreakdown: CategoryBreakdown?,
    ): String {
        if (totalExpenseMinor == 0L) {
            return "本月还没有支出记录，小三花安静守着小金库中~"
        }
        val totalText = MoneyAmount(totalExpenseMinor, primaryCurrency).toDisplayString()
        val topText = topBreakdown?.let {
            "，${it.category.displayNameZh}占比 ${it.sharePercentDecimal}%"
        }.orEmpty()
        val deltaPercent = comparison.deltaPercentDecimal
        val trendText = when {
            deltaPercent == null -> ""
            comparison.deltaMinor > 0L -> "，较上月增加 $deltaPercent%"
            comparison.deltaMinor < 0L -> "，较上月节省 ${deltaPercent.removePrefix("-")}%"
            else -> "，与上月基本持平"
        }
        return "本月累计支出 $totalText$topText$trendText。每一笔都帮你稳稳记好啦！"
    }

    private fun buildSavingSuggestions(
        topBreakdown: CategoryBreakdown?,
        foreignSpends: List<ForeignCurrencySpend>,
        largeAlerts: List<LargeExpenseAlert>,
        comparison: MonthComparison,
    ): List<String> = buildList {
        topBreakdown?.let {
            add("本月「${it.category.displayNameZh}」支出占比最高（${it.sharePercentDecimal}%），下月可先为它设置一个小目标预算。")
        }
        if (foreignSpends.isNotEmpty()) {
            val codes = foreignSpends.joinToString("、") { it.currency.displayNameZh }
            add("本月涉及 $codes 外币消费，建议复核高频订阅与跨境手续费。")
        }
        if (largeAlerts.isNotEmpty()) {
            add("有 ${largeAlerts.size} 笔显著高于均值的大额支出，可将非刚需大额消费延后 24 小时再决定。")
        }
        if (comparison.deltaMinor > 0L && comparison.deltaPercentDecimal != null) {
            add("支出环比上升 ${comparison.deltaPercentDecimal}%，试着每周留一天「无外卖/无冲动购物日」。")
        }
        if (isEmpty()) {
            add("目前消费节奏很健康，保持现在的记账习惯就好！")
        }
    }

    private fun matchCurrency(normalizedQuestion: String): CurrencyCode? = when {
        listOf("港币", "港元", "hkd", "hk$").any { normalizedQuestion.contains(it) } -> CurrencyCode.HKD
        listOf("美元", "美金", "usd", "us$").any { normalizedQuestion.contains(it) } -> CurrencyCode.USD
        listOf("日元", "日圆", "jpy", "jp¥").any { normalizedQuestion.contains(it) } -> CurrencyCode.JPY
        listOf("欧元", "eur", "€").any { normalizedQuestion.contains(it) } -> CurrencyCode.EUR
        listOf("人民币", "cny", "rmb").any { normalizedQuestion.contains(it) } -> CurrencyCode.CNY
        else -> null
    }

    private fun matchCategory(normalizedQuestion: String): TransactionCategory? {
        MATCHABLE_CATEGORIES.firstOrNull {
            normalizedQuestion.contains(it.displayNameZh) || normalizedQuestion.contains(it.name.lowercase(Locale.ROOT))
        }?.let { return it }

        return when {
            listOf("咖啡", "奶茶", "外卖", "吃饭", "饭钱").any { normalizedQuestion.contains(it) } -> TransactionCategory.FOOD
            listOf("打车", "地铁", "交通", "出行", "机票").any { normalizedQuestion.contains(it) } -> TransactionCategory.TRANSPORT
            listOf("超市", "买菜", "生活").any { normalizedQuestion.contains(it) } -> TransactionCategory.DAILY
            listOf("订阅", "游戏", "电影").any { normalizedQuestion.contains(it) } -> TransactionCategory.ENTERTAINMENT
            else -> null
        }
    }

    companion object {
        private val MATCHABLE_CATEGORIES: List<TransactionCategory> =
            (TransactionCategory.expenseCategories + TransactionCategory.incomeCategories)
                .sortedWith(
                    compareByDescending<TransactionCategory> { it.displayNameZh.length }
                        .thenByDescending { it.name.length },
                )
        private val ONE_HUNDRED = BigDecimal("100")
        private val TWO = BigDecimal("2")
        private const val MAX_TOP_MERCHANTS = 5
        private const val MAX_LARGE_ALERTS = 3
    }
}
