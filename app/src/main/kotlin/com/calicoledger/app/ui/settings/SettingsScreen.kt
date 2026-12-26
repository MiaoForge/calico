package com.calicoledger.app.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.CurrencyExchange
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.calicoledger.app.BuildConfig
import com.calicoledger.app.R
import com.calicoledger.app.data.ThemeMode
import com.calicoledger.app.ui.capture.CaptureCenterUiState
import com.calicoledger.app.ui.components.CaptureChannelStatusCalculator
import com.calicoledger.app.ui.theme.CalicoTheme
import com.calicoledger.app.ui.theme.TabularAmountStyle
import com.calicoledger.capture.base.CaptureChannelType
import com.calicoledger.core.model.CurrencyCode
import com.calicoledger.core.model.CurrencyRate
import com.calicoledger.core.model.MoneyAmount
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.LocalDate

@Composable
fun SettingsScreen(
    state: SettingsUiState,
    captureState: CaptureCenterUiState,
    openPermissionsSheetNonce: Int = 0,
    onSelectPrimaryCurrency: (CurrencyCode) -> Unit,
    onSelectSecondaryCurrency: (CurrencyCode) -> Unit,
    onUpdateBudget: (String) -> Unit,
    onOverrideRate: (CurrencyCode, CurrencyCode, String) -> Unit,
    onRefreshRates: () -> Unit,
    onSelectThemeMode: (ThemeMode) -> Unit,
    onToggleAiEnabled: (Boolean) -> Unit,
    onAiBaseUrlChange: (String) -> Unit,
    onAiModelChange: (String) -> Unit,
    onApiKeyChange: (String) -> Unit,
    onSaveAiSettings: () -> Unit,
    onClearApiKey: () -> Unit,
    onTestConnection: () -> Unit,
    onRemoveMerchantCategoryRule: (String) -> Unit,
    onClearMerchantCategoryRules: () -> Unit,
    onRefreshAlertPermissions: () -> Unit,
    onToggleBannerAlert: (Boolean) -> Unit,
    onToggleFloatingConfirm: (Boolean) -> Unit,
    onNotificationPermissionResult: (Boolean) -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onOpenOverlaySettings: () -> Unit,
    onRefreshCapturePermissions: () -> Unit,
    onToggleCaptureChannel: (CaptureChannelType, Boolean) -> Unit,
    onRequestChannelSettings: (CaptureChannelType) -> Unit,
    onOpenAppDetailsSettings: () -> Unit,
    onSmsPermissionResult: (granted: Boolean, permanentlyDenied: Boolean) -> Unit,
    onDismissSmsDeniedDialog: () -> Unit,
    onScreenshotPermissionResult: (granted: Boolean, permanentlyDenied: Boolean) -> Unit,
    onDismissScreenshotDeniedDialog: () -> Unit,
    onRefreshUpdateInstallPermission: () -> Unit,
    onToggleIncludeRcUpdates: (Boolean) -> Unit,
    onCheckForUpdate: () -> Unit,
    onDownloadUpdate: () -> Unit,
    onInstallUpdate: () -> Unit,
    onOpenUnknownSourcesSettings: () -> Unit,
    onRefreshDiagLogs: () -> Unit,
    onToggleDiagLogging: (Boolean) -> Unit,
    onClearDiagLogs: () -> Unit,
    onBuildDiagLogExport: () -> Pair<String, Int>,
    onDiagLogExported: (Int) -> Unit,
    onBuildExportCsv: suspend () -> Pair<String, Int>,
    onExportDone: (Int) -> Unit,
    onExportFailed: () -> Unit,
    onImportBillBytes: (ByteArray) -> Unit,
    onImportFailed: () -> Unit,
    onClearAllLedgerData: () -> Unit,
    onReplayOnboarding: () -> Unit,
    onDebugSimulateCapture: () -> Unit,
    onDebugSimulateDedup: () -> Unit,
    onDebugDelayedCapture: () -> Unit,
    onDebugLoadSamples: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = CalicoTheme.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var showPrimaryPicker by remember { mutableStateOf(false) }
    var showSecondaryPicker by remember { mutableStateOf(false) }
    var showThemePicker by remember { mutableStateOf(false) }
    var showBudgetDialog by remember { mutableStateOf(false) }
    var showFxRatesSheet by remember { mutableStateOf(false) }
    var editingRate by remember { mutableStateOf<CurrencyRate?>(null) }
    var showAiSheet by remember { mutableStateOf(false) }
    var showMerchantRulesSheet by remember { mutableStateOf(false) }
    var showAlertSheet by remember { mutableStateOf(false) }
    var showPermissionsSheet by remember { mutableStateOf(false) }
    var showClearLedgerDialog by remember { mutableStateOf(false) }
    var showUpdateSheet by remember { mutableStateOf(false) }
    var showDiagLogSheet by remember { mutableStateOf(false) }
    var showAboutDialog by remember { mutableStateOf(false) }
    var showDebugDialog by remember { mutableStateOf(false) }

    LaunchedEffect(openPermissionsSheetNonce) {
        if (openPermissionsSheetNonce > 0) {
            showPermissionsSheet = true
        }
    }

    val exportCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv"),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val (csvContent, count) = onBuildExportCsv()
                runCatching {
                    withContext(Dispatchers.IO) {
                        val stream = context.contentResolver.openOutputStream(uri, "wt")
                            ?: throw IOException("Output stream unavailable")
                        stream.bufferedWriter(Charsets.UTF_8).use {
                            it.write("\uFEFF")
                            it.write(csvContent)
                        }
                    }
                }.onSuccess {
                    onExportDone(count)
                }.onFailure {
                    onExportFailed()
                }
            }
        }
    }

    val importBillLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val bytes = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    }.getOrNull()
                }
                if (bytes != null) {
                    onImportBillBytes(bytes)
                } else {
                    onImportFailed()
                }
            }
        }
    }

    val exportDiagLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val (text, count) = onBuildDiagLogExport()
                runCatching {
                    withContext(Dispatchers.IO) {
                        val stream = context.contentResolver.openOutputStream(uri, "wt")
                            ?: throw IOException("Output stream unavailable")
                        stream.bufferedWriter(Charsets.UTF_8).use {
                            it.write(text)
                        }
                    }
                }.onSuccess {
                    onDiagLogExported(count)
                }.onFailure {
                    onExportFailed()
                }
            }
        }
    }

    val fxSummary = remember(state.currencyRates, state.primaryCurrency, state.secondaryCurrency) {
        val direct = state.currencyRates.firstOrNull {
            it.baseCurrency == state.secondaryCurrency && it.quoteCurrency == state.primaryCurrency
        } ?: state.currencyRates.firstOrNull()
        direct?.let { "1 ${it.baseCurrency.code} ≈ ${formatRateForDisplay(it.rateDecimal)} ${it.quoteCurrency.code}" }
            ?: "点击查看"
    }

    // Fixed-viewport Tab 4: compact fixed top card + inner-scrollable grouped menu list.
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
            .padding(top = 8.dp, bottom = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("设置", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)

        // Compact warm gradient status card
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(Brush.linearGradient(colors.heroGradient))
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Image(
                painter = painterResource(R.drawable.calico_mascot_main),
                contentDescription = "小三花",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .border(1.5.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(14.dp)),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text("三花账本", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color.White)
                Spacer(Modifier.height(1.dp))
                Text(
                    text = "本地隐私记账，已守护 ${state.transactionCount} 笔",
                    style = TabularAmountStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Normal),
                    color = Color.White.copy(alpha = 0.88f),
                )
            }
        }

        // Bounded inner-scrollable grouped menu list
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Group 1: 通用
            SettingsMenuGroup(title = "通用") {
                SettingsMenuRow(
                    icon = Icons.Rounded.Payments,
                    tint = Color(0xFFE87A3E),
                    title = "主货币",
                    value = "${state.primaryCurrency.displayNameZh} (${state.primaryCurrency.code})",
                    onClick = { showPrimaryPicker = true },
                )
                MenuDivider()
                SettingsMenuRow(
                    icon = Icons.Rounded.CurrencyExchange,
                    tint = Color(0xFF0EA5E9),
                    title = "副货币",
                    value = "${state.secondaryCurrency.displayNameZh} (${state.secondaryCurrency.code})",
                    onClick = { showSecondaryPicker = true },
                )
                MenuDivider()
                SettingsMenuRow(
                    icon = Icons.Rounded.SwapHoriz,
                    tint = Color(0xFF10B981),
                    title = "参考汇率",
                    value = fxSummary,
                    onClick = { showFxRatesSheet = true },
                )
                MenuDivider()
                SettingsMenuRow(
                    icon = Icons.Rounded.AccountBalanceWallet,
                    tint = Color(0xFFF59E0B),
                    title = "月度预算",
                    value = MoneyAmount(state.monthlyBudgetMinor, state.primaryCurrency).toDisplayString(),
                    onClick = { showBudgetDialog = true },
                )
                MenuDivider()
                SettingsMenuRow(
                    icon = Icons.Rounded.Palette,
                    tint = Color(0xFF8B5CF6),
                    title = "外观主题",
                    value = state.themeMode.displayNameZh,
                    onClick = { showThemePicker = true },
                )
            }

            // Group 2: 智能与记账
            SettingsMenuGroup(title = "智能与记账") {
                val activeCount = CaptureChannelStatusCalculator.countEffectiveEnabled(
                    channels = captureState.channels,
                    enabledChannels = captureState.enabledChannels,
                )
                val activeAutoCount = CaptureChannelStatusCalculator.countEffectiveEnabled(
                    channels = captureState.channels.filter {
                        it.type != CaptureChannelType.EMAIL_BILL &&
                            it.type != CaptureChannelType.CSV_IMPORT
                    },
                    enabledChannels = captureState.enabledChannels,
                )
                val permissionsSummary = if (activeAutoCount > 0) {
                    "已开启 $activeCount/${captureState.channels.size}"
                } else {
                    "去开启"
                }
                SettingsMenuRow(
                    icon = Icons.Rounded.Radar,
                    tint = Color(0xFF06B6D4),
                    title = "自动记账权限",
                    value = permissionsSummary,
                    onClick = { showPermissionsSheet = true },
                )
                MenuDivider()
                val alertSummary = when {
                    state.isFloatingOverlaySupported &&
                        state.floatingConfirmEnabled &&
                        state.isFloatingOverlayGranted -> "悬浮卡片"
                    state.captureBannerAlertEnabled && state.isNotificationAlertPermitted -> "顶部横幅"
                    else -> "未开启"
                }
                SettingsMenuRow(
                    icon = Icons.Rounded.NotificationsActive,
                    tint = Color(0xFFF97316),
                    title = "后台即时弹窗",
                    value = alertSummary,
                    onClick = { showAlertSheet = true },
                )
                MenuDivider()
                SettingsMenuRow(
                    icon = Icons.Rounded.AutoAwesome,
                    tint = Color(0xFFE87A3E),
                    title = "AI 助手",
                    value = if (state.aiEnabled) "已开启" else "未开启",
                    onClick = { showAiSheet = true },
                )
                MenuDivider()
                SettingsMenuRow(
                    icon = Icons.Rounded.Bookmarks,
                    tint = Color(0xFF8B5CF6),
                    title = "分类记忆规则",
                    value = if (state.merchantCategoryRules.isEmpty()) "暂无" else "已记忆 ${state.merchantCategoryRules.size} 条",
                    onClick = { showMerchantRulesSheet = true },
                )
            }

            // Group 3: 数据与备份
            SettingsMenuGroup(title = "数据与备份") {
                SettingsMenuRow(
                    icon = Icons.Rounded.Download,
                    tint = Color(0xFF10B981),
                    title = "导出双币账单 (CSV)",
                    value = "",
                    onClick = { exportCsvLauncher.launch("calico_ledger_export.csv") },
                )
                MenuDivider()
                SettingsMenuRow(
                    icon = Icons.Rounded.UploadFile,
                    tint = Color(0xFF3B82F6),
                    title = "导入账单 (CSV / XLSX)",
                    value = "",
                    onClick = { importBillLauncher.launch(arrayOf("*/*")) },
                )
                MenuDivider()
                SettingsMenuRow(
                    icon = Icons.Rounded.DeleteForever,
                    tint = colors.alert,
                    title = "清空本地账单",
                    titleColor = colors.alert,
                    value = "",
                    showChevron = false,
                    onClick = { showClearLedgerDialog = true },
                )
            }

            // Group 4: 其他
            SettingsMenuGroup(title = "其他") {
                SettingsMenuRow(
                    icon = Icons.Rounded.Explore,
                    tint = Color(0xFFEC4899),
                    title = "新手引导",
                    value = "查看",
                    onClick = onReplayOnboarding,
                )
                MenuDivider()
                SettingsMenuRow(
                    icon = Icons.Rounded.SystemUpdate,
                    tint = Color(0xFFE87A3E),
                    title = "检查更新",
                    value = if (state.updateCandidate != null) "发现新版本" else "v${BuildConfig.VERSION_NAME}",
                    valueColor = if (state.updateCandidate != null) colors.primary else null,
                    onClick = { showUpdateSheet = true },
                )
                MenuDivider()
                SettingsMenuRow(
                    icon = Icons.Rounded.BugReport,
                    tint = Color(0xFF0EA5E9),
                    title = "诊断日志",
                    value = if (state.diagLoggingEnabled) "已开启" else "已关闭",
                    onClick = { showDiagLogSheet = true },
                )
                MenuDivider()
                SettingsMenuRow(
                    icon = Icons.Rounded.Info,
                    tint = Color(0xFF8C7A6C),
                    title = "关于三花账本",
                    value = "v${BuildConfig.VERSION_NAME}",
                    showChevron = false,
                    onClick = { showAboutDialog = true },
                )
                if (BuildConfig.DEBUG) {
                    MenuDivider()
                    SettingsMenuRow(
                        icon = Icons.Rounded.Build,
                        tint = Color(0xFF6366F1),
                        title = "调试工具",
                        value = "",
                        onClick = { showDebugDialog = true },
                    )
                }
            }

            Spacer(Modifier.height(4.dp))
        }
    }

    if (showPrimaryPicker) {
        SingleChoiceDialog(
            title = "选择主货币",
            options = CurrencyCode.entries.map { it to "${it.displayNameZh} ${it.code} (${it.symbol})" },
            selected = state.primaryCurrency,
            onSelect = onSelectPrimaryCurrency,
            onDismiss = { showPrimaryPicker = false },
        )
    }

    if (showSecondaryPicker) {
        SingleChoiceDialog(
            title = "选择副货币",
            options = CurrencyCode.entries.map { it to "${it.displayNameZh} ${it.code} (${it.symbol})" },
            selected = state.secondaryCurrency,
            onSelect = onSelectSecondaryCurrency,
            onDismiss = { showSecondaryPicker = false },
        )
    }

    if (showThemePicker) {
        SingleChoiceDialog(
            title = "选择外观主题",
            options = ThemeMode.entries.map { it to it.displayNameZh },
            selected = state.themeMode,
            onSelect = onSelectThemeMode,
            onDismiss = { showThemePicker = false },
        )
    }

    if (showBudgetDialog) {
        SingleValueEditDialog(
            title = "修改月度预算 (${state.primaryCurrency.code})",
            initialValue = MoneyAmount(state.monthlyBudgetMinor, state.primaryCurrency).toBigDecimal().toPlainString(),
            onDismiss = { showBudgetDialog = false },
            onConfirm = {
                onUpdateBudget(it)
                showBudgetDialog = false
            },
        )
    }

    if (showFxRatesSheet) {
        FxRatesBottomSheet(
            rates = state.currencyRates,
            onEditRate = { editingRate = it },
            onRefreshRates = onRefreshRates,
            onClose = { showFxRatesSheet = false },
        )
    }

    editingRate?.let { rate ->
        SingleValueEditDialog(
            title = "微调汇率 1 ${rate.baseCurrency.code} 兑换 ${rate.quoteCurrency.code}",
            initialValue = rate.rateDecimal,
            onDismiss = { editingRate = null },
            onConfirm = {
                onOverrideRate(rate.baseCurrency, rate.quoteCurrency, it)
                editingRate = null
            },
        )
    }

    if (showAiSheet) {
        AiSettingsBottomSheet(
            state = state,
            onToggleAiEnabled = onToggleAiEnabled,
            onAiBaseUrlChange = onAiBaseUrlChange,
            onAiModelChange = onAiModelChange,
            onApiKeyChange = onApiKeyChange,
            onSaveAiSettings = onSaveAiSettings,
            onClearApiKey = onClearApiKey,
            onTestConnection = onTestConnection,
            onClose = { showAiSheet = false },
        )
    }

    if (showMerchantRulesSheet) {
        MerchantCategoryRulesBottomSheet(
            rules = state.merchantCategoryRules,
            onDeleteRule = onRemoveMerchantCategoryRule,
            onClearAll = onClearMerchantCategoryRules,
            onClose = { showMerchantRulesSheet = false },
        )
    }

    if (showClearLedgerDialog) {
        ClearAllLedgerDataDialog(
            transactionCount = state.transactionCount,
            onConfirm = {
                showClearLedgerDialog = false
                onClearAllLedgerData()
            },
            onDismiss = { showClearLedgerDialog = false },
        )
    }

    if (showPermissionsSheet) {
        CapturePermissionsBottomSheet(
            captureState = captureState,
            onRefreshPermissions = onRefreshCapturePermissions,
            onToggleChannel = onToggleCaptureChannel,
            onRequestChannelSettings = onRequestChannelSettings,
            onOpenAppDetailsSettings = onOpenAppDetailsSettings,
            onSmsPermissionResult = onSmsPermissionResult,
            onDismissSmsDeniedDialog = onDismissSmsDeniedDialog,
            onScreenshotPermissionResult = onScreenshotPermissionResult,
            onDismissScreenshotDeniedDialog = onDismissScreenshotDeniedDialog,
            onClose = { showPermissionsSheet = false },
        )
    }

    if (showAlertSheet) {
        CaptureAlertSettingsBottomSheet(
            state = state,
            onRefreshPermissions = onRefreshAlertPermissions,
            onToggleBannerAlert = onToggleBannerAlert,
            onToggleFloatingConfirm = onToggleFloatingConfirm,
            onNotificationPermissionResult = onNotificationPermissionResult,
            onOpenNotificationSettings = onOpenNotificationSettings,
            onOpenOverlaySettings = onOpenOverlaySettings,
            onClose = { showAlertSheet = false },
        )
    }

    if (showUpdateSheet) {
        AppUpdateBottomSheet(
            state = state,
            onRefreshInstallPermission = onRefreshUpdateInstallPermission,
            onToggleIncludeRcUpdates = onToggleIncludeRcUpdates,
            onCheckForUpdate = onCheckForUpdate,
            onDownloadUpdate = onDownloadUpdate,
            onInstallUpdate = onInstallUpdate,
            onOpenUnknownSourcesSettings = onOpenUnknownSourcesSettings,
            onClose = { showUpdateSheet = false },
        )
    }

    if (showDiagLogSheet) {
        DiagLogBottomSheet(
            state = state,
            onRefreshDiagLogs = onRefreshDiagLogs,
            onToggleDiagLogging = onToggleDiagLogging,
            onClearDiagLogs = onClearDiagLogs,
            onExportDiagLogs = {
                exportDiagLauncher.launch("calico-diag-${LocalDate.now()}.log")
            },
            onClose = { showDiagLogSheet = false },
        )
    }

    if (showAboutDialog) {
        AboutPrivacyDialog(onDismiss = { showAboutDialog = false })
    }

    if (showDebugDialog && BuildConfig.DEBUG) {
        DebugToolsDialog(
            onSimulateCapture = onDebugSimulateCapture,
            onSimulateDedup = onDebugSimulateDedup,
            onDelayedBackgroundCapture = onDebugDelayedCapture,
            onLoadSamples = onDebugLoadSamples,
            onDismiss = { showDebugDialog = false },
        )
    }
}

