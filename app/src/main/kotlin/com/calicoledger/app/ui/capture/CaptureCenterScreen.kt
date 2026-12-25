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
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.calicoledger.app.ui.theme.CalicoTheme
import com.calicoledger.capture.base.CaptureChannelDescriptor
import com.calicoledger.capture.base.CaptureChannelType
import com.calicoledger.core.database.entity.CaptureLogEntity
import com.calicoledger.core.database.entity.CaptureLogStatus

@Composable
fun CaptureCenterScreen(
    state: CaptureCenterUiState,
    onRefreshPermissions: () -> Unit,
    onToggleChannel: (CaptureChannelType, Boolean) -> Unit,
    onRequestChannelSettings: (CaptureChannelType) -> Unit,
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

    // Refresh system permission grants automatically when user returns from Settings.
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
    ) {
        onRefreshPermissions()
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

    val activeCount = state.channels.count { it.type in state.enabledChannels }

    // Fixed-viewport Tab 3: outer Column fixed, inner Column scrolls cleanly.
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
            Text(
                text = if (state.isStoreCompliant) {
                    "storeCompliant 合规版 · $activeCount/${state.channels.size}"
                } else {
                    "personalFull 全功能版 · $activeCount/${state.channels.size}"
                },
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.primary,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(colors.primary.copy(alpha = 0.12f))
                    .padding(horizontal = 9.dp, vertical = 4.dp),
            )
        }

        // Quick action row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            QuickActionChip(
                label = "测试去重抓账",
                icon = Icons.Rounded.Bolt,
                onClick = onTriggerTestCapture,
                modifier = Modifier.weight(1f),
            )
            QuickActionChip(
                label = "邮件账单",
                icon = Icons.Rounded.Email,
                onClick = onOpenEmailImport,
                modifier = Modifier.weight(1f),
            )
            QuickActionChip(
                label = "导入 CSV",
                icon = Icons.Rounded.UploadFile,
                onClick = { csvOpenLauncher.launch(arrayOf("text/*", "application/csv", "*/*")) },
                modifier = Modifier.weight(1f),
            )
        }

        state.statusMessage?.let { message ->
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
                Text(message, fontSize = 11.sp, color = colors.primaryAccent, modifier = Modifier.weight(1f))
                Text("知道了", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = colors.primary)
            }
        }

        // Bounded inner-scrollable content
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Capture Channels Card
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .background(colors.surface)
                    .border(1.dp, colors.borderHairline, RoundedCornerShape(24.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("自动捕获通道", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                state.channels.forEachIndexed { index, descriptor ->
                    if (index > 0) HorizontalDivider(color = colors.borderHairline)
                    ChannelPermissionRow(
                        descriptor = descriptor,
                        enabled = descriptor.type in state.enabledChannels,
                        onToggle = { checked -> onToggleChannel(descriptor.type, checked) },
                        onGrantClick = {
                            if (descriptor.type == CaptureChannelType.BANK_SMS && !state.isStoreCompliant) {
                                smsPermissionLauncher.launch(Manifest.permission.RECEIVE_SMS)
                            } else {
                                onRequestChannelSettings(descriptor.type)
                            }
                        },
                    )
                }
            }

            // Live PiiSanitizer Sandbox Card
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .background(colors.surface)
                    .border(1.dp, colors.borderHairline, RoundedCornerShape(24.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Shield,
                            contentDescription = null,
                            tint = colors.primary,
                            modifier = Modifier.size(16.dp),
                        )
                        Text("端侧隐私脱敏实时体验", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                    }
                    Text(
                        text = "填充示例",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.primary,
                        modifier = Modifier.clickable(onClick = onFillSandboxSample),
                    )
                }
                OutlinedTextField(
                    value = state.sandboxInput,
                    onValueChange = onSandboxInputChange,
                    placeholder = { Text("输入含卡号/手机号/余额的短信，实时预览脱敏效果", fontSize = 11.sp) },
                    minLines = 2,
                    maxLines = 4,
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
                            text = "已拦截 ${state.sandboxRedactionCount} 处隐私 · 规则：${
                                state.sandboxAppliedRules.joinToString("、") { it.name }.ifEmpty { "无" }
                            }",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFFFCD34D),
                        )
                        Text(
                            text = state.sandboxOutput,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = Color(0xFF93C5FD),
                        )
                    }
                }
            }

            // Recent Capture Logs Card
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .background(colors.surface)
                    .border(1.dp, colors.borderHairline, RoundedCornerShape(24.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("近期捕获与去重日志", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                    if (state.recentLogs.isNotEmpty()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.clickable(onClick = onClearLogs),
                        ) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = null, tint = colors.textMuted, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(2.dp))
                            Text("清空", fontSize = 11.sp, color = colors.textMuted)
                        }
                    }
                }
                if (state.recentLogs.isEmpty()) {
                    Text("暂无捕获日志，点击上方「测试去重抓账」试试看。", fontSize = 11.sp, color = colors.textMuted)
                } else {
                    state.recentLogs.forEach { log ->
                        CaptureLogRow(log)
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
}

@Composable
private fun QuickActionChip(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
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
        Text(label, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary, maxLines = 1)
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
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(descriptor.displayNameZh, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                    val granted = descriptor.isPermissionGranted
                    Text(
                        text = if (granted) "已授权" else "去授权",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (granted) colors.income else colors.primary,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(
                                if (granted) colors.income.copy(alpha = 0.12f)
                                else colors.primary.copy(alpha = 0.12f),
                            )
                            .clickable(enabled = !granted, onClick = onGrantClick)
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                    )
                }
                Spacer(Modifier.height(2.dp))
                Text(descriptor.descriptionZh, fontSize = 11.sp, color = colors.textSecondary)
            }
            Spacer(Modifier.width(8.dp))
            Switch(
                checked = enabled,
                onCheckedChange = onToggle,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = colors.primary,
                ),
            )
        }
        if (descriptor.requiresRestrictedSettingsHint && !descriptor.isPermissionGranted) {
            Text(
                text = "提示：Android 13+ 侧载应用需先在系统应用信息右上角「允许受限设置」后再开启授权。",
                fontSize = 10.sp,
                color = colors.primaryAccent,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.primary.copy(alpha = 0.08f))
                    .padding(horizontal = 8.dp, vertical = 5.dp),
            )
        }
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
