package com.calicoledger.core.model

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.math.RoundingMode

class MoneyAndCurrencyTest {

    private val json = Json { prettyPrint = false }

    @Test
    fun currencyCodeFromCodeOrNullHandlesCaseAndWhitespace() {
        assertEquals(CurrencyCode.CNY, CurrencyCode.fromCodeOrNull("cny"))
        assertEquals(CurrencyCode.HKD, CurrencyCode.fromCodeOrNull("  HKD "))
        assertEquals(CurrencyCode.JPY, CurrencyCode.fromCodeOrNull("Jpy"))
        assertEquals(CurrencyCode.USD, CurrencyCode.fromCodeOrNull("USD"))
        assertEquals(CurrencyCode.EUR, CurrencyCode.fromCodeOrNull("eur"))
        assertNull(CurrencyCode.fromCodeOrNull(""))
        assertNull(CurrencyCode.fromCodeOrNull("   "))
        assertNull(CurrencyCode.fromCodeOrNull(null))
        assertNull(CurrencyCode.fromCodeOrNull("GBP"))
    }

    @Test
    fun moneyAmountConvertsLosslesslyBetweenBigDecimalAndMinorUnits() {
        val cny = MoneyAmount.fromBigDecimalExact(BigDecimal("42.50"), CurrencyCode.CNY)
        assertEquals(4250L, cny.minorUnits)
        assertEquals(BigDecimal("42.50"), cny.toBigDecimal())

        val jpy = MoneyAmount.fromBigDecimalExact(BigDecimal("1280"), CurrencyCode.JPY)
        assertEquals(1280L, jpy.minorUnits)
        assertEquals(BigDecimal("1280"), jpy.toBigDecimal())

        val rounded = MoneyAmount.fromBigDecimal(BigDecimal("12.345"), CurrencyCode.USD, RoundingMode.HALF_UP)
        assertEquals(1235L, rounded.minorUnits)
    }

    @Test
    fun moneyAmountParsesAndFormatsDeterministically() {
        assertEquals(MoneyAmount(123456L, CurrencyCode.CNY), MoneyAmount.parse("1,234.56", CurrencyCode.CNY))
        assertEquals(MoneyAmount(1280L, CurrencyCode.JPY), MoneyAmount.parse("1,280", CurrencyCode.JPY))
        assertNull(MoneyAmount.parse("NaN", CurrencyCode.USD))
        assertNull(MoneyAmount.parse("abc", CurrencyCode.CNY))

        assertEquals("-¥42.50", MoneyAmount(-4250L, CurrencyCode.CNY).toDisplayString())
        assertEquals("HK$ 68.00", MoneyAmount(6800L, CurrencyCode.HKD).toDisplayString())
        assertEquals("JP¥ 1,280", MoneyAmount(1280L, CurrencyCode.JPY).toDisplayString())
        assertEquals("+$12.99 USD", MoneyAmount(1299L, CurrencyCode.USD).toDisplayString(includeCode = true, includePlusSign = true))
    }

    @Test
    fun moneyAmountArithmeticMatchesCurrencyOnly() {
        val total = MoneyAmount(1050L, CurrencyCode.CNY) + MoneyAmount(2075L, CurrencyCode.CNY)
        assertEquals(MoneyAmount(3125L, CurrencyCode.CNY), total)
        assertEquals(MoneyAmount(1050L, CurrencyCode.CNY), total - MoneyAmount(2075L, CurrencyCode.CNY))

        val failed = runCatching { MoneyAmount(100L, CurrencyCode.CNY) + MoneyAmount(100L, CurrencyCode.HKD) }
        assertTrue(failed.isFailure)
    }

    @Test
    fun currencyConverterSupportsDirectInversePivotAndManualOverride() {
        val rates = listOf(
            CurrencyRate(CurrencyCode.HKD, CurrencyCode.CNY, "0.9200", updatedAtEpochMs = 1_000L),
            CurrencyRate(CurrencyCode.HKD, CurrencyCode.CNY, "0.9300", updatedAtEpochMs = 2_000L),
            CurrencyRate(CurrencyCode.HKD, CurrencyCode.CNY, "0.9235", updatedAtEpochMs = 1_500L, isManualOverride = true),
            CurrencyRate(CurrencyCode.USD, CurrencyCode.CNY, "7.20", updatedAtEpochMs = 2_000L),
            CurrencyRate(CurrencyCode.CNY, CurrencyCode.JPY, "21.25", updatedAtEpochMs = 2_000L),
        )
        val converter = CurrencyConverter(rates)

        // Manual override wins even with an older timestamp than automatic rate.
        val hkdToCny = converter.convert(MoneyAmount(6800L, CurrencyCode.HKD), CurrencyCode.CNY)
        assertNotNull(hkdToCny)
        assertEquals("0.9235", hkdToCny!!.fxRateSnapshot)
        // 68.00 * 0.9235 = 62.798 -> HALF_UP to 62.80
        assertEquals(MoneyAmount(6280L, CurrencyCode.CNY), hkdToCny.primaryAmount)

        // JPY has 0 minor unit digits.
        val cnyToJpy = converter.convert(MoneyAmount(1000L, CurrencyCode.CNY), CurrencyCode.JPY)
        assertNotNull(cnyToJpy)
        assertEquals(MoneyAmount(213L, CurrencyCode.JPY), cnyToJpy!!.primaryAmount)

        // Inverse: CNY -> USD via USD -> CNY.
        val cnyToUsd = converter.convert(MoneyAmount(720L, CurrencyCode.CNY), CurrencyCode.USD)
        assertNotNull(cnyToUsd)
        assertEquals(MoneyAmount(100L, CurrencyCode.USD), cnyToUsd!!.primaryAmount)

        // Cross via CNY pivot: HKD -> USD.
        val hkdToUsd = converter.convert(MoneyAmount(10000L, CurrencyCode.HKD), CurrencyCode.USD)
        assertNotNull(hkdToUsd)
        // 100 * 0.9235 / 7.20 = 12.826388... -> 12.83
        assertEquals(MoneyAmount(1283L, CurrencyCode.USD), hkdToUsd!!.primaryAmount)

        // Missing currency pair returns null.
        assertNull(converter.convert(MoneyAmount(500L, CurrencyCode.EUR), CurrencyCode.CNY))
    }

