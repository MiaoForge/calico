package com.calicoledger.app.ui.ledger

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.calicoledger.app.R
import com.calicoledger.app.data.PendingCapturePreview
import com.calicoledger.app.ui.components.CategoryIconBadge
import com.calicoledger.app.ui.theme.CalicoTheme
import com.calicoledger.app.ui.theme.TabularAmountStyle
import com.calicoledger.core.model.CurrencyCode
import com.calicoledger.core.model.CurrencyConverter
import com.calicoledger.core.model.MoneyAmount
import com.calicoledger.core.model.Transaction
import com.calicoledger.core.model.TransactionCategory
import com.calicoledger.core.pipeline.DeduplicationEngine
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val SheetDateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AutoCaptureConfirmSheet(
    preview: PendingCapturePreview,
    onConfirm: (merchant: String, category: TransactionCategory, note: String?) -> Unit,
    onDismissItem: () -> Unit,
    onClose: () -> Unit,
) {
    val colors = CalicoTheme.colors
    val txn = preview.transaction
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var merchantText by remember(txn.id) { mutableStateOf(txn.merchant) }
    var selectedCategory by remember(txn.id) { mutableStateOf(txn.category) }
    var noteText by remember(txn.id) { mutableStateOf(txn.note.orEmpty()) }
    var showSanitized by remember(txn.id) { mutableStateOf(false) }
    val isGenericMerchant = remember(txn.merchant) { DeduplicationEngine.isGenericMerchant(txn.merchant) }

    val isForeign = txn.originalCurrency != txn.primaryCurrency
    val sourceLabel = txn.mergedSources.joinToString(" + ") { it.displayNameZh }

    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = sheetState,
        containerColor = colors.surface,
        shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Image(
                painter = painterResource(R.drawable.calico_mascot_cheer),
                contentDescription = "小三花欢呼",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(64.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .border(2.dp, colors.primary.copy(alpha = 0.25f), RoundedCornerShape(22.dp)),
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = if (txn.isExpense) "咻！小三花帮你叼回一笔消费啦" else "咻！小三花帮你记下一笔入账啦",
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary,
            )
            Spacer(Modifier.height(6.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .clip(CircleShape)
                    .background(colors.primary.copy(alpha = 0.1f))
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = colors.primary,
                    modifier = Modifier.size(12.dp),
                )
                Text(
                    text = buildString {
                        if (preview.isMerged) append("已自动合并去重，")
                        append(if (preview.usedFallbackParser) "自动识别" else "AI 智能识别")
                    },
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.primary,
                )
            }

            Spacer(Modifier.height(10.dp))
            Text(
                text = "${if (txn.isExpense) "-" else "+"}${txn.primaryAmount.toDisplayString()}",
                style = TabularAmountStyle.copy(fontSize = 30.sp, lineHeight = 34.sp),
                color = if (txn.isExpense) colors.textPrimary else colors.income,
            )
            if (isForeign) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "原币 ${txn.originalAmount.toDisplayString()}，汇率 ${txn.fxRateSnapshot}",
                    style = TabularAmountStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                    color = colors.primary,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(colors.primary.copy(alpha = 0.1f))
                        .padding(horizontal = 10.dp, vertical = 3.dp),
                )
            }

            Spacer(Modifier.height(14.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(colors.canvas)
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    OutlinedTextField(
                        value = merchantText,
                        onValueChange = { merchantText = it },
                        label = { Text("商户", fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        colors = calicoFieldColors(),
                    )
                    if (isGenericMerchant && merchantText.trim() == txn.merchant.trim()) {
                        Text(
                            text = "银行短信仅含渠道名，可补充真实商户",
                            fontSize = 10.5.sp,
                            color = colors.primary,
                            modifier = Modifier.padding(start = 4.dp),
                        )
                    }
                }
                SheetInfoRow(label = "账户", value = txn.account)
                SheetInfoRow(label = "来源", value = sourceLabel, valueColor = colors.primary)

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("分类", fontSize = 11.sp, color = colors.textMuted)
                    CategoryChipRow(
                        selected = selectedCategory,
                        onSelect = { selectedCategory = it },
                    )
                }

                OutlinedTextField(
                    value = noteText,
                    onValueChange = { noteText = it },
                    placeholder = { Text("补充备注（可选）", fontSize = 12.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = calicoFieldColors(),
                )

                HorizontalDivider(color = colors.borderHairline)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showSanitized = !showSanitized },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Shield,
                        contentDescription = null,
                        tint = colors.primary,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = if (showSanitized) "收起脱敏后文本" else "查看脱敏后文本（已剥离隐私信息）",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = colors.primary,
                    )
                }
                AnimatedVisibility(visible = showSanitized) {
                    Text(
                        text = preview.sanitizedText,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        color = Color(0xFF93C5FD),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFF1E1B18))
                            .padding(10.dp),
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Button(
                    onClick = onDismissItem,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.surfaceMuted,
                        contentColor = colors.textSecondary,
                    ),
                    shape = CircleShape,
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp),
                ) {
                    Text("放过这笔", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
                Button(
                    onClick = { onConfirm(merchantText.trim().ifEmpty { txn.merchant }, selectedCategory, noteText) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.primary,
                        contentColor = Color.White,
                    ),
                    shape = CircleShape,
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp),
                ) {
                    Text("确认入账", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TransactionDetailSheet(
    transaction: Transaction,
    onSave: (merchant: String, category: TransactionCategory, note: String?) -> Unit,
    onDelete: () -> Unit,
    onClose: () -> Unit,
) {
    val colors = CalicoTheme.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var merchantText by remember(transaction.id) { mutableStateOf(transaction.merchant) }
    var selectedCategory by remember(transaction.id) { mutableStateOf(transaction.category) }
    var noteText by remember(transaction.id) { mutableStateOf(transaction.note.orEmpty()) }
    val formattedTime = remember(transaction.timestampEpochMs) {
        Instant.ofEpochMilli(transaction.timestampEpochMs)
            .atZone(ZoneId.systemDefault())
            .format(SheetDateFormatter)
    }

    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = sheetState,
        containerColor = colors.surface,
        shape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CategoryIconBadge(
                        category = selectedCategory,
                        size = 40.dp,
                        iconSize = 20.dp,
                        cornerRadius = 14.dp,
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = transaction.merchant,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.textPrimary,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "$formattedTime  ${transaction.account}",
                            fontSize = 11.sp,
                            color = colors.textMuted,
                        )
                    }
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = "${if (transaction.isExpense) "-" else "+"}${transaction.primaryAmount.toDisplayString()}",
                        style = TabularAmountStyle.copy(fontSize = 20.sp),
                        color = if (transaction.isExpense) colors.textPrimary else colors.income,
                    )
                    if (transaction.originalCurrency != transaction.primaryCurrency) {
                        Text(
                            text = "原币 ${transaction.originalAmount.toDisplayString()}",
                            style = TabularAmountStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                            color = colors.primary,
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(colors.canvas)
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = merchantText,
                    onValueChange = { merchantText = it },
                    label = { Text("商户", fontSize = 11.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = calicoFieldColors(),
                )
                SheetInfoRow(
                    label = "原币金额",
                    value = transaction.originalAmount.toDisplayString(includeCode = true),
                )
                SheetInfoRow(
                    label = "入账汇率快照（不可变）",
                    value = "1 ${transaction.originalCurrency.code} = ${transaction.fxRateSnapshot} ${transaction.primaryCurrency.code}",
                )
                SheetInfoRow(
                    label = "锁定主币金额",
                    value = transaction.primaryAmount.toDisplayString(includeCode = true),
                )
                SheetInfoRow(
                    label = "捕获来源",
                    value = transaction.mergedSources.joinToString(" + ") { it.displayNameZh },
                    valueColor = colors.primary,
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("修改分类", fontSize = 11.sp, color = colors.textMuted)
                    CategoryChipRow(
                        selected = selectedCategory,
                        onSelect = { selectedCategory = it },
                    )
                }
                OutlinedTextField(
                    value = noteText,
                    onValueChange = { noteText = it },
                    label = { Text("备注", fontSize = 11.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = calicoFieldColors(),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Button(
                    onClick = onDelete,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.alert.copy(alpha = 0.12f),
                        contentColor = colors.alert,
                    ),
                    shape = CircleShape,
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp),
                ) {
                    Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("删掉这笔", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
                Button(
                    onClick = { onSave(merchantText.trim().ifEmpty { transaction.merchant }, selectedCategory, noteText) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.primary,
                        contentColor = Color.White,
                    ),
                    shape = CircleShape,
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp),
                ) {
                    Text("保存", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ManualAddTransactionSheet(
    primaryCurrency: CurrencyCode,
    converter: CurrencyConverter,
    onSave: (
        isExpense: Boolean,
        currency: CurrencyCode,
        amountText: String,
        merchant: String,
        category: TransactionCategory,
        account: String,
        note: String?,
    ) -> Boolean,
    onClose: () -> Unit,
) {
    val colors = CalicoTheme.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var isExpense by remember { mutableStateOf(true) }
    var currency by remember { mutableStateOf(primaryCurrency) }
    var amountText by remember { mutableStateOf("") }
    var merchant by remember { mutableStateOf("") }
    var account by remember { mutableStateOf("微信零钱") }
    var category by remember { mutableStateOf(TransactionCategory.FOOD) }
    var note by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val previewSnapshot = remember(amountText, currency, primaryCurrency, converter) {
        val parsed = MoneyAmount.parse(amountText, currency)?.takeIf { it.minorUnits > 0L } ?: return@remember null
        converter.convert(parsed, primaryCurrency)
    }

    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = sheetState,
        containerColor = colors.surface,
        shape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("手动记一笔（支持双币换算）", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                IconButton(onClick = onClose, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Rounded.Close, contentDescription = "关闭", tint = colors.textMuted)
                }
            }

            // Expense / Income switch
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(colors.surfaceMuted)
                    .padding(3.dp),
            ) {
                listOf(true to "支出", false to "收入").forEach { (expenseFlag, label) ->
                    val active = isExpense == expenseFlag
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(11.dp))
                            .background(if (active) colors.surface else Color.Transparent)
                            .clickable {
                                isExpense = expenseFlag
                                if (!expenseFlag) category = TransactionCategory.INCOME
                            }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (active) {
                                if (expenseFlag) colors.primary else colors.income
                            } else {
                                colors.textSecondary
                            },
                        )
                    }
                }
            }

            // Currency selector row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                CurrencyCode.entries.forEach { code ->
                    val selected = code == currency
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (selected) colors.primary else colors.surfaceMuted)
                            .clickable { currency = code }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = "${code.code} ${code.symbol}",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (selected) Color.White else colors.textSecondary,
                        )
                    }
                }
            }

            OutlinedTextField(
                value = amountText,
                onValueChange = {
                    amountText = it
                    errorMessage = null
                },
                label = { Text("金额 (${currency.displayNameZh})") },
                placeholder = { Text(if (currency == CurrencyCode.JPY) "例如 1280" else "例如 128.00") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                textStyle = TabularAmountStyle.copy(fontSize = 18.sp, color = colors.textPrimary),
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = calicoFieldColors(),
            )

            if (previewSnapshot != null && currency != primaryCurrency) {
                Text(
                    text = "实时折合主币：${previewSnapshot.primaryAmount.toDisplayString()}（汇率 ${previewSnapshot.fxRateSnapshot}）",
                    style = TabularAmountStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
                    color = colors.primary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.primary.copy(alpha = 0.08f))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }

            OutlinedTextField(
                value = merchant,
                onValueChange = {
                    merchant = it
                    errorMessage = null
                },
                label = { Text("商户 / 摘要") },
                placeholder = { Text("例如 香港茶餐厅 / 盒马鲜生") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = calicoFieldColors(),
            )

            OutlinedTextField(
                value = account,
                onValueChange = { account = it },
                label = { Text("账户") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = calicoFieldColors(),
            )

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("分类", fontSize = 11.sp, color = colors.textSecondary)
                CategoryChipRow(selected = category, onSelect = { category = it })
            }

            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                label = { Text("备注（可选）") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = calicoFieldColors(),
            )

            errorMessage?.let { msg ->
                Text(text = msg, fontSize = 11.sp, color = colors.alert)
            }

            Button(
                onClick = {
                    val saved = onSave(isExpense, currency, amountText, merchant, category, account, note)
                    if (!saved) {
                        errorMessage = "请输入大于 0 的有效金额和商户名称（确认该币种存在汇率）"
                    }
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.primary,
                    contentColor = Color.White,
                ),
                shape = CircleShape,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp),
            ) {
                Text("保存入账", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun CategoryChipRow(
    selected: TransactionCategory,
    onSelect: (TransactionCategory) -> Unit,
) {
    val colors = CalicoTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        TransactionCategory.entries.forEach { cat ->
            val active = cat == selected
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(if (active) colors.primary else colors.surface)
                    .border(
                        width = 1.dp,
                        color = if (active) colors.primary else colors.borderHairline,
                        shape = CircleShape,
                    )
                    .clickable { onSelect(cat) }
                    .padding(horizontal = 10.dp, vertical = 5.dp),
            ) {
                Text(
                    text = cat.displayNameZh,
                    fontSize = 11.sp,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (active) Color.White else colors.textSecondary,
                )
            }
        }
    }
}

@Composable
private fun SheetInfoRow(
    label: String,
    value: String,
    valueBold: Boolean = false,
    valueColor: Color? = null,
) {
    val colors = CalicoTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = label, fontSize = 11.sp, color = colors.textMuted)
        Spacer(Modifier.width(12.dp))
        Text(
            text = value,
            style = TabularAmountStyle.copy(
                fontSize = 12.sp,
                fontWeight = if (valueBold) FontWeight.Bold else FontWeight.Medium,
            ),
            color = valueColor ?: colors.textPrimary,
        )
    }
}

@Composable
private fun calicoFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = CalicoTheme.colors.primary,
    unfocusedBorderColor = CalicoTheme.colors.borderHairline,
    focusedContainerColor = CalicoTheme.colors.canvas,
    unfocusedContainerColor = CalicoTheme.colors.canvas,
    focusedTextColor = CalicoTheme.colors.textPrimary,
    unfocusedTextColor = CalicoTheme.colors.textPrimary,
)
