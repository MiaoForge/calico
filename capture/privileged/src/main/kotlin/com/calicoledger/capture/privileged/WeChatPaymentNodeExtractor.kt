package com.calicoledger.capture.privileged

import com.calicoledger.core.model.CaptureSource
import com.calicoledger.core.model.RawCaptureEvent
import java.security.MessageDigest
import java.util.UUID

data class NodeExtractionDiagnostic(
    val event: RawCaptureEvent?,
    val reason: String,
    val rawNodeCount: Int,
    val hasPaymentMarker: Boolean,
    val hasAmountMarker: Boolean,
)

class WeChatPaymentNodeExtractor(
    private val debounceWindowMs: Long = DEFAULT_DEBOUNCE_WINDOW_MS,
    private val idGenerator: () -> String = { UUID.randomUUID().toString() },
) {
    private var lastSignature: String? = null
    private var lastEmitTimestampMs: Long = Long.MIN_VALUE

    fun extract(
        packageName: String?,
        nodeTexts: List<String>,
        timestampEpochMs: Long,
    ): RawCaptureEvent? = extractWithDiagnostics(packageName, nodeTexts, timestampEpochMs).event

    fun extractWithDiagnostics(
        packageName: String?,
        nodeTexts: List<String>,
        timestampEpochMs: Long,
    ): NodeExtractionDiagnostic {
        val source = PACKAGE_SOURCE_MAP[packageName]
            ?: return NodeExtractionDiagnostic(null, "NON_WHITELIST_PKG", nodeTexts.size, false, false)

        val trimmedNodes = nodeTexts
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (trimmedNodes.isEmpty()) {
            return NodeExtractionDiagnostic(null, "EMPTY_NODES", 0, false, false)
        }

        val mergedNodes = mergeAdjacentCurrencyAndAmount(trimmedNodes)

        // Exact-match chat input controls only so buttons like "发送给朋友" are never rejected.
        if (mergedNodes.any { it in EXACT_CHAT_SCREEN_MARKERS }) {
            return NodeExtractionDiagnostic(null, "CHAT_SCREEN_REJECTED", mergedNodes.size, false, false)
        }

        val hasPaymentMarker = mergedNodes.any { text ->
            PAYMENT_COMPLETION_MARKERS.any { marker -> text.contains(marker) }
        }
        if (!hasPaymentMarker) {
            return NodeExtractionDiagnostic(null, "NO_PAYMENT_MARKER", mergedNodes.size, false, false)
        }

        val normalizedAmount = extractNormalizedAmount(mergedNodes)
            ?: return NodeExtractionDiagnostic(null, "NO_AMOUNT_FOUND", mergedNodes.size, true, false)

        val merchant = extractMerchantHint(mergedNodes)
        val accountHint = extractAccountHint(mergedNodes)
        val summary = buildSummary(source, merchant, normalizedAmount, accountHint)
        val signature = sha256Short("${source.name}|$normalizedAmount|${merchant.orEmpty()}")

        if (signature == lastSignature && timestampEpochMs - lastEmitTimestampMs in 0L..debounceWindowMs) {
            return NodeExtractionDiagnostic(null, "DEBOUNCED", mergedNodes.size, true, true)
        }
        lastSignature = signature
        lastEmitTimestampMs = timestampEpochMs

        val title = if (source == CaptureSource.ALIPAY_ACCESSIBILITY) "支付宝支付完成页" else "微信支付完成页"
        val idPrefix = if (source == CaptureSource.ALIPAY_ACCESSIBILITY) "ali-a11y" else "wx-a11y"

        return NodeExtractionDiagnostic(
            event = RawCaptureEvent(
                id = "$idPrefix-${idGenerator()}",
                source = source,
                packageName = packageName,
                title = title,
                rawText = summary,
                timestampEpochMs = timestampEpochMs,
            ),
            reason = "CAPTURED",
            rawNodeCount = mergedNodes.size,
            hasPaymentMarker = true,
            hasAmountMarker = true,
        )
    }

    private fun mergeAdjacentCurrencyAndAmount(nodes: List<String>): List<String> {
        val result = mutableListOf<String>()
        var i = 0
        while (i < nodes.size) {
            val current = nodes[i]
            val next = nodes.getOrNull(i + 1)
            val next2 = nodes.getOrNull(i + 2)

            // Handle ["-", "¥", "42.50"]
            if (current == "-" && next != null && next in STANDALONE_CURRENCY_SYMBOLS &&
                next2 != null && BARE_NUMBER_REGEX.matches(next2)
            ) {
                val cleanNum = next2.trimStart('+', '-', ' ')
                result.add("${normalizeSymbol(next)}$cleanNum")
                i += 3
                continue
            }

            // Handle ["¥", "42.50"] or ["HK$", "68.00"]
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
        "US$" -> "US$ "
        "JP¥" -> "JP¥ "
        "RMB", "CNY" -> "¥"
        "HKD" -> "HK$ "
        "USD" -> "USD "
        "JPY" -> "JPY "
        "EUR" -> "EUR "
        else -> symbol
    }

    private fun extractNormalizedAmount(nodes: List<String>): String? {
        // 1. Prefer explicit currency-annotated amount.
        for (node in nodes) {
            AMOUNT_WITH_CURRENCY_REGEX.find(node)?.let { match ->
                val raw = match.value.replace("￥", "¥").trim()
                return raw
            }
        }
        // 2. Fall back to bare decimal amount (requires decimal fraction to avoid years/tails/counts).
        for (node in nodes) {
            val trimmed = node.trim()
            if (BARE_DECIMAL_AMOUNT_REGEX.matches(trimmed)) {
                val absNumber = trimmed.trimStart('+', '-', ' ')
                return "¥$absNumber"
            }
        }
        return null
    }

    private fun extractMerchantHint(nodes: List<String>): String? {
        // Prefer the value immediately following an explicit label node ("收款方" / "商户" / "商家").
        for (i in 0 until nodes.lastIndex) {
            val label = nodes[i].trimEnd(':', '：')
            if (label in MERCHANT_LABEL_NODES) {
                val value = nodes[i + 1]
                if (isCandidateMerchant(value)) return value
            }
        }
        // Otherwise pick the first clean non-chrome text node.
        return nodes.firstOrNull { isCandidateMerchant(it) }
    }

    private fun extractAccountHint(nodes: List<String>): String? {
        for (i in 0 until nodes.lastIndex) {
            val label = nodes[i].trimEnd(':', '：')
            if (label in ACCOUNT_LABEL_NODES) {
                val value = nodes[i + 1]
                if (value.isNotBlank() && value !in UI_NOISE_NODES) return value
            }
        }
        return nodes.firstOrNull { text ->
            ACCOUNT_KEYWORDS.any { text.contains(it) } && text.length <= 24
        }
    }

    private fun isCandidateMerchant(text: String): Boolean {
        if (text.length < 2 || text.length > 32) return false
        if (text in UI_NOISE_NODES) return false
        if (text in MERCHANT_LABEL_NODES || text in ACCOUNT_LABEL_NODES) return false
        if (text in STANDALONE_CURRENCY_SYMBOLS) return false
        if (PAYMENT_COMPLETION_MARKERS.any { text == it }) return false
        if (text.startsWith("微信支付") || text.startsWith("支付宝")) return false
        if (AMOUNT_WITH_CURRENCY_REGEX.matches(text) || BARE_NUMBER_REGEX.matches(text)) return false
        if (ACCOUNT_KEYWORDS.any { text.contains(it) }) return false
        if (DATE_LIKE_REGEX.containsMatchIn(text)) return false
        if (NOISE_SUBSTRINGS.any { text.contains(it) }) return false
        return true
    }

    private fun buildSummary(
        source: CaptureSource,
        merchant: String?,
        normalizedAmount: String,
        accountHint: String?,
    ): String {
        val channelPrefix = if (source == CaptureSource.ALIPAY_ACCESSIBILITY) "支付宝：付款成功" else "微信支付：支付成功"
        return buildString {
            append(channelPrefix)
            if (!merchant.isNullOrBlank()) {
                append("，商户：")
                append(merchant)
            }
            append("，实付")
            append(normalizedAmount)
            if (!accountHint.isNullOrBlank()) {
                append("，付款方式：")
                append(accountHint)
            }
        }
    }

    private fun sha256Short(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.take(8).joinToString("") { "%02x".format(it) }
    }

    companion object {
        const val WECHAT_PACKAGE: String = "com.tencent.mm"
        const val ALIPAY_PACKAGE: String = "com.eg.android.AlipayGphone"
        const val DEFAULT_DEBOUNCE_WINDOW_MS: Long = 3_000L

        val PACKAGE_SOURCE_MAP: Map<String, CaptureSource> = mapOf(
            WECHAT_PACKAGE to CaptureSource.WECHAT_ACCESSIBILITY,
            ALIPAY_PACKAGE to CaptureSource.ALIPAY_ACCESSIBILITY,
        )

        private val STANDALONE_CURRENCY_SYMBOLS = setOf(
            "¥", "￥", "HK$", "US$", "JP¥", "$", "€", "RMB", "CNY", "HKD", "USD", "JPY", "EUR",
        )

        private val EXACT_CHAT_SCREEN_MARKERS = setOf(
            "按住 说话",
            "按住说话",
            "切换到按住说话",
            "发送",
            "语音通话",
            "视频通话",
            "更多功能按钮",
            "表情",
            "发消息",
        )

        private val PAYMENT_COMPLETION_MARKERS = setOf(
            "支付成功",
            "付款成功",
            "支付完成",
            "已支付",
            "交易成功",
            "交易完成",
            "向商户付款",
            "向商家付款",
            "向个人付款",
            "收款方",
            "付款方式",
            "支付方式",
            "付款金额",
            "实付",
            "微信支付凭证",
            "账单详情",
        )

        private val MERCHANT_LABEL_NODES = setOf("收款方", "商户", "商家", "向商家付款", "向商户付款", "收款方名称")
        private val ACCOUNT_LABEL_NODES = setOf("付款方式", "支付方式", "扣款账户", "收/付款方式")
        private val ACCOUNT_KEYWORDS = listOf("零钱", "花呗", "余额宝", "信用卡", "储蓄卡", "借记卡", "银行卡", "银行", "尾号")

        private val UI_NOISE_NODES = setOf(
            "完成",
            "返回",
            "关闭",
            "我知道了",
            "查看账单",
            "账单详情",
            "发送给朋友",
            "发送电子小票",
            "再逛逛",
            "继续付款",
            "联系商家",
            "申请退款",
            "投诉",
            "商家服务",
            "领取优惠",
            "去看看",
            "更多",
            "分享",
        )

        private val NOISE_SUBSTRINGS = listOf(
            "发送给朋友",
            "优惠",
            "立减",
            "积分",
            "金币",
            "抽奖",
            "点击领取",
            "客服",
            "评价",
            "已优惠",
            "付款时间",
            "交易单号",
            "订单号",
            "当前状态",
        )

        private val BARE_NUMBER_REGEX = Regex("^[+-]?(?:\\d{1,3}(?:,\\d{3})*|\\d+)(?:\\.\\d{1,2})?$")
        private val BARE_DECIMAL_AMOUNT_REGEX = Regex("^[+-]?(?:\\d{1,3}(?:,\\d{3})*|\\d+)\\.\\d{1,2}$")
        private val DATE_LIKE_REGEX = Regex("^\\d{4}[-/]\\d{1,2}[-/]\\d{1,2}")

        private val AMOUNT_WITH_CURRENCY_REGEX = Regex(
            "(?:HK\\$|US\\$|JP¥|¥|￥|\\$|€|RMB|CNY|HKD|USD|JPY|EUR)\\s*\\d+(?:,\\d{3})*(?:\\.\\d{1,2})?|" +
                "\\d+(?:,\\d{3})*(?:\\.\\d{1,2})?\\s*(?:元|人民币|港币|港元|美元|美金|日元|欧元|RMB|CNY|HKD|USD|JPY|EUR)",
            option = RegexOption.IGNORE_CASE,
        )
    }
}
