package com.calicoledger.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.calicoledger.app.data.SimulationScenario
import com.calicoledger.app.ui.capture.CaptureCenterScreen
import com.calicoledger.app.ui.capture.CaptureCenterViewModel
import com.calicoledger.app.ui.components.CaptureChannelStatusCalculator
import com.calicoledger.app.ui.components.launchSettingsIntentWithFallback
import com.calicoledger.app.ui.insights.AiInsightsViewModel
import com.calicoledger.app.ui.insights.AiNotesScreen
import com.calicoledger.app.ui.insights.MonthlyReportScreen
import com.calicoledger.app.ui.ledger.AutoCaptureConfirmSheet
import com.calicoledger.app.ui.ledger.LedgerScreen
import com.calicoledger.app.ui.ledger.LedgerViewModel
import com.calicoledger.app.ui.ledger.ManualAddTransactionSheet
import com.calicoledger.app.ui.ledger.TransactionDetailSheet
import com.calicoledger.app.ui.settings.SettingsScreen
import com.calicoledger.app.ui.settings.SettingsViewModel
import com.calicoledger.app.ui.theme.CalicoTheme

enum class CalicoTab(val labelZh: String, val icon: ImageVector) {
    LEDGER("账单", Icons.AutoMirrored.Rounded.ReceiptLong),
    AI_NOTES("小纸条", Icons.Rounded.AutoAwesome),
    CAPTURE("顺风耳", Icons.Rounded.Radar),
    SETTINGS("设置", Icons.Rounded.Settings),
}

