package com.calicoledger.capture.base

import com.calicoledger.core.model.CaptureSource
import com.calicoledger.core.model.CurrencyCode
import com.calicoledger.core.model.CurrencyConverter
import com.calicoledger.core.model.TransactionCategory
import com.calicoledger.core.pipeline.CapturePipeline
import com.calicoledger.core.pipeline.CapturePipelineResult
import com.calicoledger.core.pipeline.DeduplicationResult
import kotlinx.coroutines.test.runTest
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
        assertTrue("Expected real account BOCHK(9981) in ${event?.rawText}", event?.rawText?.contains("BOCHK(9981)") == true)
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
    fun parsesRealAlipayBillDetailWithoutAlipayLiteralAndPrefersTopMerchantOverProductDesc() = runTest {
        val lines = listOf(
            "9:41",
            "5G",
            "100%",
            "<",
            "账单详情",
            "星巴克咖啡",
            "-28.50",
            "交易成功",
            "付款方式",
            "招商银行储蓄卡(1234) >",
            "商品说明",
            "拿铁咖啡大杯",
            "账单分类",
            "餐饮美食 >",
            "创建时间",
            "2026-12-27 14:23:10",
            "订单号",
            "2026122722001488991234567890",
            "商户订单号",
            "T200P1234567890123456",
            "标签和备注",
            "添加",
            "对此订单有疑问",
            "查看往来记录",
            "申请退款",
        )

        val result = parser.parseOcrLinesDetailed(lines, baseTime)
        assertTrue("Expected Matched but got $result", result is ScreenshotParseResult.Matched)
        val event = (result as ScreenshotParseResult.Matched).event
        assertTrue("Expected Alipay prefix in ${event.rawText}", event.rawText.startsWith("支付宝：付款成功"))
        assertTrue("Expected top merchant 星巴克咖啡 in ${event.rawText}", event.rawText.contains("商户：星巴克咖啡"))
        assertTrue("Expected ¥28.50 in ${event.rawText}", event.rawText.contains("实付¥28.50"))
        assertTrue("Expected 招商银行储蓄卡(1234) in ${event.rawText}", event.rawText.contains("招商银行储蓄卡(1234)"))

        // Verify end-to-end through PiiSanitizer + RegexExpenseParser.
        val pipeline = CapturePipeline(
            primaryCurrency = CurrencyCode.CNY,
            currencyConverter = CurrencyConverter(emptyList()),
        )
        val pipelineResult = pipeline.process(event)
        assertTrue("Expected Captured but got $pipelineResult", pipelineResult is CapturePipelineResult.Captured)
        val txn = ((pipelineResult as CapturePipelineResult.Captured).deduplicationResult as DeduplicationResult.Unique).transaction
        assertEquals("星巴克咖啡", txn.merchant)
        assertEquals(2850L, txn.originalAmountMinor)
        assertEquals(CurrencyCode.CNY, txn.originalCurrency)
        assertTrue(txn.isExpense)
        assertEquals(TransactionCategory.FOOD, txn.category)
        assertEquals("招商银行储蓄卡 ****1234", txn.account)
    }

    @Test
    fun parsesAlipaySplitAmountTokensFullWidthMinusAndIntegerAmounts() = runTest {
        val pipeline = CapturePipeline(
            primaryCurrency = CurrencyCode.CNY,
            currencyConverter = CurrencyConverter(emptyList()),
        )

        // Split "-28" + ".50" with 等待确认收货 and scrolled past top bar (no "账单详情" or "支付宝").
        val splitDecimalLines = listOf(
            "12:30",
            "1.2KB/s",
            "4G",
            "85%",
            "美团",
            "-28",
            ".50",
            "等待确认收货",
            "付款方式",
            "余额宝",
            "商品说明",
            "美团外卖订单",
            "账单分类",
            "餐饮美食",
            "创建时间",
            "2026-12-27 12:15:00",
        )
        val splitEvent = parser.parseOcrLines(splitDecimalLines, baseTime)
        assertNotNull(splitEvent)
        val splitCaptured = pipeline.process(splitEvent!!) as CapturePipelineResult.Captured
        val splitTxn = (splitCaptured.deduplicationResult as DeduplicationResult.Unique).transaction
        assertEquals("美团", splitTxn.merchant)
        assertEquals(2850L, splitTxn.originalAmountMinor)
        assertTrue(splitTxn.isExpense)
        assertEquals("余额宝", splitTxn.account)

        // Full-width minus + space + integer amount ("－ 50") with 花呗.
        val integerLines = listOf(
            "账单详情",
            "中国移动",
            "－ 50",
            "交易成功",
            "付款方式",
            "花呗",
            "商品说明",
            "话费充值",
            "创建时间",
            "2026-12-27 09:10:00",
        )
        val intEvent = parser.parseOcrLines(integerLines, baseTime)
        assertNotNull(intEvent)
        val intCaptured = pipeline.process(intEvent!!) as CapturePipelineResult.Captured
        val intTxn = (intCaptured.deduplicationResult as DeduplicationResult.Unique).transaction
        assertEquals("中国移动", intTxn.merchant)
        assertEquals(5000L, intTxn.originalAmountMinor)
        assertTrue(intTxn.isExpense)
        assertEquals("花呗", intTxn.account)

        // Split ["¥", "-", "18", ".90"] with structural labels only (no explicit receipt marker).
        val structuralOnlyLines = listOf(
            "瑞幸咖啡(科技园店)",
            "¥",
            "-",
            "18",
            ".90",
            "付款方式",
            "账户余额",
            "商品说明",
            "生椰拿铁",
            "创建时间",
            "2026-12-27 08:30:00",
            "订单号",
            "2026122722001488991234567891",
        )
        val structuralEvent = parser.parseOcrLines(structuralOnlyLines, baseTime)
        assertNotNull(structuralEvent)
        val structuralCaptured = pipeline.process(structuralEvent!!) as CapturePipelineResult.Captured
        val structuralTxn = (structuralCaptured.deduplicationResult as DeduplicationResult.Unique).transaction
        assertEquals("瑞幸咖啡(科技园店)", structuralTxn.merchant)
        assertEquals(1890L, structuralTxn.originalAmountMinor)
        assertTrue(structuralTxn.isExpense)
        assertEquals("支付宝余额", structuralTxn.account)
    }

    @Test
    fun parsesAlipayIncomeAndRefundDirectionsAccurately() = runTest {
        val pipeline = CapturePipeline(
            primaryCurrency = CurrencyCode.CNY,
            currencyConverter = CurrencyConverter(emptyList()),
        )

        val incomeLines = listOf(
            "9:41",
            "账单详情",
            "张小明",
            "+",
            "200",
            ".00",
            "交易成功",
            "收款方式",
            "账户余额",
            "账单分类",
            "转账红包",
            "创建时间",
            "2026-12-27 18:00:00",
        )
        val incomeEvent = parser.parseOcrLines(incomeLines, baseTime)
        assertNotNull(incomeEvent)
        assertTrue("Expected 收款 in ${incomeEvent?.rawText}", incomeEvent?.rawText?.contains("收款¥200.00") == true)
        val incomeCaptured = pipeline.process(incomeEvent!!) as CapturePipelineResult.Captured
        val incomeTxn = (incomeCaptured.deduplicationResult as DeduplicationResult.Unique).transaction
        assertEquals("张小明", incomeTxn.merchant)
        assertEquals(20000L, incomeTxn.originalAmountMinor)
        assertFalse("Income must have isExpense=false", incomeTxn.isExpense)
        assertEquals(TransactionCategory.INCOME, incomeTxn.category)
        assertEquals("支付宝余额", incomeTxn.account)

        val outgoingTransferLines = listOf(
            "账单详情",
            "李小红",
            "-120.00",
            "对方已收款",
            "付款方式",
            "余额宝",
            "对方账户",
            "138****5678",
            "创建时间",
            "2026-12-27 19:00:00",
        )
        val outgoingEvent = parser.parseOcrLines(outgoingTransferLines, baseTime)
        assertNotNull(outgoingEvent)
        val outgoingCaptured = pipeline.process(outgoingEvent!!) as CapturePipelineResult.Captured
        val outgoingTxn = (outgoingCaptured.deduplicationResult as DeduplicationResult.Unique).transaction
        assertEquals("李小红", outgoingTxn.merchant)
        assertEquals(12000L, outgoingTxn.originalAmountMinor)
        assertTrue("对方已收款 must be expense", outgoingTxn.isExpense)
    }

    @Test
    fun prefersAttachedPrimaryAmountLabelOverOrderTotalAndRejectsWordContinuation() {
        val attachedCny = parser.parseOcrLines(
            listOf(
                "支付成功",
                "商户：星巴克",
                "订单金额 ¥100.00",
                "实付¥80.00",
                "优惠 ¥20.00",
            ),
            baseTime,
        )
        assertNotNull(attachedCny)
        assertTrue("Expected ¥80.00 in ${attachedCny?.rawText}", attachedCny?.rawText?.contains("实付¥80.00") == true)
        assertFalse("Should not pick 订单金额 ¥100.00: ${attachedCny?.rawText}", attachedCny?.rawText?.contains("100.00") == true)

        val attachedSigned = parser.parseOcrLines(
            listOf(
                "支付成功",
                "商户：瑞幸咖啡",
                "订单金额 ¥32.00",
                "实付-19.90",
            ),
            baseTime,
        )
        assertNotNull(attachedSigned)
        assertTrue("Expected ¥19.90 in ${attachedSigned?.rawText}", attachedSigned?.rawText?.contains("实付¥19.90") == true)

        val attachedBare = parser.parseOcrLines(
            listOf(
                "支付成功",
                "商户：美团",
                "原价 50.00",
                "实付38.50",
            ),
            baseTime,
        )
        assertNotNull(attachedBare)
        assertTrue("Expected ¥38.50 in ${attachedBare?.rawText}", attachedBare?.rawText?.contains("实付¥38.50") == true)

        val attachedCurrencyCode = parser.parseOcrLines(
            listOf(
                "支付成功",
                "商户：拼多多平台商户",
                "订单金额 ¥100.00",
                "实付HK$ 80.00",
            ),
            baseTime,
        )
        assertNotNull(attachedCurrencyCode)
        assertTrue("Expected HK$ 80.00 in ${attachedCurrencyCode?.rawText}", attachedCurrencyCode?.rawText?.contains("HK$ 80.00") == true)

        val englishWordContinuation = parser.parseOcrLines(
            listOf(
                "Payment Successful",
                "Merchant Name: Pacific Coffee",
                "AmountDue: $10.00",
                "Paid Amount: $8.50",
            ),
            baseTime,
        )
        assertNotNull(englishWordContinuation)
        assertTrue("Expected $8.50 in ${englishWordContinuation?.rawText}", englishWordContinuation?.rawText?.contains("$8.50") == true)
        assertFalse("Must not match AmountDue as Amount: ${englishWordContinuation?.rawText}", englishWordContinuation?.rawText?.contains("10.00") == true)
    }

    @Test
    fun doesNotSkipAmountWhenMerchantContainsRateOrBalanceWalletName() {
        val emiratesBill = parser.parseOcrLines(
            listOf(
                "账单详情",
                "Emirates",
                "-1,280.00",
                "交易成功",
                "付款方式",
                "余额宝",
                "创建时间",
                "2026-12-27 10:00:00",
            ),
            baseTime,
        )
        assertNotNull(emiratesBill)
        assertTrue(emiratesBill?.rawText?.contains("商户：Emirates") == true)
        assertTrue(emiratesBill?.rawText?.contains("实付¥1,280.00") == true)

        val transitBill = parser.parseOcrLines(
            listOf(
                "账单详情",
                "上海公共交通卡",
                "-4.00",
                "交易成功",
                "付款方式",
                "花呗",
                "创建时间",
                "2026-12-27 08:15:00",
            ),
            baseTime,
        )
        assertNotNull(transitBill)
        assertTrue(transitBill?.rawText?.contains("商户：上海公共交通卡") == true)
    }

    @Test
    fun filtersSeparateBalanceRowsAndSkipsMetadataValuesInHeaderMerchantSearch() = runTest {
        val pipeline = CapturePipeline(
            primaryCurrency = CurrencyCode.CNY,
            currencyConverter = CurrencyConverter(emptyList()),
        )

        val balanceReceipt = parser.parseOcrLines(
            listOf("账单详情", "星巴克", "-28.50", "交易成功", "账户余额", "100.00元"),
            baseTime,
        )
        assertNotNull(balanceReceipt)
        val balanceCaptured = pipeline.process(balanceReceipt!!) as CapturePipelineResult.Captured
        val balanceTxn = (balanceCaptured.deduplicationResult as DeduplicationResult.Unique).transaction
        assertEquals(2850L, balanceTxn.originalAmountMinor)
        assertEquals("星巴克", balanceTxn.merchant)

        val walletProductPaymentReceipt = parser.parseOcrLines(
            listOf("账单详情", "星巴克", "付款方式", "余额宝", "¥28.50"),
            baseTime,
        )
        assertNotNull(walletProductPaymentReceipt)
        assertTrue(walletProductPaymentReceipt?.rawText?.contains("¥28.50") == true)

        val metadataBeforeAmount = parser.parseOcrLines(
            listOf("支付宝", "商品说明", "盒马鲜生", "付款方式", "信用购", "实付", "68.90元"),
            baseTime,
        )
        assertNotNull(metadataBeforeAmount)
        assertTrue(
            "Expected 商户：盒马鲜生 in ${metadataBeforeAmount?.rawText}",
            metadataBeforeAmount?.rawText?.contains("商户：盒马鲜生") == true,
        )
        val metadataCaptured = pipeline.process(metadataBeforeAmount!!) as CapturePipelineResult.Captured
        val metadataTxn = (metadataCaptured.deduplicationResult as DeduplicationResult.Unique).transaction
        assertEquals("盒马鲜生", metadataTxn.merchant)
        assertEquals(TransactionCategory.DAILY, metadataTxn.category)

        val inlineProductBeforeAmount = parser.parseOcrLines(
            listOf("支付宝", "商品说明：盒马鲜生", "付款方式：信用购", "实付", "68.90元"),
            baseTime,
        )
        assertNotNull(inlineProductBeforeAmount)
        assertTrue(
            "Expected 商户：盒马鲜生 in ${inlineProductBeforeAmount?.rawText}",
            inlineProductBeforeAmount?.rawText?.contains("商户：盒马鲜生") == true,
        )
        val inlineCaptured = pipeline.process(inlineProductBeforeAmount!!) as CapturePipelineResult.Captured
        val inlineTxn = (inlineCaptured.deduplicationResult as DeduplicationResult.Unique).transaction
        assertEquals("盒马鲜生", inlineTxn.merchant)
        assertEquals(TransactionCategory.DAILY, inlineTxn.category)

        val originalPriceBeforeAmount = parser.parseOcrLines(
            listOf("支付成功", "原价 ¥100.00", "实付¥80.00", "商品说明", "盒马鲜生"),
            baseTime,
        )
        assertNotNull(originalPriceBeforeAmount)
        val originalPriceCaptured = pipeline.process(originalPriceBeforeAmount!!) as CapturePipelineResult.Captured
        val originalPriceTxn = (originalPriceCaptured.deduplicationResult as DeduplicationResult.Unique).transaction
        assertEquals("盒马鲜生", originalPriceTxn.merchant)
        assertEquals(8000L, originalPriceTxn.originalAmountMinor)
        assertEquals(TransactionCategory.DAILY, originalPriceTxn.category)

        val alipayWithWeChatMerchant = parser.parseOcrLines(
            listOf("支付宝", "商户：微信读书", "实付¥30.00"),
            baseTime,
        )
        assertNotNull(alipayWithWeChatMerchant)
        assertTrue(
            "Expected Alipay prefix in ${alipayWithWeChatMerchant?.rawText}",
            alipayWithWeChatMerchant?.rawText?.startsWith("支付宝：") == true,
        )
        val alipayWeChatCaptured = pipeline.process(alipayWithWeChatMerchant!!) as CapturePipelineResult.Captured
        val alipayWeChatTxn = (alipayWeChatCaptured.deduplicationResult as DeduplicationResult.Unique).transaction
        assertEquals("支付宝", alipayWeChatTxn.account)
        assertEquals("微信读书", alipayWeChatTxn.merchant)
        assertEquals(3000L, alipayWeChatTxn.originalAmountMinor)

        val wechatWithAlipayMerchant = parser.parseOcrLines(
            listOf("微信支付", "商户：上海支付宝信息技术有限公司", "实付¥30.00"),
            baseTime,
        )
        assertNotNull(wechatWithAlipayMerchant)
        assertTrue(
            "Expected WeChat prefix in ${wechatWithAlipayMerchant?.rawText}",
            wechatWithAlipayMerchant?.rawText?.startsWith("微信支付：") == true,
        )
        val wechatAlipayCaptured = pipeline.process(wechatWithAlipayMerchant!!) as CapturePipelineResult.Captured
        val wechatAlipayTxn = (wechatAlipayCaptured.deduplicationResult as DeduplicationResult.Unique).transaction
        assertEquals("微信支付", wechatAlipayTxn.account)
        assertEquals("上海支付宝信息技术有限公司", wechatAlipayTxn.merchant)
        assertEquals(3000L, wechatAlipayTxn.originalAmountMinor)
    }

    @Test
    fun preservesDiscountAnnotatedPrimaryAmountAndScopesRefundAmountToRefundReceipts() = runTest {
        val pipeline = CapturePipeline(
            primaryCurrency = CurrencyCode.CNY,
            currencyConverter = CurrencyConverter(emptyList()),
        )

        val discountedLine = parser.parseOcrLines(
            listOf("支付成功", "商户：星巴克", "订单金额 ¥100.00", "实付¥80.00 (已优惠20.00元)"),
            baseTime,
        )
        assertNotNull(discountedLine)
        val discountedCaptured = pipeline.process(discountedLine!!) as CapturePipelineResult.Captured
        val discountedTxn = (discountedCaptured.deduplicationResult as DeduplicationResult.Unique).transaction
        assertEquals(8000L, discountedTxn.originalAmountMinor)
        assertTrue(discountedTxn.isExpense)

        val paymentWithRefundRow = parser.parseOcrLines(
            listOf("支付宝", "商户：星巴克", "-¥100.00", "交易成功", "退款金额", "20.00元", "付款方式", "花呗"),
            baseTime,
        )
        assertNotNull(paymentWithRefundRow)
        val paymentCaptured = pipeline.process(paymentWithRefundRow!!) as CapturePipelineResult.Captured
        val paymentTxn = (paymentCaptured.deduplicationResult as DeduplicationResult.Unique).transaction
        assertEquals(10000L, paymentTxn.originalAmountMinor)
        assertTrue(paymentTxn.isExpense)

        val refundReceipt = parser.parseOcrLines(
            listOf("支付宝", "商户：星巴克", "已退款", "订单金额 ¥100.00", "退款金额", "20.00元", "付款方式", "花呗"),
            baseTime,
        )
        assertNotNull(refundReceipt)
        val refundCaptured = pipeline.process(refundReceipt!!) as CapturePipelineResult.Captured
        val refundTxn = (refundCaptured.deduplicationResult as DeduplicationResult.Unique).transaction
        assertEquals(2000L, refundTxn.originalAmountMinor)
        assertFalse(refundTxn.isExpense)

        val unsignedPaidWithRefund = parser.parseOcrLines(
            listOf("支付宝", "商户：星巴克", "实付¥100.00", "已退款", "退款金额", "20.00元"),
            baseTime,
        )
        assertNotNull(unsignedPaidWithRefund)
        val unsignedRefundCaptured = pipeline.process(unsignedPaidWithRefund!!) as CapturePipelineResult.Captured
        val unsignedRefundTxn = (unsignedRefundCaptured.deduplicationResult as DeduplicationResult.Unique).transaction
        assertEquals(2000L, unsignedRefundTxn.originalAmountMinor)
        assertFalse(unsignedRefundTxn.isExpense)
    }

    @Test
    fun reportsSpecificRejectionReasonsForEmptyChatUnsupportedMissingAmountAndMissingMerchant() {
        assertEquals(
            ScreenshotParseResult.Rejected(ScreenshotRejectReason.NO_OCR_TEXT),
            parser.parseOcrLinesDetailed(listOf("  ", ""), baseTime),
        )

        assertEquals(
            ScreenshotParseResult.Rejected(ScreenshotRejectReason.CHAT_SCREEN_DETECTED),
            parser.parseOcrLinesDetailed(
                listOf("张三", "刚刚支付成功¥42.50", "按住 说话", "发消息"),
                baseTime,
            ),
        )

        assertEquals(
            ScreenshotParseResult.Rejected(ScreenshotRejectReason.UNSUPPORTED_PAGE_STYLE),
            parser.parseOcrLinesDetailed(
                listOf("Wi-Fi", "Bluetooth", "Display & Brightness", "Battery 85%"),
                baseTime,
            ),
        )

        assertEquals(
            ScreenshotParseResult.Rejected(ScreenshotRejectReason.UNSUPPORTED_PAGE_STYLE),
            parser.parseOcrLinesDetailed(
                listOf("今日天气晴", "气温 24℃", "微风"),
                baseTime,
            ),
        )

        assertEquals(
            ScreenshotParseResult.Rejected(ScreenshotRejectReason.UNSUPPORTED_PAGE_STYLE),
            parser.parseOcrLinesDetailed(
                listOf("商品说明", "盒马鲜生", "付款方式", "花呗", "实付¥68.90", "确认付款"),
                baseTime,
            ),
        )

        assertEquals(
            ScreenshotParseResult.Rejected(ScreenshotRejectReason.UNSUPPORTED_PAGE_STYLE),
            parser.parseOcrLinesDetailed(
                listOf("商品说明", "盒马鲜生", "付款方式", "花呗", "实付¥68.90"),
                baseTime,
            ),
        )

        assertEquals(
            ScreenshotParseResult.Rejected(ScreenshotRejectReason.UNSUPPORTED_PAGE_STYLE),
            parser.parseOcrLinesDetailed(
                listOf("支付宝", "商品说明", "盒马鲜生", "付款方式", "花呗", "订单号", "202612270001", "实付¥68.90", "确认付款"),
                baseTime,
            ),
        )

        assertEquals(
            ScreenshotParseResult.Rejected(ScreenshotRejectReason.UNSUPPORTED_PAGE_STYLE),
            parser.parseOcrLinesDetailed(
                listOf("商品说明", "盒马鲜生", "付款方式", "花呗", "当前状态", "交易关闭", "订单金额 ¥68.90"),
                baseTime,
            ),
        )

        assertEquals(
            ScreenshotParseResult.Rejected(ScreenshotRejectReason.UNSUPPORTED_PAGE_STYLE),
            parser.parseOcrLinesDetailed(
                listOf("支付宝", "当前状态：支付失败", "商户：星巴克", "实付¥30.00"),
                baseTime,
            ),
        )

        assertEquals(
            ScreenshotParseResult.Rejected(ScreenshotRejectReason.MISSING_AMOUNT),
            parser.parseOcrLinesDetailed(
                listOf("账单详情", "星巴克咖啡", "交易成功", "付款方式", "花呗"),
                baseTime,
            ),
        )

        assertEquals(
            ScreenshotParseResult.Rejected(ScreenshotRejectReason.MISSING_MERCHANT),
            parser.parseOcrLinesDetailed(
                listOf(
                    "9:41",
                    "中国联通",
                    "5G",
                    "100%",
                    "账单详情",
                    "-28.50",
                    "交易成功",
                    "付款方式",
                    "花呗",
                    "账单分类",
                    "餐饮美食",
                    "商户订单号",
                    "T200P1234567890123456",
                    "对此订单有疑问",
                ),
                baseTime,
            ),
        )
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

    @Test
    fun parsesWeChatPayHkCompletionScreenWithLocalPriceWePointsAndStackedNetSpeed() {
        val lines = listOf(
            "22:58",
            "VPN",
            "1.80",
            "KB/s",
            "5G",
            "5",
            "Payment successful",
            "美团",
            "HK$ 13.50",
            "Local Price",
            "¥ 11.40",
            "Exchange Rate",
            "1CNY=1.18420HKD",
            "Pay to earn WePoints",
            "You have 13750 WePoints left",
            "View",
            "Back to vendor",
        )

        val event = parser.parseOcrLines(lines, baseTime)
        assertNotNull(event)
        assertTrue("Expected WeChat channel prefix in ${event?.rawText}", event?.rawText?.startsWith("微信支付：支付成功") == true)
        assertTrue("Expected merchant 美团 in ${event?.rawText}", event?.rawText?.contains("商户：美团") == true)
        assertTrue("Expected HK$ 13.50 in ${event?.rawText}", event?.rawText?.contains("实付HK$ 13.50") == true)
        assertFalse("Must not pick Local Price ¥ 11.40: ${event?.rawText}", event?.rawText?.contains("11.40") == true)
        assertFalse("Must not pick status bar KB/s as merchant: ${event?.rawText}", event?.rawText?.contains("KB/s") == true)

        // Even if OCR misreads "Payment successful", cross-border Exchange Rate + Local Price + WePoints still matches.
        val typoTitleLines = lines.map { if (it == "Payment successful") "Payment successfu1" else it }
        val fallbackEvent = parser.parseOcrLines(typoTitleLines, baseTime + 1_000L)
        assertNotNull(fallbackEvent)
        assertTrue(fallbackEvent?.rawText?.startsWith("微信支付：支付成功") == true)
        assertTrue(fallbackEvent?.rawText?.contains("商户：美团") == true)
        assertTrue(fallbackEvent?.rawText?.contains("实付HK$ 13.50") == true)
    }
}
