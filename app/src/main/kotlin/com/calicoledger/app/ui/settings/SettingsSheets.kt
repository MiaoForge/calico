package com.calicoledger.app.ui.settings

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.ImageSearch
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.ActivityCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.calicoledger.app.BuildConfig
import com.calicoledger.app.ui.capture.CaptureCenterUiState
import com.calicoledger.app.ui.components.CalicoSwitch
import com.calicoledger.app.ui.components.CaptureChannelStatusCalculator
import com.calicoledger.app.ui.components.CategoryIconBadge
import com.calicoledger.app.ui.components.ChannelPermissionGuideDialog
import com.calicoledger.app.ui.components.RestrictedSettingsGuideDialog
import com.calicoledger.app.ui.components.findActivity
import com.calicoledger.app.ui.theme.CalicoTheme
import com.calicoledger.app.ui.theme.TabularAmountStyle
import com.calicoledger.app.update.UpdateDownloadState
import com.calicoledger.app.update.formatUpdateDownloadProgress
import com.calicoledger.capture.base.CaptureChannelDescriptor
import com.calicoledger.capture.base.CaptureChannelType
import com.calicoledger.core.model.CurrencyRate
import com.calicoledger.core.model.TransactionCategory
import java.math.BigDecimal
import java.math.RoundingMode

