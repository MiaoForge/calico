package com.calicoledger.app.ui.insights

import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowOutward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.calicoledger.app.R
import com.calicoledger.app.ui.components.MonthSwitcherPill
import com.calicoledger.app.ui.theme.CalicoTheme
import com.calicoledger.app.ui.theme.TabularAmountStyle
import com.calicoledger.core.model.CategoryBreakdown
import com.calicoledger.core.model.CurrencyCode
import com.calicoledger.core.model.MoneyAmount

internal val CategoryChartPalette: List<Color> = listOf(
    Color(0xFFE87A3E),
    Color(0xFFF59E0B),
    Color(0xFF10B981),
    Color(0xFF3B82F6),
    Color(0xFF8B5CF6),
    Color(0xFFA29082),
)

private enum class AiChartMode(val labelZh: String) {
    TREND("花销曲线"),
    CATEGORY("钱去哪了"),
}

@Composable
fun AiNotesScreen(
    state: AiNotesUiState,
    onPreviousMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onResetToCurrentMonth: () -> Unit,
    onRefresh: () -> Unit,
    onQuestionInputChange: (String) -> Unit,
    onSubmitQuestion: (String?) -> Unit,
    onOpenMonthlyReport: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = CalicoTheme.colors
    val report = state.report
    val currentMonthExpenseMinor = report?.comparison?.currentMonthMinor ?: 0L
    var chartMode by remember { mutableStateOf(AiChartMode.TREND) }

    val monthDisplayLabel = remember(state.selectedMonth) {
        val nowYear = java.time.YearMonth.now().year
        if (state.selectedMonth.year == nowYear) {
            "${state.selectedMonth.monthValue}月"
        } else {
            "${state.selectedMonth.year}年${state.selectedMonth.monthValue}月"
        }
    }

    // Strictly fixed-viewport Tab 2 (no outer page scroll).
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
            .padding(top = 8.dp, bottom = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Top header bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = "小纸条",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary,
                    maxLines = 1,
                )
                MonthSwitcherPill(
                    selectedMonth = state.selectedMonth,
                    canGoNext = state.canGoNextMonth,
                    onPrevious = onPreviousMonth,
                    onNext = onNextMonth,
                    onResetToCurrent = onResetToCurrentMonth,
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(colors.surface)
                        .border(1.dp, colors.borderHairline, CircleShape)
                        .clickable(enabled = !state.isRefreshing, onClick = onRefresh),
                    contentAlignment = Alignment.Center,
                ) {
                    if (state.isRefreshing) {
                        CircularProgressIndicator(
                            color = colors.primary,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(13.dp),
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "刷新洞察",
                            tint = colors.primary,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(colors.primary.copy(alpha = 0.12f))
                        .clickable(onClick = onOpenMonthlyReport)
                        .padding(horizontal = 9.dp, vertical = 5.dp),
                ) {
                    Text(
                        text = "完整报告",
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.primary,
                        maxLines = 1,
                    )
                    Icon(
                        imageVector = Icons.Rounded.ArrowOutward,
                        contentDescription = null,
                        tint = colors.primary,
                        modifier = Modifier.size(12.dp),
                    )
                }
            }
        }

        // Warm Whisper Recap Card with 3.dp gradient top accent strip
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(26.dp))
                .background(colors.surface)
                .border(1.dp, colors.primary.copy(alpha = 0.2f), RoundedCornerShape(26.dp)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .background(
                        Brush.horizontalGradient(
                            listOf(Color(0xFFE87A3E), Color(0xFF8B5CF6), Color(0xFFFB923C)),
                        ),
                    ),
            )
            Column(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Image(
                            painter = painterResource(R.drawable.calico_mascot_main),
                            contentDescription = "小三花",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(26.dp)
                                .clip(CircleShape),
                        )
                        Text(
                            text = "$monthDisplayLabel 悄悄话复盘",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.textPrimary,
                        )
                    }
                    Text(
                        text = if (state.usedAiForReport) "AI 润色" else "本地精准统计",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (state.usedAiForReport) colors.primary else colors.income,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(
                                if (state.usedAiForReport) colors.primary.copy(alpha = 0.12f)
                                else colors.income.copy(alpha = 0.12f),
                            )
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }

                Text(
                    text = report?.summary ?: "小三花正在整理本月账单，稍等一下喵～",
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    color = colors.textSecondary,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )

                // Soft apricot full-width button inside recap card (matches prototype)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(colors.primary.copy(alpha = 0.1f))
                        .clickable(onClick = onOpenMonthlyReport)
                        .padding(vertical = 9.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "拆开本月完整分析报告",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.primary,
                    )
                    Spacer(Modifier.width(2.dp))
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = colors.primary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }

        // Primary Interactive Chart Card (fills available bounded vertical slot cleanly)
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(26.dp))
                .background(colors.surface)
                .border(1.dp, colors.borderHairline, RoundedCornerShape(26.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.surfaceMuted)
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    AiChartMode.entries.forEach { mode ->
                        val active = mode == chartMode
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(9.dp))
                                .background(if (active) colors.surface else Color.Transparent)
                                .clickable { chartMode = mode }
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                        ) {
                            Text(
                                text = mode.labelZh,
                                fontSize = 11.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                color = if (active) colors.textPrimary else colors.textSecondary,
                            )
                        }
                    }
                }
                Text(
                    text = "$monthDisplayLabel ${MoneyAmount(currentMonthExpenseMinor, state.primaryCurrency).toDisplayString()}",
                    style = TabularAmountStyle.copy(fontSize = 12.sp),
                    color = colors.textPrimary,
                )
            }

            when (chartMode) {
                AiChartMode.TREND -> {
                    SmoothTrendAreaChart(
                        points = state.trendPoints,
                        primaryCurrency = state.primaryCurrency,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                    )
                }

                AiChartMode.CATEGORY -> {
                    val breakdowns = report?.categoryBreakdowns.orEmpty()
                    if (breakdowns.isEmpty()) {
                        Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Text("记下几笔消费后就能看到分类占比图啦", fontSize = 12.sp, color = colors.textMuted)
                        }
                    } else {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            CategoryDonutWithCenter(
                                breakdowns = breakdowns,
                                totalMinor = currentMonthExpenseMinor,
                                primaryCurrency = state.primaryCurrency,
                                modifier = Modifier.size(132.dp),
                            )
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(9.dp, Alignment.CenterVertically),
                            ) {
                                breakdowns.take(6).forEachIndexed { index, item ->
                                    CategoryLegendBarRow(
                                        breakdown = item,
                                        primaryCurrency = state.primaryCurrency,
                                        color = CategoryChartPalette[index % CategoryChartPalette.size],
                                        totalMinor = currentMonthExpenseMinor.coerceAtLeast(1L),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Compact Quick Q&A Card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(colors.surface)
                .border(1.dp, colors.borderHairline, RoundedCornerShape(24.dp))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                listOf("这个月港币一共花了多少？", "餐饮花了多少？", "最大一笔支出是什么？").forEach { prompt ->
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(colors.surfaceMuted)
                            .clickable { onSubmitQuestion(prompt) }
                            .padding(horizontal = 8.dp, vertical = 5.dp),
                    ) {
                        Text(
                            text = prompt,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium,
                            color = colors.textSecondary,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }

            state.latestAnswer?.let { answer ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(colors.primary.copy(alpha = 0.09f))
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                ) {
                    Text(
                        text = if (state.latestAnswerUsedAi) "AI 回答（基于精确统计）" else "本地精准计算",
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.primary,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = answer,
                        fontSize = 11.sp,
                        lineHeight = 16.sp,
                        color = colors.textPrimary,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = state.questionInput,
                    onValueChange = onQuestionInputChange,
                    placeholder = { Text("问问小三花：例如 餐饮花了多少？", fontSize = 11.sp) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { onSubmitQuestion(null) }),
                    shape = CircleShape,
                    modifier = Modifier.weight(1f),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = colors.primary,
                        unfocusedBorderColor = colors.borderHairline,
                        focusedContainerColor = colors.surfaceMuted,
                        unfocusedContainerColor = colors.surfaceMuted,
                        focusedTextColor = colors.textPrimary,
                        unfocusedTextColor = colors.textPrimary,
                    ),
                )
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(colors.primary)
                        .clickable(enabled = !state.isAnswering) { onSubmitQuestion(null) },
                    contentAlignment = Alignment.Center,
                ) {
                    if (state.isAnswering) {
                        CircularProgressIndicator(
                            color = Color.White,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(16.dp),
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.ArrowUpward,
                            contentDescription = "提问",
                            tint = Color.White,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SmoothTrendAreaChart(
    points: List<MonthlyTrendPoint>,
    primaryCurrency: CurrencyCode,
    modifier: Modifier = Modifier,
) {
    val colors = CalicoTheme.colors
    if (points.isEmpty()) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            Text("暂无月度趋势数据", fontSize = 12.sp, color = colors.textMuted)
        }
        return
    }

    val maxMinor = (points.maxOfOrNull { it.expenseMinor } ?: 1L).coerceAtLeast(1L)
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // Peak hint row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "峰值 ${MoneyAmount(maxMinor, primaryCurrency).toDisplayString()}",
                style = TabularAmountStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.Medium),
                color = colors.textMuted,
            )
            Text(
                text = "近 ${points.size} 个月支出曲线",
                fontSize = 10.sp,
                color = colors.textMuted,
            )
        }

        Canvas(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 2.dp),
        ) {
            val gridColor = colors.borderHairline
            val lineColor = colors.primary
            val topPad = 14.dp.toPx()
            val bottomPad = 6.dp.toPx()
            val usableHeight = (size.height - topPad - bottomPad).coerceAtLeast(1f)

            // Subtle horizontal guide lines
            listOf(0f, 0.5f, 1f).forEach { frac ->
                val y = topPad + usableHeight * frac
                drawLine(
                    color = gridColor,
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = 1.dp.toPx(),
                )
            }

            val stepX = if (points.size > 1) size.width / (points.size - 1).toFloat() else 0f
            val coords = points.mapIndexed { index, point ->
                val ratio = (point.expenseMinor.toFloat() / maxMinor.toFloat()).coerceIn(0f, 1f)
                Offset(
                    x = if (points.size > 1) index * stepX else size.width / 2f,
                    y = topPad + usableHeight * (1f - ratio),
                )
            }

            val linePath = Path().apply {
                moveTo(coords.first().x, coords.first().y)
                for (i in 0 until coords.lastIndex) {
                    val p0 = coords[i]
                    val p1 = coords[i + 1]
                    val midX = (p0.x + p1.x) / 2f
                    cubicTo(midX, p0.y, midX, p1.y, p1.x, p1.y)
                }
            }

            val fillPath = Path().apply {
                addPath(linePath)
                lineTo(coords.last().x, topPad + usableHeight)
                lineTo(coords.first().x, topPad + usableHeight)
                close()
            }

            drawPath(
                path = fillPath,
                brush = Brush.verticalGradient(
                    colors = listOf(lineColor.copy(alpha = 0.28f), lineColor.copy(alpha = 0.02f)),
                    startY = topPad,
                    endY = topPad + usableHeight,
                ),
            )
            drawPath(
                path = linePath,
                color = lineColor,
                style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
            )

            coords.forEachIndexed { index, point ->
                val isLatest = index == coords.lastIndex
                drawCircle(
                    color = colors.surface,
                    radius = if (isLatest) 6.dp.toPx() else 4.dp.toPx(),
                    center = point,
                )
                drawCircle(
                    color = lineColor,
                    radius = if (isLatest) 4.dp.toPx() else 2.5.dp.toPx(),
                    center = point,
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            points.forEachIndexed { index, point ->
                Text(
                    text = point.label,
                    style = TabularAmountStyle.copy(
                        fontSize = 10.sp,
                        fontWeight = if (index == points.lastIndex) FontWeight.Bold else FontWeight.Medium,
                    ),
                    color = if (index == points.lastIndex) colors.primary else colors.textMuted,
                )
            }
        }
    }
}

@Composable
private fun CategoryDonutWithCenter(
    breakdowns: List<CategoryBreakdown>,
    totalMinor: Long,
    primaryCurrency: CurrencyCode,
    modifier: Modifier = Modifier,
) {
    val colors = CalicoTheme.colors
    val topItem = breakdowns.firstOrNull()
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokeWidth = 17.dp.toPx()
            if (totalMinor <= 0L || breakdowns.isEmpty()) {
                drawArc(
                    color = colors.surfaceMuted,
                    startAngle = 0f,
                    sweepAngle = 360f,
                    useCenter = false,
                    style = Stroke(width = strokeWidth),
                )
                return@Canvas
            }
            var startAngle = -90f
            breakdowns.forEachIndexed { index, item ->
                val sweep = (item.totalAmountMinor.toFloat() / totalMinor.toFloat()) * 360f
                drawArc(
                    color = CategoryChartPalette[index % CategoryChartPalette.size],
                    startAngle = startAngle,
                    sweepAngle = (sweep - 2f).coerceAtLeast(1f),
                    useCenter = false,
                    style = Stroke(width = strokeWidth, cap = StrokeCap.Butt),
                )
                startAngle += sweep
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = topItem?.category?.displayNameZh ?: "总支出",
                fontSize = 10.sp,
                fontWeight = FontWeight.Medium,
                color = colors.textMuted,
            )
            Text(
                text = topItem?.let { "${it.sharePercentDecimal}%" }
                    ?: MoneyAmount(totalMinor, primaryCurrency).toDisplayString(),
                style = TabularAmountStyle.copy(fontSize = 16.sp, fontWeight = FontWeight.Bold),
                color = colors.textPrimary,
            )
        }
    }
}

@Composable
private fun CategoryLegendBarRow(
    breakdown: CategoryBreakdown,
    primaryCurrency: CurrencyCode,
    color: Color,
    totalMinor: Long,
) {
    val colors = CalicoTheme.colors
    val ratio = if (totalMinor > 0L) {
        (breakdown.totalAmountMinor.toFloat() / totalMinor.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(color),
                )
                Text(
                    text = "${breakdown.category.displayNameZh} ${breakdown.sharePercentDecimal}%",
                    style = TabularAmountStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
                    color = colors.textPrimary,
                )
            }
            Text(
                text = MoneyAmount(breakdown.totalAmountMinor, primaryCurrency).toDisplayString(),
                style = TabularAmountStyle.copy(fontSize = 11.sp),
                color = colors.textSecondary,
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(CircleShape)
                .background(colors.surfaceMuted),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(ratio.coerceAtLeast(0.03f))
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(color),
            )
        }
    }
}
