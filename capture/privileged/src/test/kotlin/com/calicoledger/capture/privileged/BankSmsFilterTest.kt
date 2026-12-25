package com.calicoledger.capture.privileged

import com.calicoledger.core.model.CaptureSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BankSmsFilterTest {

    private var seq = 1
    private val filter = BankSmsFilter(idGenerator = { (seq++).toString() })
    private val baseTime = 1_735_167_000_000L

    @Test
    fun extractsCmbAndHsbcHkdTransactionSms() {
        val cmb = filter.filter(
            sender = "95555",
            body = "【招商银行】您尾号8842信用卡12月26日消费42.50元，余额12,345.67元。",
            timestampEpochMs = baseTime,
        )
        assertNotNull(cmb)
        assertEquals(CaptureSource.BANK_SMS, cmb?.source)
        assertEquals("sms-1", cmb?.id)

        val hsbc = filter.filter(
            sender = "HSBC",
            body = "HSBC: Your card ending 3319 was charged HK$ 68.00 at Pacific Coffee.",
            timestampEpochMs = baseTime,
        )
        assertNotNull(hsbc)
        assertEquals(CaptureSource.BANK_SMS, hsbc?.source)
        assertTrue(hsbc?.rawText?.contains("HK$ 68.00") == true)
    }

    @Test
    fun rejectsOtpMarketingLoginAndUnknownSenders() {
        assertNull(filter.filter("95555", "【招商银行】您的验证码为824193，5分钟内有效。", baseTime))
        assertNull(filter.filter("95555", "【招商银行】消费金额验证OTP 123456，金额¥500.00", baseTime))
        assertNull(filter.filter("95588", "【工商银行】异地登录提醒，如非本人请修改密码。", baseTime))
        assertNull(filter.filter("95533", "【建设银行】满100减20优惠券，回TD退订。", baseTime))
        assertNull(filter.filter("10086", "您的好友说消费了50元", baseTime))
        assertNull(filter.filter("95555", "【招商银行】您当前余额12,345.67元。", baseTime))
    }
}