@Composable
fun CalicoAppShell(
    ledgerViewModel: LedgerViewModel = hiltViewModel(),
    aiInsightsViewModel: AiInsightsViewModel = hiltViewModel(),
    captureCenterViewModel: CaptureCenterViewModel = hiltViewModel(),
    settingsViewModel: SettingsViewModel = hiltViewModel(),
) {
    val colors = CalicoTheme.colors
    val context = LocalContext.current
    var currentTab by remember { mutableStateOf(CalicoTab.LEDGER) }
    var openPermissionsSheetNonce by remember { mutableIntStateOf(0) }

    val ledgerState by ledgerViewModel.uiState.collectAsState()
    val aiState by aiInsightsViewModel.uiState.collectAsState()
    val captureState by captureCenterViewModel.uiState.collectAsState()
    val settingsState by settingsViewModel.uiState.collectAsState()

    val hasActiveAutoCapture = CaptureChannelStatusCalculator.countEffectiveEnabled(
        channels = captureState.channels.filter {
            it.type != com.calicoledger.capture.base.CaptureChannelType.EMAIL_BILL &&
                it.type != com.calicoledger.capture.base.CaptureChannelType.CSV_IMPORT
        },
        enabledChannels = captureState.enabledChannels,
    ) > 0

    Box(modifier = Modifier.fillMaxSize().background(colors.canvas)) {
        // Status bar inset handled once here; navigation bar inset handled solely by CalicoBottomDock.
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding(),
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                when (currentTab) {
                    CalicoTab.LEDGER -> LedgerScreen(
                        state = ledgerState,
                        hasActiveAutoCapture = hasActiveAutoCapture,
                        onPreviousMonth = ledgerViewModel::selectPreviousMonth,
                        onNextMonth = ledgerViewModel::selectNextMonth,
                        onResetToCurrentMonth = ledgerViewModel::resetToCurrentMonth,
                        onToggleSearch = ledgerViewModel::toggleSearchOpen,
                        onSearchQueryChange = ledgerViewModel::updateSearchQuery,
                        onToggleSearchAllMonths = ledgerViewModel::toggleSearchAllMonths,
                        onSelectFilter = ledgerViewModel::selectFilter,
                        onPetMascot = ledgerViewModel::petMascot,
                        onOpenPending = ledgerViewModel::openPendingTransaction,
                        onOpenDetail = ledgerViewModel::openDetail,
                        onOpenManualAdd = ledgerViewModel::openManualAdd,
                    )

                    CalicoTab.AI_NOTES -> AiNotesScreen(
                        state = aiState,
                        onPreviousMonth = aiInsightsViewModel::selectPreviousMonth,
                        onNextMonth = aiInsightsViewModel::selectNextMonth,
                        onResetToCurrentMonth = aiInsightsViewModel::resetToCurrentMonth,
                        onRefresh = aiInsightsViewModel::refreshMonthlyInsight,
                        onQuestionInputChange = aiInsightsViewModel::updateQuestionInput,
                        onSubmitQuestion = aiInsightsViewModel::askQuestion,
                        onOpenMonthlyReport = aiInsightsViewModel::openMonthlyReport,
                    )

                    CalicoTab.CAPTURE -> CaptureCenterScreen(
                        state = captureState,
                        onRefreshPermissions = captureCenterViewModel::refreshPermissions,
                        onOpenPermissionsInSettings = {
                            openPermissionsSheetNonce++
                            currentTab = CalicoTab.SETTINGS
                        },
                        onOpenPendingTransaction = ledgerViewModel::openPendingTransaction,
                        onConfirmPendingTransaction = captureCenterViewModel::confirmPendingTransaction,
                        onDismissPendingTransaction = captureCenterViewModel::dismissPendingTransaction,
                        onOpenEmailImport = captureCenterViewModel::openEmailImportDialog,
                        onCloseEmailImport = captureCenterViewModel::closeEmailImportDialog,
                        onSubmitEmailSnippet = captureCenterViewModel::importEmailSnippet,
                        onImportScreenshotUris = captureCenterViewModel::importScreenshotUris,
                        onImportBillBytes = captureCenterViewModel::importBillBytes,
                        onImportFailed = captureCenterViewModel::notifyImportFailed,
                        onClearLogs = captureCenterViewModel::clearLogs,
                    )

                    CalicoTab.SETTINGS -> SettingsScreen(
                        state = settingsState,
                        captureState = captureState,
                        openPermissionsSheetNonce = openPermissionsSheetNonce,
                        onSelectPrimaryCurrency = settingsViewModel::setPrimaryCurrency,
                        onSelectSecondaryCurrency = settingsViewModel::setSecondaryCurrency,
                        onUpdateBudget = settingsViewModel::updateBudget,
                        onOverrideRate = settingsViewModel::overrideRate,
                        onRefreshRates = settingsViewModel::triggerFxRateRefresh,
                        onSelectThemeMode = settingsViewModel::setThemeMode,
                        onToggleAiEnabled = settingsViewModel::setAiEnabled,
                        onAiBaseUrlChange = settingsViewModel::updateAiBaseUrlInput,
                        onAiModelChange = settingsViewModel::updateAiModelInput,
                        onApiKeyChange = settingsViewModel::updateApiKeyInput,
                        onSaveAiSettings = settingsViewModel::saveAiSettings,
                        onClearApiKey = settingsViewModel::clearStoredApiKey,
                        onTestConnection = settingsViewModel::testAiConnection,
                        onRemoveMerchantCategoryRule = settingsViewModel::removeMerchantCategoryRule,
                        onClearMerchantCategoryRules = settingsViewModel::clearMerchantCategoryRules,
                        onRefreshAlertPermissions = settingsViewModel::refreshAlertPermissions,
                        onToggleBannerAlert = settingsViewModel::setCaptureBannerAlertEnabled,
                        onToggleFloatingConfirm = settingsViewModel::setFloatingConfirmEnabled,
                        onNotificationPermissionResult = settingsViewModel::onNotificationPermissionResult,
                        onOpenNotificationSettings = {
                            launchSettingsIntentWithFallback(
                                context = context,
                                primaryIntent = settingsViewModel.createNotificationSettingsIntent(),
                                fallbackIntent = settingsViewModel.createAppDetailsSettingsIntent(),
                            )
                        },
                        onOpenOverlaySettings = {
                            launchSettingsIntentWithFallback(
                                context = context,
                                primaryIntent = settingsViewModel.createOverlaySettingsIntent(),
                                fallbackIntent = settingsViewModel.createAppDetailsSettingsIntent(),
                            )
                        },
                        onRefreshCapturePermissions = captureCenterViewModel::refreshPermissions,
                        onToggleCaptureChannel = captureCenterViewModel::setChannelEnabled,
                        onRequestChannelSettings = { channel ->
                            val launched = launchSettingsIntentWithFallback(
                                context = context,
                                primaryIntent = captureCenterViewModel.createSettingsIntent(channel),
                                fallbackIntent = captureCenterViewModel.createFallbackSettingsIntent(channel),
                            )
                            if (!launched) {
                                captureCenterViewModel.notifySettingsUnavailable()
                            }
                        },
                        onOpenAppDetailsSettings = {
                            val launched = launchSettingsIntentWithFallback(
                                context = context,
                                primaryIntent = captureCenterViewModel.createAppDetailsSettingsIntent(),
                            )
                            if (!launched) {
                                captureCenterViewModel.notifySettingsUnavailable()
                            }
                        },
                        onSmsPermissionResult = captureCenterViewModel::onSmsPermissionResult,
                        onDismissSmsDeniedDialog = captureCenterViewModel::dismissSmsDeniedDialog,
                        onScreenshotPermissionResult = captureCenterViewModel::onScreenshotPermissionResult,
                        onDismissScreenshotDeniedDialog = captureCenterViewModel::dismissScreenshotDeniedDialog,
                        onRefreshUpdateInstallPermission = settingsViewModel::refreshUpdateInstallPermission,
                        onToggleIncludeRcUpdates = settingsViewModel::setIncludeRcUpdates,
                        onCheckForUpdate = settingsViewModel::checkForUpdate,
                        onDownloadUpdate = settingsViewModel::downloadUpdate,
                        onInstallUpdate = {
                            if (!settingsViewModel.installDownloadedApk()) {
                                settingsViewModel.createUnknownSourcesSettingsIntent()?.let { intent ->
                                    launchSettingsIntentWithFallback(
                                        context = context,
                                        primaryIntent = intent,
                                        fallbackIntent = settingsViewModel.createAppDetailsSettingsIntent(),
                                    )
                                }
                            }
                        },
                        onOpenUnknownSourcesSettings = {
                            settingsViewModel.createUnknownSourcesSettingsIntent()?.let { intent ->
                                launchSettingsIntentWithFallback(
                                    context = context,
                                    primaryIntent = intent,
                                    fallbackIntent = settingsViewModel.createAppDetailsSettingsIntent(),
                                )
                            }
                        },
                        onRefreshDiagLogs = settingsViewModel::refreshDiagLogs,
                        onToggleDiagLogging = settingsViewModel::setDiagLoggingEnabled,
                        onClearDiagLogs = settingsViewModel::clearDiagLogs,
                        onBuildDiagLogExport = settingsViewModel::buildDiagLogExport,
                        onDiagLogExported = settingsViewModel::notifyDiagLogExported,
                        onBuildExportCsv = settingsViewModel::buildExportCsv,
                        onExportDone = settingsViewModel::notifyExportDone,
                        onExportFailed = settingsViewModel::notifyExportFailed,
                        onImportBillBytes = settingsViewModel::importBillBytes,
                        onImportFailed = settingsViewModel::notifyImportFailed,
                        onClearAllLedgerData = settingsViewModel::clearAllLedgerData,
                        onReplayOnboarding = settingsViewModel::replayOnboarding,
                        onDebugSimulateCapture = { ledgerViewModel.simulateNextCapture() },
                        onDebugSimulateDedup = { ledgerViewModel.simulateCapture(SimulationScenario.CROSS_CHANNEL_DEDUP) },
                        onDebugDelayedCapture = { ledgerViewModel.scheduleDelayedDebugCapture() },
                        onDebugLoadSamples = ledgerViewModel::loadSampleTransactions,
                    )
                }
            }

            // Frozen 5-slot bottom navigation bar (no overlapping floating FAB)
            CalicoBottomDock(
                currentTab = currentTab,
                onSelectTab = { currentTab = it },
                onQuickAdd = ledgerViewModel::openManualAdd,
            )
        }

        // Full-page scrollable Monthly Report subpage slides in from the right.
        AnimatedVisibility(
            visible = aiState.showMonthlyReport,
            enter = slideInHorizontally(initialOffsetX = { fullWidth -> fullWidth }),
            exit = slideOutHorizontally(targetOffsetX = { fullWidth -> fullWidth }),
        ) {
            MonthlyReportScreen(
                state = aiState,
                onBack = aiInsightsViewModel::closeMonthlyReport,
            )
        }
    }

    ledgerState.activePendingPreview?.let { preview ->
        AutoCaptureConfirmSheet(
            preview = preview,
            onConfirm = { merchant, category, note ->
                ledgerViewModel.confirmPending(preview.transaction.id, merchant, category, note)
            },
            onDismissItem = { ledgerViewModel.dismissPending(preview.transaction) },
            onClose = ledgerViewModel::closePendingSheet,
        )
    }

    ledgerState.selectedDetailTransaction?.let { txn ->
        TransactionDetailSheet(
            transaction = txn,
            converter = ledgerState.currencyConverter,
            onSave = { isExpense, amountText, originalCurrency, merchant, category, note, timestampEpochMs ->
                ledgerViewModel.updateTransactionFull(
                    transactionId = txn.id,
                    isExpense = isExpense,
                    amountText = amountText,
                    originalCurrency = originalCurrency,
                    merchant = merchant,
                    category = category,
                    note = note,
                    timestampEpochMs = timestampEpochMs,
                )
            },
            onDelete = { ledgerViewModel.deleteTransaction(txn.id) },
            onClose = ledgerViewModel::closeDetail,
        )
    }

    if (ledgerState.showManualAddSheet) {
        ManualAddTransactionSheet(
            primaryCurrency = ledgerState.primaryCurrency,
            converter = ledgerState.currencyConverter,
            availableAccounts = ledgerState.availableAccounts,
            onAddCustomAccount = ledgerViewModel::addCustomAccount,
            onSave = ledgerViewModel::saveManualTransaction,
            onClose = ledgerViewModel::closeManualAdd,
        )
    }
}

