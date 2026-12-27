package com.calicoledger.app.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import com.calicoledger.app.MainActivity
import com.calicoledger.app.alert.BackgroundCaptureAlertRoute
import com.calicoledger.app.alert.CaptureAlertDecision
import com.calicoledger.app.alert.CaptureAlertNotificationManager
import com.calicoledger.app.alert.CaptureAlertPolicy
import com.calicoledger.app.alert.CaptureAlertRouter
import com.calicoledger.app.alert.FloatingConfirmPresenter
import com.calicoledger.app.alert.RecentDismissedGuard
import com.calicoledger.app.capture.MlKitScreenshotOcrEngine
import com.calicoledger.app.ui.components.CalicoToastManager
import com.calicoledger.capture.base.CaptureChannelType
import com.calicoledger.capture.base.CaptureDiagRecorder
import com.calicoledger.capture.base.CaptureEventBus
import com.calicoledger.capture.base.ScreenSnapshotCapturer
import com.calicoledger.capture.base.ScreenSnapshotResult
import com.calicoledger.capture.base.ScreenshotRejectReason
import com.calicoledger.core.ai.LedgerAiParser
import com.calicoledger.core.database.entity.CaptureLogEntity
import com.calicoledger.core.database.entity.CaptureLogStatus
import com.calicoledger.core.database.repository.LedgerRepository
import com.calicoledger.core.model.CaptureSource
import com.calicoledger.core.model.CurrencyConverter
import com.calicoledger.core.model.RawCaptureEvent
import com.calicoledger.core.model.Transaction
import com.calicoledger.core.model.TransactionCategory
import com.calicoledger.core.pipeline.CapturePipeline
import com.calicoledger.core.pipeline.CapturePipelineResult
import com.calicoledger.core.pipeline.DeduplicationEngine
import com.calicoledger.core.pipeline.DeduplicationResult
import com.calicoledger.core.pipeline.PiiSanitizer
import com.calicoledger.core.pipeline.RegexExpenseParser
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

enum class SimulationScenario(val labelZh: String) {
    WECHAT_COFFEE("微信咖啡 ¥42.50"),
    ALIPAY_GROCERY("支付宝超市 ¥68.90"),
    HKD_DINING("港币消费 HK$ 128.00"),
    CROSS_CHANNEL_DEDUP("跨渠道去重双事件"),
}

data class PendingCapturePreview(
    val transaction: Transaction,
    val sanitizedText: String,
    val redactionCount: Int,
    val usedFallbackParser: Boolean,
    val isMerged: Boolean,
)

data class ScreenshotImportSummary(
    val totalImages: Int,
    val capturedCount: Int,
    val mergedCount: Int,
    val ignoredCount: Int,
    val primaryRejectReason: ScreenshotRejectReason? = null,
)

data class CaptureImportNotice(
    val message: String,
    val isWarning: Boolean = false,
)

sealed interface ScreenEnrichOutcome {
    data class Enriched(val preview: PendingCapturePreview) : ScreenEnrichOutcome
    data class CapturedNew(val preview: PendingCapturePreview) : ScreenEnrichOutcome
    data class NoBillDetected(val messageZh: String) : ScreenEnrichOutcome
    data class Unavailable(val messageZh: String) : ScreenEnrichOutcome
}

object ScreenEnrichRouter {
    const val NO_BILL_MESSAGE = "当前页未识别到金额与商户，请打开支付凭证或账单详情页再试"
    const val SERVICE_NOT_READY_MESSAGE = "请先在设置中开启三花账本无障碍服务"
    const val UNSUPPORTED_OS_MESSAGE = "当前系统版本不支持无痕截屏，请使用截图导入"
    const val CAPTURE_FAILED_MESSAGE = "当前页面受系统保护或暂不可截屏，可点击商户手动填写"
    const val UNSUPPORTED_FLAVOR_MESSAGE = "当前版本不支持快捷截屏识账"

