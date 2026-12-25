package com.calicoledger.capture.base

import com.calicoledger.core.model.CaptureSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EmailBillParserTest {

    private val parser = EmailBillParser()
    private val baseTime = 1_735_167_000_000L

    @Test
    fun extractsMultiCurrencyStatementLinesAndSkipsMetadataRows() {
        val body = """
            温馨提示：本期应还人民币12,345.67元，可用额度50,000.00元
            2026-12-25 星巴克咖啡消费 CNY 42.50
            2026-12-26 Pacific Coffee spent HKD 68.00
            2026/12/26 Netflix 订阅扣款 USD 12.99
            最低还款额：1,234.56元
            客服电话：95555
        """.trimIndent()

        val events = parser.parseEmail(
            subject = "招商银行信用卡2026年12月电子账单",
            body = body,
            sender = "ccsvc@cmbchina.com",
            timestampEpochMs = baseTime,
        )

        assertEquals(3, events.size)
        assertTrue(events.all { it.source == CaptureSource.EMAIL_BILL })
        assertTrue(events[0].rawText.contains("42.50"))
        assertTrue(events[1].rawText.contains("HKD 68.00"))
        assertTrue(events[2].rawText.contains("USD 12.99"))

        // Deterministic IDs on repeated parsing.
        val reparsed = parser.parseEmail("招商银行信用卡2026年12月电子账单", body, "ccsvc@cmbchina.com", baseTime)
        assertEquals(events.map { it.id }, reparsed.map { it.id })
    }

    @Test
    fun rejectsMarketingAndOtpEmails() {
        assertTrue(
            parser.parseEmail(
                subject = "双十二大促优惠券立即领取",
                body = "2026-12-12 消费满100元减50元",
                sender = "promo@example.com",
                timestampEpochMs = baseTime,
            ).isEmpty(),
        )
        assertTrue(
            parser.parseEmail(
                subject = "安全验证码",
                body = "您的OTP验证码为123456，支付¥99.00",
                sender = "security@bank.com",
                timestampEpochMs = baseTime,
            ).isEmpty(),
        )
    }
}
