package com.calicoledger.capture.base

import com.calicoledger.core.model.CaptureSource
import com.calicoledger.core.model.RawCaptureEvent
import java.util.UUID

/**
 * Pure Kotlin/JVM parser converting offline OCR text lines from payment receipt
 * screenshots into sanitized-ready [RawCaptureEvent] instances.
 *
 * Non-payment screenshots (chat screens, articles, settings, random photos) are
 * strictly rejected with `null`.
 */
class ScreenshotBillParser(
    private val idGenerator: () -> String = { UUID.randomUUID().toString() },
) {
    fun parseOcrLines(
        lines: List<String>,
        timestampEpochMs: Long,
    ): RawCaptureEvent? {
        val cleanedLines = lines
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (cleanedLines.isEmpty()) return null

        val mergedLines = mergeAdjacentCurrencyAndAmount(cleanedLines)

        // Hard safety gate: reject chat screens immediately even if payment words appear.
        if (mergedLines.any { it in EXACT_CHAT_MARKERS }) return null

        val joined = mergedLines.joinToString("\n")
        val hasReceiptMarker = RECEIPT_MARKERS.any { marker ->
            joined.contains(marker, ignoreCase = true)
        }
        if (!hasReceiptMarker) return null

        val primaryAmount = extractPrimaryAmount(mergedLines) ?: return null
        val merchant = extractLabeledValue(mergedLines, MERCHANT_LABEL_PREFIXES, ::isValidMerchant)
            ?: mergedLines.firstOrNull(::isValidMerchant)
        val account = extractLabeledValue(mergedLines, ACCOUNT_LABEL_PREFIXES) { value ->
            value.isNotBlank() && value.length <= 36 && value !in UI_NOISE_LINES
        } ?: mergedLines.firstOrNull { line ->
            ACCOUNT_KEYWORDS.any { line.contains(it, ignoreCase = true) } &&
                line.length <= 28 &&
                !isAmountOnly(line) &&
                !line.startsWith("Payment Method", ignoreCase = true)
        }

        val channelPrefix = resolveChannelPrefix(joined)
        val summary = buildString {
            append(channelPrefix)
            if (!merchant.isNullOrBlank()) {
                append("，商户：")
                append(merchant)
            }
            append("，实付")
            append(primaryAmount)
            if (!account.isNullOrBlank()) {
                append("，付款方式：")
                append(account)
            }
        }

        return RawCaptureEvent(
            id = "ocr-${idGenerator()}",
            source = CaptureSource.SCREENSHOT_OCR,
            packageName = "screenshot-ocr",
            title = "截图识别账单",
            rawText = summary,
            timestampEpochMs = timestampEpochMs,
        )
    }

    private fun mergeAdjacentCurrencyAndAmount(lines: List<String>): List<String> {
        val result = mutableListOf<String>()
        var i = 0
        while (i < lines.size) {
            val current = lines[i]
            val next = lines.getOrNull(i + 1)
            if (current in STANDALONE_CURRENCY_SYMBOLS && next != null && BARE_NUMBER_REGEX.matches(next)) {
                val cleanNum = next.trimStart('+', '-', ' ')
                result.add("${normalizeSymbol(current)}$cleanNum")
                i += 2
                continue
            }
            result.add(current)
            i++
        }
        return result
    }

    private fun normalizeSymbol(symbol: String): String = when (symbol.uppercase()) {
        "￥" -> "¥"
        "HK$" -> "HK$ "
        "US$" -> "USD "
        "JP¥" -> "JP¥ "
        "RMB", "CNY" -> "¥"
        "HKD" -> "HK$ "
        "USD" -> "USD "
        "JPY" -> "JPY "
        "EUR" -> "EUR "
        else -> symbol
    }

    private fun extractPrimaryAmount(lines: List<String>): String? {
        // 1. Prefer amount attached to or right after explicit primary-amount labels (skips List Price / Exchange Rate).
        for (i in lines.indices) {
            val line = lines[i]
            val matchedPrefix = AMOUNT_LABEL_PREFIXES.firstOrNull { line.startsWith(it, ignoreCase = true) }
            if (matchedPrefix != null) {
                val inlineValue = line.removePrefix(matchedPrefix).trimStart(':', '：', ' ').trim()
                if (inlineValue.isNotEmpty()) {
                    extractSingleAmount(inlineValue)?.let { return it }
                }
                val nextLine = lines.getOrNull(i + 1)
                if (nextLine != null && !isSecondaryPriceLabel(nextLine)) {
                    extractSingleAmount(nextLine)?.let { return it }
                }
            }
        }

        // 2. Skip secondary price/balance/rate lines and pick first currency-annotated amount.
        for (i in lines.indices) {
            val line = lines[i]
            val prev = lines.getOrNull(i - 1).orEmpty()
            if (isSecondaryPriceLabel(line) || isSecondaryPriceLabel(prev)) continue
            if (EXCHANGE_RATE_FORMULA_REGEX.containsMatchIn(line)) continue
            AMOUNT_WITH_CURRENCY_REGEX.find(line)?.let { match ->
                return normalizeMatchedAmount(match.value)
            }
        }

        // 3. Fallback: bare decimal amount on non-secondary lines.
        for (i in lines.indices) {
            val line = lines[i]
            val prev = lines.getOrNull(i - 1).orEmpty()
            if (isSecondaryPriceLabel(line) || isSecondaryPriceLabel(prev)) continue
            val trimmed = line.trim()
            if (BARE_DECIMAL_AMOUNT_REGEX.matches(trimmed)) {
                return "¥${trimmed.trimStart('+', '-', ' ')}"
            }
        }
        return null
    }

    private fun extractSingleAmount(text: String): String? {
        AMOUNT_WITH_CURRENCY_REGEX.find(text)?.let { match ->
            return normalizeMatchedAmount(match.value)
        }
        val trimmed = text.trim()
        if (BARE_DECIMAL_AMOUNT_REGEX.matches(trimmed)) {
            return "¥${trimmed.trimStart('+', '-', ' ')}"
        }
        return null
    }

    private fun normalizeMatchedAmount(raw: String): String {
        val clean = raw.replace("￥", "¥").trim()
        return if (clean.startsWith("HK$", ignoreCase = true) && !clean.startsWith("HK$ ", ignoreCase = true)) {
            "HK$ ${clean.substring(3).trim()}"
        } else {
            clean
        }
    }

    private fun isSecondaryPriceLabel(text: String): Boolean =
        SECONDARY_AMOUNT_KEYWORDS.any { text.contains(it, ignoreCase = true) }

    private fun extractLabeledValue(
        lines: List<String>,
        labels: List<String>,
        predicate: (String) -> Boolean,
    ): String? {
        val sortedLabels = labels.sortedByDescending { it.length }
        for (i in lines.indices) {
            val line = lines[i]
            val normalizedLine = line.trimEnd(':', '：').trim()

            // 1. Exact label match first ("Merchant Name" must never be prefix-split into "Merchant" + "Name").
            if (sortedLabels.any { normalizedLine.equals(it, ignoreCase = true) }) {
                val next = lines.getOrNull(i + 1)
                if (next != null && predicate(next)) return next
                continue
            }

            // 2. Inline form: "商户全称：星巴克咖啡(静安寺店)" or "Merchant Name: 拼多多平台商户"
            for (label in sortedLabels) {
                if (line.startsWith(label, ignoreCase = true) && line.length > label.length) {
                    val rest = line.substring(label.length)
                    if (rest.startsWith(':') || rest.startsWith('：') || rest.startsWith(' ')) {
                        val candidate = rest.trimStart(':', '：', ' ').trim()
                        if (predicate(candidate)) return candidate
                    }
                }
            }
        }
        return null
    }

    private fun isValidMerchant(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.length < 2 || trimmed.length > 40) return false
        if (trimmed in UI_NOISE_LINES) return false
        if (MERCHANT_LABEL_PREFIXES.any { trimmed.trimEnd(':', '：').equals(it, ignoreCase = true) }) return false
        if (ACCOUNT_LABEL_PREFIXES.any { trimmed.trimEnd(':', '：').equals(it, ignoreCase = true) }) return false
        if (AMOUNT_LABEL_PREFIXES.any { trimmed.trimEnd(':', '：').equals(it, ignoreCase = true) }) return false
        if (RECEIPT_MARKERS.any { trimmed.equals(it, ignoreCase = true) }) return false
        if (isAmountOnly(trimmed)) return false
        if (EXCHANGE_RATE_FORMULA_REGEX.containsMatchIn(trimmed)) return false
        if (DATE_LIKE_REGEX.containsMatchIn(trimmed)) return false
        if (ACCOUNT_KEYWORDS.any { trimmed.contains(it, ignoreCase = true) }) return false
        if (NOISE_SUBSTRINGS.any { trimmed.contains(it, ignoreCase = true) }) return false
        if (trimmed.startsWith("微信支付") || trimmed.startsWith("支付宝") || trimmed.startsWith("WeChat Pay", ignoreCase = true)) {
            return false
        }
        return true
    }

    private fun isAmountOnly(text: String): Boolean =
        AMOUNT_WITH_CURRENCY_REGEX.matches(text) || BARE_NUMBER_REGEX.matches(text)

    private fun resolveChannelPrefix(joined: String): String = when {
        joined.contains("支付宝") || joined.contains("Alipay", ignoreCase = true) -> "支付宝：付款成功"
        joined.contains("WeChat", ignoreCase = true) || joined.contains("微信") -> "微信支付：支付成功"
        joined.contains("轉賬") || joined.contains("轉帳") -> "银行：轉賬成功"
        else -> "银行：交易成功"
    }

    companion object {
        private val STANDALONE_CURRENCY_SYMBOLS = setOf(
            "¥", "￥", "HK$", "US$", "JP¥", "$", "€", "RMB", "CNY", "HKD", "USD", "JPY", "EUR",
        )

        private val EXACT_CHAT_MARKERS = setOf(
            "发消息",
            "按住 说话",
            "按住说话",
            "切换到按住说话",
            "发送",
            "语音通话",
            "视频通话",
            "更多功能按钮",
        )

        private val RECEIPT_MARKERS = listOf(
            "WeChat Pay HK Receipt",
            "WeChat Pay Receipt",
            "Payment Successful",
            "Paid Successfully",
            "Transaction Successful",
            "支付成功",
            "付款成功",
            "支付完成",
            "交易成功",
            "交易完成",
            "轉賬成功",
            "轉帳成功",
            "自動轉賬",
            "自動轉帳",
            "微信支付凭证",
            "账单详情",
            "賬單詳情",
            "支付宝",
            "微信支付",
        )

        private val AMOUNT_LABEL_PREFIXES = listOf(
            "Amount",
            "Paid Amount",
            "Payment Amount",
            "Total",
            "实付",
            "實付",
            "支付金额",
            "支付金額",
            "付款金额",
            "付款金額",
            "交易金额",
            "交易金額",
            "金额",
            "金額",
        )

        private val SECONDARY_AMOUNT_KEYWORDS = listOf(
            "List Price",
            "Original Price",
            "Exchange Rate",
            "Rate",
            "原价",
            "原價",
            "汇率",
            "匯率",
            "余额",
            "餘額",
            "可用额度",
            "可用額度",
            "优惠",
            "優惠",
            "折扣",
            "WePoints",
        )

        private val MERCHANT_LABEL_PREFIXES = listOf(
            "Merchant Name",
            "Merchant",
            "Payee",
            "商户全称",
            "商戶全稱",
            "商户名称",
            "商戶名稱",
            "收款方",
            "商品说明",
            "商品說明",
            "交易对方",
            "交易對方",
            "商户",
            "商戶",
            "商家",
        )

        private val ACCOUNT_LABEL_PREFIXES = listOf(
            "Payment Method",
            "Paid With",
            "付款方式",
            "支付方式",
            "扣款账户",
            "扣款賬戶",
            "收/付款方式",
        )

        private val ACCOUNT_KEYWORDS = listOf(
            "BOCHK", "HSBC", "PayMe", "Octopus", "中银", "中銀", "汇丰", "滙豐", "匯豐",
            "恒生", "恆生", "招商", "工商", "建设", "建設", "农业", "農業", "交通",
            "零钱", "零錢", "花呗", "花唄", "余额宝", "餘額寶", "信用卡", "储蓄卡", "借记卡", "银行卡", "銀行卡",
        )

        private val UI_NOISE_LINES = setOf(
            "WeChat Pay HK Receipt",
            "WeChat Pay Receipt",
            "Amount",
            "List Price",
            "Exchange Rate",
            "Details",
            "Done",
            "Close",
            "Back",
            "完成",
            "返回",
            "关闭",
            "账单详情",
            "賬單詳情",
            "当前状态",
            "當前狀態",
            "支付成功",
            "付款成功",
            "交易成功",
            "转账成功",
            "轉賬成功",
            "查看账单",
            "申请退款",
            "投诉",
            "发送给朋友",
            "更多",
            "分享",
        )

        private val NOISE_SUBSTRINGS = listOf(
            "Received WePoints",
            "订单号",
            "訂單號",
            "交易单号",
            "交易單號",
            "商户单号",
            "商戶單號",
            "当前状态",
            "當前狀態",
            "支付时间",
            "支付時間",
            "付款时间",
            "付款時間",
            "交易时间",
            "交易時間",
            "发送给朋友",
            "如有疑问",
            "客服",
            "评价",
            "优惠",
            "優惠",
            "立减",
            "積分",
            "积分",
            "余额",
            "餘額",
            "可用额度",
            "可用額度",
            "商品详情",
            "我的账单",
        )

        private val BARE_NUMBER_REGEX = Regex("^[+-]?(?:\\d{1,3}(?:,\\d{3})*|\\d+)(?:\\.\\d{1,2})?$")
        private val BARE_DECIMAL_AMOUNT_REGEX = Regex("^[+-]?(?:\\d{1,3}(?:,\\d{3})*|\\d+)\\.\\d{1,2}$")
        private val DATE_LIKE_REGEX = Regex("^\\d{4}[-/]\\d{1,2}[-/]\\d{1,2}")
        private val EXCHANGE_RATE_FORMULA_REGEX = Regex(
            "^\\d+(?:\\.\\d+)?\\s*[A-Z]{3}\\s*=\\s*\\d+(?:\\.\\d+)?\\s*[A-Z]{3}$",
            option = RegexOption.IGNORE_CASE,
        )

        private val AMOUNT_WITH_CURRENCY_REGEX = Regex(
            "(?:HK\\$|US\\$|JP¥|HKD|USD|JPY|EUR|RMB|CNY|人民幣|人民币|港幣|港币|港元|美元|美金|日元|日圓|日圆|歐元|欧元|¥|￥|\\$|€)\\s*\\d+(?:,\\d{3})*(?:\\.\\d{1,2})?|" +
                "\\d+(?:,\\d{3})*(?:\\.\\d{1,2})?\\s*(?:元|人民幣|人民币|港幣|港币|港元|美元|美金|日元|日圓|日圆|歐元|欧元|RMB|CNY|HKD|USD|JPY|EUR)",
            option = RegexOption.IGNORE_CASE,
        )
    }
}
