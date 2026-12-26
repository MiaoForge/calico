package com.calicoledger.app.ui.insights

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.calicoledger.app.data.UserPreferencesRepository
import com.calicoledger.app.ui.components.CalicoToastManager
import com.calicoledger.core.ai.AiInsightsEngine
import com.calicoledger.core.ai.LocalInsightsCalculator
import com.calicoledger.core.database.entity.toInsightEntity
import com.calicoledger.core.database.entity.toMonthlyReportOrNull
import com.calicoledger.core.database.repository.LedgerRepository
import com.calicoledger.core.model.CurrencyCode
import com.calicoledger.core.model.CurrencyConverter
import com.calicoledger.core.model.MonthlyReport
import com.calicoledger.core.model.Transaction
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import javax.inject.Inject

data class MonthlyTrendPoint(
    val label: String,
    val expenseMinor: Long,
)

data class AiNotesUiState(
    val selectedMonth: YearMonth = YearMonth.now(),
    val canGoNextMonth: Boolean = false,
    val monthKey: String = "",
    val primaryCurrency: CurrencyCode = CurrencyCode.CNY,
    val secondaryCurrency: CurrencyCode = CurrencyCode.HKD,
    val report: MonthlyReport? = null,
    val secondaryTotalDisplay: String = "",
    val totalIncomeMinor: Long = 0L,
    val trendPoints: List<MonthlyTrendPoint> = emptyList(),
    val usedAiForReport: Boolean = false,
    val isRefreshing: Boolean = false,
    val questionInput: String = "",
    val latestAnswer: String? = null,
    val latestAnswerUsedAi: Boolean = false,
    val isAnswering: Boolean = false,
    val showMonthlyReport: Boolean = false,
)

