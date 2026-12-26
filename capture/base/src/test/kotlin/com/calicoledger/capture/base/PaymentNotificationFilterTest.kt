package com.calicoledger.capture.base

import com.calicoledger.core.model.CaptureSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class PaymentNotificationFilterTest {

    private var nextId = 1
    private val filter = PaymentNotificationFilter(idGenerator = { (nextId++).toString() })
    private val baseTime = 1_735_167_000_000L

    @Test
    fun extractsWeChatAlipayBankAndUnionPayNotifications() {
        val wechat = filter.filter(
            packageName = "com.tencent.mm",
            title = "微信支付",
            body = "微信支付凭证：已向星巴克付款¥42.50",
            timestampEpochMs = baseTime,
        )
        assertNotNull(wechat)
        assertEquals(CaptureSource.WECHAT_NOTIFICATION, wechat?.source)
        assertEquals("notif-1", wechat?.id)

        val alipay = filter.filter(
            packageName = "com.eg.android.AlipayGphone",
            title = "支付宝",
            body = "你在盒马鲜生消费68.90元",
            timestampEpochMs = baseTime,
        )
        assertNotNull(alipay)
        assertEquals(CaptureSource.ALIPAY_NOTIFICATION, alipay?.source)

        val bank = filter.filter(
            packageName = "hk.com.hsbc.hsbchk",
            title = "HSBC HK",
            body = "You spent HK$ 68.00 at Pacific Coffee.",
            timestampEpochMs = baseTime,
        )
        assertNotNull(bank)
        assertEquals(CaptureSource.BANK_NOTIFICATION, bank?.source)

        val unionPay = filter.filter(
            packageName = "com.unionpay",
            title = "云闪付",
            body = "您尾号6618卡消费120.00元",
            timestampEpochMs = baseTime,
        )
        assertNotNull(unionPay)
        assertEquals(CaptureSource.BANK_NOTIFICATION, unionPay?.source)
    }

    @Test
    fun extractsBareDecimalAlipayAndMultiLineGroupSummaryWithPaymentContent() {
        val bareDecimal = filter.filterWithDiagnostics(
            packageName = "com.eg.android.AlipayGphone",
            title = "支付宝消息",
            body = "你有一笔支出18.50",
            timestampEpochMs = baseTime,
        )
        assertEquals("CAPTURED", bareDecimal.reason)
        assertNotNull(bareDecimal.event)
        assertEquals(CaptureSource.ALIPAY_NOTIFICATION, bareDecimal.event?.source)

        val multiLineSummary = filter.filterWithDiagnostics(
            packageName = "com.tencent.mm",
            title = "微信支付",
            body = "微信支付凭证\n已向全家便利店付款¥12.50",
            timestampEpochMs = baseTime,
            isGroupSummary = true,
            hasTextLines = true,
        )
        assertEquals("CAPTURED", multiLineSummary.reason)
        assertNotNull(multiLineSummary.event)
        assertEquals(CaptureSource.WECHAT_NOTIFICATION, multiLineSummary.event?.source)
    }

    @Test
    fun rejectsNonWhitelistedAppsOngoingEmptySummaryChatAndNoise() {
        assertNull(filter.filter("com.example.random", "支付", "消费10.00元", baseTime))
        assertNull(filter.filter("com.tencent.mm", "微信支付", "付款¥10.00", baseTime, isOngoing = true))
        assertEquals(
            "EMPTY_GROUP_SUMMARY",
            filter.filterWithDiagnostics("com.tencent.mm", "微信支付", "   ", baseTime, isGroupSummary = true).reason,
        )
        // WeChat chat message without explicit payment markers must never be captured.
        assertNull(filter.filter("com.tencent.mm", "小明", "今晚吃火锅吗大概150元", baseTime))
        assertNull(filter.filter("com.tencent.mm", "小明", "我刚刚消费了50元", baseTime))
        assertNull(filter.filter("com.eg.android.AlipayGphone", "支付宝", "领取满100减20优惠券", baseTime))
        assertNull(filter.filter("cmb.pb", "招商银行", "您的验证码为824193", baseTime))
        assertNull(filter.filter("cmb.pb", "招商银行", "   ", baseTime))
    }
}
