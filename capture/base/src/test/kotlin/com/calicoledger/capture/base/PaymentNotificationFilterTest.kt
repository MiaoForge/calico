package com.calicoledger.capture.base

import com.calicoledger.core.model.CaptureSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

        val hsbcMobile = filter.filter(
            packageName = "hk.com.hsbc.hsbchkmobilebanking",
            title = "HSBC HK",
            body = "You spent HK$ 128.00 at Tsui Wah.",
            timestampEpochMs = baseTime,
        )
        assertNotNull(hsbcMobile)
        assertEquals(CaptureSource.BANK_NOTIFICATION, hsbcMobile?.source)

        val bochkAos = filter.filter(
            packageName = "com.bochk.app.aos",
            title = "中银香港",
            body = "您已消费港币68.00",
            timestampEpochMs = baseTime,
        )
        assertNotNull(bochkAos)
        assertEquals(CaptureSource.BANK_NOTIFICATION, bochkAos?.source)

        val bocPay = filter.filter(
            packageName = "com.bochk.bocpay",
            title = "BoC Pay",
            body = "付款成功 HK$ 45.00",
            timestampEpochMs = baseTime,
        )
        assertNotNull(bocPay)
        assertEquals(CaptureSource.BANK_NOTIFICATION, bocPay?.source)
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

    @Test
    fun detectsAmountlessPaymentReceiptAndBridgesCheckoutDraftToCaptureEvent() {
        val receiptMatched = filter.isPaymentCompletionReceiptWithoutAmount(
            packageName = "com.tencent.mm",
            title = "微信支付",
            body = "微信支付凭证",
        )
        assertTrue(receiptMatched)

        val alipayReceipt = filter.isPaymentCompletionReceiptWithoutAmount(
            packageName = "com.eg.android.AlipayGphone",
            title = "支付助手",
            body = "付款成功",
        )
        assertTrue(alipayReceipt)

        // Notifications that already contain an amount or are non-payment noise must return false.
        assertFalse(filter.isPaymentCompletionReceiptWithoutAmount("com.tencent.mm", "微信支付", "已付款¥19.90"))
        assertFalse(filter.isPaymentCompletionReceiptWithoutAmount("com.tencent.mm", "微信支付", "您的验证码为123456"))
        assertFalse(filter.isPaymentCompletionReceiptWithoutAmount("com.example.random", "支付助手", "付款成功"))

        val draftStore = PendingCheckoutDraftStore(clockMs = { baseTime })
        draftStore.recordDraft(
            PendingCheckoutDraft(
                source = CaptureSource.WECHAT_ACCESSIBILITY,
                merchant = "拼多多平台商户",
                normalizedAmount = "¥19.90",
                accountHint = "招商银行信用卡",
                timestampEpochMs = baseTime,
            ),
        )
        assertNull(filter.filter("com.tencent.mm", "微信支付", "微信支付凭证", baseTime + 2_000L))
        val draft = draftStore.consumeMatchingDraft(CheckoutSourceGroup.WECHAT, nowEpochMs = baseTime + 2_000L)
        assertNotNull(draft)
        val event = draft!!.toRawCaptureEvent(
            packageName = "com.tencent.mm",
            title = "微信支付",
            timestampEpochMs = baseTime + 2_000L,
        )
        assertEquals(CaptureSource.WECHAT_ACCESSIBILITY, event.source)
        assertTrue(event.rawText.contains("拼多多平台商户"))
        assertTrue(event.rawText.contains("¥19.90"))
        assertTrue(event.rawText.contains("招商银行信用卡"))
    }

    @Test
    fun deduplicatesRepeatedNotificationsWithinWindow() {
        val first = filter.filterWithDiagnostics(
            packageName = "com.tencent.mm",
            title = "微信支付",
            body = "微信支付凭证：已向瑞幸咖啡付款¥19.90",
            timestampEpochMs = baseTime,
            notificationKey = "0|com.tencent.mm|100|tag|1",
        )
        assertEquals("CAPTURED", first.reason)
        assertNotNull(first.event)

        // Same content within 30s (even with different key) -> DUPLICATE_NOTIFICATION.
        val dupContent = filter.filterWithDiagnostics(
            packageName = "com.tencent.mm",
            title = "微信支付",
            body = "微信支付凭证：已向瑞幸咖啡付款¥19.90",
            timestampEpochMs = baseTime + 15_000L,
            notificationKey = "0|com.tencent.mm|101|tag|2",
        )
        assertEquals("DUPLICATE_NOTIFICATION", dupContent.reason)
        assertNull(dupContent.event)

        // Same notification key + content within 120s -> DUPLICATE_NOTIFICATION.
        val dupKey = filter.filterWithDiagnostics(
            packageName = "com.tencent.mm",
            title = "微信支付",
            body = "微信支付凭证：已向瑞幸咖啡付款¥19.90",
            timestampEpochMs = baseTime + 90_000L,
            notificationKey = "0|com.tencent.mm|100|tag|1",
        )
        assertEquals("DUPLICATE_NOTIFICATION", dupKey.reason)
        assertNull(dupKey.event)

        // After 120s -> allowed again.
        val afterWindow = filter.filterWithDiagnostics(
            packageName = "com.tencent.mm",
            title = "微信支付",
            body = "微信支付凭证：已向瑞幸咖啡付款¥19.90",
            timestampEpochMs = baseTime + 120_001L,
            notificationKey = "0|com.tencent.mm|100|tag|1",
        )
        assertEquals("CAPTURED", afterWindow.reason)
        assertNotNull(afterWindow.event)
    }

    @Test
    fun capturesAlipayTransitAutoDeductionAndEnglishWeChatNotifications() {
        val transitAutoPay = filter.filterWithDiagnostics(
            packageName = "com.eg.android.AlipayGphone",
            title = "支付宝",
            body = "深圳通乘车码：出站自动代扣3.00元",
            timestampEpochMs = baseTime,
        )
        assertEquals("CAPTURED", transitAutoPay.reason)
        assertEquals(CaptureSource.ALIPAY_NOTIFICATION, transitAutoPay.event?.source)

        val transitFare = filter.filterWithDiagnostics(
            packageName = "com.eg.android.AlipayGphone",
            title = "乘车码",
            body = "本次行程车费2.00元",
            timestampEpochMs = baseTime + 5_000L,
        )
        assertEquals("CAPTURED", transitFare.reason)
        assertEquals(CaptureSource.ALIPAY_NOTIFICATION, transitFare.event?.source)

        val englishWeChat = filter.filterWithDiagnostics(
            packageName = "com.tencent.mm",
            title = "WeChat Pay",
            body = "Payment successful: Paid HK$ 13.50 to 美团",
            timestampEpochMs = baseTime + 10_000L,
        )
        assertEquals("CAPTURED", englishWeChat.reason)
        assertEquals(CaptureSource.WECHAT_NOTIFICATION, englishWeChat.event?.source)

        // Failed/cancelled payment notifications with amounts must be rejected as non-transactions.
        val failedWeChat = filter.filterWithDiagnostics(
            packageName = "com.tencent.mm",
            title = "WeChat Pay",
            body = "Payment failed: HK$ 13.50",
            timestampEpochMs = baseTime + 15_000L,
        )
        assertNull(failedWeChat.event)
        assertEquals("NON_TXN_NOISE", failedWeChat.reason)

        val failedTransit = filter.filterWithDiagnostics(
            packageName = "com.eg.android.AlipayGphone",
            title = "支付宝",
            body = "乘车码代扣失败，本次车费3.00元",
            timestampEpochMs = baseTime + 20_000L,
        )
        assertNull(failedTransit.event)
        assertEquals("NON_TXN_NOISE", failedTransit.reason)

        // Amount-less English completion notifications require an explicit completion marker, not just brand names.
        assertTrue(filter.isPaymentCompletionReceiptWithoutAmount("com.eg.android.AlipayGphone", "Alipay", "Payment successful"))
        assertFalse(filter.isPaymentCompletionReceiptWithoutAmount("com.eg.android.AlipayGphone", "Alipay", "Payment cancelled"))
        assertFalse(filter.isPaymentCompletionReceiptWithoutAmount("com.tencent.mm", "WeChat Pay", "Payment cancelled"))
        assertTrue(filter.isPaymentCompletionReceiptWithoutAmount("com.tencent.mm", "WeChat Pay", "Payment successful"))
    }
}
