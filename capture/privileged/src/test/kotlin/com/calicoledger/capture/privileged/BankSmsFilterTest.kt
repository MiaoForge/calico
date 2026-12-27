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
    fun extractsBochkTraditionalChineseAndMainlandPrefixCurrencyWithTdOptOut() {
        val bochk = filter.filter(
            sender = "BOCHK",
            body = "【中銀香港】中銀香港：12月26日賬戶 012⋯981自動轉賬港元 6.63至 Wechat P** H* L****** (WeChat Pay...)。",
            timestampEpochMs = baseTime,
        )
        assertNotNull(bochk)
        assertEquals(CaptureSource.BANK_SMS, bochk?.source)
        assertTrue(bochk?.rawText?.contains("港元 6.63") == true)

        val cmbTd = filter.filter(
            sender = "95555",
            body = "【招商银行】您尾号8842卡12月26日网上交易人民币29.90，商户：瑞幸咖啡。回复TD退订",
            timestampEpochMs = baseTime,
        )
        assertNotNull(cmbTd)
        assertEquals(CaptureSource.BANK_SMS, cmbTd?.source)
        assertTrue(cmbTd?.rawText?.contains("人民币29.90") == true)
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

    @Test
    fun filtersDuplicateBankSmsBroadcastWithin30Seconds() {
        val smsBody = "【招商银行】您尾号8842信用卡12月26日消费42.50元，余额12,345.67元。"
        assertNotNull(filter.filter("95555", smsBody, baseTime))
        assertNull(filter.filter("95555", smsBody, baseTime + 10_000L))
        assertNull(filter.filter("95555", smsBody, baseTime + 30_000L))
        assertNotNull(filter.filter("95555", smsBody, baseTime + 30_001L))
    }
}
