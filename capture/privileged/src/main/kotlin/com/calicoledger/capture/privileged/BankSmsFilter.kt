package com.calicoledger.capture.privileged

import com.calicoledger.core.model.CaptureSource
import com.calicoledger.core.model.RawCaptureEvent
import java.util.UUID

class BankSmsFilter(
    private val idGenerator: () -> String = { UUID.randomUUID().toString() },
) {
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

        if (REJECT_NON_TRANSACTION_REGEX.containsMatchIn(cleanBody)) return null
        if (!TRANSACTION_VERB_REGEX.containsMatchIn(cleanBody)) return null
        if (!AMOUNT_REGEX.containsMatchIn(cleanBody)) return null

        return RawCaptureEvent(
            id = "sms-${idGenerator()}",
            source = CaptureSource.BANK_SMS,
            packageName = cleanSender.takeIf { it.isNotEmpty() },
            title = cleanSender.takeIf { it.isNotEmpty() } ?: "银行短信",
            rawText = cleanBody,
            timestampEpochMs = timestampEpochMs,
        )
    }

    companion object {
        private val BANK_SIGNATURE_REGEX = Regex(
            pattern = "【?(?:招商银行|招行|工商银行|工行|建设银行|建行|中国银行|中行|交通银行|交行|" +
                "农业银行|农行|邮储银行|邮政储蓄|汇丰银行|汇丰|HSBC|恒生银行|恒生|中银香港|BOCHK|" +
                "平安银行|浦发银行|兴业银行|中信银行|光大银行|广发银行|民生银行|华夏银行|花旗银行|渣打银行)】?|" +
                "\\b(?:95555|95588|95533|95566|95559|95599|95580|95511|95528|95561|95558|95595|95508|95568|95577)\\b",
            option = RegexOption.IGNORE_CASE,
        )

        private val REJECT_NON_TRANSACTION_REGEX = Regex(
            pattern = "验证码|动态密码|动态码|校验码|(?<![A-Za-z])OTP(?![A-Za-z])|verification\\s+code|" +
                "登录成功|异地登录|密码重置|密码已修改|优惠券|立减金|抽奖|营销|退订|回TD",
            option = RegexOption.IGNORE_CASE,
        )

        private val TRANSACTION_VERB_REGEX = Regex(
            pattern = "消费|支出|支付|付款|扣款|扣费|转出|转账|收款|退款|退回|到账|入账|收入|刷卡|" +
                "spent|charged|paid|purchase|debited|credited|refunded|received",
            option = RegexOption.IGNORE_CASE,
        )

        private val AMOUNT_REGEX = Regex(
            pattern = "(?:HK\\$|US\\$|JP¥|HKD|USD|JPY|EUR|RMB|CNY|¥|￥|\\$|€)\\s*\\d+(?:,\\d{3})*(?:\\.\\d{1,2})?|" +
                "\\d+(?:,\\d{3})*(?:\\.\\d{1,2})?\\s*(?:元|人民币|港币|港元|美元|美金|日元|欧元|RMB|CNY|HKD|USD|JPY|EUR)",
            option = RegexOption.IGNORE_CASE,
        )
    }
}
