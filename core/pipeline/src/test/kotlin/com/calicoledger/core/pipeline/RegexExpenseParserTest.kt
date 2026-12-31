package com.calicoledger.core.pipeline

import com.calicoledger.core.model.CaptureSource
import com.calicoledger.core.model.CurrencyCode
import com.calicoledger.core.model.ParserSource
import com.calicoledger.core.model.TransactionCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RegexExpenseParserTest {

    private val sanitizer = PiiSanitizer()
    private val parser = RegexExpenseParser()

    private fun sanitizeAndParse(raw: String, source: CaptureSource) =
        parser.parse(sanitizer.sanitize(raw).text, source)

    @Test
    fun parsesWeChatPaymentAndIncomeNotifications() {
        val expense = sanitizeAndParse(
            raw = "微信支付：您已向星巴克付款¥42.50，订单号：420000192837465501",
            source = CaptureSource.WECHAT_NOTIFICATION,
        )
        assertNotNull(expense)
        assertEquals(4250L, expense!!.originalAmountMinor)
        assertEquals(CurrencyCode.CNY, expense.originalCurrency)
        assertEquals("星巴克", expense.merchant)
        assertEquals(TransactionCategory.FOOD, expense.category)
        assertTrue(expense.isExpense)
        assertEquals(ParserSource.REGEX_FALLBACK, expense.parserSource)

        val income = sanitizeAndParse(
            raw = "微信支付收款100.00元，来自张三的转账",
            source = CaptureSource.WECHAT_NOTIFICATION,
        )
        assertNotNull(income)
        assertEquals(10000L, income!!.originalAmountMinor)
        assertFalse(income.isExpense)
        assertEquals(TransactionCategory.INCOME, income.category)
    }

    @Test
    fun parsesAlipayExpenseAndRefund() {
        val expense = sanitizeAndParse(
            raw = "支付宝：在盒马鲜生消费68.90元，付款方式：花呗",
            source = CaptureSource.ALIPAY_NOTIFICATION,
        )
        assertNotNull(expense)
        assertEquals(6890L, expense!!.originalAmountMinor)
        assertEquals("盒马鲜生", expense.merchant)
        assertEquals("花呗", expense.account)
        assertEquals(TransactionCategory.DAILY, expense.category)
        assertTrue(expense.isExpense)

        val refund = sanitizeAndParse(
            raw = "支付宝：退款¥35.00已到账至支付宝余额，商户：淘宝",
            source = CaptureSource.ALIPAY_NOTIFICATION,
        )
        assertNotNull(refund)
        assertEquals(3500L, refund!!.originalAmountMinor)
        assertFalse(refund.isExpense)

        val bareDecimal = sanitizeAndParse(
            raw = "你有一笔支出18.50",
            source = CaptureSource.ALIPAY_NOTIFICATION,
        )
        assertNotNull(bareDecimal)
        assertEquals(1850L, bareDecimal!!.originalAmountMinor)
        assertEquals(CurrencyCode.CNY, bareDecimal.originalCurrency)
        assertTrue(bareDecimal.isExpense)
    }

    @Test
    fun parsesCmbSmsAndForeignCurrencySamples() {
        val cmb = sanitizeAndParse(
            raw = "【招商银行】尊敬的张三先生，您尾号8842信用卡12月26日消费42.50元，商户：星巴克，余额12,345.67元。",
            source = CaptureSource.BANK_SMS,
        )
        assertNotNull(cmb)
        assertEquals(4250L, cmb!!.originalAmountMinor)
        assertEquals(CurrencyCode.CNY, cmb.originalCurrency)
        assertEquals("招商银行信用卡 ****8842", cmb.account)
        assertEquals("星巴克", cmb.merchant)
        assertEquals(TransactionCategory.FOOD, cmb.category)

        val hsbc = sanitizeAndParse(
            raw = "【汇丰银行】尾号3319信用卡消费HK$ 68.00，商户：Pacific Coffee，可用额度HK$ 18,500.00。",
            source = CaptureSource.BANK_SMS,
        )
        assertNotNull(hsbc)
        assertEquals(6800L, hsbc!!.originalAmountMinor)
        assertEquals(CurrencyCode.HKD, hsbc.originalCurrency)
        assertEquals("汇丰银行信用卡 ****3319", hsbc.account)
        assertEquals("Pacific Coffee", hsbc.merchant)

        val usdSub = sanitizeAndParse(
            raw = "Your card ending in 9901 was charged $12.99 at Netflix on 2026-12-26. Balance: $9,800.00",
            source = CaptureSource.EMAIL_BILL,
        )
        assertNotNull(usdSub)
        assertEquals(1299L, usdSub!!.originalAmountMinor)
        assertEquals(CurrencyCode.USD, usdSub.originalCurrency)
        assertEquals("Netflix", usdSub.merchant)
        assertEquals(TransactionCategory.ENTERTAINMENT, usdSub.category)

        val jpy = sanitizeAndParse(
            raw = "【中国银行】您尾号5566信用卡消费JP¥ 1,280，商户：Lawson，余额1,000.00元",
            source = CaptureSource.BANK_SMS,
        )
        assertNotNull(jpy)
        assertEquals(1280L, jpy!!.originalAmountMinor)
        assertEquals(CurrencyCode.JPY, jpy.originalCurrency)

        val eur = sanitizeAndParse(
            raw = "您已支付€9.90，商户：Spotify",
            source = CaptureSource.EMAIL_BILL,
        )
        assertNotNull(eur)
        assertEquals(990L, eur!!.originalAmountMinor)
        assertEquals(CurrencyCode.EUR, eur.originalCurrency)
    }

    @Test
    fun preservesParenthesizedBranchNamesAndRejectsSanitizedFieldLabelsAsMerchants() {
        val wechatBranch = sanitizeAndParse(
            raw = "微信支付：已向星巴克咖啡(静安寺店)付款¥42.50，订单号：420000192837465501",
            source = CaptureSource.WECHAT_NOTIFICATION,
        )
        assertNotNull(wechatBranch)
        assertEquals("星巴克咖啡(静安寺店)", wechatBranch?.merchant)
        assertEquals(4250L, wechatBranch?.originalAmountMinor)
        assertEquals(TransactionCategory.FOOD, wechatBranch?.category)

        val hkBranch = sanitizeAndParse(
            raw = "尊敬的张三先生，您尾号3319信用卡消费HK$ 128.00，商户：翠华茶餐厅(中环店)，可用额度HK$ 18,500.00。",
            source = CaptureSource.BANK_SMS,
        )
        assertNotNull(hkBranch)
        assertEquals("翠华茶餐厅(中环店)", hkBranch?.merchant)
        assertEquals(12800L, hkBranch?.originalAmountMinor)
        assertEquals(CurrencyCode.HKD, hkBranch?.originalCurrency)

        val fullWidthBranch = sanitizeAndParse(
            raw = "支付宝：在翠华茶餐厅（中环店）消费HK$ 88.00，订单号：2026122600001234",
            source = CaptureSource.ALIPAY_NOTIFICATION,
        )
        assertNotNull(fullWidthBranch)
        assertEquals("翠华茶餐厅（中环店）", fullWidthBranch?.merchant)

        val fallbackNoLabelLeak = sanitizeAndParse(
            raw = "【招商银行】您尾号8842信用卡消费19.90元，订单号：420000192837465501，余额9,876.54元。",
            source = CaptureSource.BANK_SMS,
        )
        assertNotNull(fallbackNoLabelLeak)
        assertEquals("银行卡消费", fallbackNoLabelLeak?.merchant)
    }

    @Test
    fun parsesBochkTraditionalChineseAndMainlandPrefixCurrencySms() {
        val bochk = sanitizeAndParse(
            raw = "【中銀香港】中銀香港：12月26日賬戶 012⋯981自動轉賬港元 6.63至 Wechat P** H* L****** (WeChat Pay...)。",
            source = CaptureSource.BANK_SMS,
        )
        assertNotNull(bochk)
        assertEquals(663L, bochk?.originalAmountMinor)
        assertEquals(CurrencyCode.HKD, bochk?.originalCurrency)
        assertTrue(bochk?.isExpense == true)
        assertTrue("Expected 中银香港 in ${bochk?.account}", bochk?.account?.contains("中银香港") == true)
        assertTrue("Expected ****981 in ${bochk?.account}", bochk?.account?.contains("****981") == true)
        assertEquals("WeChat Pay", bochk?.merchant)

        val cmbTd = sanitizeAndParse(
            raw = "【招商银行】您尾号8842卡12月26日网上交易人民币29.90，商户：瑞幸咖啡。回复TD退订",
            source = CaptureSource.BANK_SMS,
        )
        assertNotNull(cmbTd)
        assertEquals(2990L, cmbTd?.originalAmountMinor)
        assertEquals(CurrencyCode.CNY, cmbTd?.originalCurrency)
        assertTrue(cmbTd?.isExpense == true)
        assertEquals("瑞幸咖啡", cmbTd?.merchant)
        assertEquals("招商银行 ****8842", cmbTd?.account)
    }

    @Test
    fun parsesScreenshotOcrAlipayAccountsAndBankCardTails() {
        val bankCard = sanitizeAndParse(
            raw = "截图识别账单：支付宝：付款成功，商户：星巴克咖啡，实付¥28.50，付款方式：招商银行储蓄卡(1234)",
            source = CaptureSource.SCREENSHOT_OCR,
        )
        assertNotNull(bankCard)
        assertEquals(2850L, bankCard?.originalAmountMinor)
        assertEquals("星巴克咖啡", bankCard?.merchant)
        assertEquals("招商银行储蓄卡 ****1234", bankCard?.account)
        assertTrue(bankCard?.isExpense == true)

        val fallbackAlipayAccount = sanitizeAndParse(
            raw = "截图识别账单：支付宝：付款成功，商户：美团，实付¥50",
            source = CaptureSource.SCREENSHOT_OCR,
        )
        assertNotNull(fallbackAlipayAccount)
        assertEquals(5000L, fallbackAlipayAccount?.originalAmountMinor)
        assertEquals("美团", fallbackAlipayAccount?.merchant)
        assertEquals("支付宝", fallbackAlipayAccount?.account)
        assertTrue(fallbackAlipayAccount?.isExpense == true)

        val wechatWithAlipayMerchant = sanitizeAndParse(
            raw = "截图识别账单：微信支付：支付成功，商户：上海支付宝信息技术有限公司，实付¥30.00",
            source = CaptureSource.SCREENSHOT_OCR,
        )
        assertNotNull(wechatWithAlipayMerchant)
        assertEquals("微信支付", wechatWithAlipayMerchant?.account)
        assertEquals("上海支付宝信息技术有限公司", wechatWithAlipayMerchant?.merchant)

        val bankWithAlipayMerchant = sanitizeAndParse(
            raw = "截图识别账单：银行：交易成功，商户：Alipay HK Services，实付HK$ 20.00",
            source = CaptureSource.SCREENSHOT_OCR,
        )
        assertNotNull(bankWithAlipayMerchant)
        assertEquals("未知账户", bankWithAlipayMerchant?.account)

        val rawAlipayPrefix = sanitizeAndParse(
            raw = "支付宝：付款成功，商户：微信读书，实付¥30.00",
            source = CaptureSource.SCREENSHOT_OCR,
        )
        assertNotNull(rawAlipayPrefix)
        assertEquals("支付宝", rawAlipayPrefix?.account)
    }

    @Test
    fun rejectsNonTransactionMessages() {
        val noiseSamples = listOf(
            "【招商银行】您的验证码为824193，5分钟内有效。",
            "恭喜获得满100减20优惠券，立即领取！",
            "您的账户于异地登录成功，如非本人操作请修改密码。",
            "今晚一起去吃火锅吗？大概150元一个人。",
            "您的储蓄卡当前余额12,345.67元。",
            "WeChat Pay：Payment failed: HK$ 13.50",
            "支付宝：乘车码代扣失败，本次车费3.00元",
            "   ",
        )
        noiseSamples.forEach { sample ->
            assertNull("Expected null for non-transaction message: $sample", sanitizeAndParse(sample, CaptureSource.BANK_SMS))
        }
    }

    @Test
    fun infersDedicatedIncomeCategoriesForSalaryBonusAndInvestment() {
        val salary = sanitizeAndParse(
            raw = "【招商银行】您尾号8842储蓄卡12月26日入账15,000.00元，摘要：代发工资。",
            source = CaptureSource.BANK_SMS,
        )
        assertNotNull(salary)
        assertFalse(salary!!.isExpense)
        assertEquals(TransactionCategory.SALARY, salary.category)

        val bonus = sanitizeAndParse(
            raw = "【招商银行】您尾号8842储蓄卡入账20,000.00元，摘要：年终奖金发放。",
            source = CaptureSource.BANK_SMS,
        )
        assertNotNull(bonus)
        assertFalse(bonus!!.isExpense)
        assertEquals(TransactionCategory.BONUS, bonus.category)

        val dividend = sanitizeAndParse(
            raw = "【汇丰银行】您的账户入账HK$ 1,250.00，摘要：股票股息分红。",
            source = CaptureSource.BANK_SMS,
        )
        assertNotNull(dividend)
        assertFalse(dividend!!.isExpense)
        assertEquals(TransactionCategory.INVESTMENT, dividend.category)
    }

    @Test
    fun parsesAlipayTransitAutoDeductionAndFareAsTransport() {
        val autoDeduct = sanitizeAndParse(
            raw = "深圳通乘车码：出站自动代扣3.00元",
            source = CaptureSource.ALIPAY_NOTIFICATION,
        )
        assertNotNull(autoDeduct)
        assertEquals(300L, autoDeduct?.originalAmountMinor)
        assertEquals(CurrencyCode.CNY, autoDeduct?.originalCurrency)
        assertEquals(TransactionCategory.TRANSPORT, autoDeduct?.category)
        assertTrue(autoDeduct?.isExpense == true)

        val fare = sanitizeAndParse(
            raw = "乘车码：本次行程车费2.00元",
            source = CaptureSource.ALIPAY_NOTIFICATION,
        )
        assertNotNull(fare)
        assertEquals(200L, fare?.originalAmountMinor)
        assertEquals(CurrencyCode.CNY, fare?.originalCurrency)
        assertEquals(TransactionCategory.TRANSPORT, fare?.category)
        assertTrue(fare?.isExpense == true)
    }
}
