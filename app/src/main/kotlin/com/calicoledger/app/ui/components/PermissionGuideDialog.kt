package com.calicoledger.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.calicoledger.app.ui.theme.CalicoTheme
import com.calicoledger.capture.base.CaptureChannelType
import com.calicoledger.core.database.entity.CaptureLogStatus
import com.calicoledger.core.model.CaptureSource

@Composable
fun ChannelPermissionGuideDialog(
    channelType: CaptureChannelType,
    onDismiss: () -> Unit,
    onProceed: () -> Unit,
) {
    val isAccessibility = channelType == CaptureChannelType.ACCESSIBILITY
    val title = if (isAccessibility) "开启无障碍支付识别" else "开启通知监听"
    val steps = if (isAccessibility) {
        listOf(
            "进入后向下滑，点击「已下载的应用」（部分手机叫「已安装的服务」）",
            "找到并点开「三花账本」",
            "打开开关并返回三花账本",
        )
    } else {
        listOf(
            "在列表中找到「三花账本」",
            "开启「允许通知使用权」并返回",
            "微信请同步在「微信设置 → 新消息通知」中开启「通知显示消息详情」，否则通知不含金额",
        )
    }

    StepGuideAlertDialog(
        title = title,
        steps = steps,
        dismissLabel = "取消",
        confirmLabel = "知道了，去设置",
        onDismiss = onDismiss,
        onConfirm = onProceed,
    )
}

@Composable
fun RestrictedSettingsGuideDialog(
    onDismiss: () -> Unit,
    onOpenAppInfo: () -> Unit,
) {
    StepGuideAlertDialog(
        title = "开关是灰色的怎么解锁？",
        steps = listOf(
            "先去点一次灰色的通知或无障碍开关，让系统弹出「受限设置」提示后点确定",
            "点下方按钮进入应用信息，点击右上角「⋮」→「允许受限设置」",
            "回到三花账本，再次开启开关即可",
        ),
        dismissLabel = "关闭",
        confirmLabel = "打开应用信息",
        onDismiss = onDismiss,
        onConfirm = onOpenAppInfo,
    )
}

@Composable
private fun StepGuideAlertDialog(
    title: String,
    steps: List<String>,
    dismissLabel: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val colors = CalicoTheme.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = {
            Text(
                text = title,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary,
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                steps.forEachIndexed { index, text ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.canvas)
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(20.dp)
                                .clip(CircleShape)
                                .background(colors.primary),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "${index + 1}",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                            )
                        }
                        Text(
                            text = text,
                            fontSize = 12.5.sp,
                            lineHeight = 18.sp,
                            color = colors.textPrimary,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.primary,
                    contentColor = Color.White,
                ),
                shape = CircleShape,
            ) {
                Text(confirmLabel, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(dismissLabel, color = colors.textSecondary)
            }
        },
    )
}

fun captureSourceDisplayNameZh(rawSource: String): String {
    val source = CaptureSource.entries.firstOrNull { it.name == rawSource } ?: return "自动识别"
    return when (source) {
        CaptureSource.WECHAT_NOTIFICATION -> "微信支付"
        CaptureSource.WECHAT_ACCESSIBILITY -> "微信支付页"
        CaptureSource.ALIPAY_NOTIFICATION -> "支付宝"
        CaptureSource.ALIPAY_ACCESSIBILITY -> "支付宝支付页"
        CaptureSource.BANK_NOTIFICATION -> "银行通知"
        CaptureSource.BANK_SMS -> "银行短信"
        CaptureSource.EMAIL_BILL -> "邮件账单"
        CaptureSource.CSV_IMPORT -> "账单导入"
        CaptureSource.SCREENSHOT_OCR -> "截图识别"
        CaptureSource.MANUAL -> "手动记账"
    }
}

fun captureLogStatusDisplay(rawStatus: String): Pair<String, CaptureLogStatus?> =
    when (val status = CaptureLogStatus.entries.firstOrNull { it.name == rawStatus }) {
        CaptureLogStatus.CAPTURED -> "已记账" to status
        CaptureLogStatus.MERGED -> "已合并" to status
        CaptureLogStatus.IGNORED -> "已跳过" to status
        CaptureLogStatus.DISMISSED -> "已忽略" to status
        null -> "已处理" to null
    }
