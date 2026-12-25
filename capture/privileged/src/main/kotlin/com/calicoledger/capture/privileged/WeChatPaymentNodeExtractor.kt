package com.calicoledger.capture.privileged

import com.calicoledger.core.model.CaptureSource
import com.calicoledger.core.model.RawCaptureEvent
import java.security.MessageDigest
import java.util.UUID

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
    ): RawCaptureEvent? {
        if (packageName != WECHAT_PACKAGE) return null

        val cleanedTexts = nodeTexts
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
        if (cleanedTexts.isEmpty()) return null

        // Hard safety gate: never capture or record chat screens.
        if (cleanedTexts.any { text -> CHAT_SCREEN_MARKERS.any { marker -> text.contains(marker) } }) {
            return null
        }

        val hasPaymentCompletionMarker = cleanedTexts.any { text ->
            PAYMENT_COMPLETION_MARKERS.any { marker -> text.contains(marker) }
        }
        if (!hasPaymentCompletionMarker) return null

        val amountText = cleanedTexts.firstOrNull { AMOUNT_REGEX.containsMatchIn(it) } ?: return null
        val summary = buildSummary(cleanedTexts, amountText)
        val signature = sha256Short("$amountText|$summary")

        if (signature == lastSignature && timestampEpochMs - lastEmitTimestampMs in 0L..debounceWindowMs) {
            return null
        }
        lastSignature = signature
        lastEmitTimestampMs = timestampEpochMs

        return RawCaptureEvent(
            id = "wx-a11y-${idGenerator()}",
            source = CaptureSource.WECHAT_ACCESSIBILITY,
            packageName = WECHAT_PACKAGE,
            title = "微信支付完成页",
            rawText = summary,
            timestampEpochMs = timestampEpochMs,
        )
    }

    private fun buildSummary(cleanedTexts: List<String>, amountText: String): String {
        val relevant = cleanedTexts.filter { text ->
            text == amountText ||
                PAYMENT_COMPLETION_MARKERS.any { text.contains(it) } ||
                MERCHANT_AND_ACCOUNT_HINTS.any { text.contains(it) } ||
                text.length <= 24
        }
        val filtered = relevant
            .filterNot { UI_NOISE_BUTTONS.contains(it) }
            .take(MAX_SUMMARY_NODES)
            .ifEmpty { listOf(amountText) }

        return "微信支付：${filtered.joinToString("，")}"
    }

    private fun sha256Short(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.take(8).joinToString("") { "%02x".format(it) }
    }

    companion object {
        const val WECHAT_PACKAGE: String = "com.tencent.mm"
        const val DEFAULT_DEBOUNCE_WINDOW_MS: Long = 3_000L
        private const val MAX_SUMMARY_NODES: Int = 8

        private val CHAT_SCREEN_MARKERS = setOf(
            "按住 说话",
            "按住说话",
            "发送",
            "语音通话",
            "视频通话",
            "切换到按住说话",
            "更多功能按钮",
            "表情",
        )

        private val PAYMENT_COMPLETION_MARKERS = setOf(
            "支付成功",
            "付款成功",
            "已支付",
            "向商户付款",
            "收款方",
            "支付方式",
            "交易完成",
        )

        private val MERCHANT_AND_ACCOUNT_HINTS = setOf(
            "商户",
            "零钱",
            "信用卡",
            "储蓄卡",
            "银行",
            "尾号",
            "HK$",
            "USD",
            "JPY",
        )

        private val UI_NOISE_BUTTONS = setOf(
            "完成",
            "返回",
            "关闭",
            "我知道了",
            "查看账单",
        )

        private val AMOUNT_REGEX = Regex(
            "(?:¥|￥|HK\\$|US\\$|JP¥|\\$|€|RMB|CNY|HKD|USD|JPY|EUR)\\s*\\d+(?:,\\d{3})*(?:\\.\\d{1,2})?",
            option = RegexOption.IGNORE_CASE,
        )
    }
}