object MonthlyTrendCalculator {
    fun buildLastSixMonths(
        confirmedTransactions: List<Transaction>,
        currentMonth: YearMonth,
        primaryCurrency: CurrencyCode,
        converter: CurrencyConverter,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): List<MonthlyTrendPoint> {
        val expenses = confirmedTransactions.filter { it.isExpense }
        return (5 downTo 0).map { offset ->
            val targetMonth = currentMonth.minusMonths(offset.toLong())
            val sumMinor = expenses
                .filter { YearMonth.from(Instant.ofEpochMilli(it.timestampEpochMs).atZone(zoneId)) == targetMonth }
                .fold(0L) { acc, txn ->
                    val amount = if (txn.primaryCurrency == primaryCurrency) {
                        txn.primaryAmountMinor
                    } else {
                        converter.convert(txn.originalAmount, primaryCurrency)?.primaryAmount?.minorUnits
                            ?: txn.primaryAmountMinor
                    }
                    Math.addExact(acc, amount)
                }
            MonthlyTrendPoint(
                label = "${targetMonth.monthValue}月",
                expenseMinor = sumMinor,
            )
        }
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class AiInsightsViewModel @Inject constructor(
    private val ledgerRepository: LedgerRepository,
    private val preferencesRepository: UserPreferencesRepository,
    private val aiInsightsEngine: AiInsightsEngine,
    private val localCalculator: LocalInsightsCalculator,
    private val toastManager: CalicoToastManager,
) : ViewModel() {

    private val zone: ZoneId = ZoneId.systemDefault()
    private val selectedMonthFlow = MutableStateFlow(YearMonth.now(zone))

    private val _uiState = MutableStateFlow(AiNotesUiState(selectedMonth = selectedMonthFlow.value))
    val uiState: StateFlow<AiNotesUiState> = _uiState.asStateFlow()

    private var cachedCurrentTxns: List<Transaction> = emptyList()
    private var cachedPreviousTxns: List<Transaction> = emptyList()
    private var cachedConverter: CurrencyConverter = CurrencyConverter(emptyList())

    init {
        viewModelScope.launch {
            selectedMonthFlow.flatMapLatest { selectedMonth ->
                val prevMonth = selectedMonth.minusMonths(1)
                val monthKey = selectedMonth.toString()

                combine(
                    ledgerRepository.observeConfirmedTransactions(),
                    ledgerRepository.observeCurrencyRates(),
                    preferencesRepository.preferences,
                    ledgerRepository.observeAiInsight(monthKey),
                ) { confirmed, rates, prefs, cachedInsight ->
                    val currentMonth = YearMonth.now(zone)
                    val converter = CurrencyConverter(rates, pivotCurrency = prefs.primaryCurrency)
                    val currentTxns = confirmed.filter {
                        YearMonth.from(Instant.ofEpochMilli(it.timestampEpochMs).atZone(zone)) == selectedMonth
                    }
                    val prevTxns = confirmed.filter {
                        YearMonth.from(Instant.ofEpochMilli(it.timestampEpochMs).atZone(zone)) == prevMonth
                    }
                    cachedCurrentTxns = currentTxns
                    cachedPreviousTxns = prevTxns
                    cachedConverter = converter

                    val localSummary = localCalculator.calculateMonthlySummary(
                        monthKey = monthKey,
                        currentMonthTxns = currentTxns,
                        previousMonthTxns = prevTxns,
                        primaryCurrency = prefs.primaryCurrency,
                        secondaryCurrency = prefs.secondaryCurrency,
                        converter = converter,
                        generatedAtEpochMs = System.currentTimeMillis(),
                    )
                    val cachedReport = runCatching { cachedInsight?.toMonthlyReportOrNull() }.getOrNull()
                    val reportToDisplay = if (
                        cachedReport != null &&
                        cachedReport.primaryCurrency == prefs.primaryCurrency &&
                        cachedReport.comparison.currentMonthMinor == localSummary.totalExpenseMinor
                    ) {
                        cachedReport
                    } else {
                        localSummary.report
                    }

                    val secondaryDisplay = localSummary.secondaryTotalExpense
                        ?.let { "≈ ${it.toDisplayString()}" }
                        ?: ""

                    val trend = MonthlyTrendCalculator.buildLastSixMonths(
                        confirmedTransactions = confirmed,
                        currentMonth = selectedMonth,
                        primaryCurrency = prefs.primaryCurrency,
                        converter = converter,
                        zoneId = zone,
                    )

                    _uiState.update { state ->
                        state.copy(
                            selectedMonth = selectedMonth,
                            canGoNextMonth = selectedMonth < currentMonth,
                            monthKey = monthKey,
                            primaryCurrency = prefs.primaryCurrency,
                            secondaryCurrency = prefs.secondaryCurrency,
                            report = reportToDisplay,
                            secondaryTotalDisplay = secondaryDisplay,
                            totalIncomeMinor = localSummary.totalIncomeMinor,
                            trendPoints = trend,
                        )
                    }
                }
            }.collect { }
        }
    }

    fun selectPreviousMonth() {
        selectedMonthFlow.update { it.minusMonths(1) }
        _uiState.update { it.copy(latestAnswer = null, usedAiForReport = false) }
    }

    fun selectNextMonth() {
        val currentMonth = YearMonth.now(zone)
        if (selectedMonthFlow.value < currentMonth) {
            selectedMonthFlow.update { it.plusMonths(1) }
            _uiState.update { it.copy(latestAnswer = null, usedAiForReport = false) }
        }
    }

    fun resetToCurrentMonth() {
        val currentMonth = YearMonth.now(zone)
        if (selectedMonthFlow.value != currentMonth) {
            selectedMonthFlow.value = currentMonth
            _uiState.update { it.copy(latestAnswer = null, usedAiForReport = false) }
        }
    }

    fun updateQuestionInput(text: String) {
        _uiState.update { it.copy(questionInput = text) }
    }

    fun openMonthlyReport() {
        _uiState.update { it.copy(showMonthlyReport = true) }
    }

    fun closeMonthlyReport() {
        _uiState.update { it.copy(showMonthlyReport = false) }
    }

    fun refreshMonthlyInsight() {
        viewModelScope.launch {
            _uiState.update { it.copy(isRefreshing = true) }
            val prefs = preferencesRepository.current()
            val monthKey = selectedMonthFlow.value.toString()
            val now = System.currentTimeMillis()
            val result = aiInsightsEngine.generateMonthlyInsight(
                monthKey = monthKey,
                currentMonthTxns = cachedCurrentTxns,
                previousMonthTxns = cachedPreviousTxns,
                primaryCurrency = prefs.primaryCurrency,
                secondaryCurrency = prefs.secondaryCurrency,
                converter = cachedConverter,
                generatedAtEpochMs = now,
            )
            ledgerRepository.saveAiInsight(result.report.toInsightEntity(updatedAtEpochMs = now))
            _uiState.update {
                it.copy(
                    report = result.report,
                    secondaryTotalDisplay = result.secondaryTotalExpense?.let { m -> "≈ ${m.toDisplayString()}" }.orEmpty(),
                    usedAiForReport = result.usedAi,
                    isRefreshing = false,
                )
            }
            if (result.usedAi) {
                toastManager.showSuccess("AI 月报已更新")
            } else {
                toastManager.showInfo("AI 未开启或连接超时，已使用本地统计更新")
            }
        }
    }

    fun askQuestion(customQuestion: String? = null) {
        val question = (customQuestion ?: _uiState.value.questionInput).trim()
        if (question.isEmpty()) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    questionInput = question,
                    isAnswering = true,
                )
            }
            val prefs = preferencesRepository.current()
            val result = aiInsightsEngine.answerQuestion(
                question = question,
                transactions = cachedCurrentTxns,
                primaryCurrency = prefs.primaryCurrency,
                secondaryCurrency = prefs.secondaryCurrency,
                converter = cachedConverter,
                generatedAtEpochMs = System.currentTimeMillis(),
            )
            _uiState.update {
                it.copy(
                    latestAnswer = result.answer,
                    latestAnswerUsedAi = result.usedAi,
                    isAnswering = false,
                )
            }
            if (prefs.aiConfig.enabled && !result.usedAi) {
                toastManager.showWarning("AI 响应超时，已基于本地账单作答")
            }
        }
    }
}
