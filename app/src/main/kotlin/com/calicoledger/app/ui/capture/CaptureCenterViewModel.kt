package com.calicoledger.app.ui.capture

import android.net.Uri
import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.calicoledger.app.data.CaptureIngestionManager
import com.calicoledger.app.data.CsvImportHelper
import com.calicoledger.app.data.SimulationScenario
import com.calicoledger.app.data.UserPreferencesRepository
import com.calicoledger.capture.base.CaptureCapabilitiesProvider
import com.calicoledger.capture.base.CaptureChannelDescriptor
import com.calicoledger.capture.base.CaptureChannelType
import com.calicoledger.capture.base.EmailBillParser
import com.calicoledger.core.database.entity.CaptureLogEntity
import com.calicoledger.core.database.repository.LedgerRepository
import com.calicoledger.core.model.RedactionRule
import com.calicoledger.core.model.Transaction
import com.calicoledger.core.pipeline.PiiSanitizer
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class CaptureCenterUiState(
    val isStoreCompliant: Boolean = true,
    val channels: List<CaptureChannelDescriptor> = emptyList(),
    val enabledChannels: Set<CaptureChannelType> = emptySet(),
    val pendingTransactions: List<Transaction> = emptyList(),
    val recentLogs: List<CaptureLogEntity> = emptyList(),
    val sandboxInput: String = "",
    val sandboxOutput: String = "",
    val sandboxRedactionCount: Int = 0,
    val sandboxAppliedRules: Set<RedactionRule> = emptySet(),
    val showEmailImportDialog: Boolean = false,
    val showSmsDeniedDialog: Boolean = false,
    val smsDeniedPermanently: Boolean = false,
    val showScreenshotDeniedDialog: Boolean = false,
    val screenshotDeniedPermanently: Boolean = false,
    val statusMessage: String? = null,
)

