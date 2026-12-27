package com.calicoledger.app.ui.ledger

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.calicoledger.app.data.CaptureIngestionManager
import com.calicoledger.app.data.ManualAccountOptions
import com.calicoledger.app.data.PendingCapturePreview
import com.calicoledger.app.data.SimulationScenario
import com.calicoledger.app.data.UserPreferences
import com.calicoledger.app.data.UserPreferencesRepository
import com.calicoledger.app.ui.components.CalicoToastManager
import com.calicoledger.core.database.entity.CaptureLogEntity
import com.calicoledger.core.database.entity.CaptureLogStatus
import com.calicoledger.core.database.repository.LedgerRepository
import com.calicoledger.core.model.CaptureSource
import com.calicoledger.core.model.CurrencyCode
import com.calicoledger.core.model.CurrencyConverter
import com.calicoledger.core.model.MoneyAmount
import com.calicoledger.core.model.Transaction
import com.calicoledger.core.model.TransactionCategory
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.YearMonth
import java.util.UUID
import javax.inject.Inject

private data class LocalModalState(
    val selectedMonth: YearMonth = YearMonth.now(),
    val selectedFilter: LedgerFilter = LedgerFilter.ALL,
    val searchQuery: String = "",
    val isSearchOpen: Boolean = false,
    val searchAllMonths: Boolean = false,
    val selectedDetailTransaction: Transaction? = null,
    val showManualAddSheet: Boolean = false,
    val whisperIndex: Int = 0,
    val isSimulating: Boolean = false,
    val manualPendingPreview: PendingCapturePreview? = null,
)

