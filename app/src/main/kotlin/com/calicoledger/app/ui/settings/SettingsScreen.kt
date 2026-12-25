package com.calicoledger.app.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.calicoledger.app.BuildConfig
import com.calicoledger.app.R
import com.calicoledger.app.data.ThemeMode
import com.calicoledger.app.ui.theme.CalicoTheme
import com.calicoledger.app.ui.theme.TabularAmountStyle
import com.calicoledger.core.model.CurrencyCode
import com.calicoledger.core.model.CurrencyRate
import com.calicoledger.core.model.MoneyAmount
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(
    state: SettingsUiState,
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
    onBuildExportCsv: suspend () -> Pair<String, Int>,
    onExportDone: (Int) -> Unit,
    onImportCsvText: (String) -> Unit,
    onDismissStatus: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = CalicoTheme.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var editingBudget by remember { mutableStateOf(false) }
    var editingRate by remember { mutableStateOf<CurrencyRate?>(null) }

    val exportCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv"),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val (csvContent, count) = onBuildExportCsv()
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.bufferedWriter(Charsets.UTF_8)?.use {
                        it.write("\uFEFF")
                        it.write(csvContent)
                    }
                }.onSuccess {
                    onExportDone(count)
                }
            }
        }
    }

    val importCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            val content = runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
            }.getOrNull()
            if (content != null) {
                onImportCsvText(content)
            }
        }
    }

    // Fixed-viewport Tab 4: header pinned, settings groups scroll inside bounded container.
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
            .padding(top = 8.dp, bottom = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("设置", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)

        state.statusMessage?.let { msg ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(colors.primary.copy(alpha = 0.12f))
                    .clickable(onClick = onDismissStatus)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(msg, fontSize = 11.sp, color = colors.primaryAccent, modifier = Modifier.weight(1f))
                Text("知道了", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = colors.primary)
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Mascot Brand Card
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .background(colors.surface)
                    .border(1.dp, colors.borderHairline, RoundedCornerShape(24.dp))
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Image(
                    painter = painterResource(R.drawable.calico_mascot_main),
                    contentDescription = "小三花",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(16.dp)),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text("三花账本 Calico Ledger", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                    Text(
                        text = "v${BuildConfig.VERSION_NAME} · ${
                            if (state.isStoreCompliant) "storeCompliant 合规版" else "personalFull 个人全功能版"
                        }",
                        fontSize = 11.sp,
                        color = colors.textSecondary,
                    )
                }
            }

            // Dual-Currency & Budget Card
            SettingsGroupCard(title = "双币与预算（历史快照不可变）") {
                Text("主货币", fontSize = 11.sp, color = colors.textSecondary)
                CurrencyChipSelector(selected = state.primaryCurrency, onSelect = onSelectPrimaryCurrency)

                Text("副货币（Hero 折合展示）", fontSize = 11.sp, color = colors.textSecondary)
                CurrencyChipSelector(selected = state.secondaryCurrency, onSelect = onSelectSecondaryCurrency)

                HorizontalDivider(color = colors.borderHairline)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { editingBudget = true },
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("月度预算", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = colors.textPrimary)
                    Text(
                        text = "${MoneyAmount(state.monthlyBudgetMinor, state.primaryCurrency).toDisplayString()} ›",
                        style = TabularAmountStyle.copy(fontSize = 13.sp),
                        color = colors.primary,
                    )
                }

                HorizontalDivider(color = colors.borderHairline)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("参考汇率（点击可微调）", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        modifier = Modifier.clickable(onClick = onRefreshRates),
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, tint = colors.primary, modifier = Modifier.size(14.dp))
                        Text("立即刷新", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = colors.primary)
                    }
                }
                state.currencyRates.forEach { rate ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.canvas)
                            .clickable { editingRate = rate }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = "1 ${rate.baseCurrency.code} → ${rate.quoteCurrency.code}",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = colors.textPrimary,
                            )
                            if (rate.isManualOverride) {
                                Text(
                                    text = "手动",
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = colors.primary,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(colors.primary.copy(alpha = 0.12f))
                                        .padding(horizontal = 5.dp, vertical = 1.dp),
                                )
                            }
                        }
                        Text(
                            text = rate.rateDecimal,
                            style = TabularAmountStyle.copy(fontSize = 12.sp),
                            color = colors.textSecondary,
                        )
                    }
                }
            }

            // Theme Card
            SettingsGroupCard(title = "外观主题") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(colors.surfaceMuted)
                        .padding(3.dp),
                ) {
                    ThemeMode.entries.forEach { mode ->
                        val active = state.themeMode == mode
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(11.dp))
                                .background(if (active) colors.surface else Color.Transparent)
                                .clickable { onSelectThemeMode(mode) }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = mode.displayNameZh,
                                fontSize = 11.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                color = if (active) colors.primary else colors.textSecondary,
                            )
                        }
                    }
                }
            }

            // BYOK & Local OpenAI-Compatible AI Card
            SettingsGroupCard(title = "AI 模型配置（兼容本地与云端）") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("启用 AI 增强解析与洞察", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = colors.textPrimary)
                        Text("关闭或离线时自动降级本地正则与精确统计", fontSize = 10.sp, color = colors.textMuted)
                    }
                    Switch(
                        checked = state.aiEnabled,
                        onCheckedChange = onToggleAiEnabled,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = colors.primary,
                        ),
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PresetUrlChip("本地 127.0.0.1:8184") { onAiBaseUrlChange("http://127.0.0.1:8184") }
                    PresetUrlChip("模拟器 10.0.2.2:8184") { onAiBaseUrlChange("http://10.0.2.2:8184") }
                }

                OutlinedTextField(
                    value = state.aiBaseUrlInput,
                    onValueChange = onAiBaseUrlChange,
                    label = { Text("服务地址 (Base URL)") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                    colors = settingsFieldColors(),
                )

                OutlinedTextField(
                    value = state.aiModelInput,
                    onValueChange = onAiModelChange,
                    label = { Text("模型名称 (Model ID)") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                    colors = settingsFieldColors(),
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
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (selected) Color.White else colors.primary,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(if (selected) colors.primary else colors.primary.copy(alpha = 0.1f))
                                    .clickable { onAiModelChange(modelId) }
                                    .padding(horizontal = 9.dp, vertical = 4.dp),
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
                    colors = settingsFieldColors(),
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = onTestConnection,
                        enabled = !state.isTestingConnection,
                        shape = CircleShape,
                        modifier = Modifier.weight(1f),
                    ) {
                        if (state.isTestingConnection) {
                            CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(6.dp))
                        }
                        Text("测试连接并获取模型", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Button(
                        onClick = onSaveAiSettings,
                        colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = Color.White),
                        shape = CircleShape,
                    ) {
                        Text("保存", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }

                if (state.hasStoredApiKey) {
                    Text(
                        text = "清除已保存的 API Key",
                        fontSize = 11.sp,
                        color = colors.alert,
                        modifier = Modifier.clickable(onClick = onClearApiKey),
                    )
                }

                state.connectionTestMessage?.let { msg ->
                    val ok = state.connectionTestSuccess == true
                    Text(
                        text = msg,
                        fontSize = 11.sp,
                        color = if (ok) colors.income else colors.alert,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background((if (ok) colors.income else colors.alert).copy(alpha = 0.1f))
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }

            // Data Backup & Privacy Card
            SettingsGroupCard(title = "数据备份与隐私") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = { exportCsvLauncher.launch("calico_ledger_export.csv") },
                        colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = Color.White),
                        shape = CircleShape,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("导出双币 CSV", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                    OutlinedButton(
                        onClick = { importCsvLauncher.launch(arrayOf("text/*", "application/csv", "*/*")) },
                        shape = CircleShape,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Rounded.UploadFile, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("导入 CSV", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.canvas)
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Icon(Icons.Rounded.Shield, contentDescription = null, tint = colors.primary, modifier = Modifier.size(16.dp))
                    Text(
                        text = "所有账单默认仅保存在本机 Room 数据库；API Key 经 Android Keystore AES-GCM 加密存储；任何 AI 请求均强制经 PiiSanitizer 脱敏（卡号仅留尾号，余额/手机/身份证零上传）。",
                        fontSize = 10.sp,
                        lineHeight = 15.sp,
                        color = colors.textSecondary,
                    )
                }
            }
        }
    }

    if (editingBudget) {
        SingleValueEditDialog(
            title = "修改月度预算 (${state.primaryCurrency.code})",
            initialValue = MoneyAmount(state.monthlyBudgetMinor, state.primaryCurrency).toBigDecimal().toPlainString(),
            onDismiss = { editingBudget = false },
            onConfirm = {
                onUpdateBudget(it)
                editingBudget = false
            },
        )
    }

    editingRate?.let { rate ->
        SingleValueEditDialog(
            title = "微调参考汇率 1 ${rate.baseCurrency.code} → ${rate.quoteCurrency.code}",
            initialValue = rate.rateDecimal,
            onDismiss = { editingRate = null },
            onConfirm = {
                onOverrideRate(rate.baseCurrency, rate.quoteCurrency, it)
                editingRate = null
            },
        )
    }
}