@Composable
private fun CalicoBottomDock(
    currentTab: CalicoTab,
    onSelectTab: (CalicoTab) -> Unit,
    onQuickAdd: () -> Unit,
) {
    val colors = CalicoTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.surface.copy(alpha = 0.96f))
            .navigationBarsPadding(),
    ) {
        HorizontalDivider(color = colors.borderHairline)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            DockTabItem(
                tab = CalicoTab.LEDGER,
                selected = currentTab == CalicoTab.LEDGER,
                onClick = { onSelectTab(CalicoTab.LEDGER) },
                modifier = Modifier.weight(1f),
            )
            DockTabItem(
                tab = CalicoTab.AI_NOTES,
                selected = currentTab == CalicoTab.AI_NOTES,
                onClick = { onSelectTab(CalicoTab.AI_NOTES) },
                modifier = Modifier.weight(1f),
            )

            Box(
                modifier = Modifier
                    .padding(horizontal = 8.dp)
                    .width(52.dp)
                    .height(38.dp)
                    .shadow(
                        elevation = 6.dp,
                        shape = RoundedCornerShape(15.dp),
                        ambientColor = colors.primary.copy(alpha = 0.45f),
                        spotColor = colors.primary.copy(alpha = 0.45f),
                    )
                    .clip(RoundedCornerShape(15.dp))
                    .background(Brush.linearGradient(colors.heroGradient))
                    .clickable(onClick = onQuickAdd),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = "手动记一笔",
                    tint = Color.White,
                    modifier = Modifier.size(22.dp),
                )
            }

            DockTabItem(
                tab = CalicoTab.CAPTURE,
                selected = currentTab == CalicoTab.CAPTURE,
                onClick = { onSelectTab(CalicoTab.CAPTURE) },
                modifier = Modifier.weight(1f),
            )
            DockTabItem(
                tab = CalicoTab.SETTINGS,
                selected = currentTab == CalicoTab.SETTINGS,
                onClick = { onSelectTab(CalicoTab.SETTINGS) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun DockTabItem(
    tab: CalicoTab,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = CalicoTheme.colors
    val tint = if (selected) colors.primary else colors.textMuted.copy(alpha = 0.85f)
    Column(
        modifier = modifier
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
                onClick = onClick,
            )
            .padding(vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Icon(
            imageVector = tab.icon,
            contentDescription = tab.labelZh,
            tint = tint,
            modifier = Modifier.size(21.dp),
        )
        Text(
            text = tab.labelZh,
            fontSize = 10.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = tint,
        )
    }
}
