package com.calicoledger.app.ui.onboarding

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CurrencyExchange
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.ActivityCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.calicoledger.app.R
import com.calicoledger.app.ui.components.ChannelPermissionGuideDialog
import com.calicoledger.app.ui.components.RestrictedSettingsGuideDialog
import com.calicoledger.app.ui.components.findActivity
import com.calicoledger.app.ui.theme.CalicoTheme
import com.calicoledger.app.ui.theme.TabularAmountStyle
import com.calicoledger.capture.base.CaptureChannelDescriptor
import com.calicoledger.capture.base.CaptureChannelType
import com.calicoledger.core.model.CurrencyCode

@Composable
fun OnboardingScreen(
    state: OnboardingUiState,
    onRefreshPermissions: () -> Unit,
    onSelectPrimaryCurrency: (CurrencyCode) -> Unit,
    onSelectSecondaryCurrency: (CurrencyCode) -> Unit,
    onBudgetInputChange: (String) -> Unit,
    onRequestChannelSettings: (CaptureChannelType) -> Unit,
    onOpenAppDetailsSettings: () -> Unit,
    onSmsPermissionResult: (granted: Boolean, permanentlyDenied: Boolean) -> Unit,
    onDismissSmsDeniedDialog: () -> Unit,
    onDismissStatus: () -> Unit,
    onNextStep: () -> Unit,
    onPreviousStep: () -> Unit,
    onSkip: () -> Unit,
    onComplete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = CalicoTheme.colors
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var guideDialogChannel by remember { mutableStateOf<CaptureChannelType?>(null) }
    var showRestrictedGuideDialog by remember { mutableStateOf(false) }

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

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.canvas)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 14.dp),
    ) {
        // Top progress pills + Skip
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                (0..OnboardingViewModel.LAST_STEP).forEach { idx ->
                    Box(
                        modifier = Modifier
                            .height(5.dp)
                            .clip(CircleShape)
                            .background(if (idx <= state.stepIndex) colors.primary else colors.borderHairline)
                            .padding(horizontal = if (idx == state.stepIndex) 14.dp else 7.dp),
                    )
                }
            }
            if (state.stepIndex < OnboardingViewModel.LAST_STEP) {
                Text(
                    text = "跳过",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.textSecondary,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(onClick = onSkip)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                )
            } else {
                Spacer(Modifier.height(24.dp))
            }
        }

        Spacer(Modifier.height(10.dp))

        state.statusMessage?.let { msg ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(colors.income.copy(alpha = 0.14f))
                    .clickable(onClick = onDismissStatus)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(msg, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = colors.income, modifier = Modifier.weight(1f))
                Text("知道了", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = colors.income)
            }
        }

        AnimatedContent(
            targetState = state.stepIndex,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            label = "onboardingStep",
        ) { step ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.Center,
            ) {
                when (step) {
                    0 -> WelcomeStep()
                    1 -> CurrencyBudgetStep(
                        primaryCurrency = state.primaryCurrency,
                        secondaryCurrency = state.secondaryCurrency,
                        budgetInput = state.budgetInput,
                        onSelectPrimary = onSelectPrimaryCurrency,
                        onSelectSecondary = onSelectSecondaryCurrency,
                        onBudgetChange = onBudgetInputChange,
                    )
                    2 -> PermissionsStep(
                        channels = state.permissionChannels,
                        onShowRestrictedGuide = { showRestrictedGuideDialog = true },
                        onRequestChannel = { type ->
                            when (type) {
                                CaptureChannelType.NOTIFICATION,
                                CaptureChannelType.ACCESSIBILITY,
                                -> guideDialogChannel = type

                                CaptureChannelType.BANK_SMS -> smsPermissionLauncher.launch(Manifest.permission.RECEIVE_SMS)
                                else -> onRequestChannelSettings(type)
                            }
                        },
                    )
                    else -> ReadyStep(
                        primaryCurrency = state.primaryCurrency,
                        secondaryCurrency = state.secondaryCurrency,
                        budgetInput = state.budgetInput,
                        grantedCount = state.grantedSensitiveChannelCount,
                        totalSensitiveCount = state.permissionChannels.size,
                    )
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        when (state.stepIndex) {
            0 -> Button(
                onClick = onNextStep,
                colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = Color.White),
                shape = CircleShape,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
            ) {
                Text("开始设置", fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }

            OnboardingViewModel.LAST_STEP -> Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedButton(
                    onClick = onPreviousStep,
                    shape = CircleShape,
                    modifier = Modifier.height(48.dp),
                ) {
                    Text("上一步", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
                Button(
                    onClick = onComplete,
                    enabled = !state.isFinishing,
                    colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = Color.White),
                    shape = CircleShape,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                ) {
                    Text("开始记账", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                }
            }

            else -> Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedButton(
                    onClick = onPreviousStep,
                    shape = CircleShape,
                    modifier = Modifier.height(48.dp),
                ) {
                    Text("上一步", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
                Button(
                    onClick = onNextStep,
                    colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = Color.White),
                    shape = CircleShape,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                ) {
                    Text("下一步", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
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

    if (state.showSmsDeniedDialog) {
        AlertDialog(
            onDismissRequest = onDismissSmsDeniedDialog,
            containerColor = colors.surface,
            title = { Text("短信权限尚未开启", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    text = if (state.smsDeniedPermanently) {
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
}

@Composable
private fun WelcomeStep() {
    val colors = CalicoTheme.colors
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Image(
            painter = painterResource(R.drawable.calico_mascot_cheer),
            contentDescription = "小三花",
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(116.dp)
                .clip(RoundedCornerShape(36.dp))
                .border(3.dp, colors.primary.copy(alpha = 0.25f), RoundedCornerShape(36.dp)),
        )
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("欢迎来到三花账本", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
            Text(
                text = "轻量、安静、懂隐私的双币记账本",
                fontSize = 13.sp,
                color = colors.textSecondary,
                textAlign = TextAlign.Center,
            )
        }
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            PromiseCard(
                icon = Icons.Rounded.Lock,
                tint = Color(0xFFE87A3E),
                title = "本地存储",
                subtitle = "账单仅存在你的手机里",
            )
            PromiseCard(
                icon = Icons.Rounded.Security,
                tint = Color(0xFF10B981),
                title = "隐私脱敏",
                subtitle = "绝不上传余额与身份信息",
            )
            PromiseCard(
                icon = Icons.Rounded.CurrencyExchange,
                tint = Color(0xFF3B82F6),
                title = "双币记账",
                subtitle = "外币消费自动锁定汇率",
            )
        }
    }
}

@Composable
private fun CurrencyBudgetStep(
    primaryCurrency: CurrencyCode,
    secondaryCurrency: CurrencyCode,
    budgetInput: String,
    onSelectPrimary: (CurrencyCode) -> Unit,
    onSelectSecondary: (CurrencyCode) -> Unit,
    onBudgetChange: (String) -> Unit,
) {
    val colors = CalicoTheme.colors
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("币种与月度预算", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
            Text("随时可在设置中调整，不影响历史账单。", fontSize = 12.sp, color = colors.textSecondary)
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(colors.surface)
                .border(1.dp, colors.borderHairline, RoundedCornerShape(24.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OnboardingCurrencyPicker("主货币", primaryCurrency, onSelectPrimary, Modifier.weight(1f))
                OnboardingCurrencyPicker("副货币", secondaryCurrency, onSelectSecondary, Modifier.weight(1f))
            }

            HorizontalDivider(color = colors.borderHairline)

            Text("月度预算（${primaryCurrency.code}）", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf("3000", "5000", "8000", "12000").forEach { preset ->
                    val active = budgetInput.trim() == preset
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(CircleShape)
                            .background(if (active) colors.primary else colors.surfaceMuted)
                            .clickable { onBudgetChange(preset) }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "${primaryCurrency.symbol}$preset",
                            style = TabularAmountStyle.copy(fontSize = 11.sp),
                            color = if (active) Color.White else colors.textSecondary,
                        )
                    }
                }
            }

            OutlinedTextField(
                value = budgetInput,
                onValueChange = onBudgetChange,
                label = { Text("自定义预算金额") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                textStyle = TabularAmountStyle.copy(fontSize = 16.sp, color = colors.textPrimary),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = colors.primary,
                    unfocusedBorderColor = colors.borderHairline,
                    focusedContainerColor = colors.canvas,
                    unfocusedContainerColor = colors.canvas,
                ),
            )
        }
    }
}

@Composable
private fun PermissionsStep(
    channels: List<CaptureChannelDescriptor>,
    onShowRestrictedGuide: () -> Unit,
    onRequestChannel: (CaptureChannelType) -> Unit,
) {
    val colors = CalicoTheme.colors
    val hasLockedRestrictedChannel = channels.any {
        (it.type == CaptureChannelType.NOTIFICATION || it.type == CaptureChannelType.ACCESSIBILITY) &&
            it.requiresRestrictedSettingsHint &&
            !it.isPermissionGranted
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("自动记账权限", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
            Text(
                text = "按需开启，不授权也可正常手动记账",
                fontSize = 12.sp,
                color = colors.textSecondary,
            )
        }

        channels.forEach { descriptor ->
            val (icon, tint) = when (descriptor.type) {
                CaptureChannelType.NOTIFICATION -> Icons.Rounded.Notifications to Color(0xFF3B82F6)
                CaptureChannelType.ACCESSIBILITY -> Icons.Rounded.AccessibilityNew to Color(0xFF10B981)
                CaptureChannelType.BANK_SMS -> Icons.Rounded.Sms to Color(0xFF8B5CF6)
                else -> Icons.Rounded.Notifications to colors.primary
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(colors.surface)
                    .border(
                        width = 1.dp,
                        color = if (descriptor.isPermissionGranted) colors.income.copy(alpha = 0.4f) else colors.borderHairline,
                        shape = RoundedCornerShape(20.dp),
                    )
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(13.dp))
                        .background(tint.copy(alpha = if (colors.isDark) 0.18f else 0.12f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(descriptor.displayNameZh, fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                    Text(descriptor.descriptionZh, fontSize = 11.sp, color = colors.textSecondary, maxLines = 1)
                }
                if (descriptor.isPermissionGranted) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(colors.income.copy(alpha = 0.14f))
                            .padding(horizontal = 9.dp, vertical = 5.dp),
                    ) {
                        Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = colors.income, modifier = Modifier.size(13.dp))
                        Text("已开启", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = colors.income)
                    }
                } else {
                    Button(
                        onClick = { onRequestChannel(descriptor.type) },
                        colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = Color.White),
                        shape = CircleShape,
                    ) {
                        Text("去授权", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        if (hasLockedRestrictedChannel) {
            Text(
                text = "开关是灰色的点不动？查看解锁步骤 ›",
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium,
                color = colors.primary,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(CircleShape)
                    .clickable(onClick = onShowRestrictedGuide)
                    .padding(vertical = 8.dp),
            )
        }
    }
}

@Composable
private fun ReadyStep(
    primaryCurrency: CurrencyCode,
    secondaryCurrency: CurrencyCode,
    budgetInput: String,
    grantedCount: Int,
    totalSensitiveCount: Int,
) {
    val colors = CalicoTheme.colors
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Image(
            painter = painterResource(R.drawable.calico_mascot_main),
            contentDescription = "小三花就绪",
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(96.dp)
                .clip(RoundedCornerShape(30.dp))
                .border(3.dp, colors.primary.copy(alpha = 0.25f), RoundedCornerShape(30.dp)),
        )
        Text("准备就绪，开始记账吧", fontSize = 23.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(Brush.linearGradient(colors.heroGradient))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SummaryLine("主 / 副币种", "${primaryCurrency.code} · ${secondaryCurrency.code}")
            SummaryLine("月度预算", "${primaryCurrency.symbol}${budgetInput.ifBlank { "8000" }}")
            SummaryLine("自动记账", "已开启 $grantedCount / $totalSensitiveCount 项")
        }
    }
}

@Composable
private fun SummaryLine(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, fontSize = 12.sp, color = Color.White.copy(alpha = 0.82f))
        Text(value, style = TabularAmountStyle.copy(fontSize = 12.5.sp), color = Color.White)
    }
}

@Composable
private fun PromiseCard(
    icon: ImageVector,
    tint: Color,
    title: String,
    subtitle: String,
) {
    val colors = CalicoTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(colors.surface)
            .border(1.dp, colors.borderHairline, RoundedCornerShape(20.dp))
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(13.dp))
                .background(tint.copy(alpha = if (colors.isDark) 0.18f else 0.12f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
            Text(subtitle, fontSize = 11.5.sp, color = colors.textSecondary, maxLines = 1)
        }
    }
}

@Composable
private fun OnboardingCurrencyPicker(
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
                Text("${selected.code} · ${selected.displayNameZh}", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                Icon(Icons.Rounded.ExpandMore, contentDescription = null, tint = colors.textSecondary, modifier = Modifier.size(16.dp))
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
