package com.calicoledger.core.pipeline

import com.calicoledger.core.model.CaptureSource
import com.calicoledger.core.model.CurrencyCode
import com.calicoledger.core.model.CurrencyConverter
import com.calicoledger.core.model.CurrencyRate
import com.calicoledger.core.model.ParsedExpense
import com.calicoledger.core.model.ParserSource
import com.calicoledger.core.model.RawCaptureEvent
import com.calicoledger.core.model.SanitizedCaptureText
import com.calicoledger.core.model.TransactionCategory
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CapturePipelineTest {

    private val converter = CurrencyConverter(
        listOf(
            CurrencyRate(CurrencyCode.HKD, CurrencyCode.CNY, "0.9235", updatedAtEpochMs = 1_000L),
            CurrencyRate(CurrencyCode.USD, CurrencyCode.CNY, "7.2000", updatedAtEpochMs = 1_000L),
        ),
    )
    private val baseTime = 1_735_167_000_000L

    @Test
    fun passesOnlySanitizedTextToAiParserAndMergesCrossChannelEvents() = runTest {
        var seenText: String? = null
        val aiParser = object : ExpenseParser {
            override suspend fun parse(
                sanitizedText: SanitizedCaptureText,
                event: RawCaptureEvent,
            ): ParsedExpense {
                seenText = sanitizedText.text
                return ParsedExpense(
                    merchant = "Pacific Coffee",
                    originalAmountMinor = 6800L,
                    originalCurrency = CurrencyCode.HKD,
                    category = TransactionCategory.FOOD,
                    account = "汇丰银行信用卡 ****3319",
                    confidence = 0.96f,
                    isExpense = true,
                    parserSource = ParserSource.AI_BYOK,
                )
            }
        }
        val pipeline = CapturePipeline(
            primaryCurrency = CurrencyCode.CNY,
            currencyConverter = converter,
            expenseParser = aiParser,
        )

        val firstEvent = RawCaptureEvent(
            id = "e1",
            source = CaptureSource.BANK_SMS,
            title = "汇丰银行动账提醒",
            rawText = "尊敬的张三先生，您尾号3319信用卡消费HK$ 68.00，余额HK$ 18,500.00，订单号：ORD9988776655",
            timestampEpochMs = baseTime,
        )
        val firstResult = pipeline.process(firstEvent)
        assertTrue(firstResult is CapturePipelineResult.Captured)
        val capturedFirst = firstResult as CapturePipelineResult.Captured
        val capturedSeenText = requireNotNull(seenText)
        assertFalse(capturedFirst.usedFallbackParser)
        assertFalse(capturedSeenText.contains("18,500.00"))
        assertFalse(capturedSeenText.contains("张三"))
        assertFalse(capturedSeenText.contains("9988776655"))
        assertTrue(capturedSeenText.contains("****3319"))

        val firstTxn = (capturedFirst.deduplicationResult as DeduplicationResult.Unique).transaction
        assertEquals(6280L, firstTxn.primaryAmountMinor)
        assertEquals("0.9235", firstTxn.fxRateSnapshot)

        val secondEvent = RawCaptureEvent(
            id = "e2",
            source = CaptureSource.BANK_NOTIFICATION,
            rawText = "消费HK$ 68.00，商户：Pacific Coffee",
            timestampEpochMs = baseTime + 60_000L,
        )
        val secondResult = pipeline.process(secondEvent, existingCandidates = listOf(firstTxn))
        val capturedSecond = secondResult as CapturePipelineResult.Captured
        assertTrue(capturedSecond.deduplicationResult is DeduplicationResult.Merged)
        val merged = (capturedSecond.deduplicationResult as DeduplicationResult.Merged).mergedTransaction
        assertEquals(listOf(CaptureSource.BANK_SMS, CaptureSource.BANK_NOTIFICATION), merged.mergedSources)
    }

    @Test
    fun fallsBackToRegexParserWhenAiParserThrowsOrTimesOut() = runTest {
        val failingParser = object : ExpenseParser {
            override suspend fun parse(sanitizedText: SanitizedCaptureText, event: RawCaptureEvent): ParsedExpense? {
                throw IllegalStateException("Network unavailable")
            }
        }
        val slowParser = object : ExpenseParser {
            override suspend fun parse(sanitizedText: SanitizedCaptureText, event: RawCaptureEvent): ParsedExpense? {
                delay(10_000L)
                return null
            }
        }

        val event = RawCaptureEvent(
            id = "evt-fallback",
            source = CaptureSource.WECHAT_NOTIFICATION,
            rawText = "微信支付：向瑞幸咖啡付款¥19.90",
            timestampEpochMs = baseTime,
        )

        val failResult = CapturePipeline(
            primaryCurrency = CurrencyCode.CNY,
            currencyConverter = converter,
            expenseParser = failingParser,
        ).process(event) as CapturePipelineResult.Captured
        assertTrue(failResult.usedFallbackParser)
        assertEquals(ParserSource.REGEX_FALLBACK, failResult.parsedExpense.parserSource)
        assertEquals(1990L, failResult.parsedExpense.originalAmountMinor)

        val timeoutResult = CapturePipeline(
            primaryCurrency = CurrencyCode.CNY,
            currencyConverter = converter,
            expenseParser = slowParser,
            parserTimeoutMs = 500L,
        ).process(event) as CapturePipelineResult.Captured
        assertTrue(timeoutResult.usedFallbackParser)
        assertEquals("瑞幸咖啡", timeoutResult.parsedExpense.merchant)
    }

    @Test
    fun returnsIgnoredReasonsForEmptyUnparseableAndMissingFxRate() = runTest {
        val pipeline = CapturePipeline(primaryCurrency = CurrencyCode.CNY, currencyConverter = converter)

        val empty = pipeline.process(
            RawCaptureEvent(id = "e0", source = CaptureSource.BANK_SMS, rawText = "   ", timestampEpochMs = baseTime),
        ) as CapturePipelineResult.Ignored
        assertEquals(CaptureIgnoreReason.EMPTY_CONTENT, empty.reason)

        val otp = pipeline.process(
            RawCaptureEvent(
                id = "e1",
                source = CaptureSource.BANK_SMS,
                rawText = "您的验证码是123456",
                timestampEpochMs = baseTime,
            ),
        ) as CapturePipelineResult.Ignored
        assertEquals(CaptureIgnoreReason.UNPARSEABLE, otp.reason)

        val missingRate = pipeline.process(
            RawCaptureEvent(
                id = "e2",
                source = CaptureSource.EMAIL_BILL,
                rawText = "您已支付€9.90，商户：Spotify",
                timestampEpochMs = baseTime,
            ),
        ) as CapturePipelineResult.Ignored
        assertEquals(CaptureIgnoreReason.MISSING_FX_RATE, missingRate.reason)
    }
}
