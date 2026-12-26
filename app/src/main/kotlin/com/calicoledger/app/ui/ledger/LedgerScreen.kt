package com.calicoledger.app.ui.ledger

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.calicoledger.app.R
import com.calicoledger.app.ui.components.CategoryIconBadge
import com.calicoledger.app.ui.components.MonthSwitcherPill
import com.calicoledger.app.ui.theme.CalicoTheme
import com.calicoledger.app.ui.theme.TabularAmountStyle
import com.calicoledger.app.ui.theme.TabularHeroFractionStyle
import com.calicoledger.app.ui.theme.TabularHeroIntegerStyle
import com.calicoledger.core.model.CaptureSource
import com.calicoledger.core.model.MoneyAmount
import com.calicoledger.core.model.Transaction
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val RowTimeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm")

@Composable
fun LedgerScreen(
    state: LedgerUiState,
    hasActiveAutoCapture: Boolean,
    onPreviousMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onResetToCurrentMonth: () -> Unit,
    onToggleSearch: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onToggleSearchAllMonths: () -> Unit,
    onSelectFilter: (LedgerFilter) -> Unit,
    onPetMascot: () -> Unit,
    onOpenPending: (Transaction) -> Unit,
    onOpenDetail: (Transaction) -> Unit,
    onOpenManualAdd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = CalicoTheme.colors

    // Fixed-viewport Tab 1: outer Column never scrolls; only the inner LazyColumn scrolls.
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
            .padding(top = 8.dp, bottom = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        LedgerTopHeader(
            hasActiveAutoCapture = hasActiveAutoCapture,
            state = state,
            onPreviousMonth = onPreviousMonth,
            onNextMonth = onNextMonth,
            onResetToCurrentMonth = onResetToCurrentMonth,
        )

        HeroDualCurrencyCard(
            state = state,
            onPetMascot = onPetMascot,
        )

        if (state.pendingTransactions.isNotEmpty()) {
            PendingCaptureBanner(
                count = state.pendingTransactions.size,
                latest = state.pendingTransactions.first(),
                onClick = { onOpenPending(state.pendingTransactions.first()) },
            )
        }

        LedgerFilterBar(
            selected = state.selectedFilter,
            onSelect = onSelectFilter,
        )

        // Bounded inner-scrollable ledger container
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(26.dp))
                .background(colors.surface)
                .border(1.dp, colors.borderHairline, RoundedCornerShape(26.dp)),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = if (state.isSearchOpen && state.searchQuery.isNotBlank() && state.searchAllMonths) {
                            "全部月份搜索"
                        } else {
                            "最近账单"
                        },
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.textPrimary,
                    )
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(
                                if (state.isSearchOpen) colors.primary.copy(alpha = 0.14f)
                                else colors.surfaceMuted.copy(alpha = 0.7f),
                            )
                            .clickable(onClick = onToggleSearch),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (state.isSearchOpen) Icons.Rounded.Close else Icons.Rounded.Search,
                            contentDescription = if (state.isSearchOpen) "关闭搜索" else "搜索账单",
                            tint = if (state.isSearchOpen) colors.primary else colors.textSecondary,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
                Text(
                    text = "共 ${state.filteredTransactions.size} 笔  ${
                        MoneyAmount(state.filteredExpenseTotalMinor, state.primaryCurrency).toDisplayString()
                    }",
                    style = TabularAmountStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
                    color = colors.textSecondary,
                )
            }

            if (state.isSearchOpen) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(34.dp)
                            .clip(CircleShape)
                            .background(colors.canvas)
                            .border(1.dp, colors.borderHairline, CircleShape)
                            .padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            tint = colors.textMuted,
                            modifier = Modifier.size(14.dp),
                        )
                        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                            if (state.searchQuery.isEmpty()) {
                                Text(
                                    text = "搜商户、备注或分类",
                                    fontSize = 11.5.sp,
                                    color = colors.textMuted,
                                    maxLines = 1,
                                )
                            }
                            BasicTextField(
                                value = state.searchQuery,
                                onValueChange = onSearchQueryChange,
                                singleLine = true,
                                textStyle = TabularAmountStyle.copy(
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Normal,
                                    color = colors.textPrimary,
                                ),
                                cursorBrush = SolidColor(colors.primary),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        if (state.searchQuery.isNotEmpty()) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "清除关键词",
                                tint = colors.textMuted,
                                modifier = Modifier
                                    .size(14.dp)
                                    .clickable { onSearchQueryChange("") },
                            )
                        }
                    }

                    Text(
                        text = "全部月份",
                        fontSize = 10.5.sp,
                        fontWeight = if (state.searchAllMonths) FontWeight.Bold else FontWeight.Medium,
                        color = if (state.searchAllMonths) Color.White else colors.textSecondary,
                        maxLines = 1,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (state.searchAllMonths) colors.primary else colors.surfaceMuted)
                            .clickable(onClick = onToggleSearchAllMonths)
                            .padding(horizontal = 9.dp, vertical = 7.dp),
                    )
                }
            }

            HorizontalDivider(color = colors.borderHairline)

            if (state.filteredTransactions.isEmpty()) {
                val emptyText = when {
                    state.isSearchOpen && state.searchQuery.isNotBlank() -> "没有找到匹配的账单"
                    state.canGoNextMonth -> "这个月没有账单记录"
                    else -> "还没有账单，记下第一笔吧"
                }
                EmptyLedgerContent(
                    message = emptyText,
                    showAction = !(state.isSearchOpen && state.searchQuery.isNotBlank()),
                    onOpenManualAdd = onOpenManualAdd,
                )
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    items(
                        items = state.filteredTransactions,
                        key = { it.id },
                    ) { txn ->
                        TransactionRow(
                            transaction = txn,
                            onClick = { onOpenDetail(txn) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LedgerTopHeader(
    hasActiveAutoCapture: Boolean,
    state: LedgerUiState,
    onPreviousMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onResetToCurrentMonth: () -> Unit,
) {
    val colors = CalicoTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Image(
            painter = painterResource(R.drawable.calico_mascot_main),
            contentDescription = "小三花",
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .border(2.dp, colors.primary.copy(alpha = 0.25f), CircleShape),
        )
        Text(
            text = "三花账本",
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            color = colors.textPrimary,
            maxLines = 1,
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            modifier = Modifier
                .clip(CircleShape)
                .background(
                    if (hasActiveAutoCapture) colors.primary.copy(alpha = 0.12f)
                    else colors.surfaceMuted,
                )
                .padding(horizontal = 6.dp, vertical = 2.5.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(4.5.dp)
                    .clip(CircleShape)
                    .background(if (hasActiveAutoCapture) colors.primary else colors.textMuted),
            )
            Text(
                text = if (hasActiveAutoCapture) "值班中" else "手动",
                fontSize = 9.5.sp,
                lineHeight = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (hasActiveAutoCapture) colors.primary else colors.textSecondary,
                maxLines = 1,
            )
        }
        Spacer(Modifier.weight(1f))
        MonthSwitcherPill(
            selectedMonth = state.selectedMonth,
            canGoNext = state.canGoNextMonth,
            onPrevious = onPreviousMonth,
            onNext = onNextMonth,
            onResetToCurrent = onResetToCurrentMonth,
        )
    }
}

@Composable
private fun HeroDualCurrencyCard(
    state: LedgerUiState,
    onPetMascot: () -> Unit,
) {
    val colors = CalicoTheme.colors
    var bounce by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (bounce) 1.14f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
        label = "mascotBounce",
    )
    LaunchedEffect(bounce) {
        if (bounce) {
            delay(180L)
            bounce = false
        }
    }

    val totalDisplay = MoneyAmount(state.totalExpenseMinor, state.primaryCurrency).toDisplayString()
    val sym = state.primaryCurrency.symbol
    val numberBody = totalDisplay.removePrefix(sym).trim()
    val intPart = numberBody.substringBefore('.')
    val decPart = if (numberBody.contains('.')) ".${numberBody.substringAfter('.')}" else ""

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .background(Brush.linearGradient(colors.heroGradient))
            .padding(16.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = state.monthLabel,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color.White.copy(alpha = 0.85f),
                    )
                    Text(
                        text = "${state.primaryCurrency.code}/${state.secondaryCurrency.code} 双币",
                        fontSize = 9.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.18f))
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                    )
                }

                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = sym,
                        style = TabularHeroFractionStyle,
                        color = Color.White.copy(alpha = 0.85f),
                        modifier = Modifier.padding(end = 3.dp, bottom = 2.dp),
                    )
                    Text(text = intPart, style = TabularHeroIntegerStyle, color = Color.White)
                    if (decPart.isNotEmpty()) {
                        Text(
                            text = decPart,
                            style = TabularHeroFractionStyle,
                            color = Color.White.copy(alpha = 0.8f),
                            modifier = Modifier.padding(bottom = 2.dp),
                        )
                    }
                }

                Spacer(Modifier.height(6.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.18f))
                        .padding(horizontal = 9.dp, vertical = 3.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SwapHoriz,
                        contentDescription = null,
                        tint = Color(0xFFFDE68A),
                        modifier = Modifier.size(13.dp),
                    )
                    Text(
                        text = state.secondaryTotalDisplay,
                        style = TabularAmountStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
                        color = Color.White.copy(alpha = 0.95f),
                    )
                }
            }

            Box(
                modifier = Modifier
                    .padding(end = 2.dp, bottom = 2.dp)
                    .scale(scale)
                    .clickable {
                        bounce = true
                        onPetMascot()
                    },
            ) {
                Box(
                    modifier = Modifier
                        .size(58.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(Color.White.copy(alpha = 0.22f))
                        .border(1.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(20.dp))
                        .padding(4.dp),
                ) {
                    Image(
                        painter = painterResource(R.drawable.calico_mascot_main),
                        contentDescription = "戳戳小三花",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(15.dp)),
                    )
                }
                Text(
                    text = "戳我",
                    fontSize = 8.5.sp,
                    lineHeight = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF2E231D),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .offset(x = 4.dp, y = 4.dp)
                        .clip(CircleShape)
                        .background(Color(0xFFFCD34D))
                        .border(1.dp, Color.White.copy(alpha = 0.85f), CircleShape)
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                )
            }
        }

        Spacer(Modifier.height(10.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(Color.White.copy(alpha = 0.14f))
                .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(14.dp))
                .padding(horizontal = 10.dp, vertical = 6.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.AutoAwesome,
                contentDescription = null,
                tint = Color(0xFFFDE68A),
                modifier = Modifier.size(12.dp),
            )
            Text(
                text = state.currentWhisper,
                fontSize = 11.sp,
                color = Color.White.copy(alpha = 0.95f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            val budgetLeftText = if (state.budgetLeftMinor >= 0L) {
                "还能花 ${MoneyAmount(state.budgetLeftMinor, state.primaryCurrency).toDisplayString()}"
            } else {
                "已超支 ${MoneyAmount(-state.budgetLeftMinor, state.primaryCurrency).toDisplayString()}"
            }
            Text(
                text = budgetLeftText,
                style = TabularAmountStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
                color = Color.White,
            )
            Text(
                text = "月预算 ${MoneyAmount(state.monthlyBudgetMinor, state.primaryCurrency).toDisplayString()}",
                style = TabularAmountStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Normal),
                color = Color.White.copy(alpha = 0.8f),
            )
        }
        Spacer(Modifier.height(5.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.16f)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(state.budgetProgress.coerceAtLeast(0.02f))
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(Brush.horizontalGradient(listOf(Color(0xFFFDE68A), Color.White))),
            )
        }

        Spacer(Modifier.height(10.dp))
        HorizontalDivider(color = Color.White.copy(alpha = 0.18f))
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier.weight(1.25f),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "参考汇率",
                    fontSize = 10.sp,
                    lineHeight = 14.sp,
                    color = Color.White.copy(alpha = 0.78f),
                )
                Text(
                    text = state.fxHintText,
                    style = TabularAmountStyle.copy(fontSize = 10.5.sp, lineHeight = 14.sp, fontWeight = FontWeight.SemiBold),
                    color = Color.White,
                    maxLines = 1,
                )
            }
            Box(
                modifier = Modifier
                    .padding(horizontal = 10.dp)
                    .width(1.dp)
                    .height(14.dp)
                    .background(Color.White.copy(alpha = 0.22f)),
            )
            Row(
                modifier = Modifier.weight(0.85f),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "日均花销",
                    fontSize = 10.sp,
                    lineHeight = 14.sp,
                    color = Color.White.copy(alpha = 0.78f),
                )
                Text(
                    text = MoneyAmount(state.dailyAvgMinor, state.primaryCurrency).toDisplayString(),
                    style = TabularAmountStyle.copy(fontSize = 10.5.sp, lineHeight = 14.sp, fontWeight = FontWeight.SemiBold),
                    color = Color.White,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun PendingCaptureBanner(
    count: Int,
    latest: Transaction,
    onClick: () -> Unit,
) {
    val colors = CalicoTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(colors.primary.copy(alpha = 0.12f))
            .border(1.dp, colors.primary.copy(alpha = 0.3f), RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f),
        ) {
            Icon(
                imageVector = Icons.Rounded.NotificationsActive,
                contentDescription = null,
                tint = colors.primary,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = "小三花叼回 $count 笔待确认：${latest.merchant}",
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.primaryAccent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            text = "去确认 ›",
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = colors.primary,
        )
    }
}

