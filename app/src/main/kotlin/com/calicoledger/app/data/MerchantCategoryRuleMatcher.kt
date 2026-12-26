package com.calicoledger.app.data

import com.calicoledger.core.model.TransactionCategory
import com.calicoledger.core.pipeline.DeduplicationEngine

/**
 * Local in-memory matcher for user-learned merchant -> category rules.
 * Skips blank and generic gateway merchant names (e.g. "WeChat Pay", "财付通").
 */
object MerchantCategoryRuleMatcher {
    const val MAX_RULES: Int = 500

    fun normalizeKey(merchant: String): String? {
        val trimmed = merchant.trim()
        if (trimmed.isEmpty() || DeduplicationEngine.isGenericMerchant(trimmed)) {
            return null
        }
        return trimmed.lowercase()
    }

    fun match(
        merchant: String,
        rules: Map<String, TransactionCategory>,
    ): TransactionCategory? {
        val key = normalizeKey(merchant) ?: return null
        return rules[key]
    }

    fun remember(
        rules: Map<String, TransactionCategory>,
        merchant: String,
        category: TransactionCategory,
        maxRules: Int = MAX_RULES,
    ): Map<String, TransactionCategory> {
        val key = normalizeKey(merchant) ?: return rules
        val updated = LinkedHashMap<String, TransactionCategory>(rules.size + 1)
        rules.forEach { (k, v) ->
            if (k != key) {
                updated[k] = v
            }
        }
        updated[key] = category
        while (updated.size > maxRules && updated.isNotEmpty()) {
            val oldestKey = updated.entries.first().key
            updated.remove(oldestKey)
        }
        return updated
    }
}
