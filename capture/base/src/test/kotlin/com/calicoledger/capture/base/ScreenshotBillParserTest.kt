package com.calicoledger.capture.base

import com.calicoledger.core.model.CaptureSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenshotBillParserTest {

    private var seq = 1
    private val parser = ScreenshotBillParser(idGenerator = { (seq++).toString() })
    private val baseTime = 1_735_167_000_000L

    @Test
    fun parsesWeChatPayHkEnglishReceiptAndPrefersHkdAmountOverListPrice() {
        val lines = listOf(
            "WeChat Pay HK Receipt",
            "Amount",
            "HK$ 6.63",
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

        val event = parser.parseOcrLines(lines, baseTime)
        assertNotNull(event)
        assertEquals(CaptureSource.SCREENSHOT_OCR, event?.source)
        assertTrue("Expected HK$ 6.63 in ${event?.rawText}", event?.rawText?.contains("HK$ 6.63") == true)
        assertFalse("Should not pick List Price ¥5.60: ${event?.rawText}", event?.rawText?.contains("¥5.60") == true)
        assertTrue(event?.rawText?.contains("拼多多平台商户") == true)
        assertTrue(event?.rawText?.contains("BOCHK(9981)") == true)
    }

    @Test
    fun neverSplitsMerchantNameLabelIntoNameWhenColumnsAreSeparated() {
        val columnSplitLines = listOf(
            "WeChat Pay HK Receipt",
            "Amount",
            "HK$ 6.63",
            "List Price",
            "Exchange Rate",
            "Merchant Name",
            "Payment Method",
            "¥5.60",
            "1CNY=1.18423HKD",
            "拼多多平台商户",
            "BOCHK(9981)",
            "Details",
            "Received WePoints: 6",
        )

        val event = parser.parseOcrLines(columnSplitLines, baseTime)
        assertNotNull(event)
        assertFalse("Must never extract 'Name' from 'Merchant Name': ${event?.rawText}", event?.rawText?.contains("商户：Name") == true)
        assertTrue("Expected real merchant in ${event?.rawText}", event?.rawText?.contains("拼多多平台商户") == true)
    }

    @Test
    fun parsesMainlandWeChatAlipayAndBankReceipts() {
        val wechatMainland = parser.parseOcrLines(
            listOf(
                "微信支付凭证",
                "当前状态: 支付成功",
                "¥42.50",
                "商户全称：星巴克咖啡(静安寺店)",
                "支付方式：招商银行信用卡(8842)",
            ),
            baseTime,
        )
        assertNotNull(wechatMainland)
        assertEquals(CaptureSource.SCREENSHOT_OCR, wechatMainland?.source)
        assertTrue(wechatMainland?.rawText?.contains("星巴克咖啡(静安寺店)") == true)
        assertTrue(wechatMainland?.rawText?.contains("¥42.50") == true)

        val alipay = parser.parseOcrLines(
            listOf(
                "支付宝",
                "付款成功",
                "实付",
                "68.90元",
                "商品说明",
                "盒马鲜生",
                "付款方式",
                "花呗",
            ),
            baseTime,
        )
        assertNotNull(alipay)
        assertTrue(alipay?.rawText?.contains("盒马鲜生") == true)
        assertTrue(alipay?.rawText?.contains("68.90元") == true)
        assertTrue(alipay?.rawText?.contains("花呗") == true)

        val bankReceipt = parser.parseOcrLines(
            listOf(
                "中銀香港",
                "轉賬成功",
                "港幣 128.00",
                "收款方",
                "翠华茶餐厅(中环店)",
            ),
            baseTime,
        )
        assertNotNull(bankReceipt)
        assertTrue(bankReceipt?.rawText?.contains("港幣 128.00") == true)
        assertTrue(bankReceipt?.rawText?.contains("翠华茶餐厅(中环店)") == true)
    }

    @Test
    fun rejectsChatScreenshotsAndNonPaymentImages() {
        assertNull(
            parser.parseOcrLines(
                listOf("张三", "刚刚支付成功¥42.50", "按住 说话", "发消息"),
                baseTime,
            ),
        )
        assertNull(
            parser.parseOcrLines(
                listOf("Wi-Fi", "Bluetooth", "Display & Brightness", "Battery 85%"),
                baseTime,
            ),
        )
        assertNull(
            parser.parseOcrLines(
                listOf("今日天气晴", "气温 24℃", "微风"),
                baseTime,
            ),
        )
        assertNull(parser.parseOcrLines(listOf("支付成功", "完成"), baseTime))
    }
}
