package com.calicoledger.core.pipeline

import com.calicoledger.core.model.CurrencyCode
import com.calicoledger.core.model.CurrencyConverter
import com.calicoledger.core.model.MoneyAmount
import com.calicoledger.core.model.ParsedExpense
import com.calicoledger.core.model.RawCaptureEvent
import com.calicoledger.core.model.SanitizedCaptureText
import com.calicoledger.core.model.Transaction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

interface ExpenseParser {
    suspend fun parse(
        sanitizedText: SanitizedCaptureText,
        event: RawCaptureEvent,
    ): ParsedExpense?
}

class RegexExpenseParserAdapter(
    private val parser: RegexExpenseParser = RegexExpenseParser(),
) : ExpenseParser {
    override suspend fun parse(
        sanitizedText: SanitizedCaptureText,
        event: RawCaptureEvent,
    ): ParsedExpense? = parser.parse(sanitizedText.text, event.source)
}

enum class CaptureIgnoreReason {
    EMPTY_CONTENT,
    UNPARSEABLE,
    MISSING_FX_RATE,
}

sealed interface CapturePipelineResult {
    data class Ignored(
        val eventId: String,
        val reason: CaptureIgnoreReason,
        val sanitizedText: SanitizedCaptureText,
    ) : CapturePipelineResult

    data class Captured(
        val eventId: String,
        val sanitizedText: SanitizedCaptureText,
        val parsedExpense: ParsedExpense,
        val deduplicationResult: DeduplicationResult,
        val usedFallbackParser: Boolean,
    ) : CapturePipelineResult
}

class CapturePipeline(
    private val primaryCurrency: CurrencyCode,
    private val currencyConverter: CurrencyConverter,
    private val sanitizer: PiiSanitizer = PiiSanitizer(),
    private val fallbackParser: RegexExpenseParser = RegexExpenseParser(),
    private val expenseParser: ExpenseParser? = null,
    private val deduplicationEngine: DeduplicationEngine = DeduplicationEngine(),
    private val parserTimeoutMs: Long = DEFAULT_PARSER_TIMEOUT_MS,
    private val idGenerator: (RawCaptureEvent) -> String = { event -> "txn-${event.id}" },
) {
    suspend fun process(
        event: RawCaptureEvent,
        existingCandidates: List<Transaction> = emptyList(),
    ): CapturePipelineResult {
        val combinedText = combineTitleAndText(event.title, event.rawText)
        val sanitizedText = sanitizer.sanitize(combinedText)
        if (sanitizedText.text.isBlank()) {
            return CapturePipelineResult.Ignored(
                eventId = event.id,
                reason = CaptureIgnoreReason.EMPTY_CONTENT,
                sanitizedText = sanitizedText,
            )
        }

        val (parsed, usedFallback) = parseWithFallback(sanitizedText, event)
        if (parsed == null) {
            return CapturePipelineResult.Ignored(
                eventId = event.id,
                reason = CaptureIgnoreReason.UNPARSEABLE,
                sanitizedText = sanitizedText,
            )
        }

        val originalMoney = MoneyAmount(
            minorUnits = parsed.originalAmountMinor,
            currency = parsed.originalCurrency,
        )
        val snapshot = currencyConverter.convert(originalMoney, primaryCurrency)
            ?: return CapturePipelineResult.Ignored(
                eventId = event.id,
                reason = CaptureIgnoreReason.MISSING_FX_RATE,
                sanitizedText = sanitizedText,
            )

        val candidateTransaction = Transaction(
            id = idGenerator(event),
            originalAmountMinor = snapshot.originalAmount.minorUnits,
            originalCurrency = snapshot.originalAmount.currency,
            fxRateSnapshot = snapshot.fxRateSnapshot,
            primaryAmountMinor = snapshot.primaryAmount.minorUnits,
            primaryCurrency = snapshot.primaryAmount.currency,
            merchant = parsed.merchant,
            category = parsed.category,
            account = parsed.account,
            mergedSources = listOf(event.source),
            timestampEpochMs = event.timestampEpochMs,
            isConfirmed = false,
            isExpense = parsed.isExpense,
        )

        val dedupResult = deduplicationEngine.deduplicate(candidateTransaction, existingCandidates)
        return CapturePipelineResult.Captured(
            eventId = event.id,
            sanitizedText = sanitizedText,
            parsedExpense = parsed,
            deduplicationResult = dedupResult,
            usedFallbackParser = usedFallback,
        )
    }

    private suspend fun parseWithFallback(
        sanitizedText: SanitizedCaptureText,
        event: RawCaptureEvent,
    ): Pair<ParsedExpense?, Boolean> {
        val primaryParser = expenseParser
        if (primaryParser != null) {
            val primaryResult = try {
                withTimeoutOrNull(parserTimeoutMs) {
                    primaryParser.parse(sanitizedText, event)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                null
            }
            if (primaryResult != null) {
                return primaryResult to false
            }
        }
        return fallbackParser.parse(sanitizedText.text, event.source) to true
    }

    private fun combineTitleAndText(title: String?, rawText: String): String {
        val trimmedTitle = title?.trim().orEmpty()
        val trimmedBody = rawText.trim()
        return when {
            trimmedTitle.isEmpty() -> trimmedBody
            trimmedBody.isEmpty() -> trimmedTitle
            trimmedBody.contains(trimmedTitle) -> trimmedBody
            else -> "$trimmedTitle：$trimmedBody"
        }
    }

    companion object {
        const val DEFAULT_PARSER_TIMEOUT_MS: Long = 5_000L
    }
}
