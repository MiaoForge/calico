package com.calicoledger.core.database

import com.calicoledger.core.database.csv.DualCurrencyCsvCodec
import com.calicoledger.core.model.CaptureSource
import com.calicoledger.core.model.CurrencyCode
import com.calicoledger.core.model.Transaction
import com.calicoledger.core.model.TransactionCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DualCurrencyCsvCodecTest {

    private val codec = DualCurrencyCsvCodec()

    @Test
    fun exportIncludesAllFiveCurrencyColumnsAndRoundTripsRfc4180Characters() {
        val transactions = listOf(
            Transaction(
                id = "txn-hkd",
                originalAmountMinor = 6800L,
                originalCurrency = CurrencyCode.HKD,
                fxRateSnapshot = "0.9235",
                primaryAmountMinor = 6280L,
                primaryCurrency = CurrencyCode.CNY,
                merchant = "Pacific Coffee, \"Central\"",
                category = TransactionCategory.FOOD,
                account = "汇丰银行信用卡 ****3319",
                mergedSources = listOf(CaptureSource.WECHAT_NOTIFICATION, CaptureSource.BANK_SMS),
                timestampEpochMs = 1_735_167_000_000L,
                note = "第一行\n第二行备注",
                isConfirmed = true,
                isExpense = true,
            ),
            Transaction(
                id = "txn-jpy",
                originalAmountMinor = 1280L,
                originalCurrency = CurrencyCode.JPY,
                fxRateSnapshot = "0.0472",
                primaryAmountMinor = 6042L,
                primaryCurrency = CurrencyCode.CNY,
                merchant = "Lawson Shinjuku",
                category = TransactionCategory.DAILY,
                account = "中国银行信用卡 ****5566",
                mergedSources = listOf(CaptureSource.BANK_SMS),
                timestampEpochMs = 1_735_168_000_000L,
                note = null,
                isConfirmed = false,
                isExpense = true,
            ),
            Transaction(
                id = "txn-usd-income",
                originalAmountMinor = 10000L,
                originalCurrency = CurrencyCode.USD,
                fxRateSnapshot = "7.2000",
                primaryAmountMinor = 72000L,
                primaryCurrency = CurrencyCode.CNY,
                merchant = "Freelance Client",
                category = TransactionCategory.INCOME,
                account = "招商银行储蓄卡 ****8842",
                mergedSources = listOf(CaptureSource.MANUAL),
                timestampEpochMs = 1_735_169_000_000L,
                note = "退款/结算",
                isConfirmed = true,
                isExpense = false,
            ),
        )

        val csv = codec.export(transactions)
        val header = csv.lineSequence().first()
        listOf(
            "original_amount",
            "original_currency",
            "fx_rate",
            "primary_amount",
            "primary_currency",
        ).forEach { col ->
            assertTrue("Missing required currency column '$col' in header: $header", header.contains(col))
        }

        // Verify JPY exports without decimal fraction.
        assertTrue(csv.contains(",1280,JPY,0.0472,60.42,CNY,"))

        // Import with UTF-8 BOM prepended (including double-BOM edge case).
        val imported = codec.import("\uFEFF$csv")
        assertEquals(0, imported.skippedRows)
        assertTrue(imported.errors.isEmpty())
        assertEquals(transactions, imported.transactions)

        // Quoted BOM on first header column must also round-trip cleanly.
        val quotedBomCsv = "\"\uFEFFid\"" + csv.removePrefix("id")
        val quotedImported = codec.import(quotedBomCsv)
        assertEquals(0, quotedImported.skippedRows)
        assertTrue(quotedImported.errors.isEmpty())
        assertEquals(transactions, quotedImported.transactions)
    }

    @Test
    fun importSkipsMalformedRowsAndReportsErrorsWithoutAbortingValidRows() {
        val csv = """
            id,timestamp_ms,original_amount,original_currency,fx_rate,primary_amount,primary_currency,merchant,category,account,merged_sources,is_expense,is_confirmed,note
            ok-1,1735167000000,42.50,CNY,1,42.50,CNY,星巴克,FOOD,微信支付,WECHAT_NOTIFICATION,true,true,早餐
            bad-1,not-a-number,10.00,CNY,1,10.00,CNY,商户,OTHER,微信支付,CSV_IMPORT,true,true,
            bad-2,1735167000000,10.00,XYZ,1,10.00,CNY,商户,OTHER,微信支付,CSV_IMPORT,true,true,
            ok-2,1735168000000,12.99,USD,7.2,93.53,CNY,Netflix,ENTERTAINMENT,信用卡 ****9901,BANK_SMS,true,true,订阅
        """.trimIndent()

        val result = codec.import(csv)
        assertEquals(2, result.transactions.size)
        assertEquals(2, result.skippedRows)
        assertEquals(2, result.errors.size)
        assertEquals(listOf("ok-1", "ok-2"), result.transactions.map { it.id })
    }

    @Test
    fun roundTripsNewIncomeCategoriesAndLegacyIncomeWithoutDataLoss() {
        val categories = TransactionCategory.incomeCategories + TransactionCategory.INCOME
        val transactions = categories.mapIndexed { idx, category ->
            Transaction(
                id = "inc-$idx",
                originalAmountMinor = (idx + 1) * 100_00L,
                originalCurrency = CurrencyCode.CNY,
                fxRateSnapshot = "1",
                primaryAmountMinor = (idx + 1) * 100_00L,
                primaryCurrency = CurrencyCode.CNY,
                merchant = "收入来源-$idx",
                category = category,
                account = "招商银行储蓄卡 ****8842",
                mergedSources = listOf(CaptureSource.MANUAL),
                timestampEpochMs = 1_735_169_000_000L + idx * 60_000L,
                note = category.displayNameZh,
                isConfirmed = true,
                isExpense = false,
            )
        }

        val csv = codec.export(transactions)
        val imported = codec.import(csv)
        assertEquals(0, imported.skippedRows)
        assertTrue(imported.errors.isEmpty())
        assertEquals(transactions, imported.transactions)
    }
}
