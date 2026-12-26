package com.calicoledger.core.pipeline

import com.calicoledger.core.model.RedactionRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PiiSanitizerTest {

    private val sanitizer = PiiSanitizer()

    @Test
    fun masksFullSpacedHyphenatedAndTailCardNumbersToLastFour() {
        val sample = "卡号6222 0210 0112 3456 789 消费42.50元，另一张卡4532-1234-5678-8842，尾号9901卡确认。"
        val result = sanitizer.sanitize(sample)

        assertFalse(result.text.contains("6222"))
        assertFalse(result.text.contains("4532"))
        assertTrue(result.text.contains("****6789"))
        assertTrue(result.text.contains("****8842"))
        assertTrue(result.text.contains("尾号****9901"))
        assertTrue(result.text.contains("42.50元"))
        assertTrue(RedactionRule.CARD_NUMBER in result.appliedRules)
    }

    @Test
    fun stripsShortLabeledAccountNumbersKeepingLastFour() {
        val result = sanitizer.sanitize("账号：12345678 支付100.00元")
        assertFalse(result.text.contains("1234"))
        assertTrue(result.text.contains("****5678"))
        assertTrue(RedactionRule.ACCOUNT_NUMBER in result.appliedRules)
    }

    @Test
    fun stripsMainlandAndHongKongPhoneNumbersIrreversibly() {
        val sample = "联系+86 138-1234-5678或13900001111，香港电话+852 9123 4567，联系电话：61234567，消费25.00元"
        val result = sanitizer.sanitize(sample)

        assertFalse(result.text.contains("138"))
        assertFalse(result.text.contains("5678"))
        assertFalse(result.text.contains("13900001111"))
        assertFalse(result.text.contains("9123"))
        assertFalse(result.text.contains("61234567"))
        assertTrue(result.text.contains("25.00元"))
        assertTrue(RedactionRule.PHONE_NUMBER in result.appliedRules)
    }

    @Test
    fun stripsIdCardAndOrderSerialNumbersWithoutLeavingLastFour() {
        val sample = "身份证号11010119900307123X，订单号：420000192837465501，流水号:TXN20261226ABCD9988，消费88.00元"
        val result = sanitizer.sanitize(sample)

        assertFalse(result.text.contains("11010119900307123X"))
        assertFalse(result.text.contains("123X"))
        assertFalse(result.text.contains("5501"))
        assertFalse(result.text.contains("9988"))
        assertTrue(result.text.contains("88.00元"))
        assertTrue(RedactionRule.ID_CARD in result.appliedRules)
        assertTrue(RedactionRule.ORDER_SERIAL in result.appliedRules)
    }

    @Test
    fun stripsPersonalNamesWhilePreservingGenericSalutations() {
        val personal = sanitizer.sanitize("尊敬的张三先生，户名：李四，付款人：王五，消费32.00元")
        assertFalse(personal.text.contains("张三"))
        assertFalse(personal.text.contains("李四"))
        assertFalse(personal.text.contains("王五"))
        assertTrue(personal.text.contains("32.00元"))
        assertTrue(RedactionRule.PERSON_NAME in personal.appliedRules)

        val generic = sanitizer.sanitize("尊敬的客户您好，您消费15.00元")
        assertTrue(generic.text.contains("客户"))
        assertFalse(RedactionRule.PERSON_NAME in generic.appliedRules)
    }

    @Test
    fun stripsAllBalanceAndLimitNumbersWithZeroLeakage() {
        val samples = listOf(
            "【招商银行】您尾号8842卡消费42.50元，余额12,345.67元。",
            "【工商银行】尾号1234储蓄卡支出100.00元，活期余额为¥3,210.00。",
            "【汇丰银行】尾号3319信用卡消费HK$ 68.00，可用额度HK$ 18,500.00。",
            "HSBC card ending in 3319 charged USD 12.99. Available Balance: USD 9,876.54.",
        )

        val forbiddenBalanceValues = listOf("12,345.67", "3,210.00", "18,500.00", "9,876.54")
        val keptAmounts = listOf("42.50", "100.00", "68.00", "12.99")

        samples.forEachIndexed { index, text ->
            val sanitized = sanitizer.sanitize(text)
            assertFalse("Balance leaked in: ${sanitized.text}", sanitized.text.contains(forbiddenBalanceValues[index]))
            assertTrue("Transaction amount missing in: ${sanitized.text}", sanitized.text.contains(keptAmounts[index]))
            assertTrue(RedactionRule.BALANCE_AMOUNT in sanitized.appliedRules)
        }
    }

    @Test
    fun returnsCleanTextUnchangedWithZeroRedactions() {
        val result = sanitizer.sanitize("微信支付：向星巴克付款¥38.00")
        assertEquals("微信支付：向星巴克付款¥38.00", result.text)
        assertEquals(0, result.redactionCount)
        assertTrue(result.appliedRules.isEmpty())
    }

    @Test
    fun masksHongKongEllipsisAccountAndTraditionalChineseBalances() {
        val bochk = sanitizer.sanitize(
            "【中銀香港】中銀香港：12月26日賬戶 012⋯981自動轉賬港元 6.63至 Wechat P** H* L****** (WeChat Pay...)，賬戶餘額港幣 12,345.67。",
        )
        assertFalse("Leading digits leaked: ${bochk.text}", bochk.text.contains("012"))
        assertTrue("Expected masked tail: ${bochk.text}", bochk.text.contains("****981"))
        assertFalse("Balance leaked: ${bochk.text}", bochk.text.contains("12,345.67"))
        assertTrue(bochk.text.contains("6.63"))
        assertTrue(RedactionRule.ACCOUNT_NUMBER in bochk.appliedRules)
        assertTrue(RedactionRule.BALANCE_AMOUNT in bochk.appliedRules)

        val tradTail = sanitizer.sanitize("尾號8842消費港幣 28.00")
        assertTrue(tradTail.text.contains("尾號****8842"))
    }
}
