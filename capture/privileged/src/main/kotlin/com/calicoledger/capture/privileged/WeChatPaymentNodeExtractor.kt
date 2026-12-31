package com.calicoledger.capture.privileged

import com.calicoledger.capture.base.PendingCheckoutDraft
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
    val checkoutDraft: PendingCheckoutDraft? = null,
    val hasCheckoutMarker: Boolean = false,
)

class WeChatPaymentNodeExtractor(
    private val debounceWindowMs: Long = DEFAULT_DEBOUNCE_WINDOW_MS,
    private val idGenerator: () -> String = { UUID.randomUUID().toString() },
) {
    private val recentSignatures = LinkedHashMap<String, Long>(MAX_RECENT_SIGNATURES + 1, 0.75f, false)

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
            PAYMENT_COMPLETION_MARKERS.any { marker -> text.contains(marker, ignoreCase = true) }
        }
        val hasCheckoutMarker = mergedNodes.any { text ->
            CHECKOUT_CONFIRMATION_MARKERS.any { marker -> text.contains(marker, ignoreCase = true) }
        }
        if (!hasPaymentMarker && !hasCheckoutMarker) {
            return NodeExtractionDiagnostic(
                event = null,
                reason = "NO_PAYMENT_MARKER",
                rawNodeCount = mergedNodes.size,
                hasPaymentMarker = false,
                hasAmountMarker = false,
                hasCheckoutMarker = false,
            )
        }

        val normalizedAmount = extractNormalizedAmount(mergedNodes)
            ?: return NodeExtractionDiagnostic(
                event = null,
                reason = "NO_AMOUNT_FOUND",
                rawNodeCount = mergedNodes.size,
                hasPaymentMarker = hasPaymentMarker,
                hasAmountMarker = false,
                hasCheckoutMarker = hasCheckoutMarker,
            )

        val merchant = extractMerchantHint(mergedNodes)
        val accountHint = extractAccountHint(mergedNodes)

        // Phase 2 (SDK checkout popup): emit an in-memory draft only, never commit immediately.
        if (!hasPaymentMarker && hasCheckoutMarker) {
            val draft = PendingCheckoutDraft(
                source = source,
                merchant = merchant,
                normalizedAmount = normalizedAmount,
                accountHint = accountHint,
                timestampEpochMs = timestampEpochMs,
            )
            return NodeExtractionDiagnostic(
                event = null,
                reason = "CHECKOUT_DRAFT",
                rawNodeCount = mergedNodes.size,
                hasPaymentMarker = false,
                hasAmountMarker = true,
                checkoutDraft = draft,
                hasCheckoutMarker = true,
            )
        }

        // Phase 1 (explicit payment-completion page): emit capture event directly.
        val draftForSummary = PendingCheckoutDraft(
            source = source,
            merchant = merchant,
            normalizedAmount = normalizedAmount,
            accountHint = accountHint,
            timestampEpochMs = timestampEpochMs,
        )
        val summary = draftForSummary.toCanonicalSummary()
        val signature = sha256Short("${source.name}|$normalizedAmount|${merchant.orEmpty()}")

        if (isDebouncedAndRecord(signature, timestampEpochMs)) {
            return NodeExtractionDiagnostic(
                event = null,
                reason = "DEBOUNCED",
                rawNodeCount = mergedNodes.size,
                hasPaymentMarker = true,
                hasAmountMarker = true,
                hasCheckoutMarker = hasCheckoutMarker,
            )
        }

        val title = if (source == CaptureSource.ALIPAY_ACCESSIBILITY) "支付宝支付完成页" else "微信支付完成页"
        val idPrefix = if (source == CaptureSource.ALIPAY_ACCESSIBILITY) "ali-a11y" else "wx-a11y"

        return NodeExtractionDiagnostic(
            event = draftForSummary.toRawCaptureEvent(
                packageName = packageName!!,
                title = title,
                timestampEpochMs = timestampEpochMs,
                id = "$idPrefix-${idGenerator()}",
            ),
            reason = "CAPTURED",
            rawNodeCount = mergedNodes.size,
            hasPaymentMarker = true,
            hasAmountMarker = true,
            hasCheckoutMarker = hasCheckoutMarker,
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
        // 1. Prefer explicit currency-annotated amount on non-secondary lines.
        for (i in nodes.indices) {
            val node = nodes[i]
            val prev = nodes.getOrNull(i - 1).orEmpty()
            if (isSecondaryPriceNode(node) || isSecondaryPriceNode(prev)) continue
            if (EXCHANGE_RATE_FORMULA_REGEX.containsMatchIn(node)) continue
            AMOUNT_WITH_CURRENCY_REGEX.find(node)?.let { match ->
                val raw = match.value.replace("￥", "¥").trim()
                return raw
            }
        }
        // 2. Fall back to bare decimal amount (requires decimal fraction to avoid years/tails/counts).
        for (i in nodes.indices) {
            val node = nodes[i]
            val prev = nodes.getOrNull(i - 1).orEmpty()
            if (isSecondaryPriceNode(node) || isSecondaryPriceNode(prev)) continue
            val trimmed = node.trim()
            if (BARE_DECIMAL_AMOUNT_REGEX.matches(trimmed)) {
                val absNumber = trimmed.trimStart('+', '-', ' ')
                return "¥$absNumber"
            }
        }
        return null
    }

    private fun isSecondaryPriceNode(text: String): Boolean =
        SECONDARY_AMOUNT_KEYWORDS.any { text.contains(it, ignoreCase = true) }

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
        if (UI_NOISE_NODES.any { text.equals(it, ignoreCase = true) }) return false
        if (text in MERCHANT_LABEL_NODES || text in ACCOUNT_LABEL_NODES) return false
        if (text in STANDALONE_CURRENCY_SYMBOLS) return false
        if (PAYMENT_COMPLETION_MARKERS.any { text.equals(it, ignoreCase = true) }) return false
        if (CHECKOUT_CONFIRMATION_MARKERS.any { text.equals(it, ignoreCase = true) }) return false
        if (text.startsWith("微信支付") || text.startsWith("支付宝") || text.startsWith("WeChat Pay", ignoreCase = true)) return false
        if (AMOUNT_WITH_CURRENCY_REGEX.matches(text) || BARE_NUMBER_REGEX.matches(text)) return false
        if (ACCOUNT_KEYWORDS.any { text.contains(it, ignoreCase = true) }) return false
        if (DATE_LIKE_REGEX.containsMatchIn(text)) return false
        if (EXCHANGE_RATE_FORMULA_REGEX.containsMatchIn(text)) return false
        if (NOISE_SUBSTRINGS.any { text.contains(it, ignoreCase = true) }) return false
        return true
    }

    @Synchronized
    private fun isDebouncedAndRecord(signature: String, timestampEpochMs: Long): Boolean {
        val lastEmit = recentSignatures[signature]
        if (lastEmit != null && timestampEpochMs - lastEmit in 0L..debounceWindowMs) {
            return true
        }
        recentSignatures.remove(signature)
        recentSignatures[signature] = timestampEpochMs
        while (recentSignatures.size > MAX_RECENT_SIGNATURES) {
            val oldest = recentSignatures.entries.iterator().next().key
            recentSignatures.remove(oldest)
        }
        return false
    }

    private fun sha256Short(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.take(8).joinToString("") { "%02x".format(it) }
    }

    companion object {
        const val WECHAT_PACKAGE: String = "com.tencent.mm"
        const val ALIPAY_PACKAGE: String = "com.eg.android.AlipayGphone"
        const val DEFAULT_DEBOUNCE_WINDOW_MS: Long = 3_000L
        private const val MAX_RECENT_SIGNATURES = 20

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
            "微信支付凭证",
            "WeChat Pay HK Receipt",
            "WeChat Pay Receipt",
            "Payment Successful",
            "Paid Successfully",
            "Transaction Successful",
        )

        private val CHECKOUT_CONFIRMATION_MARKERS = setOf(
            "确认支付",
            "立即支付",
            "立即付款",
            "确认付款",
            "请输入支付密码",
            "验证指纹",
            "指纹支付",
            "面容支付",
            "付款方式",
            "支付方式",
            "使用密码",
            "选择支付方式",
        )

        private val MERCHANT_LABEL_NODES = setOf(
            "收款方", "商户", "商家", "向商家付款", "向商户付款", "收款方名称",
            "Merchant Name", "Merchant", "Payee",
        )
        private val ACCOUNT_LABEL_NODES = setOf(
            "付款方式", "支付方式", "扣款账户", "收/付款方式",
            "Payment Method", "Paid With",
        )
        private val ACCOUNT_KEYWORDS = listOf(
            "零钱", "花呗", "余额宝", "信用卡", "储蓄卡", "借记卡", "银行卡", "银行", "尾号",
            "BOCHK", "HSBC", "PayMe", "Octopus",
        )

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
            "确认支付",
            "立即支付",
            "立即付款",
            "确认付款",
            "请输入支付密码",
            "验证指纹",
            "指纹支付",
            "面容支付",
            "使用密码",
            "选择支付方式",
            "Amount",
            "Local Price",
            "List Price",
            "Exchange Rate",
            "Details",
            "Done",
            "Close",
            "Back",
            "View",
            "Back to vendor",
            "Back to Merchant",
            "WeChat Pay HK Receipt",
            "WeChat Pay Receipt",
        )

        private val SECONDARY_AMOUNT_KEYWORDS = listOf(
            "Local Price",
            "List Price",
            "Original Price",
            "Exchange Rate",
            "原价",
            "原價",
            "汇率",
            "匯率",
            "WePoints",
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
            "支付密码",
            "验证指纹",
            "使用密码",
            "请输入",
            "WePoints",
        )

        private val BARE_NUMBER_REGEX = Regex("^[+-]?(?:\\d{1,3}(?:,\\d{3})*|\\d+)(?:\\.\\d{1,2})?$")
        private val BARE_DECIMAL_AMOUNT_REGEX = Regex("^[+-]?(?:\\d{1,3}(?:,\\d{3})*|\\d+)\\.\\d{1,2}$")
        private val DATE_LIKE_REGEX = Regex("^\\d{4}[-/]\\d{1,2}[-/]\\d{1,2}")
        private val EXCHANGE_RATE_FORMULA_REGEX = Regex(
            "^\\d+(?:\\.\\d+)?\\s*[A-Z]{3}\\s*=\\s*\\d+(?:\\.\\d+)?\\s*[A-Z]{3}$",
            option = RegexOption.IGNORE_CASE,
        )

        private val AMOUNT_WITH_CURRENCY_REGEX = Regex(
            "(?:HK\\$|US\\$|JP¥|¥|￥|\\$|€|RMB|CNY|HKD|USD|JPY|EUR)\\s*\\d+(?:,\\d{3})*(?:\\.\\d{1,2})?|" +
                "\\d+(?:,\\d{3})*(?:\\.\\d{1,2})?\\s*(?:元|人民币|港币|港元|美元|美金|日元|欧元|RMB|CNY|HKD|USD|JPY|EUR)",
            option = RegexOption.IGNORE_CASE,
        )
    }
}
