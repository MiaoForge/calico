package com.calicoledger.core.database

import com.calicoledger.core.database.csv.BillImportDeduplicator
import com.calicoledger.core.model.CaptureSource
import com.calicoledger.core.model.CurrencyCode
import com.calicoledger.core.model.Transaction
import com.calicoledger.core.model.TransactionCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BillImportDeduplicatorTest {

    private fun tx(
        id: String,
        amountMinor: Long = 4250L,
        currency: CurrencyCode = CurrencyCode.CNY,
        primaryAmountMinor: Long = amountMinor,
        primaryCurrency: CurrencyCode = CurrencyCode.CNY,
        merchant: String = "星巴克咖啡",
        category: TransactionCategory = TransactionCategory.FOOD,
        sources: List<CaptureSource> = listOf(CaptureSource.CSV_IMPORT),
        timestampMs: Long = 1_735_200_000_000L,
        note: String? = null,
        isExpense: Boolean = true,
    ) = Transaction(
        id = id,
        originalAmountMinor = amountMinor,
        originalCurrency = currency,
        fxRateSnapshot = "1",
        primaryAmountMinor = primaryAmountMinor,
        primaryCurrency = primaryCurrency,
        merchant = merchant,
        category = category,
        account = "默认账户",
        mergedSources = sources,
        timestampEpochMs = timestampMs,
        note = note,
        isConfirmed = true,
        isExpense = isExpense,
    )

    @Test
    fun skipsExactExistingIdAndInBatchDuplicatesWithoutOverwritingUserEdits() {
        val existing = listOf(
            tx(id = "wx-1001", merchant = "星巴克", category = TransactionCategory.ENTERTAINMENT, note = "请朋友喝"),
        )
        val incoming = listOf(
            tx(id = "wx-1001", merchant = "星巴克原始", category = TransactionCategory.FOOD, note = null),
            tx(id = "wx-1002", merchant = "瑞幸咖啡", amountMinor = 1990L),
            tx(id = "wx-1002", merchant = "瑞幸咖啡", amountMinor = 1990L),
        )

        val result = BillImportDeduplicator.deduplicate(existing, incoming)
        assertEquals(1, result.toInsert.size)
        assertEquals("wx-1002", result.toInsert.first().id)
        assertTrue(result.toUpdateMerged.isEmpty())
        assertEquals(2, result.duplicateCount)
        assertEquals(0, result.mergedCount)
    }

    @Test
    fun fuzzyMatchesCrossChannelWithin120sAndUpgradesGenericMerchantWhilePreservingNoteAndCategory() {
        val existing = listOf(
            tx(
                id = "sms-1",
                amountMinor = 663L,
                currency = CurrencyCode.HKD,
                primaryAmountMinor = 565L,
                merchant = "WeChat Pay",
                category = TransactionCategory.SHOPPING,
                sources = listOf(CaptureSource.BANK_SMS),
                timestampMs = 1_735_200_000_000L,
                note = "用户手写备注",
            ),
        )
        val incoming = listOf(
            tx(
                id = "wx-999",
                amountMinor = 663L,
                currency = CurrencyCode.HKD,
                primaryAmountMinor = 566L,
                merchant = "拼多多平台商户",
                category = TransactionCategory.DAILY,
                sources = listOf(CaptureSource.CSV_IMPORT),
                timestampMs = 1_735_200_090_000L,
                note = "账单备注",
            ),
        )

        val result = BillImportDeduplicator.deduplicate(existing, incoming)
        assertTrue(result.toInsert.isEmpty())
        assertEquals(1, result.toUpdateMerged.size)
        assertEquals(1, result.mergedCount)
        assertEquals(0, result.duplicateCount)

        val merged = result.toUpdateMerged.first()
        assertEquals("sms-1", merged.id)
        assertEquals("拼多多平台商户", merged.merchant)
        assertEquals(TransactionCategory.SHOPPING, merged.category)
        assertEquals("用户手写备注", merged.note)
        assertTrue(CaptureSource.BANK_SMS in merged.mergedSources)
        assertTrue(CaptureSource.CSV_IMPORT in merged.mergedSources)

        // Re-importing the exact same bill row after merging should be idempotent (skipped as duplicate).
        val secondRun = BillImportDeduplicator.deduplicate(listOf(merged), incoming)
        assertTrue(secondRun.toInsert.isEmpty())
        assertTrue(secondRun.toUpdateMerged.isEmpty())
        assertEquals(0, secondRun.mergedCount)
        assertEquals(1, secondRun.duplicateCount)
    }

    @Test
    fun fuzzyMatchRespectsPrimaryToleranceTimeWindowAndDirection() {
        val baseTime = 1_735_200_000_000L
        val existing = listOf(
            tx(
                id = "notif-1",
                amountMinor = 5000L,
                currency = CurrencyCode.CNY,
                primaryAmountMinor = 5000L,
                merchant = "微信支付",
                category = TransactionCategory.OTHER,
                sources = listOf(CaptureSource.WECHAT_NOTIFICATION),
                timestampMs = baseTime,
                isExpense = true,
            ),
        )

        // Within 120s and ±1 minor unit -> merges and adopts non-OTHER category.
        val matched = BillImportDeduplicator.deduplicate(
            existing = existing,
            incoming = listOf(
                tx(
                    id = "csv-ok",
                    amountMinor = 5001L,
                    currency = CurrencyCode.USD,
                    primaryAmountMinor = 5001L,
                    merchant = "盒马鲜生",
                    category = TransactionCategory.DAILY,
                    timestampMs = baseTime + 120_000L,
                    isExpense = true,
                ),
            ),
        )
        assertEquals(1, matched.mergedCount)
        assertEquals(TransactionCategory.DAILY, matched.toUpdateMerged.first().category)
        assertEquals("盒马鲜生", matched.toUpdateMerged.first().merchant)

        // Outside 120s window -> inserts as new.
        val tooLate = BillImportDeduplicator.deduplicate(
            existing = existing,
            incoming = listOf(
                tx(id = "csv-late", amountMinor = 5000L, timestampMs = baseTime + 120_001L),
            ),
        )
        assertEquals(1, tooLate.toInsert.size)
        assertEquals(0, tooLate.mergedCount)

        // Opposite direction (income vs expense) -> inserts as new.
        val oppositeDir = BillImportDeduplicator.deduplicate(
            existing = existing,
            incoming = listOf(
                tx(id = "csv-income", amountMinor = 5000L, timestampMs = baseTime, isExpense = false),
            ),
        )
        assertEquals(1, oppositeDir.toInsert.size)
        assertEquals(0, oppositeDir.mergedCount)
    }
}
