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
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.calicoledger.app.R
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

@Composable
fun AiNotesScreen(
    state: AiNotesUiState,
    onRefresh: () -> Unit,
    onQuestionInputChange: (String) -> Unit,
    onSubmitQuestion: (String?) -> Unit,
    onOpenMonthlyReport: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = CalicoTheme.colors
    val report = state.report

    // Strictly fixed-viewport Tab 2 (no outer page scroll).
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
            .padding(top = 8.dp, bottom = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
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
                Text(
                    text = "三花的财务小纸条",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary,
                )
                Text(
                    text = if (state.usedAiForReport) "AI 润色" else "本地精确统计",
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
            IconButton(
                onClick = onRefresh,
                enabled = !state.isRefreshing,
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(colors.surface)
                    .border(1.dp, colors.borderHairline, CircleShape),
            ) {
                if (state.isRefreshing) {
                    CircularProgressIndicator(
                        color = colors.primary,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(16.dp),
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "刷新洞察",
                        tint = colors.primary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }

        // Warm Summary Card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(26.dp))
                .background(colors.surface)
                .border(1.dp, colors.primary.copy(alpha = 0.22f), RoundedCornerShape(26.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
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
                        .size(28.dp)
                        .clip(CircleShape),
                )
                Text(
                    text = "${state.monthKey.ifEmpty { "本月" }} 暖心评语",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary,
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
        }

        // Category Donut + Legend Card (fills available bounded vertical slot)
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
                Text("分类占比概览", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                Text(
                    text = MoneyAmount(
                        report?.comparison?.currentMonthMinor ?: 0L,
                        state.primaryCurrency,
                    ).toDisplayString(),
                    style = TabularAmountStyle.copy(fontSize = 13.sp),
                    color = colors.primary,
                )
            }

            val breakdowns = report?.categoryBreakdowns.orEmpty()
            if (breakdowns.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("记下几笔消费后就能看到分类占比图啦", fontSize = 12.sp, color = colors.textMuted)
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxSize(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    CategoryDonutChart(
                        breakdowns = breakdowns,
                        totalMinor = report?.comparison?.currentMonthMinor ?: 0L,
                        modifier = Modifier.size(116.dp),
                    )
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
                    ) {
                        breakdowns.take(6).forEachIndexed { index, item ->
                            CategoryLegendBarRow(
                                breakdown = item,
                                primaryCurrency = state.primaryCurrency,
                                color = CategoryChartPalette[index % CategoryChartPalette.size],
                                totalMinor = report?.comparison?.currentMonthMinor ?: 1L,
                            )
                        }
                    }
                }
            }
        }

        // Quick Q&A Card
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

        // Highlighted entry to full scrollable MonthlyReport subpage
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(Brush.horizontalGradient(colors.heroGradient))
                .clickable(onClick = onOpenMonthlyReport)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = Color(0xFFFDE68A),
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = "查看本月三花深度小报告",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                )
            }
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
internal fun CategoryDonutChart(
    breakdowns: List<CategoryBreakdown>,
    totalMinor: Long,
    modifier: Modifier = Modifier,
) {
    val trackColor = CalicoTheme.colors.surfaceMuted
    Canvas(modifier = modifier) {
        val strokeWidth = 16.dp.toPx()
        if (totalMinor <= 0L || breakdowns.isEmpty()) {
            drawArc(
                color = trackColor,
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
