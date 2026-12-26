package com.calicoledger.app.ui.components

import android.graphics.Color as AndroidColor
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.calicoledger.app.ui.theme.CalicoTheme
import kotlinx.coroutines.delay

@Composable
fun CalicoToastHost(
    toastManager: CalicoToastManager,
    bottomPadding: Dp,
    modifier: Modifier = Modifier,
) {
    val messages by toastManager.messages.collectAsState()
    if (messages.isEmpty()) return

    val density = LocalDensity.current
    val navBarBottomPx = WindowInsets.navigationBars.getBottom(density)
    val shadowEndPx = with(density) { SHADOW_PAD_END.roundToPx() }
    val shadowBottomPx = with(density) { SHADOW_PAD_VERTICAL.roundToPx() }
    val targetX = with(density) { 14.dp.roundToPx() } - shadowEndPx
    val targetY = with(density) { bottomPadding.roundToPx() } + navBarBottomPx - shadowBottomPx

    // Render inside a non-focusable, non-dimming WRAP_CONTENT Dialog window so toasts float
    // above ModalBottomSheet / AlertDialog while leaving the rest of the screen 100% pass-through.
    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        val dialogWindow = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect {
            dialogWindow?.let { window ->
                window.setBackgroundDrawable(ColorDrawable(AndroidColor.TRANSPARENT))
                window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                window.setDimAmount(0f)
                window.addFlags(
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                )
                window.setGravity(Gravity.BOTTOM or Gravity.END)
                window.setLayout(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                )
                window.setWindowAnimations(0)
                val attrs = window.attributes
                attrs.x = targetX.coerceAtLeast(0)
                attrs.y = targetY.coerceAtLeast(0)
                window.attributes = attrs
            }
        }

        Column(
            modifier = modifier
                .padding(
                    start = SHADOW_PAD_START,
                    top = SHADOW_PAD_VERTICAL,
                    end = SHADOW_PAD_END,
                    bottom = SHADOW_PAD_VERTICAL,
                ),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.End,
        ) {
            messages.forEach { toast ->
                key(toast.id) {
                    CalicoToastCard(
                        toast = toast,
                        onRemove = { toastManager.dismiss(toast.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun CalicoToastCard(
    toast: CalicoToastMessage,
    onRemove: () -> Unit,
) {
    val colors = CalicoTheme.colors
    val shape = RoundedCornerShape(16.dp)
    val (icon, toneColor) = when (toast.tone) {
        CalicoToastTone.SUCCESS -> Icons.Rounded.CheckCircle to Color(0xFF10B981)
        CalicoToastTone.INFO -> Icons.Rounded.Info to colors.primary
        CalicoToastTone.WARNING -> Icons.Rounded.WarningAmber to Color(0xFFF59E0B)
        CalicoToastTone.ERROR -> Icons.Rounded.ErrorOutline to colors.alert
    }

    var visible by remember(toast.id) { mutableStateOf(false) }
    var dismissing by remember(toast.id) { mutableStateOf(false) }
    val countdown = remember(toast.id) { Animatable(1f) }

    LaunchedEffect(toast.id) {
        visible = true
        countdown.animateTo(
            targetValue = 0f,
            animationSpec = tween(
                durationMillis = toast.durationMs.toInt().coerceAtLeast(300),
                easing = LinearEasing,
            ),
        )
        if (!dismissing) {
            dismissing = true
        }
    }

    LaunchedEffect(dismissing) {
        if (dismissing) {
            visible = false
            delay(EXIT_ANIM_MS)
            onRemove()
        }
    }

    AnimatedVisibility(
        visible = visible,
        enter = slideInHorizontally(
            initialOffsetX = { fullWidth -> fullWidth / 2 },
            animationSpec = tween(durationMillis = ENTER_ANIM_MS),
        ) + fadeIn(animationSpec = tween(durationMillis = ENTER_ANIM_MS)),
        exit = fadeOut(animationSpec = tween(durationMillis = EXIT_ANIM_MS.toInt())) +
            slideOutHorizontally(
                targetOffsetX = { fullWidth -> fullWidth / 2 },
                animationSpec = tween(durationMillis = EXIT_ANIM_MS.toInt()),
            ),
    ) {
        Column(
            modifier = Modifier
                .widthIn(min = 160.dp, max = 300.dp)
                .width(IntrinsicSize.Max)
                .shadow(
                    elevation = 8.dp,
                    shape = shape,
                    ambientColor = toneColor.copy(alpha = 0.2f),
                    spotColor = toneColor.copy(alpha = 0.22f),
                )
                .clip(shape)
                .background(colors.surface)
                .border(1.dp, toneColor.copy(alpha = 0.28f), shape)
                .clickable { dismissing = true },
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 10.dp, top = 10.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = toneColor,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = toast.message,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.textPrimary,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "关闭提示",
                    tint = colors.textMuted,
                    modifier = Modifier
                        .size(14.dp)
                        .clickable { dismissing = true },
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp)
                    .background(toneColor.copy(alpha = 0.12f)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(countdown.value)
                        .height(2.dp)
                        .background(toneColor.copy(alpha = 0.72f)),
                )
            }
        }
    }
}

private val SHADOW_PAD_START = 12.dp
private val SHADOW_PAD_END = 4.dp
private val SHADOW_PAD_VERTICAL = 8.dp
private const val ENTER_ANIM_MS = 220
private const val EXIT_ANIM_MS = 200L