@HiltViewModel
class CaptureCenterViewModel @Inject constructor(
    private val capabilitiesProvider: CaptureCapabilitiesProvider,
    private val preferencesRepository: UserPreferencesRepository,
    private val ledgerRepository: LedgerRepository,
    private val ingestionManager: CaptureIngestionManager,
    private val sanitizer: PiiSanitizer,
    private val emailBillParser: EmailBillParser,
    private val csvImportHelper: CsvImportHelper,
) : ViewModel() {

    private var previousGrants: Map<CaptureChannelType, Boolean> = emptyMap()

    private val _uiState = MutableStateFlow(
        CaptureCenterUiState(
            isStoreCompliant = capabilitiesProvider.isStoreCompliant,
            channels = capabilitiesProvider.getChannelDescriptors().filter { it.isAvailableInFlavor },
        ),
    )
    val uiState: StateFlow<CaptureCenterUiState> = _uiState.asStateFlow()

    init {
        val initial = capabilitiesProvider.getChannelDescriptors().filter { it.isAvailableInFlavor }
        previousGrants = initial.associate { it.type to it.isPermissionGranted }

        viewModelScope.launch {
            preferencesRepository.preferences.collect { prefs ->
                _uiState.update { it.copy(enabledChannels = prefs.enabledChannels) }
            }
        }
        viewModelScope.launch {
            ledgerRepository.observeRecentCaptureLogs(limit = 30).collect { logs ->
                _uiState.update { it.copy(recentLogs = logs) }
            }
        }
        viewModelScope.launch {
            ledgerRepository.observeAllTransactions()
                .map { txns -> txns.filter { !it.isConfirmed } }
                .collect { pending ->
                    _uiState.update { it.copy(pendingTransactions = pending) }
                }
        }
        viewModelScope.launch {
            ingestionManager.importNotice.collect { notice ->
                if (!notice.isNullOrBlank()) {
                    _uiState.update { it.copy(statusMessage = notice) }
                    ingestionManager.clearImportNotice()
                }
            }
        }
    }

    fun importScreenshotUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _uiState.update { it.copy(statusMessage = "正在离线识别截图账单…") }
            ingestionManager.ingestSharedImages(uris)
        }
    }

    fun onScreenshotPermissionResult(granted: Boolean, permanentlyDenied: Boolean) {
        if (granted) {
            viewModelScope.launch {
                preferencesRepository.setChannelEnabled(CaptureChannelType.SCREENSHOT_AUTO, true)
            }
            val available = capabilitiesProvider.getChannelDescriptors().filter { it.isAvailableInFlavor }
            previousGrants = available.associate { it.type to it.isPermissionGranted }
            _uiState.update {
                it.copy(
                    channels = available,
                    showScreenshotDeniedDialog = false,
                    statusMessage = "截屏自动识别已开启",
                )
            }
        } else {
            refreshPermissions()
            _uiState.update {
                it.copy(
                    showScreenshotDeniedDialog = true,
                    screenshotDeniedPermanently = permanentlyDenied,
                )
            }
        }
    }

    fun dismissScreenshotDeniedDialog() {
        _uiState.update { it.copy(showScreenshotDeniedDialog = false) }
    }

    fun confirmPendingTransaction(transaction: Transaction) {
        viewModelScope.launch {
            ingestionManager.confirmFromBackground(transaction.id, category = null)
            _uiState.update { it.copy(statusMessage = "已确认入账") }
        }
    }

    fun dismissPendingTransaction(transaction: Transaction) {
        viewModelScope.launch {
            ingestionManager.dismissFromBackground(transaction.id)
            _uiState.update { it.copy(statusMessage = "已放过该笔待确认账单") }
        }
    }

    fun refreshPermissions() {
        val available = capabilitiesProvider.getChannelDescriptors().filter { it.isAvailableInFlavor }
        val newlyGranted = available.filter { descriptor ->
            descriptor.isPermissionGranted &&
                previousGrants[descriptor.type] == false &&
                descriptor.type in SENSITIVE_CHANNELS
        }
        previousGrants = available.associate { it.type to it.isPermissionGranted }

        if (newlyGranted.isNotEmpty()) {
            viewModelScope.launch {
                newlyGranted.forEach { descriptor ->
                    preferencesRepository.setChannelEnabled(descriptor.type, true)
                }
            }
            val names = newlyGranted.joinToString("、") { it.displayNameZh }
            _uiState.update {
                it.copy(
                    isStoreCompliant = capabilitiesProvider.isStoreCompliant,
                    channels = available,
                    statusMessage = "${names}已开启，小三花开始值班啦！",
                )
            }
        } else {
            _uiState.update {
                it.copy(
                    isStoreCompliant = capabilitiesProvider.isStoreCompliant,
                    channels = available,
                )
            }
        }
    }

    fun onSmsPermissionResult(granted: Boolean, permanentlyDenied: Boolean) {
        if (granted) {
            viewModelScope.launch {
                preferencesRepository.setChannelEnabled(CaptureChannelType.BANK_SMS, true)
            }
            val available = capabilitiesProvider.getChannelDescriptors().filter { it.isAvailableInFlavor }
            previousGrants = available.associate { it.type to it.isPermissionGranted }
            _uiState.update {
                it.copy(
                    channels = available,
                    showSmsDeniedDialog = false,
                    statusMessage = "银行动账短信已开启，小三花开始值班啦！",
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

    fun setChannelEnabled(channel: CaptureChannelType, enabled: Boolean) {
        if (enabled && !capabilitiesProvider.isChannelGranted(channel)) {
            return
        }
        viewModelScope.launch {
            preferencesRepository.setChannelEnabled(channel, enabled)
        }
    }

    fun createSettingsIntent(channel: CaptureChannelType): Intent? =
        capabilitiesProvider.createPermissionSettingsIntent(channel)

    fun createFallbackSettingsIntent(channel: CaptureChannelType): Intent? =
        capabilitiesProvider.createFallbackPermissionSettingsIntent(channel)

    fun createAppDetailsSettingsIntent(): Intent =
        capabilitiesProvider.createAppDetailsSettingsIntent()

    fun notifySettingsUnavailable() {
        _uiState.update { it.copy(statusMessage = "当前系统未提供对应设置页，请前往系统设置手动开启") }
    }

    fun updateSandboxInput(text: String) {
        val sanitized = sanitizer.sanitize(text)
        _uiState.update {
            it.copy(
                sandboxInput = text,
                sandboxOutput = sanitized.text,
                sandboxRedactionCount = sanitized.redactionCount,
                sandboxAppliedRules = sanitized.appliedRules,
            )
        }
    }

    fun fillSandboxSample() {
        updateSandboxInput(
            "【招商银行】尊敬的张三先生，卡号6222 0210 0112 3456 8842，消费42.50元，" +
                "身份证11010119900307123X，手机13812345678，订单号：420000192837465501，余额12,345.67元。",
        )
    }

    fun triggerTestCapture() {
        viewModelScope.launch {
            val preview = ingestionManager.simulateCapture(SimulationScenario.CROSS_CHANNEL_DEDUP)
            _uiState.update {
                it.copy(
                    statusMessage = if (preview != null) {
                        "已模拟跨渠道去重抓账（合并来源 ${preview.transaction.mergedSources.size} 个）"
                    } else {
                        "模拟抓账未产生新记录"
                    },
                )
            }
        }
    }

    fun openEmailImportDialog() {
        _uiState.update { it.copy(showEmailImportDialog = true) }
    }

    fun closeEmailImportDialog() {
        _uiState.update { it.copy(showEmailImportDialog = false) }
    }

    fun importEmailSnippet(subject: String, body: String) {
        viewModelScope.launch {
            val events = emailBillParser.parseEmail(
                subject = subject.ifBlank { "信用卡电子账单" },
                body = body,
                sender = "email-import",
                timestampEpochMs = System.currentTimeMillis(),
            )
            val captured = ingestionManager.ingestExternalEvents(events)
            _uiState.update {
                it.copy(
                    showEmailImportDialog = false,
                    statusMessage = if (events.isEmpty()) {
                        "未在邮件正文中识别到有效消费明细"
                    } else {
                        "邮件解析出 ${events.size} 条，成功入库待确认 $captured 笔"
                    },
                )
            }
        }
    }

    fun importBillBytes(bytes: ByteArray) {
        viewModelScope.launch {
            val summary = csvImportHelper.importBillBytes(bytes)
            _uiState.update {
                it.copy(
                    statusMessage = if (summary.importedCount > 0) {
                        "已从「${summary.formatLabel}」导入 ${summary.importedCount} 笔（跳过 ${summary.skippedCount} 行）"
                    } else {
                        summary.errorSummary ?: "未导入任何有效记录"
                    },
                )
            }
        }
    }

    fun notifyImportFailed() {
        _uiState.update { it.copy(statusMessage = "读取账单文件失败，请重试") }
    }

    fun importCsvText(rawCsv: String) {
        importBillBytes(rawCsv.toByteArray(Charsets.UTF_8))
    }

    fun clearStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    fun clearLogs() {
        viewModelScope.launch {
            ledgerRepository.clearCaptureLogs()
            _uiState.update { it.copy(statusMessage = "已清空捕获日志") }
        }
    }

    companion object {
        private val SENSITIVE_CHANNELS = setOf(
            CaptureChannelType.NOTIFICATION,
            CaptureChannelType.ACCESSIBILITY,
            CaptureChannelType.BANK_SMS,
            CaptureChannelType.SCREENSHOT_AUTO,
        )
    }
}
