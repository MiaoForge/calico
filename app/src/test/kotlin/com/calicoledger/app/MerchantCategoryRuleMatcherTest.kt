package com.calicoledger.app

import com.calicoledger.app.data.MerchantCategoryRuleMatcher
import com.calicoledger.core.model.TransactionCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MerchantCategoryRuleMatcherTest {

    @Test
    fun normalizesCaseAndWhitespaceForExactMatching() {
        var rules = emptyMap<String, TransactionCategory>()
        rules = MerchantCategoryRuleMatcher.remember(rules, "  Starbucks Coffee ", TransactionCategory.FOOD)

        assertEquals(TransactionCategory.FOOD, MerchantCategoryRuleMatcher.match("starbucks coffee", rules))
        assertEquals(TransactionCategory.FOOD, MerchantCategoryRuleMatcher.match("STARBUCKS COFFEE", rules))
        assertNull(MerchantCategoryRuleMatcher.match("Starbucks", rules))
    }

    @Test
    fun skipsBlankAndGenericGatewayMerchants() {
        assertNull(MerchantCategoryRuleMatcher.normalizeKey(""))
        assertNull(MerchantCategoryRuleMatcher.normalizeKey("   "))
        assertNull(MerchantCategoryRuleMatcher.normalizeKey("WeChat Pay"))
        assertNull(MerchantCategoryRuleMatcher.normalizeKey("财付通"))
        assertNull(MerchantCategoryRuleMatcher.normalizeKey("支付宝"))
        assertNull(MerchantCategoryRuleMatcher.normalizeKey("银行卡消费"))

        val updated = MerchantCategoryRuleMatcher.remember(
            rules = emptyMap(),
            merchant = "WeChat Pay",
            category = TransactionCategory.SHOPPING,
        )
        assertTrue(updated.isEmpty())
    }

    @Test
    fun capsRuleCountAndEvictsOldestEntry() {
        var rules = emptyMap<String, TransactionCategory>()
        for (i in 1..505) {
            rules = MerchantCategoryRuleMatcher.remember(rules, "商户$i", TransactionCategory.DAILY)
        }
        assertEquals(MerchantCategoryRuleMatcher.MAX_RULES, rules.size)
        assertNull(MerchantCategoryRuleMatcher.match("商户1", rules))
        assertNull(MerchantCategoryRuleMatcher.match("商户5", rules))
        assertEquals(TransactionCategory.DAILY, MerchantCategoryRuleMatcher.match("商户6", rules))
        assertEquals(TransactionCategory.DAILY, MerchantCategoryRuleMatcher.match("商户505", rules))
    }
}
