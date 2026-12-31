package com.calicoledger.capture.base

import com.calicoledger.core.model.CaptureSource
import com.calicoledger.core.model.RawCaptureEvent
import java.util.UUID

data class NotificationFilterDiagnostic(
    val event: RawCaptureEvent?,
    val reason: String,
    val hasTransactionVerb: Boolean,
    val hasAmountMarker: Boolean,
)

class PaymentNotificationFilter(
    private val idGenerator: () -> String = { UUID.randomUUID().toString() },
) {
    private val recentFingerprints = LinkedHashMap<String, Long>(MAX_FINGERPRINTS + 1, 0.75f, false)

    fun filter(
        packageName: String?,
        title: String?,
        body: String?,
        timestampEpochMs: Long,
        isOngoing: Boolean = false,
        isGroupSummary: Boolean = false,
        notificationKey: String? = null,
    ): RawCaptureEvent? = filterWithDiagnostics(
        packageName = packageName,
        title = title,
        body = body,
        timestampEpochMs = timestampEpochMs,
        isOngoing = isOngoing,
        isGroupSummary = isGroupSummary,
        notificationKey = notificationKey,
    ).event

    fun filterWithDiagnostics(
        packageName: String?,
        title: String?,
        body: String?,
        timestampEpochMs: Long,
        isOngoing: Boolean = false,
        isGroupSummary: Boolean = false,
        hasTextLines: Boolean = false,
        notificationKey: String? = null,
    ): NotificationFilterDiagnostic {
        val pkg = packageName?.trim().takeUnless { it.isNullOrEmpty() }
            ?: return NotificationFilterDiagnostic(null, "EMPTY_PKG", false, false)
        val source = PACKAGE_SOURCE_MAP[pkg]
            ?: return NotificationFilterDiagnostic(null, "NON_WHITELIST_PKG", false, false)
        if (isOngoing) {
            return NotificationFilterDiagnostic(null, "ONGOING_SKIPPED", false, false)
        }

        val cleanTitle = title?.trim().orEmpty()
        val cleanBody = body?.trim().orEmpty()
        // Skip empty group summaries, but keep summaries that carry real text/lines (common on OEM ROMs).
        if (isGroupSummary && cleanBody.isEmpty() && !hasTextLines) {
            return NotificationFilterDiagnostic(null, "EMPTY_GROUP_SUMMARY", false, false)
        }

        val combined = buildString {
            if (cleanTitle.isNotEmpty()) append(cleanTitle)
            if (cleanTitle.isNotEmpty() && cleanBody.isNotEmpty()) append("：")
            if (cleanBody.isNotEmpty()) append(cleanBody)
        }.trim()

        if (combined.isEmpty()) {
            return NotificationFilterDiagnostic(null, "EMPTY_CONTENT", false, false)
        }
        if (NON_TRANSACTION_REGEX.containsMatchIn(combined)) {
            return NotificationFilterDiagnostic(null, "NON_TXN_NOISE", false, false)
        }

        val hasTransactionVerb = TRANSACTION_VERB_REGEX.containsMatchIn(combined)
        val hasCurrencyAmount = AMOUNT_REGEX.containsMatchIn(combined)
        val hasBareDecimalAmount = BARE_DECIMAL_AMOUNT_REGEX.containsMatchIn(combined)
        val hasAmountMarker = hasCurrencyAmount || (hasTransactionVerb && hasBareDecimalAmount)

        if (!hasTransactionVerb) {
            return NotificationFilterDiagnostic(null, "NO_TXN_VERB", false, hasCurrencyAmount)
        }
        if (!hasAmountMarker) {
            return NotificationFilterDiagnostic(null, "NO_AMOUNT_FOUND", true, false)
        }

        if (source == CaptureSource.WECHAT_NOTIFICATION && !WECHAT_PAYMENT_MARKER_REGEX.containsMatchIn(combined)) {
            return NotificationFilterDiagnostic(null, "WECHAT_NO_PAY_MARKER", true, true)
        }

        val rawText = if (cleanBody.isNotEmpty() && !hasCurrencyAmount && hasBareDecimalAmount &&
            cleanTitle.isNotEmpty() && !TRANSACTION_VERB_REGEX.containsMatchIn(cleanBody)
        ) {
            combined
        } else {
            cleanBody.ifEmpty { cleanTitle }
        }

        if (isDuplicateAndRecord(pkg, notificationKey, cleanTitle, cleanBody, timestampEpochMs)) {
            return NotificationFilterDiagnostic(
                event = null,
                reason = "DUPLICATE_NOTIFICATION",
                hasTransactionVerb = true,
                hasAmountMarker = true,
            )
        }

        return NotificationFilterDiagnostic(
            event = RawCaptureEvent(
                id = "notif-${idGenerator()}",
                source = source,
                packageName = pkg,
                title = cleanTitle.takeIf { it.isNotEmpty() },
                rawText = rawText,
                timestampEpochMs = timestampEpochMs,
            ),
            reason = "CAPTURED",
            hasTransactionVerb = true,
            hasAmountMarker = true,
        )
    }

    @Synchronized
    private fun isDuplicateAndRecord(
        pkg: String,
        notificationKey: String?,
        cleanTitle: String,
        cleanBody: String,
        timestampEpochMs: Long,
    ): Boolean {
        val contentKey = "c|$pkg|$cleanTitle|$cleanBody"
        val lastContentTime = recentFingerprints[contentKey]
        if (lastContentTime != null && timestampEpochMs - lastContentTime in 0L..CONTENT_DEDUPE_WINDOW_MS) {
            return true
        }

        val cleanNotifKey = notificationKey?.trim()?.takeIf { it.isNotEmpty() }
        val keyFp = cleanNotifKey?.let { "k|$pkg|$it|$cleanTitle|$cleanBody" }
        if (keyFp != null) {
            val lastKeyTime = recentFingerprints[keyFp]
            if (lastKeyTime != null && timestampEpochMs - lastKeyTime in 0L..KEY_DEDUPE_WINDOW_MS) {
                return true
            }
        }

        recentFingerprints.remove(contentKey)
        recentFingerprints[contentKey] = timestampEpochMs
        if (keyFp != null) {
            recentFingerprints.remove(keyFp)
            recentFingerprints[keyFp] = timestampEpochMs
        }
        while (recentFingerprints.size > MAX_FINGERPRINTS) {
            val oldest = recentFingerprints.entries.iterator().next().key
            recentFingerprints.remove(oldest)
        }
        return false
    }

    /**
     * Detects brief payment-completion notifications that omit the amount (common when
     * third-party apps like Pinduoduo/Meituan invoke WeChat/Alipay SDK checkout popups).
     */
    fun isPaymentCompletionReceiptWithoutAmount(
        packageName: String?,
        title: String?,
        body: String?,
    ): Boolean {
        val pkg = packageName?.trim() ?: return false
        if (pkg != WECHAT_PACKAGE && pkg != ALIPAY_PACKAGE) return false

        val cleanTitle = title?.trim().orEmpty()
        val cleanBody = body?.trim().orEmpty()
        val combined = buildString {
            if (cleanTitle.isNotEmpty()) append(cleanTitle)
            if (cleanTitle.isNotEmpty() && cleanBody.isNotEmpty()) append("：")
            if (cleanBody.isNotEmpty()) append(cleanBody)
        }.trim()
        if (combined.isEmpty()) return false
        if (NON_TRANSACTION_REGEX.containsMatchIn(combined)) return false
        if (AMOUNT_REGEX.containsMatchIn(combined) || BARE_DECIMAL_AMOUNT_REGEX.containsMatchIn(combined)) {
            return false
        }

        return when (pkg) {
            WECHAT_PACKAGE -> WECHAT_RECEIPT_MARKER_REGEX.containsMatchIn(combined)
            ALIPAY_PACKAGE -> ALIPAY_RECEIPT_MARKER_REGEX.containsMatchIn(combined)
            else -> false
        }
    }

    companion object {
        const val WECHAT_PACKAGE = "com.tencent.mm"
        const val ALIPAY_PACKAGE = "com.eg.android.AlipayGphone"
        const val CONTENT_DEDUPE_WINDOW_MS: Long = 30_000L
        const val KEY_DEDUPE_WINDOW_MS: Long = 120_000L
        private const val MAX_FINGERPRINTS = 40

        val PACKAGE_SOURCE_MAP: Map<String, CaptureSource> = mapOf(
            WECHAT_PACKAGE to CaptureSource.WECHAT_NOTIFICATION,
            ALIPAY_PACKAGE to CaptureSource.ALIPAY_NOTIFICATION,
            "com.unionpay" to CaptureSource.BANK_NOTIFICATION,
            "cmb.pb" to CaptureSource.BANK_NOTIFICATION,
            "com.cmbchina.ccd.pluto.cmbActivity" to CaptureSource.BANK_NOTIFICATION,
            "com.icbc" to CaptureSource.BANK_NOTIFICATION,
            "com.chinamworld.main" to CaptureSource.BANK_NOTIFICATION,
            "com.chinamworld.bocmbci" to CaptureSource.BANK_NOTIFICATION,
            "com.bankcomm.Bankcomm" to CaptureSource.BANK_NOTIFICATION,
            "com.android.bankabc" to CaptureSource.BANK_NOTIFICATION,
            "com.yitong.mbank.psbc" to CaptureSource.BANK_NOTIFICATION,
            "com.ecitic.bank.mobile" to CaptureSource.BANK_NOTIFICATION,
            "com.citiccard.mobilebank" to CaptureSource.BANK_NOTIFICATION,
            "com.cgbchina.xpt" to CaptureSource.BANK_NOTIFICATION,
            "com.pingan.paces.ccms" to CaptureSource.BANK_NOTIFICATION,
            "cn.com.spdb.mobilebank.per" to CaptureSource.BANK_NOTIFICATION,
            "com.spdbccc.app" to CaptureSource.BANK_NOTIFICATION,
            "com.cib.cibmb" to CaptureSource.BANK_NOTIFICATION,
            "com.hsbc.hsbcchina" to CaptureSource.BANK_NOTIFICATION,
            "hk.com.hsbc.hsbchk" to CaptureSource.BANK_NOTIFICATION,
            "hk.com.hsbc.hsbchkmobilebanking" to CaptureSource.BANK_NOTIFICATION,
            "com.bochk.app.bop" to CaptureSource.BANK_NOTIFICATION,
            "com.bochk.app.aos" to CaptureSource.BANK_NOTIFICATION,
            "com.bochk.bocpay" to CaptureSource.BANK_NOTIFICATION,
            "com.hangseng.rbmobile" to CaptureSource.BANK_NOTIFICATION,
        )

        private val NON_TRANSACTION_REGEX = Regex(
            pattern = "验证码|动态密码|动态码|校验码|(?<![A-Za-z])OTP(?![A-Za-z])|优惠券|立减金|立即领取|抽奖|" +
                "登录成功|异地登录|密码已修改|正在运行|正在同步|未读消息|拍了拍|语音通话|视频通话|撤回了一条消息|" +
                "支付失败|支付失敗|付款失败|付款失敗|扣款失败|扣款失敗|扣费失败|扣費失敗|代扣失败|代扣失敗|" +
                "交易失败|交易失敗|交易关闭|交易關閉|订单已取消|訂單已取消|支付已取消|付款已取消|" +
                "payment\\s+(?:failed|declined|cancell?ed|unsuccessful)|" +
                "transaction\\s+(?:failed|declined|cancell?ed|closed)|" +
                "charge\\s+(?:failed|declined)|deduction\\s+failed|autopay\\s+failed|" +
                "insufficient\\s+(?:funds|balance)",
            option = RegexOption.IGNORE_CASE,
        )

        private val TRANSACTION_VERB_REGEX = Regex(
            pattern = "自動轉賬|自動轉帳|轉賬|轉帳|消費|扣賬|扣帳|車費|" +
                "消费|支出|支付|付款|扣款|扣费|代扣|扣账|车费|乘车|转出|转账|收款|退款|退回|到账|入账|收入|刷卡|" +
                "spent|charged|paid|payment|purchase|debited|deducted|deduction|credited|refunded|received|autopay|transaction",
            option = RegexOption.IGNORE_CASE,
        )

        private val WECHAT_PAYMENT_MARKER_REGEX = Regex(
            pattern = "微信支付|微信支付憑證|支付成功|已支付|付款|收款|转账|轉賬|轉帳|退款|扣款|扣费|代扣|零钱|零錢|赞赏|微信红包|" +
                "WeChat Pay|Payment successful|Paid successfully|WePoints",
            option = RegexOption.IGNORE_CASE,
        )

        private val WECHAT_RECEIPT_MARKER_REGEX = Regex(
            pattern = "微信支付凭证|微信支付憑證|微信支付|支付成功|付款成功|已支付|WeChat Pay(?:\\s+HK)?\\s+Receipt|Payment successful|Paid successfully",
            option = RegexOption.IGNORE_CASE,
        )

        private val ALIPAY_RECEIPT_MARKER_REGEX = Regex(
            pattern = "支付助手|账单助手|付款成功|支付成功|交易成功|已支付|扣费成功|扣款成功|代扣成功|Payment successful|Paid successfully",
            option = RegexOption.IGNORE_CASE,
        )

        private val AMOUNT_REGEX = Regex(
            pattern = "(?:HK\\$|US\\$|JP¥|HKD|USD|JPY|EUR|RMB|CNY|¥|￥|\\$|€)\\s*\\d+(?:,\\d{3})*(?:\\.\\d{1,2})?|" +
                "\\d+(?:,\\d{3})*(?:\\.\\d{1,2})?\\s*(?:元|人民币|港币|港元|美元|美金|日元|欧元|RMB|CNY|HKD|USD|JPY|EUR)",
            option = RegexOption.IGNORE_CASE,
        )

        private val BARE_DECIMAL_AMOUNT_REGEX = Regex(
            pattern = "(?<![\\d.])\\d+(?:,\\d{3})*\\.\\d{1,2}(?![\\d.])",
        )
    }
}