internal fun formatRateForDisplay(rateDecimal: String): String =
    runCatching {
        BigDecimal(rateDecimal.trim())
            .setScale(4, RoundingMode.HALF_UP)
            .stripTrailingZeros()
            .toPlainString()
    }.getOrDefault(rateDecimal)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FxRatesBottomSheet(
    rates: List<CurrencyRate>,
    onEditRate: (CurrencyRate) -> Unit,
    onRefreshRates: () -> Unit,
    onClose: () -> Unit,
) {
    val colors = CalicoTheme.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = sheetState,
        containerColor = colors.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("参考汇率", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(colors.primary.copy(alpha = 0.12f))
                        .clickable(onClick = onRefreshRates)
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, tint = colors.primary, modifier = Modifier.size(14.dp))
                    Text("立即刷新", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = colors.primary)
                }
            }
            Text(
                text = "点击任意汇率可手动微调，历史账单按记账时汇率锁定。",
                fontSize = 11.5.sp,
                color = colors.textSecondary,
            )

            rates.forEach { rate ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(colors.canvas)
                        .clickable { onEditRate(rate) }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "1 ${rate.baseCurrency.code} 兑换 ${rate.quoteCurrency.code}",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = colors.textPrimary,
                        )
                        if (rate.isManualOverride) {
                            Text(
                                text = "手动",
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = colors.primary,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(colors.primary.copy(alpha = 0.12f))
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                    Text(
                        text = formatRateForDisplay(rate.rateDecimal),
                        style = TabularAmountStyle.copy(fontSize = 13.5.sp),
                        color = colors.textSecondary,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AiSettingsBottomSheet(
    state: SettingsUiState,
    onToggleAiEnabled: (Boolean) -> Unit,
    onAiBaseUrlChange: (String) -> Unit,
    onAiModelChange: (String) -> Unit,
    onApiKeyChange: (String) -> Unit,
    onSaveAiSettings: () -> Unit,
    onClearApiKey: () -> Unit,
    onTestConnection: () -> Unit,
    onClose: () -> Unit,
) {
    val colors = CalicoTheme.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = sheetState,
        containerColor = colors.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("AI 助手设置", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                IconButton(onClick = onClose, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Rounded.Close, contentDescription = "关闭", tint = colors.textMuted)
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(colors.canvas)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("启用 AI 辅助解析与洞察", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                    Text("关闭时使用本地规则自动分类", fontSize = 11.sp, color = colors.textMuted)
                }
                Spacer(Modifier.width(8.dp))
                CalicoSwitch(
                    checked = state.aiEnabled,
                    onCheckedChange = onToggleAiEnabled,
                )
            }

            OutlinedTextField(
                value = state.aiBaseUrlInput,
                onValueChange = onAiBaseUrlChange,
                label = { Text("服务地址") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
                colors = sheetFieldColors(),
            )

            OutlinedTextField(
                value = state.aiModelInput,
                onValueChange = onAiModelChange,
                label = { Text("模型名称") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
                colors = sheetFieldColors(),
            )

            if (state.discoveredModels.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    state.discoveredModels.forEach { modelId ->
                        val selected = modelId == state.aiModelInput
                        Text(
                            text = modelId,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (selected) Color.White else colors.primary,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(if (selected) colors.primary else colors.primary.copy(alpha = 0.1f))
                                .clickable { onAiModelChange(modelId) }
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                }
            }

            OutlinedTextField(
                value = state.apiKeyInput,
                onValueChange = onApiKeyChange,
                label = {
                    Text(
                        if (state.hasStoredApiKey) "API Key（已加密保存，留空不修改）" else "API Key（本地服务可留空）",
                    )
                },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
                colors = sheetFieldColors(),
            )

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = onTestConnection,
                    enabled = !state.isTestingConnection,
                    shape = CircleShape,
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp),
                ) {
                    if (state.isTestingConnection) {
                        CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(6.dp))
                    }
                    Text("测试连接并获取模型", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                }
                Button(
                    onClick = {
                        onSaveAiSettings()
                        onClose()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = Color.White),
                    shape = CircleShape,
                    modifier = Modifier.height(44.dp),
                ) {
                    Text("保存", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }

            if (state.hasStoredApiKey) {
                Text(
                    text = "清除已保存的 API Key",
                    fontSize = 11.5.sp,
                    color = colors.alert,
                    modifier = Modifier.clickable(onClick = onClearApiKey),
                )
            }

            state.connectionTestMessage?.let { msg ->
                val ok = state.connectionTestSuccess == true
                Text(
                    text = msg,
                    fontSize = 11.5.sp,
                    color = if (ok) colors.income else colors.alert,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background((if (ok) colors.income else colors.alert).copy(alpha = 0.1f))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
        }
    }
}

@Composable
internal fun <T> SingleChoiceDialog(
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = CalicoTheme.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = { Text(title, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                options.forEach { (value, label) ->
                    val active = value == selected
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (active) colors.primary.copy(alpha = 0.1f) else Color.Transparent)
                            .clickable {
                                onSelect(value)
                                onDismiss()
                            }
                            .padding(horizontal = 12.dp, vertical = 11.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = label,
                            fontSize = 13.5.sp,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            color = if (active) colors.primary else colors.textPrimary,
                        )
                        if (active) {
                            Icon(Icons.Rounded.Check, contentDescription = null, tint = colors.primary, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("关闭", color = colors.textSecondary)
            }
        },
    )
}

@Composable
internal fun SingleValueEditDialog(
    title: String,
    initialValue: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    val colors = CalicoTheme.colors
    var value by remember { mutableStateOf(initialValue) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = { Text(title, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = sheetFieldColors(),
            )
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(value) },
                colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = Color.White),
                shape = CircleShape,
            ) {
                Text("保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = colors.textSecondary)
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DiagLogBottomSheet(
    state: SettingsUiState,
    onRefreshDiagLogs: () -> Unit,
    onToggleDiagLogging: (Boolean) -> Unit,
    onClearDiagLogs: () -> Unit,
    onExportDiagLogs: () -> Unit,
    onClose: () -> Unit,
) {
    val colors = CalicoTheme.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    LaunchedEffect(Unit) {
        onRefreshDiagLogs()
    }

    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = sheetState,
        containerColor = colors.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("诊断日志", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                IconButton(onClick = onClose, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Rounded.Close, contentDescription = "关闭", tint = colors.textMuted)
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(colors.primary.copy(alpha = 0.08f))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Shield,
                    contentDescription = null,
                    tint = colors.primary,
                    modifier = Modifier.size(16.dp).padding(top = 1.dp),
                )
                Text(
                    text = "仅记录运行状态、通道命中与错误码，绝不记录金额、商户、卡号或短信原文。",
                    fontSize = 11.5.sp,
                    lineHeight = 16.sp,
                    color = colors.textSecondary,
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(colors.canvas)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "开启本地诊断日志",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.textPrimary,
                    )
                    Text(
                        text = "已记录 ${state.diagLogCount} 条，最多保留 2000 条",
                        style = TabularAmountStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Normal),
                        color = colors.textMuted,
                    )
                }
                Spacer(Modifier.width(8.dp))
                CalicoSwitch(
                    checked = state.diagLoggingEnabled,
                    onCheckedChange = onToggleDiagLogging,
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 120.dp, max = 240.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF1E1B18))
                    .padding(12.dp),
            ) {
                if (state.diagLogPreviewLines.isEmpty()) {
                    Text(
                        text = "暂无诊断记录",
                        fontSize = 11.5.sp,
                        color = Color(0xFF9C8F84),
                        modifier = Modifier.align(Alignment.Center),
                    )
                } else {
                    Text(
                        text = state.diagLogPreviewLines.joinToString("\n"),
                        fontSize = 10.sp,
                        lineHeight = 14.sp,
                        fontFamily = FontFamily.Monospace,
                        color = Color(0xFFE7DFD7),
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = onClearDiagLogs,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.surfaceMuted,
                        contentColor = colors.textSecondary,
                    ),
                    shape = CircleShape,
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp),
                ) {
                    Text("清空日志", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
                Button(
                    onClick = onExportDiagLogs,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.primary,
                        contentColor = Color.White,
                    ),
                    shape = CircleShape,
                    modifier = Modifier
                        .weight(1.25f)
                        .height(44.dp),
                ) {
                    Text("导出日志文件", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
internal fun AboutPrivacyDialog(onDismiss: () -> Unit) {
    val colors = CalicoTheme.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Rounded.Shield, contentDescription = null, tint = colors.primary, modifier = Modifier.size(20.dp))
                Text("关于三花账本", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("版本 v${BuildConfig.VERSION_NAME}", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = colors.primary)
                Text(
                    text = "所有账单默认仅保存在你的手机本地；密钥经系统安全加密存储；发送给 AI 助手的文本会先在本地移除余额、手机号和证件号。",
                    fontSize = 12.5.sp,
                    lineHeight = 19.sp,
                    color = colors.textSecondary,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = Color.White),
                shape = CircleShape,
            ) {
                Text("知道了")
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AppUpdateBottomSheet(
    state: SettingsUiState,
    onRefreshInstallPermission: () -> Unit,
    onToggleIncludeRcUpdates: (Boolean) -> Unit,
    onCheckForUpdate: () -> Unit,
    onDownloadUpdate: () -> Unit,
    onInstallUpdate: () -> Unit,
    onOpenUnknownSourcesSettings: () -> Unit,
    onClose: () -> Unit,
) {
    val colors = CalicoTheme.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner) {
        onRefreshInstallPermission()
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                onRefreshInstallPermission()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = sheetState,
        containerColor = colors.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("检查更新", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                IconButton(onClick = onClose, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Rounded.Close, contentDescription = "关闭", tint = colors.textMuted)
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(colors.canvas)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("当前版本", fontSize = 13.sp, color = colors.textSecondary)
                Text(
                    text = "v${BuildConfig.VERSION_NAME}",
                    style = TabularAmountStyle.copy(fontSize = 13.5.sp, fontWeight = FontWeight.Bold),
                    color = colors.textPrimary,
                )
            }

            if (!state.isSelfUpdateSupported) {
                Text(
                    text = "当前为商店合规版，请通过应用商店获取更新。",
                    fontSize = 12.5.sp,
                    color = colors.textSecondary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(colors.canvas)
                        .padding(14.dp),
                )
                return@Column
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(colors.canvas)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("接收预览版 (RC) 更新", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                    Text("抢先体验新功能，稳定性略低于正式版", fontSize = 10.5.sp, color = colors.textMuted)
                }
                Spacer(Modifier.width(8.dp))
                CalicoSwitch(
                    checked = state.includeRcUpdates,
                    onCheckedChange = onToggleIncludeRcUpdates,
                )
            }

            val candidate = state.updateCandidate
            if (candidate != null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(colors.canvas)
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = candidate.tagName,
                            style = TabularAmountStyle.copy(fontSize = 15.sp, fontWeight = FontWeight.Bold),
                            color = colors.primary,
                        )
                        if (candidate.isPrerelease) {
                            Text(
                                text = "预览版",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = colors.primary,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(colors.primary.copy(alpha = 0.14f))
                                    .padding(horizontal = 7.dp, vertical = 2.dp),
                            )
                        }
                    }

                    if (candidate.releaseNotes.isNotBlank()) {
                        Text(
                            text = candidate.releaseNotes,
                            fontSize = 11.5.sp,
                            lineHeight = 17.sp,
                            color = colors.textSecondary,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(110.dp)
                                .verticalScroll(rememberScrollState()),
                        )
                    }

                    when (val dlState = state.updateDownloadState) {
                        is UpdateDownloadState.Downloading -> {
                            LinearProgressIndicator(
                                progress = { dlState.progressPercent / 100f },
                                color = colors.primary,
                                trackColor = colors.surfaceMuted,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Text(
                                text = formatUpdateDownloadProgress(
                                    progressPercent = dlState.progressPercent,
                                    downloadedBytes = dlState.downloadedBytes,
                                    totalBytes = dlState.totalBytes,
                                ),
                                style = TabularAmountStyle.copy(fontSize = 11.sp),
                                color = colors.textMuted,
                            )
                        }

                        UpdateDownloadState.Verifying -> {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(14.dp), color = colors.primary)
                                Text("正在校验安装包完整性…", fontSize = 11.5.sp, color = colors.textSecondary)
                            }
                        }

                        is UpdateDownloadState.Failed -> {
                            Text(dlState.messageZh, fontSize = 11.5.sp, color = colors.alert)
                        }

                        is UpdateDownloadState.ReadyToInstall -> {
                            if (!state.canInstallUnknownApps) {
                                Text(
                                    text = "安装前需要允许「安装未知应用」权限",
                                    fontSize = 11.sp,
                                    color = colors.primary,
                                    modifier = Modifier.clickable(onClick = onOpenUnknownSourcesSettings),
                                )
                            }
                        }

                        UpdateDownloadState.Idle -> Unit
                    }

                    when (state.updateDownloadState) {
                        is UpdateDownloadState.Downloading,
                        UpdateDownloadState.Verifying,
                        -> Unit

                        is UpdateDownloadState.ReadyToInstall -> {
                            Button(
                                onClick = {
                                    if (state.canInstallUnknownApps) {
                                        onInstallUpdate()
                                    } else {
                                        onOpenUnknownSourcesSettings()
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = Color.White),
                                shape = CircleShape,
                                modifier = Modifier.fillMaxWidth().height(44.dp),
                            ) {
                                Text(
                                    text = if (state.canInstallUnknownApps) "立即安装" else "去允许安装权限",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }

                        UpdateDownloadState.Idle,
                        is UpdateDownloadState.Failed,
                        -> {
                            Button(
                                onClick = onDownloadUpdate,
                                colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = Color.White),
                                shape = CircleShape,
                                modifier = Modifier.fillMaxWidth().height(44.dp),
                            ) {
                                Text("下载并更新", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            state.updateCheckMessage?.let { msg ->
                Text(
                    text = msg,
                    fontSize = 11.5.sp,
                    color = colors.textSecondary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.canvas)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }

            OutlinedButton(
                onClick = onCheckForUpdate,
                enabled = !state.isCheckingUpdate,
                shape = CircleShape,
                modifier = Modifier.fillMaxWidth().height(44.dp),
            ) {
                if (state.isCheckingUpdate) {
                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(6.dp))
                }
                Text("检查更新", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
internal fun DebugToolsDialog(
    onSimulateCapture: () -> Unit,
    onSimulateDedup: () -> Unit,
    onDelayedBackgroundCapture: () -> Unit,
    onLoadSamples: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = CalicoTheme.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = { Text("调试工具", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        onSimulateCapture()
                        onDismiss()
                    },
                    shape = CircleShape,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("模拟抓账")
                }
                OutlinedButton(
                    onClick = {
                        onSimulateDedup()
                        onDismiss()
                    },
                    shape = CircleShape,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("模拟去重")
                }
                OutlinedButton(
                    onClick = {
                        onDelayedBackgroundCapture()
                        onDismiss()
                    },
                    shape = CircleShape,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("测试后台弹窗（3秒后）")
                }
                OutlinedButton(
                    onClick = {
                        onLoadSamples()
                        onDismiss()
                    },
                    shape = CircleShape,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("加载示例账单")
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("关闭", color = colors.textSecondary)
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CaptureAlertSettingsBottomSheet(
    state: SettingsUiState,
    onRefreshPermissions: () -> Unit,
    onToggleBannerAlert: (Boolean) -> Unit,
    onToggleFloatingConfirm: (Boolean) -> Unit,
    onNotificationPermissionResult: (Boolean) -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onOpenOverlaySettings: () -> Unit,
    onClose: () -> Unit,
) {
    val colors = CalicoTheme.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner) {
        onRefreshPermissions()
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                onRefreshPermissions()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        onNotificationPermissionResult(granted)
        if (!granted) {
            onOpenNotificationSettings()
        }
    }

    fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            onOpenNotificationSettings()
        }
    }

    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = sheetState,
        containerColor = colors.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("后台即时弹窗", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                IconButton(onClick = onClose, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Rounded.Close, contentDescription = "关闭", tint = colors.textMuted)
                }
            }

            Text(
                text = "App 在后台识别到新账单时，可立即提醒你快速确认分类或忽略。",
                fontSize = 11.5.sp,
                color = colors.textSecondary,
            )

            // Option 1: Heads-up banner notification
            AlertOptionCard(
                title = "顶部横幅提醒",
                subtitle = "支持在通知栏直接点「确认入账」或「放过这笔」",
                statusLabel = if (state.isNotificationAlertPermitted) "已开启" else "去授权",
                isGranted = state.isNotificationAlertPermitted,
                checked = state.captureBannerAlertEnabled && state.isNotificationAlertPermitted,
                onStatusClick = {
                    if (!state.isNotificationAlertPermitted) {
                        requestNotificationPermission()
                    } else {
                        onOpenNotificationSettings()
                    }
                },
                onCheckedChange = { enable ->
                    if (enable && !state.isNotificationAlertPermitted) {
                        requestNotificationPermission()
                    } else {
                        onToggleBannerAlert(enable)
                    }
                },
            )

            // Option 2: Floating overlay card (personalFull only)
            if (state.isFloatingOverlaySupported) {
                AlertOptionCard(
                    title = "悬浮窗即时弹出",
                    subtitle = "在当前屏幕底部浮出轻卡片，可一键选分类并入账",
                    statusLabel = if (state.isFloatingOverlayGranted) "已授权" else "去开启",
                    isGranted = state.isFloatingOverlayGranted,
                    checked = state.floatingConfirmEnabled && state.isFloatingOverlayGranted,
                    onStatusClick = onOpenOverlaySettings,
                    onCheckedChange = { enable ->
                        if (enable && !state.isFloatingOverlayGranted) {
                            onOpenOverlaySettings()
                        } else {
                            onToggleFloatingConfirm(enable)
                        }
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CapturePermissionsBottomSheet(
    captureState: CaptureCenterUiState,
    onRefreshPermissions: () -> Unit,
    onToggleChannel: (CaptureChannelType, Boolean) -> Unit,
    onRequestChannelSettings: (CaptureChannelType) -> Unit,
    onOpenAppDetailsSettings: () -> Unit,
    onSmsPermissionResult: (granted: Boolean, permanentlyDenied: Boolean) -> Unit,
    onDismissSmsDeniedDialog: () -> Unit,
    onScreenshotPermissionResult: (granted: Boolean, permanentlyDenied: Boolean) -> Unit,
    onDismissScreenshotDeniedDialog: () -> Unit,
    onClose: () -> Unit,
) {
    val colors = CalicoTheme.colors
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var guideDialogChannel by remember { mutableStateOf<CaptureChannelType?>(null) }
    var showRestrictedGuideDialog by remember { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner) {
        onRefreshPermissions()
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                onRefreshPermissions()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val smsPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            onSmsPermissionResult(true, false)
        } else {
            val activity = context.findActivity()
            val showRationale = activity != null &&
                ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.RECEIVE_SMS)
            onSmsPermissionResult(false, !showRationale)
        }
    }

    val mediaPermissionName = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_IMAGES
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }

    val screenshotPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            onScreenshotPermissionResult(true, false)
        } else {
            val activity = context.findActivity()
            val showRationale = activity != null &&
                ActivityCompat.shouldShowRequestPermissionRationale(activity, mediaPermissionName)
            onScreenshotPermissionResult(false, !showRationale)
        }
    }

    val triggerChannelGrant: (CaptureChannelType) -> Unit = { type ->
        when (type) {
            CaptureChannelType.NOTIFICATION,
            CaptureChannelType.ACCESSIBILITY,
            -> guideDialogChannel = type

            CaptureChannelType.BANK_SMS -> smsPermissionLauncher.launch(Manifest.permission.RECEIVE_SMS)
            CaptureChannelType.SCREENSHOT_AUTO -> screenshotPermissionLauncher.launch(mediaPermissionName)
            else -> onRequestChannelSettings(type)
        }
    }

    val hasLockedRestrictedChannel = captureState.channels.any {
        (it.type == CaptureChannelType.NOTIFICATION || it.type == CaptureChannelType.ACCESSIBILITY) &&
            it.requiresRestrictedSettingsHint &&
            !it.isPermissionGranted
    }

    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = sheetState,
        containerColor = colors.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("自动记账权限", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                IconButton(onClick = onClose, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Rounded.Close, contentDescription = "关闭", tint = colors.textMuted)
                }
            }
            Text(
                text = "按需开启需要的识别通道，所有账单先在本地脱敏处理。",
                fontSize = 11.5.sp,
                color = colors.textSecondary,
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(colors.canvas)
                    .padding(horizontal = 12.dp, vertical = 4.dp),
            ) {
                captureState.channels.forEachIndexed { index, descriptor ->
                    if (index > 0) {
                        HorizontalDivider(color = colors.borderHairline.copy(alpha = 0.7f))
                    }
                    val effectivelyEnabled = CaptureChannelStatusCalculator.isEffectivelyEnabled(
                        descriptor = descriptor,
                        enabledChannels = captureState.enabledChannels,
                    )
                    SettingsChannelPermissionRow(
                        descriptor = descriptor,
                        enabled = effectivelyEnabled,
                        onToggle = { checked ->
                            if (checked && !descriptor.isPermissionGranted) {
                                triggerChannelGrant(descriptor.type)
                            } else {
                                onToggleChannel(descriptor.type, checked)
                            }
                        },
                        onGrantClick = { triggerChannelGrant(descriptor.type) },
                    )
                }
            }

            if (hasLockedRestrictedChannel) {
                Text(
                    text = "开关是灰色的点不动？查看解锁步骤 ›",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.primary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { showRestrictedGuideDialog = true }
                        .padding(vertical = 6.dp, horizontal = 4.dp),
                )
            }
        }
    }

    guideDialogChannel?.let { channel ->
        ChannelPermissionGuideDialog(
            channelType = channel,
            onDismiss = { guideDialogChannel = null },
            onProceed = {
                guideDialogChannel = null
                onRequestChannelSettings(channel)
            },
        )
    }

    if (showRestrictedGuideDialog) {
        RestrictedSettingsGuideDialog(
            onDismiss = { showRestrictedGuideDialog = false },
            onOpenAppInfo = {
                showRestrictedGuideDialog = false
                onOpenAppDetailsSettings()
            },
        )
    }

    if (captureState.showSmsDeniedDialog) {
        AlertDialog(
            onDismissRequest = onDismissSmsDeniedDialog,
            containerColor = colors.surface,
            title = { Text("短信权限尚未开启", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    text = if (captureState.smsDeniedPermanently) {
                        "系统已阻止再次弹窗授权，可前往应用权限页手动开启短信权限。"
                    } else {
                        "暂不开启也可正常手动记账和导入账单，需要时可随时前往应用权限页开启。"
                    },
                    fontSize = 13.sp,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDismissSmsDeniedDialog()
                        onOpenAppDetailsSettings()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = colors.primary),
                ) {
                    Text("打开应用信息")
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissSmsDeniedDialog) {
                    Text("稍后再说")
                }
            },
        )
    }

    if (captureState.showScreenshotDeniedDialog) {
        AlertDialog(
            onDismissRequest = onDismissScreenshotDeniedDialog,
            containerColor = colors.surface,
            title = { Text("相册权限尚未开启", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    text = if (captureState.screenshotDeniedPermanently) {
                        "系统已阻止再次弹窗授权，可前往应用权限页开启照片访问权限，也可直接使用「顺风耳」里的「截图记账」无需权限。"
                    } else {
                        "不开启也可随时使用「顺风耳」里的「截图记账」或系统分享菜单，完全不需要相册权限。"
                    },
                    fontSize = 13.sp,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDismissScreenshotDeniedDialog()
                        onOpenAppDetailsSettings()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = colors.primary),
                ) {
                    Text("打开应用信息")
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissScreenshotDeniedDialog) {
                    Text("稍后再说")
                }
            },
        )
    }
}

private fun settingsChannelVisual(type: CaptureChannelType): Pair<ImageVector, Color> = when (type) {
    CaptureChannelType.NOTIFICATION -> Icons.Rounded.Notifications to Color(0xFF3B82F6)
    CaptureChannelType.ACCESSIBILITY -> Icons.Rounded.AccessibilityNew to Color(0xFF10B981)
    CaptureChannelType.BANK_SMS -> Icons.Rounded.Sms to Color(0xFF8B5CF6)
    CaptureChannelType.SCREENSHOT_AUTO -> Icons.Rounded.ImageSearch to Color(0xFF0EA5E9)
    CaptureChannelType.EMAIL_BILL -> Icons.Rounded.Email to Color(0xFF06B6D4)
    CaptureChannelType.CSV_IMPORT -> Icons.Rounded.TableChart to Color(0xFFE87A3E)
}

@Composable
private fun SettingsChannelPermissionRow(
    descriptor: CaptureChannelDescriptor,
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
    onGrantClick: () -> Unit,
) {
    val colors = CalicoTheme.colors
    val (icon, tint) = settingsChannelVisual(descriptor.type)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(tint.copy(alpha = if (colors.isDark) 0.18f else 0.12f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(17.dp))
        }

        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = descriptor.displayNameZh,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.textPrimary,
                )
                val granted = descriptor.isPermissionGranted
                val disconnected = granted && descriptor.isServiceDisconnected
                val badgeText = when {
                    disconnected -> "已断开 · 去重连"
                    granted -> "已授权"
                    else -> "去授权"
                }
                val badgeColor = when {
                    disconnected -> colors.primary
                    granted -> colors.income
                    else -> colors.primary
                }
                Text(
                    text = badgeText,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = badgeColor,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(badgeColor.copy(alpha = 0.12f))
                        .clickable(enabled = !granted || disconnected, onClick = onGrantClick)
                        .padding(horizontal = 6.dp, vertical = 1.5.dp),
                )
            }
            Spacer(Modifier.height(2.dp))
            Text(
                text = descriptor.descriptionZh,
                fontSize = 10.5.sp,
                color = colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        CalicoSwitch(
            checked = enabled,
            onCheckedChange = onToggle,
        )
    }
}

@Composable
private fun AlertOptionCard(
    title: String,
    subtitle: String,
    statusLabel: String,
    isGranted: Boolean,
    checked: Boolean,
    onStatusClick: () -> Unit,
    onCheckedChange: (Boolean) -> Unit,
) {
    val colors = CalicoTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(colors.canvas)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(title, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                Text(
                    text = statusLabel,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (isGranted) colors.income else colors.primary,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background((if (isGranted) colors.income else colors.primary).copy(alpha = 0.12f))
                        .clickable(onClick = onStatusClick)
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                )
            }
            Text(subtitle, fontSize = 11.sp, lineHeight = 15.sp, color = colors.textMuted)
        }
        CalicoSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MerchantCategoryRulesBottomSheet(
    rules: Map<String, TransactionCategory>,
    onDeleteRule: (String) -> Unit,
    onClearAll: () -> Unit,
    onClose: () -> Unit,
) {
    val colors = CalicoTheme.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val sortedEntries = remember(rules) { rules.entries.toList().asReversed() }

    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = sheetState,
        containerColor = colors.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("分类记忆规则", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                IconButton(onClick = onClose, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Rounded.Close, contentDescription = "关闭", tint = colors.textMuted)
                }
            }
            Text(
                text = "确认或编辑账单时会自动记住商户偏好分类，下次自动抓账或导入账单时直接应用（最多保留 500 条）。",
                fontSize = 11.5.sp,
                lineHeight = 16.sp,
                color = colors.textSecondary,
            )

            if (sortedEntries.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(110.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(colors.canvas),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("暂无已记忆的商户分类规则", fontSize = 12.5.sp, color = colors.textMuted)
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(colors.canvas)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                ) {
                    sortedEntries.forEachIndexed { index, (merchantKey, category) ->
                        if (index > 0) {
                            HorizontalDivider(color = colors.borderHairline.copy(alpha = 0.7f))
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            CategoryIconBadge(
                                category = category,
                                size = 32.dp,
                                iconSize = 16.dp,
                                cornerRadius = 10.dp,
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = merchantKey,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = colors.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = category.displayNameZh,
                                    fontSize = 10.5.sp,
                                    color = colors.textMuted,
                                )
                            }
                            IconButton(
                                onClick = { onDeleteRule(merchantKey) },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = "删除规则",
                                    tint = colors.textMuted,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }

                Button(
                    onClick = onClearAll,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.surfaceMuted,
                        contentColor = colors.alert,
                    ),
                    shape = CircleShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(42.dp),
                ) {
                    Text("一键清空规则", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
internal fun ClearAllLedgerDataDialog(
    transactionCount: Int,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = CalicoTheme.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = {
            Text(
                text = "清空所有本地账单？",
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = colors.alert,
            )
        },
        text = {
            Text(
                text = "当前共有 $transactionCount 笔本地账单。清空后将一并移除捕获记录与月度分析缓存，操作不可撤销，建议先导出双币 CSV 备份。参考汇率与偏好设置将会保留。",
                fontSize = 13.sp,
                lineHeight = 19.sp,
                color = colors.textSecondary,
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.alert,
                    contentColor = Color.White,
                ),
                shape = CircleShape,
            ) {
                Text("确认清空")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = colors.textSecondary)
            }
        },
    )
}

@Composable
private fun sheetFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = CalicoTheme.colors.primary,
    unfocusedBorderColor = CalicoTheme.colors.borderHairline,
    focusedContainerColor = CalicoTheme.colors.canvas,
    unfocusedContainerColor = CalicoTheme.colors.canvas,
    focusedTextColor = CalicoTheme.colors.textPrimary,
    unfocusedTextColor = CalicoTheme.colors.textPrimary,
)
