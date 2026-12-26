package com.calicoledger.app.ui.onboarding

import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.calicoledger.app.data.UserPreferences
import com.calicoledger.app.data.UserPreferencesRepository
import com.calicoledger.capture.base.CaptureCapabilitiesProvider
import com.calicoledger.capture.base.CaptureChannelDescriptor
import com.calicoledger.capture.base.CaptureChannelType
import com.calicoledger.core.database.repository.LedgerRepository
import com.calicoledger.core.model.CaptureSource
import com.calicoledger.core.model.CurrencyCode
import com.calicoledger.core.model.CurrencyConverter
import com.calicoledger.core.model.MoneyAmount
import com.calicoledger.core.model.Transaction
import com.calicoledger.core.model.TransactionCategory
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class OnboardingUiState(
    val stepIndex: Int = 0,
    val isStoreCompliant: Boolean = true,
    val primaryCurrency: CurrencyCode = CurrencyCode.CNY,
    val secondaryCurrency: CurrencyCode = CurrencyCode.HKD,
    val budgetInput: String = "8000",
    val permissionChannels: List<CaptureChannelDescriptor> = emptyList(),
    val includeSampleData: Boolean = false,
    val showSmsDeniedDialog: Boolean = false,
    val smsDeniedPermanently: Boolean = false,
    val statusMessage: String? = null,
    val isFinishing: Boolean = false,
) {
    val grantedSensitiveChannelCount: Int
        get() = permissionChannels.count { it.isPermissionGranted }
}

