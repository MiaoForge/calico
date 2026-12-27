package com.calicoledger.capture.privileged

import com.calicoledger.core.model.CaptureSource
import com.calicoledger.core.model.RawCaptureEvent
import java.util.UUID

class BankSmsFilter(
    private val idGenerator: () -> String = { UUID.randomUUID().toString() },
    private val debounceWindowMs: Long = DEFAULT_DEBOUNCE_WINDOW_MS,
) {
    private val recentFingerprints = LinkedHashMap<String, Long>(MAX_FINGERPRINTS + 1, 0.75f, false)

    fun filter(
        sender: String?,
        body: String?,
        timestampEpochMs: Long,
    ): RawCaptureEvent? {
        val cleanBody = body?.trim().takeUnless { it.isNullOrEmpty() } ?: return null
        val cleanSender = sender?.trim().orEmpty()

        val probe = "$cleanSender $cleanBody"
        val isRecognizedBank = BANK_SIGNATURE_REGEX.containsMatchIn(probe)
        if (!isRecognizedBank) return null

        if (REJECT_SECURITY_REGEX.containsMatchIn(cleanBody)) return null
        if (PROMO_NOISE_REGEX.containsMatchIn(cleanBody) && !CORE_DEBIT_TRANSFER_VERB_REGEX.containsMatchIn(cleanBody)) {
            return null
        }
        if (!TRANSACTION_VERB_REGEX.containsMatchIn(cleanBody)) return null
        if (!AMOUNT_REGEX.containsMatchIn(cleanBody)) return null

        if (isDuplicateAndRecord(cleanSender, cleanBody, timestampEpochMs)) {
            return null
        }

        return RawCaptureEvent(
            id = "sms-${idGenerator()}",
            source = CaptureSource.BANK_SMS,
            packageName = cleanSender.takeIf { it.isNotEmpty() },
            title = cleanSender.takeIf { it.isNotEmpty() } ?: "银行短信",
            rawText = cleanBody,
            timestampEpochMs = timestampEpochMs,
        )
    }

    @Synchronized
    private fun isDuplicateAndRecord(
        sender: String,
        body: String,
        timestampEpochMs: Long,
    ): Boolean {
        val key = "$sender|$body"
        val lastTime = recentFingerprints[key]
        if (lastTime != null && timestampEpochMs - lastTime in 0L..debounceWindowMs) {
            return true
        }
        recentFingerprints.remove(key)
        recentFingerprints[key] = timestampEpochMs
        while (recentFingerprints.size > MAX_FINGERPRINTS) {
            val oldest = recentFingerprints.entries.iterator().next().key
            recentFingerprints.remove(oldest)
        }
        return false
    }

    companion object {
        const val DEFAULT_DEBOUNCE_WINDOW_MS: Long = 30_000L
        private const val MAX_FINGERPRINTS = 20
        private val BANK_SIGNATURE_REGEX = Regex(
            pattern = "【?(?:中銀香港|中銀|滙豐|匯豐|恒生|恆生|渣打銀行|渣打|東亞銀行|東亞|大新銀行|創興銀行|" +
                "花旗銀行|星展銀行|星展|招商永隆|中國銀行|工商銀行|建設銀行|農業銀行|交通銀行|招商銀行|" +
                "郵儲銀行|興業銀行|廣發銀行|浦發銀行|民生銀行|華夏銀行|光大銀行|平安銀行|眾安銀行|" +
                "招商银行|招行|工商银行|工行|建设银行|建行|中国银行|中行|交通银行|交行|" +
                "农业银行|农行|邮储银行|邮政储蓄|汇丰银行|汇丰|HSBC|恒生银行|中银香港|BOCHK|" +
                "平安银行|浦发银行|兴业银行|中信银行|光大银行|广发银行|民生银行|华夏银行|花旗银行|渣打银行|" +
                "ZA\\s*Bank|Mox|Livi|WeLab|Airstar|Ant\\s*Bank|DBS|BEA|SCB|Hang\\s*Seng|Bank\\s*of\\s*China)】?|" +
                "\\b(?:95555|95588|95533|95566|95559|95599|95580|95511|95528|95561|95558|95595|95508|95568|95577)\\b",
            option = RegexOption.IGNORE_CASE,
        )

        private val REJECT_SECURITY_REGEX = Regex(
            pattern = "验证码|驗證碼|动态密码|動態密碼|动态码|校验码|(?<![A-Za-z])OTP(?![A-Za-z])|verification\\s+code|" +
                "登录成功|登入成功|异地登录|密码重置|密碼重設|密码已修改",
            option = RegexOption.IGNORE_CASE,
        )

        private val PROMO_NOISE_REGEX = Regex(
            pattern = "优惠券|優惠券|立减金|抽奖|抽獎|营销",
            option = RegexOption.IGNORE_CASE,
        )

        private val CORE_DEBIT_TRANSFER_VERB_REGEX = Regex(
            pattern = "消費|消费|扣款|扣賬|扣帳|自動轉賬|自動轉帳|轉賬|轉帳|转账|付款|支取|提款|交易|" +
                "spent|charged|paid|debited|transfer|autopay",
            option = RegexOption.IGNORE_CASE,
        )

        private val TRANSACTION_VERB_REGEX = Regex(
            pattern = "自動轉賬|自動轉帳|轉賬|轉帳|消費|扣賬|扣帳|支取|提款|交易|存入|入賬|入帳|匯入|匯出|扣除|代扣|快捷|" +
                "消费|支出|支付|付款|扣款|扣费|转出|转账|收款|退款|退回|到账|入账|收入|刷卡|" +
                "spent|charged|paid|purchase|debited|credited|refunded|received|" +
                "transaction|payment|transfer|withdrawal|deposit|autopay|direct\\s+debit|fps",
            option = RegexOption.IGNORE_CASE,
        )

        private val AMOUNT_REGEX = Regex(
            pattern = "(?:HK\\$|US\\$|JP¥|HKD|USD|JPY|EUR|RMB|CNY|人民幣|人民币|港幣|港币|港元|美元|美金|日元|日圓|日圆|歐元|欧元|¥|￥|\\$|€)\\s*\\d+(?:,\\d{3})*(?:\\.\\d{1,2})?|" +
                "\\d+(?:,\\d{3})*(?:\\.\\d{1,2})?\\s*(?:元|人民幣|人民币|港幣|港币|港元|美元|美金|日元|日圓|日圆|歐元|欧元|RMB|CNY|HKD|USD|JPY|EUR)",
            option = RegexOption.IGNORE_CASE,
        )
    }
}