    fun resolveOutcomeFromPreview(preview: PendingCapturePreview?): ScreenEnrichOutcome = when {
        preview == null -> ScreenEnrichOutcome.NoBillDetected(NO_BILL_MESSAGE)
        preview.isMerged -> ScreenEnrichOutcome.Enriched(preview)
        else -> ScreenEnrichOutcome.CapturedNew(preview)
    }

    fun resolveNoBillMessage(
        rejectReason: ScreenshotRejectReason?,
        error: String? = null,
        forLiveScreen: Boolean = false,
    ): String {
        if (!error.isNullOrBlank()) {
            return if (forLiveScreen) {
                "识屏文字提取失败，请稍后重试或使用截图导入"
            } else {
                "读取或离线识别截图失败，请重新选择清晰的账单截图"
            }
        }
        return when (rejectReason) {
            ScreenshotRejectReason.NO_OCR_TEXT ->
                if (forLiveScreen) {
                    "当前屏幕未检测到文字，请打开清晰的支付凭证或账单详情页再试"
                } else {
                    "图片中未识别到文字，请确认截图清晰且包含账单内容"
                }

            ScreenshotRejectReason.CHAT_SCREEN_DETECTED ->
                if (forLiveScreen) {
                    "当前为聊天界面，请切换至支付凭证或账单详情页再试"
                } else {
                    "检测到聊天界面截图，暂不支持从聊天页识账，请截取支付凭证或账单详情页"
                }

            ScreenshotRejectReason.UNSUPPORTED_PAGE_STYLE ->
                if (forLiveScreen) {
                    "当前页面不是支持的支付凭证或账单详情页，请打开支付宝/微信/银行账单详情页"
                } else {
                    "当前截图不是支持的支付凭证或账单详情页，请在支付宝/微信/银行账单详情页截图"
                }

            ScreenshotRejectReason.MISSING_AMOUNT ->
                if (forLiveScreen) {
                    "已识别到账单页面，但未识别到交易金额，请滚动到包含金额的区域再试"
                } else {
                    "已识别到账单页面，但未识别到交易金额，请完整截取包含金额的账单详情页"
                }

            ScreenshotRejectReason.MISSING_MERCHANT ->
                if (forLiveScreen) {
                    "已识别到账单金额，但未识别到商户名称，请滚动到包含商户或收款方的区域再试"
                } else {
                    "已识别到账单金额，但未识别到商户名称，请完整截取包含商户或收款方的账单详情页"
                }

            null ->
                if (forLiveScreen) {
                    NO_BILL_MESSAGE
                } else {
                    "已识别截图文字，但账单信息或汇率配置不完整，请截取完整账单详情页后重试"
                }
        }
    }

    fun pickMostInformativeRejectReason(reasons: List<ScreenshotRejectReason>): ScreenshotRejectReason? {
        if (reasons.isEmpty()) return null
        return reasons.minByOrNull { reason ->
            when (reason) {
                ScreenshotRejectReason.MISSING_MERCHANT -> 0
                ScreenshotRejectReason.MISSING_AMOUNT -> 1
                ScreenshotRejectReason.CHAT_SCREEN_DETECTED -> 2
                ScreenshotRejectReason.UNSUPPORTED_PAGE_STYLE -> 3
                ScreenshotRejectReason.NO_OCR_TEXT -> 4
            }
        }
    }
}

