package com.calicoledger.core.database.csv

import com.calicoledger.core.model.CaptureSource
import com.calicoledger.core.model.CurrencyCode
import com.calicoledger.core.model.CurrencyConverter
import com.calicoledger.core.model.MoneyAmount
import com.calicoledger.core.model.Transaction
import com.calicoledger.core.model.TransactionCategory
import java.security.MessageDigest
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class ExternalBillType {
    WECHAT_PAY,
    ALIPAY,
    UNKNOWN,
}

data class ExternalBillImportResult(
    val billType: ExternalBillType,
    val transactions: List<Transaction>,
    val skippedRows: Int,
    val errors: List<CsvRowError>,
)

class ExternalBillCsvParser(
    private val primaryCurrency: CurrencyCode,
    private val currencyConverter: CurrencyConverter,
    private val zoneId: ZoneId = ZoneId.of("Asia/Shanghai"),
    private val defaultConfirmed: Boolean = true,
) {
    fun parse(csvContent: String): ExternalBillImportResult =
        parseRows(Rfc4180Csv.parseRows(csvContent))

    fun parseRows(rows: List<List<String>>): ExternalBillImportResult {
        val headerMatch = findHeaderRow(rows)
            ?: return ExternalBillImportResult(
                billType = ExternalBillType.UNKNOWN,
                transactions = emptyList(),
                skippedRows = rows.size,
                errors = listOf(
                    CsvRowError(
                        rowNumber = 1,
                        message = "Unrecognized WeChat Pay or Alipay bill header",
                    ),
                ),
            )

        val (headerRowIndex, billType) = headerMatch
        val headerIndexByName = rows[headerRowIndex]
            .mapIndexed { index, raw -> raw.trim() to index }
            .toMap()

        val transactions = mutableListOf<Transaction>()
        val errors = mutableListOf<CsvRowError>()
        var skippedRows = 0

        for (i in (headerRowIndex + 1) until rows.size) {
            val row = rows[i]
            val rowNumber = i + 1
            val outcome = parseBillRow(billType, row, headerIndexByName)
            when (outcome) {
                is RowOutcome.Parsed -> transactions.add(outcome.transaction)
                RowOutcome.Skipped -> skippedRows++
                is RowOutcome.Error -> {
                    skippedRows++
                    errors.add(CsvRowError(rowNumber = rowNumber, message = outcome.message))
                }
            }
        }

        return ExternalBillImportResult(
            billType = billType,
            transactions = transactions,
            skippedRows = skippedRows,
            errors = errors,
        )
    }

    private fun findHeaderRow(rows: List<List<String>>): Pair<Int, ExternalBillType>? {
        rows.forEachIndexed { index, row ->
            val headers = row.map { it.trim() }.toSet()
            val isWeChat = "交易时间" in headers && "交易对方" in headers && "金额(元)" in headers
            if (isWeChat) return index to ExternalBillType.WECHAT_PAY

            val isAlipay = "交易时间" in headers &&
                "交易对方" in headers &&
                "金额" in headers &&
                ("商品说明" in headers || "交易分类" in headers || "收/付款方式" in headers || "交易状态" in headers)
            if (isAlipay) return index to ExternalBillType.ALIPAY
        }
        return null
    }

    private fun parseBillRow(
        billType: ExternalBillType,
        row: List<String>,
        headerIndexByName: Map<String, Int>,
    ): RowOutcome {
        fun cell(vararg candidates: String): String {
            for (name in candidates) {
                val idx = headerIndexByName[name] ?: continue
                val value = row.getOrNull(idx)?.trim().orEmpty()
                if (value.isNotEmpty() && value != "/") return value
            }
            return ""
        }

        val directionRaw = cell("收/支")
        val isExpense = when (directionRaw) {
            "支出" -> true
            "收入" -> false
            else -> return RowOutcome.Skipped
        }

        val status = cell("当前状态", "交易状态")
        if (IGNORED_STATUSES.any { status.contains(it) }) {
            return RowOutcome.Skipped
        }

        val timeRaw = cell("交易时间")
        val timestampMs = parseTimestampMs(timeRaw)
            ?: return RowOutcome.Error("Invalid timestamp: '$timeRaw'")

        val amountRaw = cell("金额(元)", "金额")
        val originalMoney = parseAmount(amountRaw)
            ?: return RowOutcome.Error("Invalid amount: '$amountRaw'")
        if (originalMoney.minorUnits <= 0L) {
            return RowOutcome.Skipped
        }

        val snapshot = currencyConverter.convert(originalMoney, primaryCurrency)
            ?: return RowOutcome.Error("Missing FX rate for ${originalMoney.currency.code} -> ${primaryCurrency.code}")

        val counterparty = cell("交易对方")
        val itemDesc = cell("商品", "商品说明")
        val merchant = counterparty.ifEmpty { itemDesc }.ifEmpty {
            if (billType == ExternalBillType.WECHAT_PAY) "微信商户" else "支付宝商户"
        }

        val account = cell("支付方式", "收/付款方式").ifEmpty {
            if (billType == ExternalBillType.WECHAT_PAY) "微信支付" else "支付宝"
        }

        val externalCategory = cell("交易分类", "交易类型")
        val category = inferCategory(
            isExpense = isExpense,
            externalCategory = externalCategory,
            merchant = merchant,
            itemDesc = itemDesc,
        )

        val orderNo = cell("交易单号", "交易订单号", "商户单号", "商家订单号")
        val idPrefix = if (billType == ExternalBillType.WECHAT_PAY) "wx" else "ali"
        val txId = if (orderNo.isNotEmpty()) {
            "$idPrefix-$orderNo"
        } else {
            val hashInput = "$idPrefix|$timestampMs|${originalMoney.currency.code}|${originalMoney.minorUnits}|$merchant|$account"
            "$idPrefix-${sha256Short(hashInput)}"
        }

        val note = listOf(itemDesc.takeIf { it.isNotEmpty() && it != merchant }, cell("备注").takeIf { it.isNotEmpty() })
            .filterNotNull()
            .distinct()
            .joinToString("，")
            .ifEmpty { null }

        return RowOutcome.Parsed(
            Transaction(
                id = txId,
                originalAmountMinor = snapshot.originalAmount.minorUnits,
                originalCurrency = snapshot.originalAmount.currency,
                fxRateSnapshot = snapshot.fxRateSnapshot,
                primaryAmountMinor = snapshot.primaryAmount.minorUnits,
                primaryCurrency = snapshot.primaryAmount.currency,
                merchant = merchant,
                category = category,
                account = account,
                mergedSources = listOf(CaptureSource.CSV_IMPORT),
                timestampEpochMs = timestampMs,
                note = note,
                isConfirmed = defaultConfirmed,
                isExpense = isExpense,
            ),
        )
    }

    private fun parseTimestampMs(raw: String): Long? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        // Excel numeric serial date (days since 1899-12-30T00:00:00, e.g. WeChat Pay .xlsx exports).
        val serial = trimmed.toDoubleOrNull()
        if (serial != null && serial.isFinite() && serial in 25_569.0..73_050.0) {
            return runCatching {
                LocalDateTime.of(1899, 12, 30, 0, 0)
                    .plusSeconds(Math.round(serial * 86_400.0))
                    .atZone(zoneId)
                    .toInstant()
                    .toEpochMilli()
            }.getOrNull()
        }
        for (formatter in DATE_TIME_FORMATTERS) {
            val parsed = runCatching {
                LocalDateTime.parse(trimmed, formatter)
                    .atZone(zoneId)
                    .toInstant()
                    .toEpochMilli()
            }.getOrNull()
            if (parsed != null) return parsed
        }
        return null
    }

    private fun parseAmount(raw: String): MoneyAmount? {
        val cleaned = raw.trim().replace(",", "").replace(" ", "")
        if (cleaned.isEmpty()) return null

        val prefixMatch = CURRENCY_PREFIXES.firstOrNull { (prefix, _) ->
            cleaned.startsWith(prefix, ignoreCase = true)
        }
        val currency = prefixMatch?.second ?: CurrencyCode.CNY
        val numericPart = if (prefixMatch != null) {
            cleaned.substring(prefixMatch.first.length).trim()
        } else {
            cleaned
        }
        return MoneyAmount.parse(numericPart, currency)
    }

    private fun inferCategory(
        isExpense: Boolean,
        externalCategory: String,
        merchant: String,
        itemDesc: String,
    ): TransactionCategory {
        val combined = "$externalCategory $merchant $itemDesc".lowercase(Locale.ROOT)
        if (!isExpense) {
            return INCOME_CATEGORY_RULES.firstOrNull { (_, keywords) ->
                keywords.any { combined.contains(it) }
            }?.first ?: TransactionCategory.INCOME
        }
        return CATEGORY_RULES.firstOrNull { (_, keywords) ->
            keywords.any { combined.contains(it) }
        }?.first ?: TransactionCategory.OTHER
    }

    private fun sha256Short(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.take(8).joinToString("") { "%02x".format(it) }
    }

    private sealed interface RowOutcome {
        data class Parsed(val transaction: Transaction) : RowOutcome
        data object Skipped : RowOutcome
        data class Error(val message: String) : RowOutcome
    }

    companion object {
        private val IGNORED_STATUSES = listOf("交易关闭", "已关闭", "已全额退款", "已取消", "失败")

        private val DATE_TIME_FORMATTERS: List<DateTimeFormatter> = listOf(
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"),
            DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm:ss"),
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"),
            DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm"),
        )

        private val CURRENCY_PREFIXES: List<Pair<String, CurrencyCode>> = listOf(
            "HK$" to CurrencyCode.HKD,
            "HKD" to CurrencyCode.HKD,
            "US$" to CurrencyCode.USD,
            "USD" to CurrencyCode.USD,
            "JP¥" to CurrencyCode.JPY,
            "JPY" to CurrencyCode.JPY,
            "EUR" to CurrencyCode.EUR,
            "€" to CurrencyCode.EUR,
            "RMB" to CurrencyCode.CNY,
            "CNY" to CurrencyCode.CNY,
            "¥" to CurrencyCode.CNY,
            "￥" to CurrencyCode.CNY,
            "$" to CurrencyCode.USD,
        )

        private val CATEGORY_RULES: List<Pair<TransactionCategory, List<String>>> = listOf(
            TransactionCategory.FOOD to listOf("餐饮美食", "餐饮", "美食", "咖啡", "奶茶", "星巴克", "瑞幸", "麦当劳", "肯德基", "美团", "饿了么"),
            TransactionCategory.TRANSPORT to listOf("交通出行", "爱车养车", "交通", "出行", "地铁", "滴滴", "打车", "高铁", "12306", "公交", "停车", "八达通"),
            TransactionCategory.SHOPPING to listOf("购物", "服饰", "数码", "淘宝", "天猫", "京东", "拼多多", "优衣库", "apple"),
            TransactionCategory.DAILY to listOf("日用百货", "公共服务", "充值缴费", "日用", "超市", "便利店", "盒马", "山姆", "水电", "充值", "话费", "物业"),
            TransactionCategory.ENTERTAINMENT to listOf("文化休闲", "娱乐", "游戏", "电影", "订阅", "音乐", "视频", "steam", "netflix", "spotify"),
            TransactionCategory.HOUSING to listOf("家居家装", "酒店旅游", "居住", "房租", "酒店", "民宿", "宜家"),
            TransactionCategory.MEDICAL to listOf("医疗", "健康", "医院", "药店", "诊所"),
            TransactionCategory.EDUCATION to listOf("教育", "学习", "课程", "图书", "书店"),
        )

        private val INCOME_CATEGORY_RULES: List<Pair<TransactionCategory, List<String>>> = listOf(
            TransactionCategory.SALARY to listOf("工资", "发薪", "薪资", "薪水", "salary", "payroll"),
            TransactionCategory.BONUS to listOf("奖金", "年终奖", "绩效奖", "bonus"),
            TransactionCategory.ALLOWANCE to listOf("补贴", "津贴", "补助", "餐补", "房补", "交通补", "allowance"),
            TransactionCategory.SIDE_HUSTLE to listOf("兼职", "副业", "外快", "稿费", "劳务费", "freelance"),
            TransactionCategory.INVESTMENT to listOf("投资收益", "理财收益", "股息", "分红", "利息", "基金收益", "dividend"),
            TransactionCategory.GIFT_INCOME to listOf("礼金", "红包", "压岁钱", "份子钱"),
        )
    }
}
