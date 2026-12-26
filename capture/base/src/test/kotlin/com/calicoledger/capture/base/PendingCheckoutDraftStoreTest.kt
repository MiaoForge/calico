package com.calicoledger.capture.base

import com.calicoledger.core.model.CaptureSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PendingCheckoutDraftStoreTest {

    private var fakeNowMs = 1_735_167_000_000L
    private val store = PendingCheckoutDraftStore(clockMs = { fakeNowMs })

    @Test
    fun consumesMatchingDraftWithin30sAndPreventsReuse() {
        val draft = PendingCheckoutDraft(
            source = CaptureSource.WECHAT_ACCESSIBILITY,
            merchant = "拼多多平台商户",
            normalizedAmount = "¥19.90",
            accountHint = "招商银行信用卡",
            timestampEpochMs = fakeNowMs,
        )
        store.recordDraft(draft)

        // Alipay confirmation must not consume a WeChat draft.
        assertNull(store.consumeMatchingDraft(CheckoutSourceGroup.ALIPAY, nowEpochMs = fakeNowMs + 2_000L))

        val consumed = store.consumeMatchingDraft(CheckoutSourceGroup.WECHAT, nowEpochMs = fakeNowMs + 30_000L)
        assertNotNull(consumed)
        assertEquals("拼多多平台商户", consumed?.merchant)
        assertEquals("¥19.90", consumed?.normalizedAmount)
        assertEquals("招商银行信用卡", consumed?.accountHint)

        val event = consumed!!.toRawCaptureEvent(packageName = PaymentNotificationFilter.WECHAT_PACKAGE)
        assertEquals(CaptureSource.WECHAT_ACCESSIBILITY, event.source)
        assertTrue(event.rawText.contains("拼多多平台商户"))
        assertTrue(event.rawText.contains("¥19.90"))

        // Second consume returns null to prevent duplicate ledger entries.
        assertNull(store.consumeMatchingDraft(CheckoutSourceGroup.WECHAT, nowEpochMs = fakeNowMs + 30_500L))
    }

    @Test
    fun expiresDraftAfter30SecondsAndSupportsManualClear() {
        val expiredDraft = PendingCheckoutDraft(
            source = CaptureSource.WECHAT_ACCESSIBILITY,
            merchant = "美团外卖",
            normalizedAmount = "¥32.00",
            accountHint = "零钱",
            timestampEpochMs = fakeNowMs,
        )
        store.recordDraft(expiredDraft)
        assertNull(store.consumeMatchingDraft(CheckoutSourceGroup.WECHAT, nowEpochMs = fakeNowMs + 31_000L))

        val clearedDraft = PendingCheckoutDraft(
            source = CaptureSource.ALIPAY_ACCESSIBILITY,
            merchant = "淘宝",
            normalizedAmount = "¥88.00",
            accountHint = "花呗",
            timestampEpochMs = fakeNowMs,
        )
        store.recordDraft(clearedDraft)
        store.clearGroup(CheckoutSourceGroup.ALIPAY)
        assertNull(store.consumeMatchingDraft(CheckoutSourceGroup.ALIPAY, nowEpochMs = fakeNowMs + 1_000L))
    }
}
