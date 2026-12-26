package com.calicoledger.app.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.calicoledger.app.BuildConfig
import com.calicoledger.app.R
import com.calicoledger.app.data.ThemeMode
import com.calicoledger.app.ui.components.CalicoSwitch
import com.calicoledger.app.ui.theme.CalicoTheme
import com.calicoledger.app.ui.theme.TabularAmountStyle
import com.calicoledger.core.model.CurrencyCode
import com.calicoledger.core.model.CurrencyRate
import com.calicoledger.core.model.MoneyAmount
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.math.RoundingMode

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
    onJumpToCapture: () -> Unit,
    onReplayOnboarding: () -> Unit,
    onDebugSimulateCapture: () -> Unit,
    onDebugSimulateDedup: () -> Unit,
    onDebugLoadSamples: () -> Unit,
    onDismissStatus: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = CalicoTheme.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var editingBudget by remember { mutableStateOf(false) }
    var editingRate by remember { mutableStateOf<CurrencyRate?>(null) }
    var debugExpanded by remember { mutableStateOf(false) }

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

    // Fixed-viewport Tab 4: warm Hero status card + single bounded grouped settings container.
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
            .padding(top = 8.dp, bottom = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Header
        Text("小金库设置", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)

        // Warm Gradient Vault Hero Status Card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(26.dp))
                .background(Brush.linearGradient(colors.heroGradient))
                .padding(14.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Image(
                    painter = painterResource(R.drawable.calico_mascot_main),
                    contentDescription = "小三花",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(15.dp))
                        .border(1.5.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(15.dp)),
                )
                Column {
                    Text("三花的小金库", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "本地隐私记账 · 已守护 ${state.transactionCount} 笔",
                        style = TabularAmountStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Normal),
                        color = Color.White.copy(alpha = 0.88f),
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = Color.White.copy(alpha = 0.18f))
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clickable(onClick = onJumpToCapture),
                ) {
                    Text("管理自动记账", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFFFDE68A))
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = Color(0xFFFDE68A),
                        modifier = Modifier.size(15.dp),
                    )
                }
            }
        }

        state.statusMessage?.let { msg ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(colors.primary.copy(alpha = 0.12f))
                    .clickable(onClick = onDismissStatus)
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(msg, fontSize = 11.sp, color = colors.primaryAccent, modifier = Modifier.weight(1f))
                Text("知道了", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = colors.primary)
            }
        }

        // Single bounded rounded settings container (never clips cards across bottom dock!)
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(26.dp))
                .background(colors.surface)
                .border(1.dp, colors.borderHairline, RoundedCornerShape(26.dp)),
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
            ) {
                // Section 1: Dual Currency & FX
                SettingsSection(title = "多币种与自动换算") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CurrencyDropdownCard(
                            label = "主货币（汇总核算）",
                            selected = state.primaryCurrency,
                            onSelect = onSelectPrimaryCurrency,
                            modifier = Modifier.weight(1f),
                        )
                        CurrencyDropdownCard(
                            label = "副货币（双重展示）",
                            selected = state.secondaryCurrency,
                            onSelect = onSelectSecondaryCurrency,
                            modifier = Modifier.weight(1f),
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { editingBudget = true }
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column {
                            Text("月度预算", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                            Text("历史账单按记账时汇率锁定", fontSize = 10.sp, color = colors.textMuted)
                        }
                        Text(
                            text = "${MoneyAmount(state.monthlyBudgetMinor, state.primaryCurrency).toDisplayString()} ›",
                            style = TabularAmountStyle.copy(fontSize = 13.sp),
                            color = colors.primary,
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("参考汇率（点击微调）", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                            modifier = Modifier.clickable(onClick = onRefreshRates),
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, tint = colors.primary, modifier = Modifier.size(13.dp))
                            Text("立即刷新", fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, color = colors.primary)
                        }
                    }

                    state.currencyRates.forEach { rate ->
                        val displayRate = formatRateForDisplay(rate.rateDecimal)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(colors.canvas)
                                .clickable { editingRate = rate }
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = "1 ${rate.baseCurrency.code} → ${rate.quoteCurrency.code}",
                                    fontSize = 11.5.sp,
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
                                text = displayRate,
                                style = TabularAmountStyle.copy(fontSize = 12.sp),
                                color = colors.textSecondary,
                            )
                        }
                    }
                }

                HorizontalDivider(color = colors.borderHairline)

                // Section 2: Theme
                SettingsSection(title = "外观主题") {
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

                HorizontalDivider(color = colors.borderHairline)

                // Section 3: AI Assistant
                SettingsSection(title = "AI 助手") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("启用 AI 辅助解析与洞察", fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = colors.textPrimary)
                            Text("关闭时使用本地规则自动分类", fontSize = 10.sp, color = colors.textMuted)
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
                        colors = settingsFieldColors(),
                    )

                    OutlinedTextField(
                        value = state.aiModelInput,
                        onValueChange = onAiModelChange,
                        label = { Text("模型名称") },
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
                            Text("测试连接", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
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

                HorizontalDivider(color = colors.borderHairline)

                // Section 4: Data Backup & Privacy
                SettingsSection(title = "数据备份与隐私") {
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
                        Icon(Icons.Rounded.Shield, contentDescription = null, tint = colors.primary, modifier = Modifier.size(15.dp))
                        Text(
                            text = "账单默认仅存在本机；密钥加密保存；发送到 AI 的内容会自动移除余额、手机号和证件号。",
                            fontSize = 10.5.sp,
                            lineHeight = 15.sp,
                            color = colors.textSecondary,
                        )
                    }
                    OutlinedButton(
                        onClick = onReplayOnboarding,
                        shape = CircleShape,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("重新查看新手引导", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }

                    if (BuildConfig.DEBUG) {
                        HorizontalDivider(color = colors.borderHairline, modifier = Modifier.padding(top = 4.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { debugExpanded = !debugExpanded }
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "调试工具（仅 Debug）",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = colors.textMuted,
                            )
                            Icon(
                                imageVector = if (debugExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = null,
                                tint = colors.textMuted,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        AnimatedVisibility(visible = debugExpanded) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                OutlinedButton(
                                    onClick = onDebugSimulateCapture,
                                    shape = CircleShape,
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text("模拟抓账", fontSize = 10.5.sp)
                                }
                                OutlinedButton(
                                    onClick = onDebugSimulateDedup,
                                    shape = CircleShape,
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text("模拟去重", fontSize = 10.5.sp)
                                }
                                OutlinedButton(
                                    onClick = onDebugLoadSamples,
                                    shape = CircleShape,
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text("示例账单", fontSize = 10.5.sp)
                                }
                            }
                        }
                    }

                    Text(
                        text = "三花账本 v${BuildConfig.VERSION_NAME}",
                        fontSize = 10.sp,
                        color = colors.textMuted,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp),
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

private fun formatRateForDisplay(rateDecimal: String): String =
    runCatching {
        BigDecimal(rateDecimal.trim())
            .setScale(4, RoundingMode.HALF_UP)
            .stripTrailingZeros()
            .toPlainString()
    }.getOrDefault(rateDecimal)

@Composable
private fun SettingsSection(
    title: String,
    content: @Composable () -> Unit,
) {
    val colors = CalicoTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Text(
            text = title,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Bold,
            color = colors.textMuted,
            letterSpacing = 0.5.sp,
        )
        content()
    }
}

@Composable
private fun CurrencyDropdownCard(
    label: String,
    selected: CurrencyCode,
    onSelect: (CurrencyCode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = CalicoTheme.colors
    var expanded by remember { mutableStateOf(false) }

    Box(modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(colors.canvas)
                .border(1.dp, colors.borderHairline, RoundedCornerShape(16.dp))
                .clickable { expanded = true }
                .padding(horizontal = 11.dp, vertical = 9.dp),
        ) {
            Text(label, fontSize = 10.sp, color = colors.textMuted)
            Spacer(Modifier.height(3.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${selected.code} · ${selected.displayNameZh}",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary,
                )
                Icon(
                    imageVector = Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = colors.textSecondary,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = colors.surface,
        ) {
            CurrencyCode.entries.forEach { code ->
                DropdownMenuItem(
                    text = {
                        Text(
                            text = "${code.code} · ${code.displayNameZh} (${code.symbol})",
                            fontWeight = if (code == selected) FontWeight.Bold else FontWeight.Normal,
                            color = if (code == selected) colors.primary else colors.textPrimary,
                        )
                    },
                    onClick = {
                        onSelect(code)
                        expanded = false
                    },
                )
            }
        }
    }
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
