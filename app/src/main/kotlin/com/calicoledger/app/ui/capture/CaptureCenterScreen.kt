package com.calicoledger.app.ui.capture

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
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
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.ImageSearch
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.calicoledger.app.ui.components.CaptureChannelStatusCalculator
import com.calicoledger.app.ui.components.CategoryIconBadge
import com.calicoledger.app.ui.components.captureLogStatusDisplay
import com.calicoledger.app.ui.components.captureSourceDisplayNameZh
import com.calicoledger.app.ui.theme.CalicoTheme
import com.calicoledger.app.ui.theme.TabularAmountStyle
import com.calicoledger.capture.base.CaptureChannelType
import com.calicoledger.core.database.entity.CaptureLogEntity
import com.calicoledger.core.database.entity.CaptureLogStatus
import com.calicoledger.core.model.Transaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun CaptureCenterScreen(
    state: CaptureCenterUiState,
    onRefreshPermissions: () -> Unit,
    onOpenPermissionsInSettings: () -> Unit,
    onOpenPendingTransaction: (Transaction) -> Unit,
    onConfirmPendingTransaction: (Transaction) -> Unit,
    onDismissPendingTransaction: (Transaction) -> Unit,
    onOpenEmailImport: () -> Unit,
    onCloseEmailImport: () -> Unit,
    onSubmitEmailSnippet: (subject: String, body: String) -> Unit,
    onImportScreenshotUris: (List<Uri>) -> Unit,
    onImportBillBytes: (ByteArray) -> Unit,
    onImportFailed: () -> Unit,
    onClearLogs: () -> Unit,
    onDismissStatus: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = CalicoTheme.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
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

    val billOpenLauncher = rememberLauncherForActivityResult(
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

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 5),
    ) { uris ->
        if (uris.isNotEmpty()) {
            onImportScreenshotUris(uris)
        }
    }

    val autoChannels = remember(state.channels) {
        state.channels.filter {
            it.type != CaptureChannelType.EMAIL_BILL &&
                it.type != CaptureChannelType.CSV_IMPORT
        }
    }
    val activeAutoCount = CaptureChannelStatusCalculator.countEffectiveEnabled(
        channels = autoChannels,
        enabledChannels = state.enabledChannels,
    )
    val hasPending = state.pendingTransactions.isNotEmpty()

    // Fixed-viewport daily capture inbox: no outer full-page scroll.
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
            .padding(top = 8.dp, bottom = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Fixed Header with clickable settings shortcut pill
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
                    .background(
                        if (activeAutoCount > 0) colors.income.copy(alpha = 0.12f)
                        else colors.primary.copy(alpha = 0.12f),
                    )
                    .clickable(onClick = onOpenPermissionsInSettings)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(if (activeAutoCount > 0) colors.income else colors.primary),
                )
                Text(
                    text = if (activeAutoCount > 0) "已开启 $activeAutoCount 个通道" else "去设置权限 ›",
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (activeAutoCount > 0) colors.income else colors.primary,
                )
            }
        }

        // Quick import actions row (3 compact chips fitting cleanly at 360dp)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            QuickActionChip(
                label = "截图记账",
                icon = Icons.Rounded.ImageSearch,
                onClick = {
                    photoPickerLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                    )
                },
                modifier = Modifier.weight(1f),
            )
            QuickActionChip("邮件账单", Icons.Rounded.Email, onOpenEmailImport, Modifier.weight(1f))
            QuickActionChip(
                "导入账单",
                Icons.Rounded.UploadFile,
                { billOpenLauncher.launch(arrayOf("*/*")) },
                Modifier.weight(1f),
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

        // Card 1: Pending Confirmations (compact when empty, bounded scrollable when populated)
        Column(
            modifier = (if (hasPending) Modifier.weight(0.95f) else Modifier)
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text("待确认账单", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                    if (hasPending) {
                        Text(
                            text = "${state.pendingTransactions.size}",
                            style = TabularAmountStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                            color = colors.primary,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(colors.primary.copy(alpha = 0.12f))
                                .padding(horizontal = 7.dp, vertical = 1.dp),
                        )
                    }
                }
                if (hasPending) {
                    Text("点击条目编辑详情", fontSize = 10.sp, color = colors.textMuted)
                }
            }
            HorizontalDivider(color = colors.borderHairline)

            if (!hasPending) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Inbox,
                        contentDescription = null,
                        tint = colors.textMuted,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "暂无待确认账单，新消费会自动出现在这里",
                        fontSize = 11.5.sp,
                        color = colors.textMuted,
                    )
                }
            } else {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    state.pendingTransactions.forEach { txn ->
                        PendingTransactionRow(
                            transaction = txn,
                            onClick = { onOpenPendingTransaction(txn) },
                            onConfirm = { onConfirmPendingTransaction(txn) },
                            onDismiss = { onDismissPendingTransaction(txn) },
                        )
                    }
                }
            }
        }

        // Card 2: Recent Recognition Records (fills remaining bounded viewport)
        Column(
            modifier = Modifier
                .weight(if (hasPending) 1.05f else 1f)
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
                Text("最近识别记录", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                if (state.recentLogs.isNotEmpty()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable(onClick = onClearLogs)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = null,
                            tint = colors.textMuted,
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(Modifier.width(2.dp))
                        Text("清空", fontSize = 10.5.sp, color = colors.textMuted)
                    }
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
                if (state.recentLogs.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 28.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("暂无识别记录", fontSize = 11.5.sp, color = colors.textMuted)
                    }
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
private fun PendingTransactionRow(
    transaction: Transaction,
    onClick: () -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = CalicoTheme.colors
    val signedAmount = "${if (transaction.isExpense) "-" else "+"}${transaction.primaryAmount.toDisplayString()}"
    val isForeign = transaction.originalCurrency != transaction.primaryCurrency

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(colors.canvas)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        CategoryIconBadge(
            category = transaction.category,
            size = 34.dp,
            iconSize = 17.dp,
            cornerRadius = 11.dp,
        )

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = transaction.merchant,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(1.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Text(
                    text = signedAmount,
                    style = TabularAmountStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold),
                    color = if (transaction.isExpense) colors.textPrimary else colors.income,
                )
                if (isForeign) {
                    Text(
                        text = transaction.originalAmount.toDisplayString(),
                        style = TabularAmountStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.Medium),
                        color = colors.primary,
                    )
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(
                text = "放过",
                fontSize = 10.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.textSecondary,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(colors.surfaceMuted)
                    .clickable(onClick = onDismiss)
                    .padding(horizontal = 9.dp, vertical = 5.dp),
            )
            Text(
                text = "确认",
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(colors.primary)
                    .clickable(onClick = onConfirm)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
            )
        }
    }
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
            .padding(horizontal = 8.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = colors.primary, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(4.dp))
        Text(
            text = label,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = colors.textPrimary,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun CaptureLogRow(log: CaptureLogEntity) {
    val colors = CalicoTheme.colors
    val sourceLabel = captureSourceDisplayNameZh(log.source)
    val (statusLabel, statusEnum) = captureLogStatusDisplay(log.status)
    val statusColor = when (statusEnum) {
        CaptureLogStatus.MERGED -> colors.primary
        CaptureLogStatus.CAPTURED -> colors.income
        CaptureLogStatus.DISMISSED -> colors.alert
        else -> colors.textMuted
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(colors.canvas)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(sourceLabel, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, color = colors.textSecondary)
            Text(
                text = statusLabel,
                fontSize = 9.5.sp,
                fontWeight = FontWeight.Bold,
                color = statusColor,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(statusColor.copy(alpha = 0.12f))
                    .padding(horizontal = 6.dp, vertical = 1.5.dp),
            )
        }
        Text(
            text = log.sanitizedPreview.ifBlank { "（无摘要）" },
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
        containerColor = CalicoTheme.colors.surface,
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
                    label = { Text("邮件正文") },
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
                Text("解析并导入")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        },
    )
}