@HiltViewModel
class LedgerViewModel @Inject constructor(
    private val ledgerRepository: LedgerRepository,
    private val preferencesRepository: UserPreferencesRepository,
    private val ingestionManager: CaptureIngestionManager,
    private val toastManager: CalicoToastManager,
) : ViewModel() {

    private val localState = MutableStateFlow(LocalModalState())
    private var scenarioIndex = 0

    val uiState: StateFlow<LedgerUiState> = combine(
        ledgerRepository.observeConfirmedTransactions(),
        ledgerRepository.observePendingTransactions(),
        ledgerRepository.observeCurrencyRates(),
        preferencesRepository.preferences,
        combine(ingestionManager.latestPendingPreview, localState) { busPreview, local -> busPreview to local },
    ) { confirmed, pending, rates, prefs, previewAndLocal ->
        buildUiState(
            confirmed = confirmed,
            pending = pending,
            converter = CurrencyConverter(rates, pivotCurrency = prefs.primaryCurrency),
            prefs = prefs,
            busPreview = previewAndLocal.first,
            local = previewAndLocal.second,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = LedgerUiState(),
    )

    private fun buildUiState(
        confirmed: List<Transaction>,
        pending: List<Transaction>,
        converter: CurrencyConverter,
        prefs: UserPreferences,
        busPreview: PendingCapturePreview?,
        local: LocalModalState,
    ): LedgerUiState {
        val currentMonth = YearMonth.now()
        val hero = LedgerSummaryCalculator.calculateHeroState(
            confirmedTransactions = confirmed,
            primaryCurrency = prefs.primaryCurrency,
            secondaryCurrency = prefs.secondaryCurrency,
            monthlyBudgetMinor = prefs.monthlyBudgetMinor,
            converter = converter,
            nowEpochMs = System.currentTimeMillis(),
            selectedMonth = local.selectedMonth,
        )
        val filtered = LedgerSummaryCalculator.filterTransactions(
            transactions = confirmed,
            filter = local.selectedFilter,
            primaryCurrency = prefs.primaryCurrency,
            selectedMonth = local.selectedMonth,
            searchQuery = if (local.isSearchOpen) local.searchQuery else "",
            searchAllMonths = local.isSearchOpen && local.searchAllMonths,
        )
        val filteredExpenseTotal = filtered.filter { it.isExpense }.fold(0L) { acc, txn ->
            val value = if (txn.primaryCurrency == prefs.primaryCurrency) {
                txn.primaryAmountMinor
            } else {
                converter.convert(txn.originalAmount, prefs.primaryCurrency)?.primaryAmount?.minorUnits
                    ?: txn.primaryAmountMinor
            }
            Math.addExact(acc, value)
        }

        val activePreview = local.manualPendingPreview ?: busPreview
        val syncedDetail = local.selectedDetailTransaction?.let { selected ->
            confirmed.firstOrNull { it.id == selected.id }
        }
        val availableAccounts = ManualAccountOptions.resolve(
            customAccounts = prefs.customAccounts,
            transactionAccounts = (confirmed + pending).map { it.account },
        )

        return LedgerUiState(
            selectedMonth = local.selectedMonth,
            canGoNextMonth = local.selectedMonth < currentMonth,
            monthLabel = hero.monthLabel,
            primaryCurrency = prefs.primaryCurrency,
            secondaryCurrency = prefs.secondaryCurrency,
            monthlyBudgetMinor = prefs.monthlyBudgetMinor,
            totalExpenseMinor = hero.totalExpenseMinor,
            secondaryTotalDisplay = hero.secondaryTotalDisplay,
            fxHintText = hero.fxHintText,
            budgetLeftMinor = hero.budgetLeftMinor,
            budgetProgress = hero.budgetProgress,
            dailyAvgMinor = hero.dailyAvgMinor,
            selectedFilter = local.selectedFilter,
            searchQuery = local.searchQuery,
            isSearchOpen = local.isSearchOpen,
            searchAllMonths = local.searchAllMonths,
            filteredTransactions = filtered,
            filteredExpenseTotalMinor = filteredExpenseTotal,
            pendingTransactions = pending,
            activePendingPreview = activePreview,
            selectedDetailTransaction = syncedDetail,
            showManualAddSheet = local.showManualAddSheet,
            availableAccounts = availableAccounts,
            currencyConverter = converter,
            whisperIndex = local.whisperIndex,
            isSimulating = local.isSimulating,
        )
    }

    fun selectPreviousMonth() {
        localState.update { it.copy(selectedMonth = it.selectedMonth.minusMonths(1)) }
    }

    fun selectNextMonth() {
        val currentMonth = YearMonth.now()
        localState.update { state ->
            if (state.selectedMonth < currentMonth) {
                state.copy(selectedMonth = state.selectedMonth.plusMonths(1))
            } else {
                state
            }
        }
    }

    fun resetToCurrentMonth() {
        localState.update { it.copy(selectedMonth = YearMonth.now()) }
    }

    fun toggleSearchOpen() {
        localState.update { state ->
            if (state.isSearchOpen) {
                state.copy(isSearchOpen = false, searchQuery = "", searchAllMonths = false)
            } else {
                state.copy(isSearchOpen = true)
            }
        }
    }

    fun updateSearchQuery(query: String) {
        localState.update { it.copy(searchQuery = query) }
    }

    fun toggleSearchAllMonths() {
        localState.update { it.copy(searchAllMonths = !it.searchAllMonths) }
    }

    fun selectFilter(filter: LedgerFilter) {
        localState.update { it.copy(selectedFilter = filter) }
    }

    fun petMascot() {
        localState.update { it.copy(whisperIndex = it.whisperIndex + 1) }
    }

    fun openDetail(transaction: Transaction) {
        localState.update { it.copy(selectedDetailTransaction = transaction) }
    }

    fun closeDetail() {
        localState.update { it.copy(selectedDetailTransaction = null) }
    }

    fun openManualAdd() {
        localState.update { it.copy(showManualAddSheet = true) }
    }

    fun closeManualAdd() {
        localState.update { it.copy(showManualAddSheet = false) }
    }

    fun addCustomAccount(account: String) {
        val cleanAccount = ManualAccountOptions.normalize(account) ?: return
        viewModelScope.launch {
            preferencesRepository.addCustomAccount(cleanAccount)
        }
    }

    fun openPendingTransaction(transaction: Transaction) {
        localState.update {
            it.copy(
                manualPendingPreview = PendingCapturePreview(
                    transaction = transaction,
                    sanitizedText = "已完成本地隐私脱敏（卡号仅保留尾号，余额与手机已移除）",
                    redactionCount = 0,
                    usedFallbackParser = false,
                    isMerged = transaction.mergedSources.size > 1,
                ),
            )
        }
    }

    fun closePendingSheet() {
        ingestionManager.clearPendingPreview()
        localState.update { it.copy(manualPendingPreview = null) }
    }

    fun simulateNextCapture() {
        val scenarios = SimulationScenario.entries
        val scenario = scenarios[scenarioIndex % scenarios.size]
        scenarioIndex++
        simulateCapture(scenario)
    }

    fun simulateCapture(scenario: SimulationScenario) {
        viewModelScope.launch {
            localState.update { it.copy(isSimulating = true) }
            runCatching {
                ingestionManager.simulateCapture(scenario)
            }
            localState.update { it.copy(isSimulating = false) }
        }
    }

    fun scheduleDelayedDebugCapture() {
        ingestionManager.scheduleDelayedDebugCapture(delayMs = 3_000L)
    }

    fun confirmPending(
        transactionId: String,
        merchant: String,
        category: TransactionCategory,
        note: String?,
    ) {
        viewModelScope.launch {
            val cleanMerchant = merchant.trim().takeIf { it.isNotEmpty() }
            if (cleanMerchant != null) {
                ledgerRepository.updateTransactionDetails(
                    id = transactionId,
                    merchant = cleanMerchant,
                    category = category,
                    note = note?.trim()?.takeIf { it.isNotEmpty() },
                )
            } else {
                ledgerRepository.updateTransactionCategoryAndNote(
                    id = transactionId,
                    category = category,
                    note = note?.trim()?.takeIf { it.isNotEmpty() },
                )
            }
            ledgerRepository.confirmTransaction(transactionId)
            ingestionManager.markConfirmed(transactionId)
            val ruleMerchant = cleanMerchant
                ?: uiState.value.pendingTransactions.firstOrNull { it.id == transactionId }?.merchant
            if (!ruleMerchant.isNullOrBlank()) {
                preferencesRepository.setMerchantCategoryRule(ruleMerchant, category)
            }
            ingestionManager.cancelAlerts(transactionId)
            closePendingSheet()
            toastManager.showSuccess("已确认入账")
        }
    }

    fun dismissPending(transaction: Transaction) {
        viewModelScope.launch {
            ledgerRepository.dismissTransaction(
                id = transaction.id,
                log = CaptureLogEntity(
                    id = "log-dismiss-${UUID.randomUUID()}",
                    source = transaction.mergedSources.first().name,
                    sanitizedPreview = "${transaction.merchant} ${transaction.originalAmount.toDisplayString()}",
                    status = CaptureLogStatus.DISMISSED.name,
                    linkedTransactionId = transaction.id,
                    timestampEpochMs = System.currentTimeMillis(),
                ),
            )
            ingestionManager.recordDismissed(transaction)
            ingestionManager.cancelAlerts(transaction.id)
            closePendingSheet()
            toastManager.showInfo("已放过该笔待确认账单")
        }
    }

    fun updateTransactionFull(
        transactionId: String,
        isExpense: Boolean,
        amountText: String,
        originalCurrency: CurrencyCode,
        merchant: String,
        category: TransactionCategory,
        note: String?,
        timestampEpochMs: Long,
    ) {
        viewModelScope.launch {
            val existing = ledgerRepository.getTransactionById(transactionId) ?: return@launch
            val updated = LedgerSummaryCalculator.applyFullEdit(
                existing = existing,
                isExpense = isExpense,
                amountText = amountText,
                originalCurrency = originalCurrency,
                merchant = merchant,
                category = category,
                note = note,
                timestampEpochMs = timestampEpochMs,
                converter = uiState.value.currencyConverter,
            )
            if (updated == null) {
                toastManager.showWarning("请输入有效金额")
                return@launch
            }
            ledgerRepository.saveTransaction(updated)
            if (updated.merchant.isNotBlank()) {
                preferencesRepository.setMerchantCategoryRule(updated.merchant, updated.category)
            }
            closeDetail()
            toastManager.showSuccess("账单已更新")
        }
    }

    fun deleteTransaction(transactionId: String) {
        viewModelScope.launch {
            ledgerRepository.deleteTransaction(transactionId)
            closeDetail()
            toastManager.showInfo("已删除该笔账单")
        }
    }

    fun saveManualTransaction(
        isExpense: Boolean,
        currency: CurrencyCode,
        amountText: String,
        merchant: String,
        category: TransactionCategory,
        account: String,
        note: String?,
        timestampEpochMs: Long = System.currentTimeMillis(),
    ): Boolean {
        val originalMoney = MoneyAmount.parse(amountText, currency) ?: return false
        if (originalMoney.minorUnits <= 0L) return false
        val cleanMerchant = merchant.trim().takeIf { it.isNotEmpty() } ?: return false
        val currentState = uiState.value
        val snapshot = currentState.currencyConverter.convert(originalMoney, currentState.primaryCurrency)
            ?: return false

        val resolvedCategory = TransactionCategory.resolveForDirection(category, isExpense)
        val cleanAccount = ManualAccountOptions.normalize(account)
            ?: ManualAccountOptions.defaultSelectedAccount(currentState.availableAccounts)
        val txn = Transaction(
            id = "manual-${UUID.randomUUID()}",
            originalAmountMinor = snapshot.originalAmount.minorUnits,
            originalCurrency = snapshot.originalAmount.currency,
            fxRateSnapshot = snapshot.fxRateSnapshot,
            primaryAmountMinor = snapshot.primaryAmount.minorUnits,
            primaryCurrency = snapshot.primaryAmount.currency,
            merchant = cleanMerchant,
            category = resolvedCategory,
            account = cleanAccount,
            mergedSources = listOf(CaptureSource.MANUAL),
            timestampEpochMs = timestampEpochMs,
            note = note?.trim()?.takeIf { it.isNotEmpty() },
            isConfirmed = true,
            isExpense = isExpense,
        )
        viewModelScope.launch {
            ledgerRepository.saveTransaction(txn)
            preferencesRepository.setMerchantCategoryRule(cleanMerchant, resolvedCategory)
            closeManualAdd()
            toastManager.showSuccess("已记入账本")
        }
        return true
    }

    fun loadSampleTransactions() {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            ledgerRepository.ensureDefaultRatesSeeded(now)
            val rates = ledgerRepository.getCurrencyRates()
            val prefs = preferencesRepository.current()
            val converter = CurrencyConverter(rates, pivotCurrency = prefs.primaryCurrency)

            fun sample(
                id: String,
                offsetMs: Long,
                amount: Long,
                currency: CurrencyCode,
                merchant: String,
                category: TransactionCategory,
                account: String,
                sources: List<CaptureSource>,
                isExpense: Boolean = true,
                note: String? = null,
            ): Transaction {
                val snap = converter.convert(MoneyAmount(amount, currency), prefs.primaryCurrency)
                    ?: converter.convertWithSnapshot(MoneyAmount(amount, currency), prefs.primaryCurrency, "1")
                return Transaction(
                    id = id,
                    originalAmountMinor = snap.originalAmount.minorUnits,
                    originalCurrency = snap.originalAmount.currency,
                    fxRateSnapshot = snap.fxRateSnapshot,
                    primaryAmountMinor = snap.primaryAmount.minorUnits,
                    primaryCurrency = snap.primaryAmount.currency,
                    merchant = merchant,
                    category = category,
                    account = account,
                    mergedSources = sources,
                    timestampEpochMs = now - offsetMs,
                    note = note,
                    isConfirmed = true,
                    isExpense = isExpense,
                )
            }

            val items = listOf(
                sample(
                    id = "sample-hkd-coffee",
                    offsetMs = 3_600_000L,
                    amount = 6800L,
                    currency = CurrencyCode.HKD,
                    merchant = "翠华茶餐厅 (中环店)",
                    category = TransactionCategory.FOOD,
                    account = "汇丰银行信用卡 ****3319",
                    sources = listOf(CaptureSource.WECHAT_NOTIFICATION, CaptureSource.BANK_SMS),
                    note = "港币午餐自动去重",
                ),
                sample(
                    id = "sample-wx-starbucks",
                    offsetMs = 86_400_000L,
                    amount = 4250L,
                    currency = CurrencyCode.CNY,
                    merchant = "星巴克咖啡 (静安寺店)",
                    category = TransactionCategory.FOOD,
                    account = "微信零钱",
                    sources = listOf(CaptureSource.WECHAT_NOTIFICATION),
                ),
                sample(
                    id = "sample-ali-hema",
                    offsetMs = 2 * 86_400_000L,
                    amount = 15680L,
                    currency = CurrencyCode.CNY,
                    merchant = "盒马鲜生",
                    category = TransactionCategory.DAILY,
                    account = "花呗",
                    sources = listOf(CaptureSource.ALIPAY_NOTIFICATION),
                ),
                sample(
                    id = "sample-usd-netflix",
                    offsetMs = 3 * 86_400_000L,
                    amount = 1299L,
                    currency = CurrencyCode.USD,
                    merchant = "Netflix",
                    category = TransactionCategory.ENTERTAINMENT,
                    account = "招商银行信用卡 ****8842",
                    sources = listOf(CaptureSource.EMAIL_BILL),
                    note = "月度订阅",
                ),
                sample(
                    id = "sample-didi",
                    offsetMs = 4 * 86_400_000L,
                    amount = 3650L,
                    currency = CurrencyCode.CNY,
                    merchant = "滴滴出行",
                    category = TransactionCategory.TRANSPORT,
                    account = "支付宝",
                    sources = listOf(CaptureSource.ALIPAY_NOTIFICATION),
                ),
            )
            ledgerRepository.importTransactions(items)
        }
    }
}
