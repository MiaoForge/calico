package com.calicoledger.capture.privileged

import com.calicoledger.core.model.CaptureSource
import org.junit.Assert.assertEquals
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
    fun rejectsNonWeChatPackagesChatScreensAndIncompleteNodes() {
        val paymentNodes = listOf("支付成功", "¥42.50", "星巴克")
        assertNull(extractor.extract("com.eg.android.AlipayGphone", paymentNodes, baseTime))

        // Hard safety gate: chat screen containing payment words/amounts must be rejected.
        val chatNodes = listOf("张三", "我刚刚支付成功了¥42.50", "按住 说话", "发送", "语音通话")
        assertNull(extractor.extract("com.tencent.mm", chatNodes, baseTime))

        // Missing amount or missing completion marker.
        assertNull(extractor.extract("com.tencent.mm", listOf("支付成功", "完成"), baseTime))
        assertNull(extractor.extract("com.tencent.mm", listOf("星巴克", "¥42.50"), baseTime))
    }
}
