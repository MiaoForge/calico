package com.calicoledger.capture.privileged

import com.calicoledger.core.model.CaptureSource
import com.calicoledger.core.pipeline.RegexExpenseParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WeChatPaymentNodeExtractorTest {

    private var seq = 1
    private val extractor = WeChatPaymentNodeExtractor(
        debounceWindowMs = 3_000L,
        idGenerator = { (seq++).toString() },
    )
    private val parser = RegexExpenseParser()
    private val baseTime = 1_735_167_000_000L

    @Test
    fun extractsWeChatPaymentCompletionPageAndDebouncesDuplicates() {
        val nodes = listOf("支付成功", "星巴克咖啡", "¥42.50", "支付方式", "招商银行信用卡(8842)", "完成")

        val first = extractor.extract("com.tencent.mm", nodes, baseTime)
        assertNotNull(first)
        assertEquals(CaptureSource.WECHAT_ACCESSIBILITY, first?.source)
        assertTrue(first?.rawText?.contains("¥42.50") == true)
        assertTrue(first?.rawText?.contains("星巴克咖啡") == true)

        // Same payment page within 3s is debounced.
        assertNull(extractor.extract("com.tencent.mm", nodes, baseTime + 2_999L))
        assertNull(extractor.extract("com.tencent.mm", nodes, baseTime + 3_000L))

        // After debounce window expires, emits again.
        assertNotNull(extractor.extract("com.tencent.mm", nodes, baseTime + 3_001L))
    }

    @Test
    fun mergesSplitCurrencyAndAmountNodesAndIgnoresShareButton() {
        val splitWeChatNodes = listOf(
            "支付成功",
            "星巴克咖啡(静安寺店)",
            "¥",
            "42.50",
            "发送给朋友",
            "完成",
        )

        val diag = extractor.extractWithDiagnostics("com.tencent.mm", splitWeChatNodes, baseTime)
        assertEquals("CAPTURED", diag.reason)
        val event = diag.event
        assertNotNull(event)
        assertEquals(CaptureSource.WECHAT_ACCESSIBILITY, event?.source)

        val parsed = parser.parse(event!!.rawText, event.source)
        assertNotNull(parsed)
        assertEquals("星巴克咖啡(静安寺店)", parsed?.merchant)
        assertEquals(4250L, parsed?.originalAmountMinor)
    }

    @Test
    fun extractsAlipayCompletionPageWithBareDecimalAmount() {
        val alipayNodes = listOf(
            "付款成功",
            "盒马鲜生",
            "68.90",
            "付款方式",
            "花呗",
            "完成",
        )

        val diag = extractor.extractWithDiagnostics("com.eg.android.AlipayGphone", alipayNodes, baseTime)
        assertEquals("CAPTURED", diag.reason)
        val event = diag.event
        assertNotNull(event)
        assertEquals(CaptureSource.ALIPAY_ACCESSIBILITY, event?.source)

        val parsed = parser.parse(event!!.rawText, event.source)
        assertNotNull(parsed)
        assertEquals("盒马鲜生", parsed?.merchant)
        assertEquals(6890L, parsed?.originalAmountMinor)
        assertEquals("花呗", parsed?.account)
    }

    @Test
    fun capturesWeChatSdkCheckoutPopupAsDraftWithoutDirectCommit() {
        val checkoutNodes = listOf(
            "拼多多平台商户",
            "¥",
            "19.90",
            "付款方式",
            "招商银行信用卡",
            "确认支付",
        )

        val diag = extractor.extractWithDiagnostics("com.tencent.mm", checkoutNodes, baseTime)
        assertEquals("CHECKOUT_DRAFT", diag.reason)
        assertNull(diag.event)
        assertTrue(diag.hasCheckoutMarker)
        assertNotNull(diag.checkoutDraft)

        val draft = diag.checkoutDraft!!
        assertEquals(CaptureSource.WECHAT_ACCESSIBILITY, draft.source)
        assertEquals("拼多多平台商户", draft.merchant)
        assertEquals("¥19.90", draft.normalizedAmount)
        assertEquals("招商银行信用卡", draft.accountHint)

        val parsed = parser.parse(draft.toCanonicalSummary(), draft.source)
        assertNotNull(parsed)
        assertEquals("拼多多平台商户", parsed?.merchant)
        assertEquals(1990L, parsed?.originalAmountMinor)
        assertEquals("招商银行信用卡", parsed?.account)
    }

    @Test
    fun extractsWeChatPayHkEnglishReceiptPrefersHkdAmountAndParsesShopping() {
        val hkReceiptNodes = listOf(
            "WeChat Pay HK Receipt",
            "Amount",
            "HK$",
            "6.63",
            "List Price",
            "¥5.60",
            "Exchange Rate",
            "1CNY=1.18423HKD",
            "Merchant Name",
            "拼多多平台商户",
            "Payment Method",
            "BOCHK(9981)",
            "Details",
            "Received WePoints: 6",
        )

        val diag = extractor.extractWithDiagnostics("com.tencent.mm", hkReceiptNodes, baseTime)
        assertEquals("CAPTURED", diag.reason)
        val event = diag.event
        assertNotNull(event)
        assertEquals(CaptureSource.WECHAT_ACCESSIBILITY, event?.source)
        assertTrue("Expected HK$ 6.63 in ${event?.rawText}", event?.rawText?.contains("HK$ 6.63") == true)
        assertTrue("Expected 拼多多平台商户 in ${event?.rawText}", event?.rawText?.contains("拼多多平台商户") == true)
        assertTrue("Expected BOCHK(9981) in ${event?.rawText}", event?.rawText?.contains("BOCHK(9981)") == true)

        val parsed = parser.parse(event!!.rawText, event.source)
        assertNotNull(parsed)
        assertEquals(663L, parsed?.originalAmountMinor)
        assertEquals(com.calicoledger.core.model.CurrencyCode.HKD, parsed?.originalCurrency)
        assertEquals("拼多多平台商户", parsed?.merchant)
        assertEquals(com.calicoledger.core.model.TransactionCategory.SHOPPING, parsed?.category)
        assertTrue(parsed?.isExpense == true)
    }

    @Test
    fun rejectsNonWhitelistedPackagesChatScreensAndIncompleteNodes() {
        val paymentNodes = listOf("支付成功", "¥42.50", "星巴克")
        val nonWhitelist = extractor.extractWithDiagnostics("com.example.random", paymentNodes, baseTime)
        assertNull(nonWhitelist.event)
        assertEquals("NON_WHITELIST_PKG", nonWhitelist.reason)

        // Hard safety gate: chat screen containing payment words/amounts must be rejected.
        val chatNodes = listOf("张三", "我刚刚支付成功了¥42.50", "按住 说话", "发送", "语音通话")
        val chatDiag = extractor.extractWithDiagnostics("com.tencent.mm", chatNodes, baseTime)
        assertNull(chatDiag.event)
        assertEquals("CHAT_SCREEN_REJECTED", chatDiag.reason)

        // Missing amount or missing completion marker.
        assertEquals("NO_AMOUNT_FOUND", extractor.extractWithDiagnostics("com.tencent.mm", listOf("支付成功", "完成"), baseTime).reason)
        assertEquals("NO_PAYMENT_MARKER", extractor.extractWithDiagnostics("com.tencent.mm", listOf("星巴克", "¥42.50"), baseTime).reason)
    }

    @Test
    fun debouncesAlternatingPaymentPageJitter() {
        val pageA = listOf("支付成功", "星巴克咖啡", "¥42.50", "完成")
        val pageB = listOf("支付成功", "盒马鲜生", "¥68.90", "完成")

        assertNotNull(extractor.extract("com.tencent.mm", pageA, baseTime))
        assertNotNull(extractor.extract("com.tencent.mm", pageB, baseTime + 500L))

        // Jitter back to A within debounce window must still be debounced.
        val jitterA = extractor.extractWithDiagnostics("com.tencent.mm", pageA, baseTime + 1_200L)
        assertNull(jitterA.event)
        assertEquals("DEBOUNCED", jitterA.reason)

        // After A's window expires, emits again.
        assertNotNull(extractor.extract("com.tencent.mm", pageA, baseTime + 3_001L))
    }

    @Test
    fun extractsWeChatPayHkLowercasePaymentSuccessfulCompletionPage() {
        val nodes = listOf(
            "Payment successful",
            "美团",
            "HK$",
            "13.50",
            "Local Price",
            "¥ 11.40",
            "Exchange Rate",
            "1CNY=1.18420HKD",
            "Pay to earn WePoints",
            "You have 13750 WePoints left",
            "View",
            "Back to vendor",
        )

        val diag = extractor.extractWithDiagnostics("com.tencent.mm", nodes, baseTime)
        assertEquals("CAPTURED", diag.reason)
        val event = diag.event
        assertNotNull(event)
        assertTrue("Expected HK$ 13.50 in ${event?.rawText}", event?.rawText?.contains("HK$ 13.50") == true)
        assertTrue("Expected 美团 in ${event?.rawText}", event?.rawText?.contains("美团") == true)
        assertFalse("Must not pick Local Price ¥ 11.40: ${event?.rawText}", event?.rawText?.contains("11.40") == true)

        val parsed = parser.parse(event!!.rawText, event.source)
        assertNotNull(parsed)
        assertEquals(1350L, parsed?.originalAmountMinor)
        assertEquals(com.calicoledger.core.model.CurrencyCode.HKD, parsed?.originalCurrency)
        assertEquals("美团", parsed?.merchant)
        assertTrue(parsed?.isExpense == true)
    }
}
