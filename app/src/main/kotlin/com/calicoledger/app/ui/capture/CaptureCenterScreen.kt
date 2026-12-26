package com.calicoledger.app.ui.capture

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.ActivityCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.calicoledger.app.ui.components.CalicoSwitch
import com.calicoledger.app.ui.components.CaptureChannelStatusCalculator
import com.calicoledger.app.ui.components.findActivity
import com.calicoledger.app.ui.theme.CalicoTheme
import com.calicoledger.capture.base.CaptureChannelDescriptor
import com.calicoledger.capture.base.CaptureChannelType
import com.calicoledger.core.database.entity.CaptureLogEntity
import com.calicoledger.core.database.entity.CaptureLogStatus

private enum class LowerPanelTab(val labelZh: String) {
    LOGS("捕获日志"),
    SANDBOX("脱敏沙盒"),
}

@Composable
fun CaptureCenterScreen(
    state: CaptureCenterUiState,
    onRefreshPermissions: () -> Unit,
    onToggleChannel: (CaptureChannelType, Boolean) -> Unit,
    onRequestChannelSettings: (CaptureChannelType) -> Unit,
    onOpenAppDetailsSettings: () -> Unit,
    onSmsPermissionResult: (granted: Boolean, permanentlyDenied: Boolean) -> Unit,
    onDismissSmsDeniedDialog: () -> Unit,
    onSandboxInputChange: (String) -> Unit,
    onFillSandboxSample: () -> Unit,
    onTriggerTestCapture: () -> Unit,
    onOpenEmailImport: () -> Unit,
    onCloseEmailImport: () -> Unit,
    onSubmitEmailSnippet: (subject: String, body: String) -> Unit,
    onImportCsvText: (String) -> Unit,
    onClearLogs: () -> Unit,
    onDismissStatus: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = CalicoTheme.colors
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var lowerTab by remember { mutableStateOf(LowerPanelTab.LOGS) }

    DisposableEffect(lifecycleOwner) {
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

    val triggerChannelGrant: (CaptureChannelType) -> Unit = { type ->
        if (type == CaptureChannelType.BANK_SMS && !state.isStoreCompliant) {
            smsPermissionLauncher.launch(Manifest.permission.RECEIVE_SMS)
        } else {
            onRequestChannelSettings(type)
        }
    }

    val csvOpenLauncher = rememberLauncherForActivityResult(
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

    val activeCount = CaptureChannelStatusCalculator.countEffectiveEnabled(
        channels = state.channels,
        enabledChannels = state.enabledChannels,
    )
    val showRestrictedSettingsBanner = !state.isStoreCompliant && state.channels.any {
        (it.type == CaptureChannelType.NOTIFICATION || it.type == CaptureChannelType.ACCESSIBILITY) &&
            it.requiresRestrictedSettingsHint &&
            !it.isPermissionGranted
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
            .padding(top = 8.dp, bottom = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Fixed Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("三花的顺风耳", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier
                    .clip(CircleShape)
                    .background(colors.primary.copy(alpha = 0.12f))
                    .padding(horizontal = 9.dp, vertical = 4.dp),
            ) {
                Box(modifier = Modifier.size(5.dp).clip(CircleShape).background(colors.primary))
                Text(
                    text = if (state.isStoreCompliant) {
                        "合规版 · $activeCount/${state.channels.size}"
                    } else {
                        "全功能版 · $activeCount/${state.channels.size}"
                    },
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.primary,
                )
            }
        }

        // Quick Action Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            QuickActionChip("测试去重抓账", Icons.Rounded.Bolt, onTriggerTestCapture, Modifier.weight(1.15f))
            QuickActionChip("邮件账单", Icons.Rounded.Email, onOpenEmailImport, Modifier.weight(0.9f))
            QuickActionChip(
                "导入 CSV",
                Icons.Rounded.UploadFile,
                { csvOpenLauncher.launch(arrayOf("text/*", "application/csv", "*/*")) },
                Modifier.weight(0.9f),
            )
        }

        state.statusMessage?.let { message ->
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
                Text(message, fontSize = 11.sp, color = colors.primaryAccent, modifier = Modifier.weight(1f))
                Text("知道了", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = colors.primary)
            }
        }

        // Card 1: Bounded Auto-Capture Channels Card
        Column(
            modifier = Modifier
                .weight(1.15f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(26.dp))
                .background(colors.surface)
                .border(1.dp, colors.borderHairline, RoundedCornerShape(26.dp)),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("自动盯账通道", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                Text(
                    text = "已生效 $activeCount/${state.channels.size}",
                    fontSize = 11.sp,
                    color = colors.textSecondary,
                )
            }
            HorizontalDivider(color = colors.borderHairline)

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            ) {
                if (showRestrictedSettingsBanner) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.primary.copy(alpha = 0.08f))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Shield,
                                contentDescription = null,
                                tint = colors.primary,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = "个人侧载版如遇系统禁止开启，请先在应用信息右上角「⋮ → 允许受限设置」",
                                fontSize = 10.sp,
                                lineHeight = 14.sp,
                                color = colors.primaryAccent,
                            )
                        }
                        Text(
                            text = "打开应用信息（允许受限设置）›",
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.primary,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(colors.primary.copy(alpha = 0.14f))
                                .clickable(onClick = onOpenAppDetailsSettings)
                                .padding(horizontal = 9.dp, vertical = 4.dp),
                        )
                    }
                }

                state.channels.forEachIndexed { index, descriptor ->
                    if (index > 0) {
                        HorizontalDivider(
                            color = colors.borderHairline.copy(alpha = 0.7f),
                            modifier = Modifier.padding(vertical = 2.dp),
                        )
                    }
                    val effectivelyEnabled = CaptureChannelStatusCalculator.isEffectivelyEnabled(
                        descriptor = descriptor,
                        enabledChannels = state.enabledChannels,
                    )
                    ChannelPermissionRow(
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
        }

        // Card 2: Bounded Privacy Sandbox & Capture Logs Card
        Column(
            modifier = Modifier
                .weight(0.85f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(26.dp))
                .background(colors.surface)
                .border(1.dp, colors.borderHairline, RoundedCornerShape(26.dp)),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(11.dp))
                        .background(colors.surfaceMuted)
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    LowerPanelTab.entries.forEach { tab ->
                        val active = tab == lowerTab
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (active) colors.surface else Color.Transparent)
                                .clickable { lowerTab = tab }
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = tab.labelZh,
                                fontSize = 11.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                color = if (active) colors.textPrimary else colors.textSecondary,
                            )
                        }
                    }
                }

                if (lowerTab == LowerPanelTab.LOGS && state.recentLogs.isNotEmpty()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable(onClick = onClearLogs)
                            .padding(horizontal = 6.dp, vertical = 3.dp),
                    ) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = null, tint = colors.textMuted, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(2.dp))
                        Text("清空", fontSize = 10.sp, color = colors.textMuted)
                    }
                } else if (lowerTab == LowerPanelTab.SANDBOX) {
                    Text(
                        text = "填充示例",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.primary,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable(onClick = onFillSandboxSample)
                            .padding(horizontal = 6.dp, vertical = 3.dp),
                    )
                }
            }
            HorizontalDivider(color = colors.borderHairline)

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when (lowerTab) {
                    LowerPanelTab.LOGS -> {
                        if (state.recentLogs.isEmpty()) {
                            Box(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 22.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text("暂无捕获日志，点击上方「测试去重抓账」试试看", fontSize = 11.sp, color = colors.textMuted)
                            }
                        } else {
                            state.recentLogs.forEach { log ->
                                CaptureLogRow(log)
                            }
                        }
                    }

                    LowerPanelTab.SANDBOX -> {
                        OutlinedTextField(
                            value = state.sandboxInput,
                            onValueChange = onSandboxInputChange,
                            placeholder = { Text("输入含卡号/手机号/余额的短信，实时验证脱敏效果", fontSize = 11.sp) },
                            minLines = 2,
                            maxLines = 3,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth(),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = colors.primary,
                                unfocusedBorderColor = colors.borderHairline,
                                focusedContainerColor = colors.canvas,
                                unfocusedContainerColor = colors.canvas,
                                focusedTextColor = colors.textPrimary,
                                unfocusedTextColor = colors.textPrimary,
                            ),
                        )
                        if (state.sandboxInput.isNotBlank()) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color(0xFF1E1B18))
                                    .padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = "已拦截 ${state.sandboxRedactionCount} 处隐私 · ${
                                        state.sandboxAppliedRules.joinToString("、") { it.name }.ifEmpty { "无" }
                                    }",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color(0xFFFCD34D),
                                )
                                Text(
                                    text = state.sandboxOutput,
                                    fontSize = 10.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = Color(0xFF93C5FD),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (state.showEmailImportDialog) {
        EmailImportDialog(
            onDismiss = onCloseEmailImport,
            onConfirm = onSubmitEmailSnippet,
        )
    }

    if (state.showSmsDeniedDialog) {
        AlertDialog(
            onDismissRequest = onDismissSmsDeniedDialog,
            title = { Text("短信权限尚未开启", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    text = if (state.smsDeniedPermanently) {
                        "系统已阻止再次弹窗授权（常见于拒绝后或 OriginOS 侧载拦截）。请前往应用权限管理页手动开启「短信」权限（仅监听实时 RECEIVE_SMS，不读取历史短信）。"
                    } else {
                        "未授予银行短信实时接收权限，仍可正常使用手动记账、通知监听和 CSV 导入。如需自动识别银行动账短信，可前往应用权限管理页开启。"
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
                    Text("前往应用权限页")
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissSmsDeniedDialog) {
                    Text("暂不开启")
                }
            },
        )
    }
}

private fun channelVisual(type: CaptureChannelType): Pair<ImageVector, Color> = when (type) {
    CaptureChannelType.NOTIFICATION -> Icons.Rounded.Notifications to Color(0xFF3B82F6)
    CaptureChannelType.ACCESSIBILITY -> Icons.Rounded.AccessibilityNew to Color(0xFF10B981)
    CaptureChannelType.BANK_SMS -> Icons.Rounded.Sms to Color(0xFF8B5CF6)
    CaptureChannelType.EMAIL_BILL -> Icons.Rounded.Email to Color(0xFF06B6D4)
    CaptureChannelType.CSV_IMPORT -> Icons.Rounded.TableChart to Color(0xFFE87A3E)
}

@Composable
private fun QuickActionChip(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = CalicoTheme.colors
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(colors.surface)
            .border(1.dp, colors.borderHairline, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = colors.primary, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(4.dp))
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = colors.textPrimary,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun ChannelPermissionRow(
    descriptor: CaptureChannelDescriptor,
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
    onGrantClick: () -> Unit,
) {
    val colors = CalicoTheme.colors
    val (icon, tint) = channelVisual(descriptor.type)
    val isPrivileged = descriptor.type == CaptureChannelType.ACCESSIBILITY ||
        descriptor.type == CaptureChannelType.BANK_SMS

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(tint.copy(alpha = if (colors.isDark) 0.18f else 0.12f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
        }

        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Text(
                    text = descriptor.displayNameZh,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.textPrimary,
                )
                if (isPrivileged) {
                    Text(
                        text = "自用版",
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        color = tint,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(tint.copy(alpha = 0.12f))
                            .padding(horizontal = 5.dp, vertical = 1.dp),
                    )
                }
                val granted = descriptor.isPermissionGranted
                Text(
                    text = if (granted) "已授权" else "去授权",
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (granted) colors.income else colors.primary,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(
                            if (granted) colors.income.copy(alpha = 0.12f)
                            else colors.primary.copy(alpha = 0.12f),
                        )
                        .clickable(enabled = !granted, onClick = onGrantClick)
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
private fun CaptureLogRow(log: CaptureLogEntity) {
    val colors = CalicoTheme.colors
    val statusColor = when (log.status) {
        CaptureLogStatus.MERGED.name -> colors.primary
        CaptureLogStatus.CAPTURED.name -> colors.income
        CaptureLogStatus.DISMISSED.name -> colors.alert
        else -> colors.textMuted
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(colors.canvas)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(log.source, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = colors.textSecondary)
            Text(log.status, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = statusColor)
        }
        Text(
            text = log.sanitizedPreview.ifBlank { "(空摘要)" },
            fontSize = 11.sp,
            color = colors.textPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun EmailImportDialog(
    onDismiss: () -> Unit,
    onConfirm: (subject: String, body: String) -> Unit,
) {
    var subject by remember { mutableStateOf("信用卡电子账单") }
    var body by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("粘贴邮件账单解析", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = subject,
                    onValueChange = { subject = it },
                    label = { Text("邮件主题") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = body,
                    onValueChange = { body = it },
                    label = { Text("邮件正文（支持多行）") },
                    placeholder = { Text("例如：2026-12-26 Pacific Coffee spent HKD 68.00") },
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(subject, body) },
                colors = ButtonDefaults.buttonColors(containerColor = CalicoTheme.colors.primary),
            ) {
                Text("解析并入库")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        },
    )
}
