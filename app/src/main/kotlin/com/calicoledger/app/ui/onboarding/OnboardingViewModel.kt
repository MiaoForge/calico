package com.calicoledger.app.ui.onboarding

import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.calicoledger.app.data.UserPreferences
import com.calicoledger.app.data.UserPreferencesRepository
import com.calicoledger.capture.base.CaptureCapabilitiesProvider
import com.calicoledger.capture.base.CaptureChannelDescriptor
import com.calicoledger.capture.base.CaptureChannelType
import com.calicoledger.core.model.CurrencyCode
import com.calicoledger.core.model.MoneyAmount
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

            preferencesRepository.setOnboardingCompleted(true)
            _uiState.update { it.copy(isFinishing = false, stepIndex = 0) }
        }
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