@Singleton
class CaptureIngestionManager @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val eventBus: CaptureEventBus,
    private val ledgerRepository: LedgerRepository,
    private val preferencesRepository: UserPreferencesRepository,
    private val sanitizer: PiiSanitizer,
    private val deduplicationEngine: DeduplicationEngine,
    private val regexExpenseParser: RegexExpenseParser,
    private val ledgerAiParser: LedgerAiParser,
    private val appForegroundTracker: AppForegroundTracker,
    private val alertNotificationManager: CaptureAlertNotificationManager,
    private val floatingConfirmPresenter: FloatingConfirmPresenter,
    private val screenshotOcrEngine: MlKitScreenshotOcrEngine,
    private val screenSnapshotCapturer: ScreenSnapshotCapturer,
    private val toastManager: CalicoToastManager,
    private val diagRecorder: CaptureDiagRecorder,
) {
    private var collectorJob: Job? = null
    private var actionScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val processMutex = Mutex()
    private val recentDismissedGuard = RecentDismissedGuard()
    private val alertedTransactionIds = LinkedHashSet<String>()

    private val _latestPendingPreview = MutableStateFlow<PendingCapturePreview?>(null)
    val latestPendingPreview: StateFlow<PendingCapturePreview?> = _latestPendingPreview.asStateFlow()

    private val _importNotice = MutableStateFlow<CaptureImportNotice?>(null)
    val importNotice: StateFlow<CaptureImportNotice?> = _importNotice.asStateFlow()

    fun clearImportNotice() {
        _importNotice.value = null
    }

    fun start(scope: CoroutineScope) {
        actionScope = scope
        if (collectorJob?.isActive == true) return
        collectorJob = scope.launch {
            ledgerRepository.ensureDefaultRatesSeeded(System.currentTimeMillis())
            eventBus.events.collect { event ->
                processEvent(event, respectChannelToggle = true)
            }
        }
    }

    fun clearPendingPreview() {
        _latestPendingPreview.value = null
    }

    fun clearPendingPreviewIfMatches(transactionId: String) {
        if (_latestPendingPreview.value?.transaction?.id == transactionId) {
            _latestPendingPreview.value = null
        }
    }

    fun cancelAlerts(transactionId: String) {
        alertNotificationManager.cancel(transactionId)
        floatingConfirmPresenter.dismiss(transactionId)
    }

    fun recordDismissed(transaction: Transaction) {
        recentDismissedGuard.recordDismissed(transaction)
        clearAlertedTransaction(transaction.id)
    }

    fun markConfirmed(transactionId: String) {
        clearAlertedTransaction(transactionId)
    }

    private fun isAlreadyAlerted(transactionId: String): Boolean = synchronized(alertedTransactionIds) {
        transactionId in alertedTransactionIds
    }

    private fun markAlerted(transactionId: String) = synchronized(alertedTransactionIds) {
        alertedTransactionIds.remove(transactionId)
        alertedTransactionIds.add(transactionId)
        while (alertedTransactionIds.size > MAX_ALERTED_IDS) {
            val oldest = alertedTransactionIds.iterator().next()
            alertedTransactionIds.remove(oldest)
        }
    }

    private fun clearAlertedTransaction(transactionId: String) = synchronized(alertedTransactionIds) {
        alertedTransactionIds.remove(transactionId)
    }

    fun openPendingTransactionById(transactionId: String) {
        actionScope.launch {
            val txn = ledgerRepository.getTransactionById(transactionId) ?: return@launch
            if (txn.isConfirmed) {
                cancelAlerts(transactionId)
                return@launch
            }
            cancelAlerts(transactionId)
            _latestPendingPreview.value = PendingCapturePreview(
                transaction = txn,
                sanitizedText = "已完成本地隐私脱敏（卡号仅保留尾号，余额与手机已移除）",
                redactionCount = 0,
                usedFallbackParser = false,
                isMerged = txn.mergedSources.size > 1,
            )
        }
    }

    suspend fun confirmFromBackground(transactionId: String, category: TransactionCategory?) {
        val txn = ledgerRepository.getTransactionById(transactionId) ?: return
        if (category != null && category != txn.category) {
            ledgerRepository.updateTransactionCategoryAndNote(
                id = transactionId,
                category = category,
                note = txn.note,
            )
        }
        ledgerRepository.confirmTransaction(transactionId)
        markConfirmed(transactionId)
        clearPendingPreviewIfMatches(transactionId)
        cancelAlerts(transactionId)
    }

    suspend fun dismissFromBackground(transactionId: String) {
        val txn = ledgerRepository.getTransactionById(transactionId)
        if (txn != null) {
            recordDismissed(txn)
        } else {
            clearAlertedTransaction(transactionId)
        }
        val log = txn?.let {
            CaptureLogEntity(
                id = "log-dismiss-${UUID.randomUUID()}",
                source = it.mergedSources.first().name,
                sanitizedPreview = "${it.merchant} ${it.originalAmount.toDisplayString()}",
                status = CaptureLogStatus.DISMISSED.name,
                linkedTransactionId = it.id,
                timestampEpochMs = System.currentTimeMillis(),
            )
        }
        ledgerRepository.dismissTransaction(id = transactionId, log = log)
        clearPendingPreviewIfMatches(transactionId)
        cancelAlerts(transactionId)
    }

    fun scheduleDelayedDebugCapture(delayMs: Long = 3_000L) {
        actionScope.launch {
            delay(delayMs)
            simulateCapture(SimulationScenario.WECHAT_COFFEE)
        }
    }

    suspend fun ingestExternalEvents(events: List<RawCaptureEvent>): Int {
        var capturedCount = 0
        for (event in events) {
            if (processEvent(event, respectChannelToggle = false) != null) {
                capturedCount++
            }
        }
        return capturedCount
    }

    suspend fun captureScreenAndIngest(
        targetTransactionId: String? = null,
        showAlertOnCapture: Boolean = true,
    ): ScreenEnrichOutcome {
        if (!screenSnapshotCapturer.isSupported) {
            return ScreenEnrichOutcome.Unavailable(ScreenEnrichRouter.UNSUPPORTED_FLAVOR_MESSAGE)
        }
        if (!screenSnapshotCapturer.isReady()) {
            return ScreenEnrichOutcome.Unavailable(ScreenEnrichRouter.SERVICE_NOT_READY_MESSAGE)
        }
        return when (val shot = screenSnapshotCapturer.captureScreen()) {
            ScreenSnapshotResult.ServiceNotReady ->
                ScreenEnrichOutcome.Unavailable(ScreenEnrichRouter.SERVICE_NOT_READY_MESSAGE)

            ScreenSnapshotResult.UnsupportedOs ->
                ScreenEnrichOutcome.Unavailable(ScreenEnrichRouter.UNSUPPORTED_OS_MESSAGE)

            is ScreenSnapshotResult.Failed ->
                ScreenEnrichOutcome.Unavailable(ScreenEnrichRouter.CAPTURE_FAILED_MESSAGE)

            is ScreenSnapshotResult.Success -> {
                val ocrOutcome = try {
                    screenshotOcrEngine.extractBillEvent(shot.bitmap)
                } finally {
                    if (!shot.bitmap.isRecycled) {
                        shot.bitmap.recycle()
                    }
                }
                val event = ocrOutcome.event
                    ?: return ScreenEnrichOutcome.NoBillDetected(
                        ScreenEnrichRouter.resolveNoBillMessage(
                            rejectReason = ocrOutcome.rejectReason,
                            error = ocrOutcome.error,
                            forLiveScreen = true,
                        ),
                    )
                val preview = processEvent(
                    event = event,
                    respectChannelToggle = false,
                    suppressBackgroundAlert = !showAlertOnCapture,
                    forcedCandidateId = targetTransactionId,
                )
                val outcome = ScreenEnrichRouter.resolveOutcomeFromPreview(preview)
                if (showAlertOnCapture && appForegroundTracker.isForeground) {
                    when (outcome) {
                        is ScreenEnrichOutcome.Enriched ->
                            toastManager.showSuccess("已补全商户：${outcome.preview.transaction.merchant}")
                        is ScreenEnrichOutcome.CapturedNew ->
                            toastManager.showSuccess("已识别新账单：${outcome.preview.transaction.merchant}")
                        is ScreenEnrichOutcome.NoBillDetected ->
                            toastManager.showWarning(outcome.messageZh)
                        is ScreenEnrichOutcome.Unavailable ->
                            toastManager.showWarning(outcome.messageZh)
                    }
                }
                outcome
            }
        }
    }

    suspend fun ingestSharedImages(uris: List<Uri>): ScreenshotImportSummary {
        var capturedCount = 0
        var mergedCount = 0
        var ignoredCount = 0
        var lastMergedMerchant: String? = null
        var lastCapturedMerchant: String? = null
        val rejectReasons = mutableListOf<ScreenshotRejectReason>()
        var firstOcrError: String? = null
        for (uri in uris) {
            val outcome = screenshotOcrEngine.extractBillEvent(uri)
            val event = outcome.event
            if (event == null) {
                ignoredCount++
                outcome.rejectReason?.let { rejectReasons.add(it) }
                if (firstOcrError == null && !outcome.error.isNullOrBlank()) {
                    firstOcrError = outcome.error
                }
                continue
            }
            val preview = processEvent(event, respectChannelToggle = false)
            if (preview == null) {
                ignoredCount++
            } else if (preview.isMerged) {
                mergedCount++
                lastMergedMerchant = preview.transaction.merchant
            } else {
                capturedCount++
                lastCapturedMerchant = preview.transaction.merchant
            }
        }
        val primaryRejectReason = ScreenEnrichRouter.pickMostInformativeRejectReason(rejectReasons)
        val summary = ScreenshotImportSummary(
            totalImages = uris.size,
            capturedCount = capturedCount,
            mergedCount = mergedCount,
            ignoredCount = ignoredCount,
            primaryRejectReason = primaryRejectReason,
        )
        val hasSuccess = capturedCount + mergedCount > 0
        val message = when {
            !hasSuccess -> {
                val detail = ScreenEnrichRouter.resolveNoBillMessage(
                    rejectReason = primaryRejectReason,
                    error = if (primaryRejectReason == null) firstOcrError else null,
                    forLiveScreen = false,
                )
                if (uris.size > 1 && rejectReasons.distinct().size > 1) {
                    "${uris.size} 张截图均未入账：$detail"
                } else {
                    detail
                }
            }
            mergedCount == 1 && capturedCount == 0 && !lastMergedMerchant.isNullOrBlank() ->
                "已补全商户：$lastMergedMerchant"
            capturedCount == 1 && mergedCount == 0 && !lastCapturedMerchant.isNullOrBlank() ->
                "已识别新账单：$lastCapturedMerchant"
            mergedCount > 0 && capturedCount > 0 ->
                "已识别 $capturedCount 笔新账单，并补全合并 $mergedCount 笔"
            mergedCount > 0 ->
                "已自动补全合并 $mergedCount 笔已有账单的商户与详情"
            else ->
                "已识别 $capturedCount 笔新账单"
        }
        _importNotice.value = CaptureImportNotice(
            message = message,
            isWarning = !hasSuccess,
        )
        return summary
    }

    fun ingestSharedImagesAsync(uris: List<Uri>) {
        if (uris.isEmpty()) return
        actionScope.launch {
            ingestSharedImages(uris)
        }
    }

    suspend fun simulateCapture(scenario: SimulationScenario): PendingCapturePreview? {
        val now = System.currentTimeMillis()
        val idSuffix = UUID.randomUUID().toString().take(8)
        return when (scenario) {
            SimulationScenario.WECHAT_COFFEE -> processEvent(
                RawCaptureEvent(
                    id = "sim-wx-$idSuffix",
                    source = CaptureSource.WECHAT_NOTIFICATION,
                    packageName = "com.tencent.mm",
                    title = "微信支付",
                    rawText = "微信支付：已向星巴克咖啡(静安寺店)付款¥42.50，订单号：420000192837465501",
                    timestampEpochMs = now,
                ),
                respectChannelToggle = false,
            )

            SimulationScenario.ALIPAY_GROCERY -> processEvent(
                RawCaptureEvent(
                    id = "sim-ali-$idSuffix",
                    source = CaptureSource.ALIPAY_NOTIFICATION,
                    packageName = "com.eg.android.AlipayGphone",
                    title = "支付宝",
                    rawText = "在盒马鲜生消费68.90元，付款方式：花呗，余额12,345.67元",
                    timestampEpochMs = now,
                ),
                respectChannelToggle = false,
            )

            SimulationScenario.HKD_DINING -> processEvent(
                RawCaptureEvent(
                    id = "sim-hkd-$idSuffix",
                    source = CaptureSource.BANK_SMS,
                    packageName = "HSBC",
                    title = "汇丰银行动账提醒",
                    rawText = "尊敬的张三先生，您尾号3319信用卡消费HK$ 128.00，商户：翠华茶餐厅(中环店)，可用额度HK$ 18,500.00。",
                    timestampEpochMs = now,
                ),
                respectChannelToggle = false,
            )

            SimulationScenario.CROSS_CHANNEL_DEDUP -> {
                processEvent(
                    RawCaptureEvent(
                        id = "sim-dup-a-$idSuffix",
                        source = CaptureSource.WECHAT_NOTIFICATION,
                        packageName = "com.tencent.mm",
                        title = "微信支付",
                        rawText = "微信支付：已向瑞幸咖啡付款¥19.90",
                        timestampEpochMs = now,
                    ),
                    respectChannelToggle = false,
                )
                processEvent(
                    RawCaptureEvent(
                        id = "sim-dup-b-$idSuffix",
                        source = CaptureSource.BANK_SMS,
                        packageName = "95555",
                        title = "招商银行",
                        rawText = "【招商银行】您尾号8842信用卡消费19.90元，余额9,876.54元。",
                        timestampEpochMs = now + 25_000L,
                    ),
                    respectChannelToggle = false,
                )
            }
        }
    }

    private suspend fun processEvent(
        event: RawCaptureEvent,
        respectChannelToggle: Boolean,
        suppressBackgroundAlert: Boolean = false,
        forcedCandidateId: String? = null,
    ): PendingCapturePreview? = processMutex.withLock {
        val prefs = preferencesRepository.current()
        if (respectChannelToggle && !isChannelEnabledFor(event.source, prefs.enabledChannels)) {
            diagRecorder.record("pipeline skip source=${event.source.name} reason=CHANNEL_DISABLED")
            return@withLock null
        }

        val startMs = System.currentTimeMillis()
        val rates = ledgerRepository.getCurrencyRates()
        val converter = CurrencyConverter(rates, pivotCurrency = prefs.primaryCurrency)
        val baseRecentCandidates = ledgerRepository.getRecentTransactions(
            minTimestampEpochMs = event.timestampEpochMs - RECENT_LOOKUP_WINDOW_MS,
        )
        val recentCandidates = if (
            forcedCandidateId != null &&
            baseRecentCandidates.none { it.id == forcedCandidateId }
        ) {
            val targetTxn = ledgerRepository.getTransactionById(forcedCandidateId)
            if (targetTxn != null) listOf(targetTxn) + baseRecentCandidates else baseRecentCandidates
        } else {
            baseRecentCandidates
        }

        val pipeline = CapturePipeline(
            primaryCurrency = prefs.primaryCurrency,
            currencyConverter = converter,
            sanitizer = sanitizer,
            fallbackParser = regexExpenseParser,
            expenseParser = ledgerAiParser,
            deduplicationEngine = deduplicationEngine,
            parserTimeoutMs = prefs.aiConfig.captureTimeoutMs,
        )

        when (val result = pipeline.process(event, recentCandidates)) {
            is CapturePipelineResult.Ignored -> {
                val elapsedMs = System.currentTimeMillis() - startMs
                diagRecorder.record(
                    "pipeline source=${event.source.name} result=IGNORED " +
                        "redactions=${result.sanitizedText.redactionCount} ms=$elapsedMs",
                )
                ledgerRepository.recordCaptureLog(
                    CaptureLogEntity(
                        id = "log-${UUID.randomUUID()}",
                        source = event.source.name,
                        sanitizedPreview = result.sanitizedText.text.take(PREVIEW_MAX_LENGTH),
                        status = CaptureLogStatus.IGNORED.name,
                        linkedTransactionId = null,
                        timestampEpochMs = event.timestampEpochMs,
                    ),
                )
                null
            }

            is CapturePipelineResult.Captured -> {
                val (rawTargetTxn, status, isMerged, previousTxn) = when (val dedup = result.deduplicationResult) {
                    is DeduplicationResult.Unique ->
                        Quad(dedup.transaction, CaptureLogStatus.CAPTURED, false, null)
                    is DeduplicationResult.Merged ->
                        Quad(
                            dedup.mergedTransaction,
                            CaptureLogStatus.MERGED,
                            true,
                            recentCandidates.firstOrNull { it.id == dedup.matchedExistingId },
                        )
                }

                // Suppress auto-captured duplicates of bills the user just dismissed within 5 minutes.
                if (respectChannelToggle && !isMerged && recentDismissedGuard.isRecentlyDismissed(rawTargetTxn)) {
                    diagRecorder.record("pipeline source=${event.source.name} result=SUPPRESSED_DISMISSED")
                    return@withLock null
                }

                val matchedCategory = if (!isMerged || !rawTargetTxn.isConfirmed) {
                    MerchantCategoryRuleMatcher.match(rawTargetTxn.merchant, prefs.merchantCategoryRules)
                } else {
                    null
                }
                val targetTxn = if (
                    matchedCategory != null &&
                    matchedCategory.isIncomeCategory == !rawTargetTxn.isExpense
                ) {
                    rawTargetTxn.copy(category = matchedCategory)
                } else {
                    rawTargetTxn
                }
                val elapsedMs = System.currentTimeMillis() - startMs
                diagRecorder.record(
                    "pipeline source=${event.source.name} result=${status.name} " +
                        "fallback=${result.usedFallbackParser} redactions=${result.sanitizedText.redactionCount} ms=$elapsedMs",
                )

                ledgerRepository.saveTransactionWithLog(
                    transaction = targetTxn,
                    log = CaptureLogEntity(
                        id = "log-${UUID.randomUUID()}",
                        source = event.source.name,
                        sanitizedPreview = result.sanitizedText.text.take(PREVIEW_MAX_LENGTH),
                        status = status.name,
                        linkedTransactionId = targetTxn.id,
                        timestampEpochMs = event.timestampEpochMs,
                    ),
                )

                val preview = PendingCapturePreview(
                    transaction = targetTxn,
                    sanitizedText = result.sanitizedText.text,
                    redactionCount = result.sanitizedText.redactionCount,
                    usedFallbackParser = result.usedFallbackParser,
                    isMerged = isMerged,
                )

                val alertDecision = CaptureAlertPolicy.decide(
                    isMerged = isMerged,
                    previousTransaction = previousTxn,
                    mergedTransaction = targetTxn,
                    alreadyAlerted = isAlreadyAlerted(targetTxn.id),
                )

                if (!suppressBackgroundAlert) {
                    when (alertDecision) {
                        CaptureAlertDecision.SHOW_CONFIRM_ALERT -> {
                            _latestPendingPreview.value = preview
                            markAlerted(targetTxn.id)
                            dispatchBackgroundAlertIfNeeded(preview, prefs)
                        }

                        CaptureAlertDecision.NOTIFY_SILENT_ENRICH -> {
                            diagRecorder.record("alert decision=NOTIFY_SILENT_ENRICH fg=${appForegroundTracker.isForeground}")
                            if (appForegroundTracker.isForeground) {
                                toastManager.showSuccess("已为账单自动补全商户：${targetTxn.merchant}")
                            }
                        }

                        CaptureAlertDecision.SUPPRESS -> {
                            diagRecorder.record("alert decision=SUPPRESS fg=${appForegroundTracker.isForeground}")
                        }
                    }
                }
                preview
            }
        }
    }

    private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

    private fun dispatchBackgroundAlertIfNeeded(
        preview: PendingCapturePreview,
        prefs: UserPreferences,
    ) {
        val route = CaptureAlertRouter.resolveRoute(
            isForeground = appForegroundTracker.isForeground,
            floatingSupported = floatingConfirmPresenter.isFeatureSupported,
            canDrawOverlay = floatingConfirmPresenter.canDrawOverlay(),
            floatingEnabled = prefs.floatingConfirmEnabled,
            bannerEnabled = prefs.captureBannerAlertEnabled,
        )

        var shown = false
        when (route) {
            BackgroundCaptureAlertRoute.NONE -> Unit

            BackgroundCaptureAlertRoute.FLOATING_OVERLAY -> {
                val canSilentScreenshot = screenSnapshotCapturer.isSupported &&
                    screenSnapshotCapturer.isReady() &&
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                shown = floatingConfirmPresenter.show(
                    preview = preview,
                    onConfirm = { txnId, category ->
                        actionScope.launch { confirmFromBackground(txnId, category) }
                    },
                    onDismiss = { txnId ->
                        actionScope.launch { dismissFromBackground(txnId) }
                    },
                    onOpenDetail = { txnId ->
                        launchMainActivityForPending(txnId)
                    },
                    onTimeoutWithoutAction = { timedOutPreview ->
                        if (prefs.captureBannerAlertEnabled) {
                            alertNotificationManager.showPendingCapture(timedOutPreview)
                        }
                    },
                    canSilentScreenshot = canSilentScreenshot,
                    onTriggerScreenEnrich = { txnId, onResult ->
                        actionScope.launch {
                            val outcome = captureScreenAndIngest(
                                targetTransactionId = txnId,
                                showAlertOnCapture = false,
                            )
                            onResult(outcome)
                        }
                    },
                )
                if (!shown && prefs.captureBannerAlertEnabled) {
                    shown = alertNotificationManager.showPendingCapture(preview)
                }
            }

            BackgroundCaptureAlertRoute.HEADS_UP_NOTIFICATION -> {
                shown = alertNotificationManager.showPendingCapture(preview)
            }
        }
        diagRecorder.record("alert route=${route.name} fg=${appForegroundTracker.isForeground} shown=$shown")
    }

    private fun launchMainActivityForPending(transactionId: String) {
        runCatching {
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(CaptureAlertNotificationManager.EXTRA_PENDING_TXN_ID, transactionId)
            }
            context.startActivity(intent)
        }
    }

    private fun isChannelEnabledFor(source: CaptureSource, enabled: Set<CaptureChannelType>): Boolean =
        when (source) {
            CaptureSource.WECHAT_NOTIFICATION,
            CaptureSource.ALIPAY_NOTIFICATION,
            CaptureSource.BANK_NOTIFICATION,
            -> CaptureChannelType.NOTIFICATION in enabled

            CaptureSource.WECHAT_ACCESSIBILITY,
            CaptureSource.ALIPAY_ACCESSIBILITY,
            -> CaptureChannelType.ACCESSIBILITY in enabled
            CaptureSource.BANK_SMS -> CaptureChannelType.BANK_SMS in enabled
            CaptureSource.EMAIL_BILL -> CaptureChannelType.EMAIL_BILL in enabled
            CaptureSource.CSV_IMPORT -> CaptureChannelType.CSV_IMPORT in enabled
            CaptureSource.SCREENSHOT_OCR -> true
            CaptureSource.MANUAL -> true
        }

    companion object {
        // Must exceed DeduplicationEngine.DEFAULT_ENRICHMENT_WINDOW_MS (10 min).
        private const val RECENT_LOOKUP_WINDOW_MS = 15 * 60_000L
        private const val PREVIEW_MAX_LENGTH = 120
        private const val MAX_ALERTED_IDS = 50
    }
}