    @Test
    fun historicalTransactionSnapshotRemainsImmutableAfterRateUpdate() {
        val originalConverter = CurrencyConverter(
            listOf(CurrencyRate(CurrencyCode.HKD, CurrencyCode.CNY, "0.9235", updatedAtEpochMs = 1_000L)),
        )
        val snapshot = originalConverter.convert(MoneyAmount(6800L, CurrencyCode.HKD), CurrencyCode.CNY)!!
        val txn = Transaction(
            id = "txn-1",
            originalAmountMinor = snapshot.originalAmount.minorUnits,
            originalCurrency = snapshot.originalAmount.currency,
            fxRateSnapshot = snapshot.fxRateSnapshot,
            primaryAmountMinor = snapshot.primaryAmount.minorUnits,
            primaryCurrency = snapshot.primaryAmount.currency,
            merchant = "Pacific Coffee",
            category = TransactionCategory.FOOD,
            account = "汇丰银行 ****3319",
            mergedSources = listOf(CaptureSource.BANK_SMS),
            timestampEpochMs = 1_735_167_000_000L,
        )

        val updatedConverter = CurrencyConverter(
            listOf(CurrencyRate(CurrencyCode.HKD, CurrencyCode.CNY, "0.9500", updatedAtEpochMs = 9_000L)),
        )
        val newConversion = updatedConverter.convert(txn.originalAmount, CurrencyCode.CNY)!!
        assertEquals(6460L, newConversion.primaryAmount.minorUnits)
        // Historical record is untouched.
        assertEquals(6280L, txn.primaryAmountMinor)
        assertEquals("0.9235", txn.fxRateSnapshot)
    }

    @Test
    fun coreModelsRoundTripThroughKotlinxSerialization() {
        val txn = Transaction(
            id = "txn-rt-1",
            originalAmountMinor = 6800L,
            originalCurrency = CurrencyCode.HKD,
            fxRateSnapshot = "0.9235",
            primaryAmountMinor = 6280L,
            primaryCurrency = CurrencyCode.CNY,
            merchant = "大家乐",
            category = TransactionCategory.FOOD,
            account = "招商银行信用卡 ****8842",
            mergedSources = listOf(CaptureSource.WECHAT_NOTIFICATION, CaptureSource.BANK_SMS),
            timestampEpochMs = 1_735_167_000_000L,
            note = "午餐",
            isConfirmed = true,
            isExpense = true,
        )
        val encodedTxn = json.encodeToString(txn)
        assertEquals(txn, json.decodeFromString<Transaction>(encodedTxn))

        val report = MonthlyReport(
            yearMonth = "2026-12",
            primaryCurrency = CurrencyCode.CNY,
            summary = "本月餐饮占比略高",
            comparison = MonthComparison(
                currentMonthMinor = 320000L,
                previousMonthMinor = 280000L,
                deltaMinor = 40000L,
                deltaPercentDecimal = "14.3",
            ),
            categoryBreakdowns = listOf(CategoryBreakdown(TransactionCategory.FOOD, 120000L, "37.5")),
            foreignCurrencySpends = listOf(ForeignCurrencySpend(CurrencyCode.HKD, 6800L, 6280L, 1)),
            topMerchants = listOf(MerchantSummary("星巴克", 15000L, 4)),
            largeExpenseAlerts = listOf(LargeExpenseAlert("txn-9", "Apple Store", 899900L, "高于月均单笔支出")),
            savingSuggestions = listOf("每周减少一次外卖咖啡"),
            generatedAtEpochMs = 1_735_167_000_000L,
        )
        val encodedReport = json.encodeToString(report)
        assertEquals(report, json.decodeFromString<MonthlyReport>(encodedReport))

        val insight = AiInsight(
            summary = "稳中有控",
            primaryCurrency = CurrencyCode.CNY,
            totalExpenseMinor = 320000L,
            totalIncomeMinor = 1500000L,
            topCategory = TransactionCategory.FOOD,
            generatedAtEpochMs = 1_735_167_000_000L,
            isFallback = false,
        )
        assertEquals(insight, json.decodeFromString<AiInsight>(json.encodeToString(insight)))
    }
}
