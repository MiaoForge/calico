package com.calicoledger.app.ui.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.calicoledger.app.BuildConfig
import com.calicoledger.app.alert.CaptureAlertNotificationManager
import com.calicoledger.app.alert.FloatingConfirmPresenter
import com.calicoledger.app.data.CaptureIngestionManager
import com.calicoledger.app.data.CsvImportHelper
import com.calicoledger.app.update.AppUpdateManager
import com.calicoledger.app.update.UpdateCandidate
import com.calicoledger.app.update.UpdateCheckResult
import com.calicoledger.app.update.UpdateDownloadState
import com.calicoledger.app.data.SecretStore
import com.calicoledger.app.data.ThemeMode
import com.calicoledger.app.data.UserPreferences
import com.calicoledger.app.data.UserPreferencesRepository
import com.calicoledger.app.ui.components.CalicoToastManager
import com.calicoledger.app.work.FxRateSyncWorker
import com.calicoledger.capture.base.CaptureCapabilitiesProvider
import com.calicoledger.capture.base.CaptureDiagRecorder
import com.calicoledger.core.ai.AiConnectionTestResult
import com.calicoledger.core.ai.AiEndpointConfig
import com.calicoledger.core.ai.OpenAiClientFactory
import com.calicoledger.core.ai.isLocalEndpoint
import com.calicoledger.core.database.csv.DualCurrencyCsvCodec
import com.calicoledger.core.database.repository.LedgerRepository
import com.calicoledger.core.model.CurrencyCode
import com.calicoledger.core.model.CurrencyRate
import com.calicoledger.core.model.MoneyAmount
import com.calicoledger.core.model.TransactionCategory
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SettingsUiState(
    val isStoreCompliant: Boolean = true,
    val primaryCurrency: CurrencyCode = CurrencyCode.CNY,
    val secondaryCurrency: CurrencyCode = CurrencyCode.HKD,
    val monthlyBudgetMinor: Long = UserPreferences.DEFAULT_MONTHLY_BUDGET_MINOR,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val currencyRates: List<CurrencyRate> = emptyList(),
    val aiEnabled: Boolean = false,
    val aiBaseUrlInput: String = UserPreferences.DEFAULT_AI_BASE_URL,
    val aiModelInput: String = UserPreferences.DEFAULT_AI_MODEL,
    val apiKeyInput: String = "",
    val hasStoredApiKey: Boolean = false,
    val discoveredModels: List<String> = emptyList(),
    val isTestingConnection: Boolean = false,
    val connectionTestMessage: String? = null,
    val connectionTestSuccess: Boolean? = null,
    val transactionCount: Int = 0,
    val captureBannerAlertEnabled: Boolean = true,
    val floatingConfirmEnabled: Boolean = true,
    val isNotificationAlertPermitted: Boolean = false,
    val isFloatingOverlaySupported: Boolean = false,
    val isFloatingOverlayGranted: Boolean = false,
    val isSelfUpdateSupported: Boolean = false,
    val includeRcUpdates: Boolean = false,
    val isCheckingUpdate: Boolean = false,
    val updateCheckMessage: String? = null,
    val updateCandidate: UpdateCandidate? = null,
    val updateDownloadState: UpdateDownloadState = UpdateDownloadState.Idle,
    val canInstallUnknownApps: Boolean = false,
    val diagLoggingEnabled: Boolean = true,
    val diagLogCount: Int = 0,
    val diagLogPreviewLines: List<String> = emptyList(),
    val merchantCategoryRules: Map<String, TransactionCategory> = emptyMap(),
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val preferencesRepository: UserPreferencesRepository,
    private val ledgerRepository: LedgerRepository,
    private val secretStore: SecretStore,
    private val capabilitiesProvider: CaptureCapabilitiesProvider,
    private val openAiClientFactory: OpenAiClientFactory,
    private val dualCurrencyCsvCodec: DualCurrencyCsvCodec,
    private val csvImportHelper: CsvImportHelper,
    private val alertNotificationManager: CaptureAlertNotificationManager,
    private val floatingConfirmPresenter: FloatingConfirmPresenter,
    private val appUpdateManager: AppUpdateManager,
    private val diagRecorder: CaptureDiagRecorder,
    private val ingestionManager: CaptureIngestionManager,
    private val toastManager: CalicoToastManager,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        SettingsUiState(
            isStoreCompliant = capabilitiesProvider.isStoreCompliant,
            isNotificationAlertPermitted = alertNotificationManager.areNotificationsPermitted(),
            isFloatingOverlaySupported = floatingConfirmPresenter.isFeatureSupported,
            isFloatingOverlayGranted = floatingConfirmPresenter.canDrawOverlay(),
            isSelfUpdateSupported = appUpdateManager.isSelfUpdateSupported,
            canInstallUnknownApps = appUpdateManager.canRequestPackageInstalls(),
            diagLoggingEnabled = diagRecorder.isEnabled(),
        ),
    )
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            val hasKey = secretStore.hasApiKey()
            _uiState.update { it.copy(hasStoredApiKey = hasKey) }
        }
        viewModelScope.launch {
            preferencesRepository.preferences.collect { prefs ->
                _uiState.update { state ->
                    state.copy(
                        primaryCurrency = prefs.primaryCurrency,
                        secondaryCurrency = prefs.secondaryCurrency,
                        monthlyBudgetMinor = prefs.monthlyBudgetMinor,
                        themeMode = prefs.themeMode,
                        aiEnabled = prefs.aiConfig.enabled,
                        aiBaseUrlInput = prefs.aiConfig.baseUrl,
                        aiModelInput = prefs.aiConfig.model,
                        captureBannerAlertEnabled = prefs.captureBannerAlertEnabled,
                        floatingConfirmEnabled = prefs.floatingConfirmEnabled,
                        includeRcUpdates = prefs.includeRcUpdates,
                        diagLoggingEnabled = prefs.diagLoggingEnabled,
                        merchantCategoryRules = prefs.merchantCategoryRules,
                    )
                }
            }
        }
        viewModelScope.launch {
            ledgerRepository.observeCurrencyRates().collect { rates ->
                _uiState.update { it.copy(currencyRates = rates) }
            }
        }
        viewModelScope.launch {
            ledgerRepository.observeAllTransactions().collect { txns ->
                _uiState.update { it.copy(transactionCount = txns.size) }
            }
        }
    }

    fun setPrimaryCurrency(currency: CurrencyCode) {
        viewModelScope.launch {
            preferencesRepository.setPrimaryCurrency(currency)
            toastManager.showSuccess("主币种已切换为 ${currency.code}（历史交易金额快照保持不变）")
        }
    }

    fun setSecondaryCurrency(currency: CurrencyCode) {
        viewModelScope.launch {
            preferencesRepository.setSecondaryCurrency(currency)
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch {
            preferencesRepository.setThemeMode(mode)
        }
    }

    fun updateBudget(inputText: String) {
        val parsed = MoneyAmount.parse(inputText, _uiState.value.primaryCurrency)
        if (parsed == null || parsed.minorUnits <= 0L) {
            toastManager.showWarning("请输入有效的预算金额")
            return
        }
        viewModelScope.launch {
            preferencesRepository.setMonthlyBudgetMinor(parsed.minorUnits)
            toastManager.showSuccess("月度预算已更新为 ${parsed.toDisplayString()}")
        }
    }

    fun overrideRate(baseCurrency: CurrencyCode, quoteCurrency: CurrencyCode, rateText: String) {
        val validated = CurrencyRate.parsePositiveRate(rateText)
        if (validated == null) {
            toastManager.showWarning("汇率必须是大于 0 的数字")
            return
        }
        viewModelScope.launch {
            ledgerRepository.upsertCurrencyRate(
                CurrencyRate(
                    baseCurrency = baseCurrency,
                    quoteCurrency = quoteCurrency,
                    rateDecimal = validated.stripTrailingZeros().toPlainString(),
                    updatedAtEpochMs = System.currentTimeMillis(),
                    isManualOverride = true,
                ),
            )
            toastManager.showSuccess(
                "已手动锁定参考汇率 1 ${baseCurrency.code} = ${validated.stripTrailingZeros().toPlainString()} ${quoteCurrency.code}",
            )
        }
    }

    fun triggerFxRateRefresh() {
        val request = OneTimeWorkRequestBuilder<FxRateSyncWorker>().build()
        WorkManager.getInstance(context).enqueue(request)
        toastManager.showInfo("已发起参考汇率刷新任务（离线时自动保留本地缓存）")
    }

    fun setAiEnabled(enabled: Boolean) {
        _uiState.update { it.copy(aiEnabled = enabled) }
        saveAiConfigInternal(enabled = enabled)
    }

    fun updateAiBaseUrlInput(url: String) {
        _uiState.update { it.copy(aiBaseUrlInput = url) }
    }

    fun updateAiModelInput(model: String) {
        _uiState.update { it.copy(aiModelInput = model) }
    }

    fun updateApiKeyInput(key: String) {
        _uiState.update { it.copy(apiKeyInput = key) }
    }

    fun saveAiSettings() {
        viewModelScope.launch {
            val state = _uiState.value
            val newKey = state.apiKeyInput.trim()
            if (newKey.isNotEmpty()) {
                secretStore.setApiKey(newKey)
            }
            preferencesRepository.setAiConfig(
                AiEndpointConfig(
                    baseUrl = state.aiBaseUrlInput.trim(),
                    model = state.aiModelInput.trim(),
                    enabled = state.aiEnabled,
                ),
            )
            val hasStored = secretStore.hasApiKey()
            _uiState.update {
                it.copy(
                    apiKeyInput = "",
                    hasStoredApiKey = hasStored,
                )
            }
            toastManager.showSuccess("AI 设置已保存，密钥已加密存储")
        }
    }

    fun clearStoredApiKey() {
        viewModelScope.launch {
            secretStore.setApiKey(null)
            _uiState.update {
                it.copy(
                    apiKeyInput = "",
                    hasStoredApiKey = false,
                )
            }
            toastManager.showInfo("已清除加密存储的 API Key")
        }
    }

    fun testAiConnection() {
        viewModelScope.launch {
            val state = _uiState.value
            val candidateKey = state.apiKeyInput.trim().takeIf { it.isNotEmpty() }
                ?: secretStore.getApiKey()
            val config = AiEndpointConfig(
                baseUrl = state.aiBaseUrlInput.trim(),
                model = state.aiModelInput.trim(),
                enabled = true,
            )

            _uiState.update {
                it.copy(
                    isTestingConnection = true,
                    connectionTestMessage = null,
                    connectionTestSuccess = null,
                )
            }

            when (val result = openAiClientFactory.testConnection(config, candidateKey)) {
                is AiConnectionTestResult.Success -> {
                    val autoSelectedModel = state.aiModelInput.ifBlank { result.models.firstOrNull().orEmpty() }
                    _uiState.update {
                        it.copy(
                            isTestingConnection = false,
                            discoveredModels = result.models,
                            aiModelInput = autoSelectedModel,
                            connectionTestSuccess = true,
                            connectionTestMessage = "连接成功（${result.latencyMs}ms），发现 ${result.models.size} 个模型",
                        )
                    }
                }

                is AiConnectionTestResult.Failure -> {
                    val hint = if (!isLocalEndpoint(config.baseUrl) && candidateKey.isNullOrBlank()) {
                        "（公网地址需要填写 API Key）"
                    } else {
                        ""
                    }
                    _uiState.update {
                        it.copy(
                            isTestingConnection = false,
                            connectionTestSuccess = false,
                            connectionTestMessage = "连接失败：${result.message}$hint",
                        )
                    }
                }
            }
        }
    }

    suspend fun buildExportCsv(): Pair<String, Int> {
        val transactions = ledgerRepository.observeAllTransactions().first()
        return dualCurrencyCsvCodec.export(transactions) to transactions.size
    }

    fun notifyExportDone(count: Int) {
        if (count > 0) {
            toastManager.showSuccess("已导出双币账单 CSV（共 $count 笔）")
        } else {
            toastManager.showInfo("当前暂无账单，已导出空表头 CSV")
        }
    }

    fun notifyExportFailed() {
        toastManager.showError("导出失败，请重试")
    }

    fun notifyImportFailed() {
        toastManager.showError("读取账单文件失败，请重试")
    }

    fun importBillBytes(bytes: ByteArray) {
        viewModelScope.launch {
            val summary = csvImportHelper.importBillBytes(bytes)
            when {
                summary.importedCount == 0 && summary.mergedCount == 0 && summary.duplicateCount > 0 ->
                    toastManager.showInfo(summary.toUserMessage())
                summary.importedCount > 0 || summary.mergedCount > 0 ->
                    toastManager.showSuccess(summary.toUserMessage())
                else ->
                    toastManager.showWarning(summary.toUserMessage())
            }
        }
    }

    fun removeMerchantCategoryRule(normalizedKey: String) {
        viewModelScope.launch {
            preferencesRepository.removeMerchantCategoryRule(normalizedKey)
            toastManager.showInfo("已删除该条分类记忆")
        }
    }

    fun clearMerchantCategoryRules() {
        viewModelScope.launch {
            preferencesRepository.clearMerchantCategoryRules()
            toastManager.showInfo("已清空分类记忆规则")
        }
    }

    fun clearAllLedgerData() {
        viewModelScope.launch {
            ledgerRepository.clearAllLedgerData()
            ingestionManager.clearPendingPreview()
            toastManager.showInfo("已清空所有本地账单")
        }
    }

    fun importCsvText(rawCsv: String) {
        importBillBytes(rawCsv.toByteArray(Charsets.UTF_8))
    }

    fun replayOnboarding() {
        viewModelScope.launch {
            preferencesRepository.setOnboardingCompleted(false)
        }
    }

    fun refreshAlertPermissions() {
        _uiState.update {
            it.copy(
                isNotificationAlertPermitted = alertNotificationManager.areNotificationsPermitted(),
                isFloatingOverlayGranted = floatingConfirmPresenter.canDrawOverlay(),
            )
        }
    }

    fun setCaptureBannerAlertEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setCaptureBannerAlertEnabled(enabled)
        }
    }

    fun setFloatingConfirmEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setFloatingConfirmEnabled(enabled)
        }
    }

    fun onNotificationPermissionResult(granted: Boolean) {
        refreshAlertPermissions()
        if (granted) {
            setCaptureBannerAlertEnabled(true)
        }
    }

    fun createNotificationSettingsIntent(): Intent =
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        }

    fun createOverlaySettingsIntent(): Intent =
        Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${context.packageName}"),
        )

    fun createAppDetailsSettingsIntent(): Intent =
        capabilitiesProvider.createAppDetailsSettingsIntent()

    fun refreshUpdateInstallPermission() {
        _uiState.update { it.copy(canInstallUnknownApps = appUpdateManager.canRequestPackageInstalls()) }
    }

    fun setIncludeRcUpdates(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setIncludeRcUpdates(enabled)
        }
    }

    fun checkForUpdate() {
        if (!appUpdateManager.isSelfUpdateSupported) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isCheckingUpdate = true,
                    updateCheckMessage = null,
                    updateDownloadState = UpdateDownloadState.Idle,
                )
            }
            when (val result = appUpdateManager.checkForUpdate(_uiState.value.includeRcUpdates)) {
                is UpdateCheckResult.UpToDate -> {
                    _uiState.update {
                        it.copy(
                            isCheckingUpdate = false,
                            updateCandidate = null,
                            updateCheckMessage = "已是最新版本（v${result.currentVersion}）",
                        )
                    }
                }

                is UpdateCheckResult.Available -> {
                    _uiState.update {
                        it.copy(
                            isCheckingUpdate = false,
                            updateCandidate = result.candidate,
                            updateCheckMessage = null,
                        )
                    }
                }

                is UpdateCheckResult.Error -> {
                    _uiState.update {
                        it.copy(
                            isCheckingUpdate = false,
                            updateCheckMessage = result.messageZh,
                        )
                    }
                }
            }
        }
    }

    fun downloadUpdate() {
        val currentState = _uiState.value
        val candidate = currentState.updateCandidate ?: return
        if (
            currentState.updateDownloadState is UpdateDownloadState.Downloading ||
            currentState.updateDownloadState is UpdateDownloadState.Verifying
        ) {
            return
        }
        viewModelScope.launch {
            appUpdateManager.downloadAndVerifyApk(candidate).collect { dlState ->
                _uiState.update { it.copy(updateDownloadState = dlState) }
            }
        }
    }

    fun installDownloadedApk(): Boolean {
        val ready = _uiState.value.updateDownloadState as? UpdateDownloadState.ReadyToInstall ?: return false
        refreshUpdateInstallPermission()
        if (!appUpdateManager.canRequestPackageInstalls()) {
            _uiState.update {
                it.copy(updateCheckMessage = "请先允许「安装未知应用」权限后再点击安装")
            }
            return false
        }
        val intent = appUpdateManager.createInstallApkIntent(ready.apkFile) ?: return false
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun createUnknownSourcesSettingsIntent(): Intent? =
        appUpdateManager.createUnknownSourcesSettingsIntent()

    fun refreshDiagLogs() {
        val count = diagRecorder.getLineCount()
        val preview = diagRecorder.readRecentLines(limit = DIAG_PREVIEW_LIMIT)
        _uiState.update {
            it.copy(
                diagLogCount = count,
                diagLogPreviewLines = preview,
            )
        }
    }

    fun setDiagLoggingEnabled(enabled: Boolean) {
        diagRecorder.setEnabled(enabled)
        _uiState.update { it.copy(diagLoggingEnabled = enabled) }
        viewModelScope.launch {
            preferencesRepository.setDiagLoggingEnabled(enabled)
        }
    }

    fun clearDiagLogs() {
        diagRecorder.clear()
        _uiState.update {
            it.copy(
                diagLogCount = 0,
                diagLogPreviewLines = emptyList(),
            )
        }
        toastManager.showInfo("已清空诊断日志")
    }

    fun buildDiagLogExport(): Pair<String, Int> {
        val flavor = if (BuildConfig.IS_STORE_COMPLIANT) "storeCompliant" else "personalFull"
        val headerLines = listOf(
            "app=CalicoLedger",
            "version=${BuildConfig.VERSION_NAME}",
            "versionCode=${BuildConfig.VERSION_CODE}",
            "flavor=$flavor",
            "androidApi=${Build.VERSION.SDK_INT}",
            "device=${Build.MANUFACTURER} ${Build.MODEL}",
        )
        val count = diagRecorder.getLineCount()
        return diagRecorder.buildExportText(headerLines) to count
    }

    fun notifyDiagLogExported(lineCount: Int) {
        toastManager.showSuccess("已导出诊断日志共 $lineCount 条")
    }

    private companion object {
        const val DIAG_PREVIEW_LIMIT = 40
    }

    private fun saveAiConfigInternal(enabled: Boolean) {
        viewModelScope.launch {
            val state = _uiState.value
            preferencesRepository.setAiConfig(
                AiEndpointConfig(
                    baseUrl = state.aiBaseUrlInput.trim(),
                    model = state.aiModelInput.trim(),
                    enabled = enabled,
                ),
            )
        }
    }
}
