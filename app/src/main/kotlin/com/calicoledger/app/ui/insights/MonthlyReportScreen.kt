package com.calicoledger.app.ui.insights

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.calicoledger.app.R
import com.calicoledger.app.ui.components.CategoryIconBadge
import com.calicoledger.app.ui.theme.CalicoTheme
import com.calicoledger.app.ui.theme.TabularAmountStyle
import com.calicoledger.core.model.MoneyAmount

@Composable
fun MonthlyReportScreen(
    state: AiNotesUiState,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onBack)

    val colors = CalicoTheme.colors
    val report = state.report

    // Dedicated full-page scrollable subpage for long-form monthly reading.
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.canvas)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.surface)
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "返回",
                    tint = colors.textPrimary,
                )
            }
            Text(
                text = "${state.monthKey.ifEmpty { "本月" }} 三花深度小报告",
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary,
            )
        }
        HorizontalDivider(color = colors.borderHairline)

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Cover Banner
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(28.dp))
                    .background(Brush.linearGradient(colors.heroGradient))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Image(
                            painter = painterResource(R.drawable.calico_mascot_cheer),
                            contentDescription = "三花欢呼",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(52.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .border(1.5.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(16.dp)),
                        )
                        Column {
                            Text(
                                text = "${state.monthKey} 月度总览",
                                fontSize = 11.sp,
                                color = Color.White.copy(alpha = 0.85f),
                            )
                            Text(
                                text = MoneyAmount(
                                    report?.comparison?.currentMonthMinor ?: 0L,
                                    state.primaryCurrency,
                                ).toDisplayString(),
                                style = TabularAmountStyle.copy(fontSize = 24.sp),
                                color = Color.White,
                            )
                            if (state.secondaryTotalDisplay.isNotEmpty()) {
                                Text(
                                    text = state.secondaryTotalDisplay,
                                    style = TabularAmountStyle.copy(fontSize = 11.sp),
                                    color = Color.White.copy(alpha = 0.85f),
                                )
                            }
                        }
                    }

                    report?.comparison?.deltaPercentDecimal?.let { pct ->
                        val increased = report.comparison.deltaMinor > 0L
                        Text(
                            text = if (increased) "环比 +$pct%" else "环比 $pct%",
                            style = TabularAmountStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                            color = if (increased) Color(0xFFFDE68A) else Color(0xFFA7F3D0),
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.18f))
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }
                Text(
                    text = report?.summary ?: "本月暂无统计摘要。",
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    color = Color.White.copy(alpha = 0.94f),
                )
            }

            // 6-Month Trend Card
            ReportCard(title = "近 6 个月支出趋势", trailing = "按主币折算") {
                MonthlyTrendBarChart(
                    points = state.trendPoints,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    state.trendPoints.forEach { point ->
                        Text(
                            text = point.label,
                            style = TabularAmountStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.Medium),
                            color = colors.textMuted,
                        )
                    }
                }
            }

            // Foreign Currency Breakdown
            ReportCard(
                title = "外币支出专项拆解",
                trailing = "${report?.foreignCurrencySpends?.size ?: 0} 种外币",
            ) {
                val foreignList = report?.foreignCurrencySpends.orEmpty()
                if (foreignList.isEmpty()) {
                    Text("本月没有外币支出记录哦。", fontSize = 12.sp, color = colors.textMuted)
                } else {
                    foreignList.forEach { item ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(colors.canvas)
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column {
                                Text(
                                    text = "${item.currency.displayNameZh} (${item.currency.code})",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.textPrimary,
                                )
                                Text(
                                    text = "${item.transactionCount} 笔 · 原币 ${
                                        MoneyAmount(item.originalTotalMinor, item.currency).toDisplayString()
                                    }",
                                    style = TabularAmountStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Normal),
                                    color = colors.textSecondary,
                                )
                            }
                            Text(
                                text = MoneyAmount(item.primaryTotalMinor, state.primaryCurrency).toDisplayString(),
                                style = TabularAmountStyle.copy(fontSize = 13.sp),
                                color = colors.primary,
                            )
                        }
                    }
                }
            }

            // Category Distribution with CategoryIconBadge
            val reportCategories = report?.categoryBreakdowns.orEmpty()
            if (reportCategories.isNotEmpty()) {
                ReportCard(title = "分类消费明细") {
                    reportCategories.forEach { item ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                CategoryIconBadge(
                                    category = item.category,
                                    size = 32.dp,
                                    iconSize = 16.dp,
                                    cornerRadius = 10.dp,
                                )
                                Column {
                                    Text(
                                        text = item.category.displayNameZh,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colors.textPrimary,
                                    )
                                    Text(
                                        text = "占比 ${item.sharePercentDecimal}%",
                                        style = TabularAmountStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.Normal),
                                        color = colors.textMuted,
                                    )
                                }
                            }
                            Text(
                                text = MoneyAmount(item.totalAmountMinor, state.primaryCurrency).toDisplayString(),
                                style = TabularAmountStyle.copy(fontSize = 13.sp),
                                color = colors.textPrimary,
                            )
                        }
                    }
                }
            }

            // Top Merchants
            ReportCard(title = "高频商户 Top 榜") {
                val merchants = report?.topMerchants.orEmpty()
                if (merchants.isEmpty()) {
                    Text("本月暂无商户消费记录。", fontSize = 12.sp, color = colors.textMuted)
                } else {
                    merchants.forEachIndexed { index, merchant ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = "${index + 1}",
                                    style = TabularAmountStyle.copy(fontSize = 11.sp),
                                    color = if (index == 0) Color.White else colors.textSecondary,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(if (index == 0) colors.primary else colors.surfaceMuted)
                                        .padding(horizontal = 7.dp, vertical = 2.dp),
                                )
                                Column {
                                    Text(merchant.merchant, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                                    Text("${merchant.transactionCount} 笔", fontSize = 10.sp, color = colors.textMuted)
                                }
                            }
                            Text(
                                text = MoneyAmount(merchant.totalPrimaryMinor, state.primaryCurrency).toDisplayString(),
                                style = TabularAmountStyle.copy(fontSize = 13.sp),
                                color = colors.textPrimary,
                            )
                        }
                    }
                }
            }

            // Large Expense Alerts
            val alerts = report?.largeExpenseAlerts.orEmpty()
            if (alerts.isNotEmpty()) {
                ReportCard(title = "异常大额提醒") {
                    alerts.forEach { alert ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(colors.alert.copy(alpha = 0.08f))
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.WarningAmber,
                                    contentDescription = null,
                                    tint = colors.alert,
                                    modifier = Modifier.size(16.dp),
                                )
                                Column {
                                    Text(alert.merchant, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                                    Text(alert.reason, fontSize = 10.sp, color = colors.textSecondary)
                                }
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = MoneyAmount(alert.primaryAmountMinor, state.primaryCurrency).toDisplayString(),
                                style = TabularAmountStyle.copy(fontSize = 13.sp),
                                color = colors.alert,
                            )
                        }
                    }
                }
            }

            // Saving Suggestions
            ReportCard(title = "下月省钱小建议") {
                val suggestions = report?.savingSuggestions.orEmpty()
                suggestions.forEach { tip ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(colors.canvas)
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Lightbulb,
                            contentDescription = null,
                            tint = colors.primary,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = tip,
                            fontSize = 12.sp,
                            lineHeight = 18.sp,
                            color = colors.textPrimary,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ReportCard(
    title: String,
    trailing: String? = null,
    content: @Composable () -> Unit,
) {
    val colors = CalicoTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(colors.surface)
            .border(1.dp, colors.borderHairline, RoundedCornerShape(24.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
            trailing?.let {
                Text(it, fontSize = 11.sp, fontWeight = FontWeight.Medium, color = colors.primary)
            }
        }
        content()
    }
}

@Composable
private fun MonthlyTrendBarChart(
    points: List<MonthlyTrendPoint>,
    modifier: Modifier = Modifier,
) {
    val colors = CalicoTheme.colors
    val maxMinor = (points.maxOfOrNull { it.expenseMinor } ?: 1L).coerceAtLeast(1L)

    Canvas(modifier = modifier) {
        if (points.isEmpty()) return@Canvas
        val slotWidth = size.width / points.size.toFloat()
        val barWidth = (slotWidth * 0.48f).coerceAtMost(32.dp.toPx())
        points.forEachIndexed { index, point ->
            val ratio = (point.expenseMinor.toFloat() / maxMinor.toFloat()).coerceIn(0f, 1f)
            val barHeight = (size.height * ratio).coerceAtLeast(if (point.expenseMinor > 0L) 8.dp.toPx() else 3.dp.toPx())
            val x = slotWidth * index + (slotWidth - barWidth) / 2f
            val y = size.height - barHeight
            val isLatest = index == points.lastIndex
            drawRoundRect(
                color = if (isLatest) colors.primary else colors.primary.copy(alpha = 0.28f),
                topLeft = Offset(x, y),
                size = Size(barWidth, barHeight),
                cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
            )
        }
    }
}
