package com.calicoledger.core.database.csv

import com.calicoledger.core.model.CaptureSource
import com.calicoledger.core.model.Transaction
import com.calicoledger.core.model.TransactionCategory
import kotlin.math.abs

data class BillImportDedupResult(
    val toInsert: List<Transaction>,
    val toUpdateMerged: List<Transaction>,
    val duplicateCount: Int,
    val mergedCount: Int,
)

/**
 * Idempotent deduplicator for imported external/standard bills.
 *
 * Rules:
 * 1. Exact ID match (against existing DB rows or earlier rows in the same batch) is skipped
 *    so user-edited categories/notes are never overwritten.
 * 2. Cross-channel fuzzy match against existing DB rows merges [CaptureSource.CSV_IMPORT]
 *    and upgrades generic channel merchants while preserving existing notes and non-OTHER categories.
 */
object BillImportDeduplicator {
    const val DEFAULT_WINDOW_MS: Long = 120_000L
    const val PRIMARY_AMOUNT_TOLERANCE_MINOR: Long = 1L

    private val GENERIC_MERCHANTS_LOWER = setOf(
        "未知商户",
        "商户",
        "消费",
        "支出",
        "微信支付",
        "微信商户",
        "wechat pay",
        "wechat pay hk",
        "财付通",
        "tenpay",
        "支付宝",
        "支付宝商户",
        "alipay",
        "alipayhk",
        "银行卡消费",
        "银行卡",
        "扫码支付",
        "在线支付",
        "待补充",
    )

    fun deduplicate(
        existing: List<Transaction>,
        incoming: List<Transaction>,
        windowMs: Long = DEFAULT_WINDOW_MS,
    ): BillImportDedupResult {
        val existingById = LinkedHashMap<String, Transaction>(existing.size)
        existing.forEach { existingById[it.id] = it }

        val acceptedInsertIds = HashSet<String>(incoming.size)
        val toInsert = ArrayList<Transaction>()
        val mergedUpdates = LinkedHashMap<String, Transaction>()
        var duplicateCount = 0
        var mergedCount = 0

        for (candidate in incoming) {
            if (candidate.id in existingById || candidate.id in acceptedInsertIds) {
                duplicateCount++
                continue
            }

            val fuzzyMatch = existingById.values
                .asSequence()
                .filter { current -> isFuzzyMatch(current, candidate, windowMs) }
                .minWithOrNull(
                    compareBy<Transaction>(
                        { if (it.originalCurrency == candidate.originalCurrency) 0 else 1 },
                        { abs(it.timestampEpochMs - candidate.timestampEpochMs) },
                        { it.timestampEpochMs },
                    ),
                )

            if (fuzzyMatch == null) {
                acceptedInsertIds.add(candidate.id)
                toInsert.add(candidate)
                continue
            }

            val merged = mergeIntoExisting(fuzzyMatch, candidate)
            if (merged == fuzzyMatch) {
                // Already merged from a previous import of the same bill; treat re-import as duplicate.
                duplicateCount++
                continue
            }

            existingById[merged.id] = merged
            mergedUpdates[merged.id] = merged
            mergedCount++
        }

        return BillImportDedupResult(
            toInsert = toInsert,
            toUpdateMerged = mergedUpdates.values.toList(),
            duplicateCount = duplicateCount,
            mergedCount = mergedCount,
        )
    }

    private fun isFuzzyMatch(
        existing: Transaction,
        candidate: Transaction,
        windowMs: Long,
    ): Boolean {
        if (existing.isExpense != candidate.isExpense) return false
        if (abs(existing.timestampEpochMs - candidate.timestampEpochMs) > windowMs) return false

        if (
            existing.originalCurrency == candidate.originalCurrency &&
            existing.originalAmountMinor == candidate.originalAmountMinor
        ) {
            return true
        }

        if (
            existing.primaryCurrency == candidate.primaryCurrency &&
            abs(existing.primaryAmountMinor - candidate.primaryAmountMinor) <= PRIMARY_AMOUNT_TOLERANCE_MINOR
        ) {
            return true
        }

        return false
    }

    private fun mergeIntoExisting(
        existing: Transaction,
        candidate: Transaction,
    ): Transaction {
        val mergedSources = (existing.mergedSources + CaptureSource.CSV_IMPORT).distinct()
        val chosenMerchant = if (
            isGenericMerchant(existing.merchant) &&
            !isGenericMerchant(candidate.merchant)
        ) {
            candidate.merchant
        } else {
            existing.merchant
        }
        val chosenCategory = if (
            isGenericCategory(existing.category) &&
            !isGenericCategory(candidate.category)
        ) {
            candidate.category
        } else {
            existing.category
        }

        // Always preserve existing user note and FX snapshot.
        return existing.copy(
            merchant = chosenMerchant,
            category = chosenCategory,
            mergedSources = mergedSources,
        )
    }

    private fun isGenericCategory(category: TransactionCategory): Boolean =
        category == TransactionCategory.OTHER ||
            category == TransactionCategory.INCOME ||
            category == TransactionCategory.OTHER_INCOME

    private fun isGenericMerchant(raw: String): Boolean {
        val normalized = raw.trim().lowercase()
        return normalized.isEmpty() || normalized in GENERIC_MERCHANTS_LOWER
    }
}