@Composable
private fun SettingsMenuGroup(
    title: String,
    content: @Composable () -> Unit,
) {
    val colors = CalicoTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = title,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = colors.textMuted,
            modifier = Modifier.padding(start = 6.dp),
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(colors.surface)
                .border(1.dp, colors.borderHairline, RoundedCornerShape(22.dp)),
        ) {
            content()
        }
    }
}

@Composable
private fun SettingsMenuRow(
    icon: ImageVector,
    tint: Color,
    title: String,
    value: String,
    titleColor: Color? = null,
    valueColor: Color? = null,
    showChevron: Boolean = true,
    onClick: () -> Unit,
) {
    val colors = CalicoTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        Box(
            modifier = Modifier
                .size(30.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(tint.copy(alpha = if (colors.isDark) 0.18f else 0.12f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(17.dp),
            )
        }
        Text(
            text = title,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.Medium,
            color = titleColor ?: colors.textPrimary,
            modifier = Modifier.weight(1f),
        )
        if (value.isNotEmpty()) {
            Text(
                text = value,
                style = TabularAmountStyle.copy(
                    fontSize = 12.sp,
                    fontWeight = if (valueColor != null) FontWeight.Bold else FontWeight.Normal,
                ),
                color = valueColor ?: colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (showChevron) {
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = colors.textMuted,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun MenuDivider() {
    HorizontalDivider(
        color = CalicoTheme.colors.borderHairline.copy(alpha = 0.75f),
        modifier = Modifier.padding(start = 55.dp, end = 14.dp),
    )
}
