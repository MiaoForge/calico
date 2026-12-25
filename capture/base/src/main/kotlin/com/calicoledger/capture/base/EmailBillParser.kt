package com.calicoledger.capture.base

import com.calicoledger.core.model.CaptureSource
import com.calicoledger.core.model.RawCaptureEvent
import java.security.MessageDigest

class EmailBillParser {

    fun parseEmail(
        subject: String?,
        body: String?,
        sender: String? = null,
        timestampEpochMs: Long,
    ): List<RawCaptureEvent> {
        val cleanSubject = subject?.trim().orEmpty()
        val cleanBody = body?.trim().orEmpty()
        if (cleanBody.isEmpty()) return emptyList()

        val headerProbe = "$cleanSubject ${sender.orEmpty()}"
        if (NON_BILL_EMAIL_REGEX.containsMatchIn(headerProbe)) {
            return emptyList()
        }

        val statementLines = cleanBody.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .filter { line ->
                !NON_BILL_LINE_REGEX.containsMatchIn(line) &&
                    AMOUNT_REGEX.containsMatchIn(line) &&
                    (DATE_PREFIX_REGEX.containsMatchIn(line) || TRANSACTION_VERB_REGEX.containsMatchIn(line))
            }
            .toList()

        if (statementLines.isEmpty()) return emptyList()

        val senderLabel = sender?.trim()?.takeIf { it.isNotEmpty() }
        val emailTitle = cleanSubject.ifEmpty { senderLabel ?: "邮件账单" }

        return statementLines.mapIndexed { index, line ->
            val idSeed = "$emailTitle|$timestampEpochMs|$index|$line"
            RawCaptureEvent(
                id = "email-${sha256Short(idSeed)}",
                source = CaptureSource.EMAIL_BILL,
                packageName = senderLabel,
                title = emailTitle,
                rawText = line,
                timestampEpochMs = timestampEpochMs,
            )
        }
    }

    private fun sha256Short(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.take(8).joinToString("") { "%02x".format(it) }
    }

    companion object {
        private val NON_BILL_EMAIL_REGEX = Regex(
            pattern = "验证码|动态密码|(?<![A-Za-z])OTP(?![A-Za-z])|优惠券|促销|活动|抽奖|退订|登录提醒|密码重置|newsletter|promotion",
            option = RegexOption.IGNORE_CASE,
        )

        private val NON_BILL_LINE_REGEX = Regex(
            pattern = "退订|客服电话|温馨提示|免息期|最低还款|本期应还|信用额度|可用额度|上期账单",
        )

        private val DATE_PREFIX_REGEX = Regex("^\\d{4}[-/]\\d{1,2}[-/]\\d{1,2}")

        private val TRANSACTION_VERB_REGEX = Regex(
            pattern = "消费|支出|支付|付款|扣款|退款|入账|spent|charged|paid|purchase|refund",
            option = RegexOption.IGNORE_CASE,
        )

        private val AMOUNT_REGEX = Regex(
            pattern = "(?:HK\\$|US\\$|JP¥|HKD|USD|JPY|EUR|RMB|CNY|¥|￥|\\$|€)\\s*\\d+(?:,\\d{3})*(?:\\.\\d{1,2})?|" +
                "\\d+(?:,\\d{3})*(?:\\.\\d{1,2})?\\s*(?:元|人民币|港币|港元|美元|美金|日元|欧元|RMB|CNY|HKD|USD|JPY|EUR)",
            option = RegexOption.IGNORE_CASE,
        )
    }
}