@Composable
private fun LedgerFilterBar(
    selected: LedgerFilter,
    onSelect: (LedgerFilter) -> Unit,
) {
    val colors = CalicoTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        LedgerFilter.entries.forEach { filter ->
            val active = filter == selected
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(if (active) colors.primary else colors.surface)
                    .border(
                        width = 1.dp,
                        color = if (active) colors.primary else colors.borderHairline,
                        shape = CircleShape,
                    )
                    .clickable { onSelect(filter) }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Text(
                    text = filter.labelZh,
                    fontSize = 11.sp,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (active) Color.White else colors.textSecondary,
                )
            }
        }
    }
}

@Composable
private fun TransactionRow(
    transaction: Transaction,
    onClick: () -> Unit,
) {
    val colors = CalicoTheme.colors
    val primarySource = transaction.mergedSources.first()
    val sourceColor = when (primarySource) {
        CaptureSource.WECHAT_NOTIFICATION, CaptureSource.WECHAT_ACCESSIBILITY -> colors.wechatPay
        CaptureSource.ALIPAY_NOTIFICATION, CaptureSource.ALIPAY_ACCESSIBILITY -> colors.alipay
        CaptureSource.SCREENSHOT_OCR -> Color(0xFF0EA5E9)
        else -> colors.primary
    }
    val formattedTime = remember(transaction.timestampEpochMs) {
        Instant.ofEpochMilli(transaction.timestampEpochMs)
            .atZone(ZoneId.systemDefault())
            .format(RowTimeFormatter)
    }
    val isForeign = transaction.originalCurrency != transaction.primaryCurrency

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.size(40.dp)) {
            CategoryIconBadge(
                category = transaction.category,
                size = 38.dp,
                iconSize = 19.dp,
                cornerRadius = 13.dp,
                modifier = Modifier.align(Alignment.Center),
            )
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(11.dp)
                    .clip(CircleShape)
                    .background(sourceColor)
                    .border(1.5.dp, colors.surface, CircleShape),
            )
        }

        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Text(
                    text = transaction.merchant,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (transaction.mergedSources.size > 1) {
                    Text(
                        text = "已自动合并去重",
                        fontSize = 9.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.primary,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(colors.primary.copy(alpha = 0.1f))
                            .padding(horizontal = 5.dp, vertical = 1.dp),
                    )
                }
            }
            Spacer(Modifier.height(2.dp))
            Text(
                text = "$formattedTime  ${transaction.account}",
                fontSize = 11.sp,
                color = colors.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = "${if (transaction.isExpense) "-" else "+"}${transaction.primaryAmount.toDisplayString()}",
                style = TabularAmountStyle,
                color = if (transaction.isExpense) colors.textPrimary else colors.income,
            )
            if (isForeign) {
                Text(
                    text = "原币 ${transaction.originalAmount.toDisplayString()}",
                    style = TabularAmountStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.Medium),
                    color = colors.primary,
                )
            }
        }
    }
}

@Composable
private fun EmptyLedgerContent(
    message: String,
    showAction: Boolean,
    onOpenManualAdd: () -> Unit,
) {
    val colors = CalicoTheme.colors
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Image(
            painter = painterResource(R.drawable.calico_mascot_cheer),
            contentDescription = "小三花等待记账",
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(56.dp)
                .clip(RoundedCornerShape(18.dp)),
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = message,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = colors.textSecondary,
        )
        if (showAction) {
            Spacer(Modifier.height(14.dp))
            Button(
                onClick = onOpenManualAdd,
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.primary,
                    contentColor = Color.White,
                ),
                shape = CircleShape,
            ) {
                Text("记一笔", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