@HiltViewModel
class OnboardingViewModel @Inject constructor(
    private val capabilitiesProvider: CaptureCapabilitiesProvider,
    private val preferencesRepository: UserPreferencesRepository,
    private val ledgerRepository: LedgerRepository,
) : ViewModel() {

    private var previousGrants: Map<CaptureChannelType, Boolean> = emptyMap()

    private val _uiState = MutableStateFlow(
        OnboardingUiState(
            isStoreCompliant = capabilitiesProvider.isStoreCompliant,
            permissionChannels = loadPermissionChannels(),
        ),
    )
    val uiState: StateFlow<OnboardingUiState> = _uiState.asStateFlow()

    init {
        previousGrants = _uiState.value.permissionChannels.associate { it.type to it.isPermissionGranted }
        viewModelScope.launch {
            val prefs = preferencesRepository.current()
            val budgetText = MoneyAmount(prefs.monthlyBudgetMinor, prefs.primaryCurrency)
                .toBigDecimal()
                .stripTrailingZeros()
                .toPlainString()
            _uiState.update {
                it.copy(
                    primaryCurrency = prefs.primaryCurrency,
                    secondaryCurrency = prefs.secondaryCurrency,
                    budgetInput = budgetText,
                )
            }
        }
    }

    private fun loadPermissionChannels(): List<CaptureChannelDescriptor> =
        capabilitiesProvider.getChannelDescriptors()
            .filter { it.isAvailableInFlavor && it.type in SENSITIVE_CHANNEL_TYPES }

    fun refreshPermissions() {
        val updated = loadPermissionChannels()
        val newlyGranted = updated.filter { it.isPermissionGranted && previousGrants[it.type] == false }
        previousGrants = updated.associate { it.type to it.isPermissionGranted }

        if (newlyGranted.isNotEmpty()) {
            viewModelScope.launch {
                newlyGranted.forEach { descriptor ->
                    preferencesRepository.setChannelEnabled(descriptor.type, true)
                }
            }
            val names = newlyGranted.joinToString("、") { it.displayNameZh }
            _uiState.update {
                it.copy(
                    permissionChannels = updated,
                    statusMessage = "${names}已授权并自动启用！",
                )
            }
        } else {
            _uiState.update { it.copy(permissionChannels = updated) }
        }
    }

    fun onSmsPermissionResult(granted: Boolean, permanentlyDenied: Boolean) {
        if (granted) {
            viewModelScope.launch {
                preferencesRepository.setChannelEnabled(CaptureChannelType.BANK_SMS, true)
            }
            val updated = loadPermissionChannels()
            previousGrants = updated.associate { it.type to it.isPermissionGranted }
            _uiState.update {
                it.copy(
                    permissionChannels = updated,
                    showSmsDeniedDialog = false,
                    statusMessage = "银行动账短信已授权并自动启用！",
                )
            }
        } else {
            refreshPermissions()
            _uiState.update {
                it.copy(
                    showSmsDeniedDialog = true,
                    smsDeniedPermanently = permanentlyDenied,
                )
            }
        }
    }

    fun dismissSmsDeniedDialog() {
        _uiState.update { it.copy(showSmsDeniedDialog = false) }
    }

    fun dismissStatus() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    fun setPrimaryCurrency(currency: CurrencyCode) {
        _uiState.update { it.copy(primaryCurrency = currency) }
    }

    fun setSecondaryCurrency(currency: CurrencyCode) {
        _uiState.update { it.copy(secondaryCurrency = currency) }
    }

    fun setBudgetInput(value: String) {
        _uiState.update { it.copy(budgetInput = value) }
    }

    fun setIncludeSampleData(include: Boolean) {
        _uiState.update { it.copy(includeSampleData = include) }
    }

    fun nextStep() {
        _uiState.update { it.copy(stepIndex = (it.stepIndex + 1).coerceAtMost(LAST_STEP)) }
    }

    fun previousStep() {
        _uiState.update { it.copy(stepIndex = (it.stepIndex - 1).coerceAtLeast(0)) }
    }

    fun createSettingsIntent(type: CaptureChannelType): Intent? =
        capabilitiesProvider.createPermissionSettingsIntent(type)

    fun createFallbackSettingsIntent(type: CaptureChannelType): Intent? =
        capabilitiesProvider.createFallbackPermissionSettingsIntent(type)

    fun createAppDetailsSettingsIntent(): Intent =
        capabilitiesProvider.createAppDetailsSettingsIntent()

    fun skipOnboarding() {
        viewModelScope.launch {
            preferencesRepository.setOnboardingCompleted(true)
        }
    }

    fun completeOnboarding() {
        val state = _uiState.value
        if (state.isFinishing) return
        _uiState.update { it.copy(isFinishing = true) }

        viewModelScope.launch {
            preferencesRepository.setPrimaryCurrency(state.primaryCurrency)
            preferencesRepository.setSecondaryCurrency(state.secondaryCurrency)
            val parsedBudget = MoneyAmount.parse(state.budgetInput, state.primaryCurrency)
                ?.takeIf { it.minorUnits > 0L }
                ?.minorUnits
                ?: UserPreferences.DEFAULT_MONTHLY_BUDGET_MINOR
            preferencesRepository.setMonthlyBudgetMinor(parsedBudget)

            // Sync currently granted sensitive channels into enabledChannels.
            state.permissionChannels.filter { it.isPermissionGranted }.forEach { descriptor ->
                preferencesRepository.setChannelEnabled(descriptor.type, true)
            }

            if (state.includeSampleData) {
                seedSampleTransactions(state.primaryCurrency)
            }

            preferencesRepository.setOnboardingCompleted(true)
            _uiState.update { it.copy(isFinishing = false, stepIndex = 0) }
        }
    }

    private suspend fun seedSampleTransactions(primaryCurrency: CurrencyCode) {
        val now = System.currentTimeMillis()
        ledgerRepository.ensureDefaultRatesSeeded(now)
        val converter = CurrencyConverter(
            rates = ledgerRepository.getCurrencyRates(),
            pivotCurrency = primaryCurrency,
        )

        fun sample(
            id: String,
            offsetMs: Long,
            amountMinor: Long,
            currency: CurrencyCode,
            merchant: String,
            category: TransactionCategory,
            account: String,
            sources: List<CaptureSource>,
            note: String? = null,
        ): Transaction {
            val snap = converter.convert(MoneyAmount(amountMinor, currency), primaryCurrency)
                ?: converter.convertWithSnapshot(MoneyAmount(amountMinor, currency), primaryCurrency, "1")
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
                isExpense = true,
            )
        }

        ledgerRepository.importTransactions(
            listOf(
                sample(
                    id = "sample-hkd-coffee",
                    offsetMs = 3_600_000L,
                    amountMinor = 6800L,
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
                    amountMinor = 4250L,
                    currency = CurrencyCode.CNY,
                    merchant = "星巴克咖啡 (静安寺店)",
                    category = TransactionCategory.FOOD,
                    account = "微信零钱",
                    sources = listOf(CaptureSource.WECHAT_NOTIFICATION),
                ),
                sample(
                    id = "sample-ali-hema",
                    offsetMs = 2 * 86_400_000L,
                    amountMinor = 15680L,
                    currency = CurrencyCode.CNY,
                    merchant = "盒马鲜生",
                    category = TransactionCategory.DAILY,
                    account = "花呗",
                    sources = listOf(CaptureSource.ALIPAY_NOTIFICATION),
                ),
                sample(
                    id = "sample-usd-netflix",
                    offsetMs = 3 * 86_400_000L,
                    amountMinor = 1299L,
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
                    amountMinor = 3650L,
                    currency = CurrencyCode.CNY,
                    merchant = "滴滴出行",
                    category = TransactionCategory.TRANSPORT,
                    account = "支付宝",
                    sources = listOf(CaptureSource.ALIPAY_NOTIFICATION),
                ),
            ),
        )
    }

    companion object {
        const val LAST_STEP = 3
        private val SENSITIVE_CHANNEL_TYPES = setOf(
            CaptureChannelType.NOTIFICATION,
            CaptureChannelType.ACCESSIBILITY,
            CaptureChannelType.BANK_SMS,
        )
    }
}
