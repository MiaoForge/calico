package com.calicoledger.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.calicoledger.app.BuildConfig
import com.calicoledger.app.ui.components.CalicoSwitch
import com.calicoledger.app.ui.theme.CalicoTheme
import com.calicoledger.app.ui.theme.TabularAmountStyle
import com.calicoledger.core.model.CurrencyRate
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

@Composable
internal fun DebugToolsDialog(
    onSimulateCapture: () -> Unit,
    onSimulateDedup: () -> Unit,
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

@Composable
private fun sheetFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = CalicoTheme.colors.primary,
    unfocusedBorderColor = CalicoTheme.colors.borderHairline,
    focusedContainerColor = CalicoTheme.colors.canvas,
    unfocusedContainerColor = CalicoTheme.colors.canvas,
    focusedTextColor = CalicoTheme.colors.textPrimary,
    unfocusedTextColor = CalicoTheme.colors.textPrimary,
)
