package com.calicoledger.core.pipeline

import com.calicoledger.core.model.CaptureSource
import com.calicoledger.core.model.CurrencyCode
import com.calicoledger.core.model.Transaction
import com.calicoledger.core.model.TransactionCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeduplicationEngineTest {

    private val engine = DeduplicationEngine()
    private val baseTime = 1_735_167_000_000L

    private fun tx(
        id: String,
        timestampMs: Long,
        originalAmountMinor: Long = 4250L,
        originalCurrency: CurrencyCode = CurrencyCode.CNY,
        fxRate: String = "1",
        primaryAmountMinor: Long = 4250L,
        primaryCurrency: CurrencyCode = CurrencyCode.CNY,
        merchant: String = "微信商户",
        account: String = "微信支付",
        category: TransactionCategory = TransactionCategory.OTHER,
        source: CaptureSource = CaptureSource.WECHAT_NOTIFICATION,
        isExpense: Boolean = true,
    ) = Transaction(
        id = id,
        originalAmountMinor = originalAmountMinor,
        originalCurrency = originalCurrency,
        fxRateSnapshot = fxRate,
        primaryAmountMinor = primaryAmountMinor,
        primaryCurrency = primaryCurrency,
        merchant = merchant,
        category = category,
        account = account,
        mergedSources = listOf(source),
        timestampEpochMs = timestampMs,
        isExpense = isExpense,
    )

    @Test
    fun mergesAtExact120SecondBoundaryAndKeepsRicherMetadata() {
        val wechat = tx(
            id = "w-1",
            timestampMs = baseTime,
            merchant = "星巴克(静安寺店)",
            account = "微信支付",
            category = TransactionCategory.FOOD,
            source = CaptureSource.WECHAT_NOTIFICATION,
        )
        val bankSms = tx(
            id = "b-1",
            timestampMs = baseTime + 120_000L,
            merchant = "银行卡消费",
            account = "招商银行信用卡 ****8842",
            category = TransactionCategory.OTHER,
            source = CaptureSource.BANK_SMS,
        )

        val result = engine.deduplicate(bankSms, listOf(wechat))
        assertTrue(result is DeduplicationResult.Merged)
        val merged = (result as DeduplicationResult.Merged).mergedTransaction
        assertEquals("w-1", merged.id)
        assertEquals("星巴克(静安寺店)", merged.merchant)
        assertEquals("招商银行信用卡 ****8842", merged.account)
        assertEquals(TransactionCategory.FOOD, merged.category)
        assertEquals(listOf(CaptureSource.WECHAT_NOTIFICATION, CaptureSource.BANK_SMS), merged.mergedSources)
        assertEquals(baseTime, merged.timestampEpochMs)
    }

    @Test
    fun doesNotMergeAt121Seconds() {
        val wechat = tx(id = "w-1", timestampMs = baseTime, source = CaptureSource.WECHAT_NOTIFICATION)
        val bankSms = tx(id = "b-1", timestampMs = baseTime + 121_000L, source = CaptureSource.BANK_SMS)

        val result = engine.deduplicate(bankSms, listOf(wechat))
        assertTrue(result is DeduplicationResult.Unique)
    }

    @Test
    fun mergesWhenCandidateArrivesEarlierWithin120Seconds() {
        val bankSms = tx(
            id = "b-1",
            timestampMs = baseTime + 90_000L,
            merchant = "银行卡消费",
            account = "招商银行信用卡 ****8842",
            source = CaptureSource.BANK_SMS,
        )
        val wechat = tx(
            id = "w-1",
            timestampMs = baseTime,
            merchant = "瑞幸咖啡",
            account = "微信零钱",
            category = TransactionCategory.FOOD,
            source = CaptureSource.WECHAT_NOTIFICATION,
        )

        val result = engine.deduplicate(wechat, listOf(bankSms))
        assertTrue(result is DeduplicationResult.Merged)
        val merged = (result as DeduplicationResult.Merged).mergedTransaction
        assertEquals(baseTime, merged.timestampEpochMs)
        assertEquals("瑞幸咖啡", merged.merchant)
        assertEquals("招商银行信用卡 ****8842", merged.account)
        assertEquals(TransactionCategory.FOOD, merged.category)
    }

    @Test
    fun doesNotMergeAmountsDifferingByOneCentOrOppositeDirection() {
        val existing = tx(id = "e-1", timestampMs = baseTime, originalAmountMinor = 4250L, primaryAmountMinor = 4250L)
        val oneCentOff = tx(id = "e-2", timestampMs = baseTime + 10_000L, originalAmountMinor = 4251L, primaryAmountMinor = 4251L)
        val refund = tx(id = "e-3", timestampMs = baseTime + 10_000L, isExpense = false)

        assertTrue(engine.deduplicate(oneCentOff, listOf(existing)) is DeduplicationResult.Unique)
        assertTrue(engine.deduplicate(refund, listOf(existing)) is DeduplicationResult.Unique)
    }

    @Test
    fun mergesCrossCurrencyByPrimaryAmountAndPreservesForeignOriginal() {
        val settledCny = tx(
            id = "c-1",
            timestampMs = baseTime,
            originalAmountMinor = 6280L,
            originalCurrency = CurrencyCode.CNY,
            fxRate = "1",
            primaryAmountMinor = 6280L,
            primaryCurrency = CurrencyCode.CNY,
            source = CaptureSource.BANK_NOTIFICATION,
        )
        val foreignHkd = tx(
            id = "f-1",
            timestampMs = baseTime + 45_000L,
            originalAmountMinor = 6800L,
            originalCurrency = CurrencyCode.HKD,
            fxRate = "0.9235",
            primaryAmountMinor = 6280L,
            primaryCurrency = CurrencyCode.CNY,
            merchant = "Pacific Coffee",
            source = CaptureSource.BANK_SMS,
        )

        val result = engine.deduplicate(foreignHkd, listOf(settledCny))
        assertTrue(result is DeduplicationResult.Merged)
        val merged = (result as DeduplicationResult.Merged).mergedTransaction
        assertEquals(CurrencyCode.HKD, merged.originalCurrency)
        assertEquals(6800L, merged.originalAmountMinor)
        assertEquals("0.9235", merged.fxRateSnapshot)
        assertEquals(6280L, merged.primaryAmountMinor)
    }
}