@Composable
private fun SettingsGroupCard(
    title: String,
    content: @Composable () -> Unit,
) {
    val colors = CalicoTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(colors.surface)
            .border(1.dp, colors.borderHairline, RoundedCornerShape(24.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(title, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
        content()
    }
}

@Composable
private fun CurrencyChipSelector(
    selected: CurrencyCode,
    onSelect: (CurrencyCode) -> Unit,
) {
    val colors = CalicoTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        CurrencyCode.entries.forEach { code ->
            val active = code == selected
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(if (active) colors.primary else colors.surfaceMuted)
                    .clickable { onSelect(code) }
                    .padding(horizontal = 11.dp, vertical = 6.dp),
            ) {
                Text(
                    text = "${code.code} ${code.symbol}",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (active) Color.White else colors.textSecondary,
                )
            }
        }
    }
}

@Composable
private fun PresetUrlChip(label: String, onClick: () -> Unit) {
    val colors = CalicoTheme.colors
    Text(
        text = label,
        fontSize = 10.sp,
        fontWeight = FontWeight.SemiBold,
        color = colors.primary,
        modifier = Modifier
            .clip(CircleShape)
            .background(colors.primary.copy(alpha = 0.1f))
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 4.dp),
    )
}

@Composable
private fun SingleValueEditDialog(
    title: String,
    initialValue: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var value by remember { mutableStateOf(initialValue) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, fontSize = 15.sp, fontWeight = FontWeight.Bold) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(value) },
                colors = ButtonDefaults.buttonColors(containerColor = CalicoTheme.colors.primary),
            ) {
                Text("保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        },
    )
}

@Composable
private fun settingsFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = CalicoTheme.colors.primary,
    unfocusedBorderColor = CalicoTheme.colors.borderHairline,
    focusedContainerColor = CalicoTheme.colors.canvas,
    unfocusedContainerColor = CalicoTheme.colors.canvas,
    focusedTextColor = CalicoTheme.colors.textPrimary,
    unfocusedTextColor = CalicoTheme.colors.textPrimary,
)
