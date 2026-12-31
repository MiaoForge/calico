package com.calicoledger.capture.base

import com.calicoledger.core.model.CaptureSource
import com.calicoledger.core.model.RawCaptureEvent
import java.math.BigDecimal
import java.util.UUID

enum class ScreenshotRejectReason {
    NO_OCR_TEXT,
    CHAT_SCREEN_DETECTED,
    UNSUPPORTED_PAGE_STYLE,
    MISSING_AMOUNT,
    MISSING_MERCHANT,
}

sealed interface ScreenshotParseResult {
    data class Matched(val event: RawCaptureEvent) : ScreenshotParseResult
    data class Rejected(val reason: ScreenshotRejectReason) : ScreenshotParseResult
}

/**
 * Pure Kotlin/JVM parser converting offline OCR text lines from payment receipt
 * screenshots into sanitized-ready [RawCaptureEvent] instances.
 *
 * Non-payment screenshots (chat screens, articles, settings, random photos) are
 * strictly rejected with an explicit [ScreenshotRejectReason].
 */
class ScreenshotBillParser(
    private val idGenerator: () -> String = { UUID.randomUUID().toString() },
) {
    fun parseOcrLines(
        lines: List<String>,
        timestampEpochMs: Long,
    ): RawCaptureEvent? = when (val result = parseOcrLinesDetailed(lines, timestampEpochMs)) {
        is ScreenshotParseResult.Matched -> result.event
        is ScreenshotParseResult.Rejected -> null
    }

    fun parseOcrLinesDetailed(
        lines: List<String>,
        timestampEpochMs: Long,
    ): ScreenshotParseResult {
        val cleanedLines = lines
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (cleanedLines.isEmpty()) {
            return ScreenshotParseResult.Rejected(ScreenshotRejectReason.NO_OCR_TEXT)
        }

        val mergedLines = mergeSplitAmountTokens(cleanedLines)

        // Hard safety gate: reject chat screens immediately even if payment words appear.
        if (mergedLines.any { it in EXACT_CHAT_MARKERS }) {
            return ScreenshotParseResult.Rejected(ScreenshotRejectReason.CHAT_SCREEN_DETECTED)
        }

        val joined = mergedLines.joinToString("\n")
        if (!isSupportedReceiptOrBillPage(mergedLines, joined)) {
            return ScreenshotParseResult.Rejected(ScreenshotRejectReason.UNSUPPORTED_PAGE_STYLE)
        }

        val primaryAmount = extractPrimaryAmount(mergedLines)
            ?: return ScreenshotParseResult.Rejected(ScreenshotRejectReason.MISSING_AMOUNT)

        val channelKind = resolveChannelKind(mergedLines)
        val direction = resolveTransactionDirection(primaryAmount.sign, mergedLines)
        val metadataValueIndices = collectNonMerchantMetadataValueIndices(mergedLines)
        val navHeaderIndex = findNavHeaderIndex(mergedLines)

        val merchant = extractMerchant(
            lines = mergedLines,
            primaryAmountLineIndex = primaryAmount.lineIndex,
            metadataValueIndices = metadataValueIndices,
            navHeaderIndex = navHeaderIndex,
        ) ?: return ScreenshotParseResult.Rejected(ScreenshotRejectReason.MISSING_MERCHANT)

        val rawAccount = extractAccount(mergedLines)
        val account = normalizeAccount(rawAccount, channelKind)

        val channelPrefix = formatChannelPrefix(channelKind, direction)
        val amountVerb = when (direction) {
            TransactionDirection.EXPENSE -> "，实付"
            TransactionDirection.INCOME -> "，收款"
            TransactionDirection.REFUND -> "，退款"
        }
        val accountLabel = when (direction) {
            TransactionDirection.EXPENSE -> "，付款方式："
            TransactionDirection.INCOME -> "，收款方式："
            TransactionDirection.REFUND -> "，退款方式："
        }
        val summary = buildString {
            append(channelPrefix)
            append("，商户：")
            append(merchant)
            append(amountVerb)
            append(primaryAmount.formattedAmount)
            if (!account.isNullOrBlank()) {
                append(accountLabel)
                append(account)
            }
        }

        return ScreenshotParseResult.Matched(
            RawCaptureEvent(
                id = "ocr-${idGenerator()}",
                source = CaptureSource.SCREENSHOT_OCR,
                packageName = "screenshot-ocr",
                title = "截图识别账单",
                rawText = summary,
                timestampEpochMs = timestampEpochMs,
            ),
        )
    }

    private fun isSupportedReceiptOrBillPage(lines: List<String>, joined: String): Boolean {
        if (lines.any(::isNonCompletedTransactionLine)) {
            return false
        }

        val hasReceiptMarker = RECEIPT_MARKERS.any { marker ->
            joined.contains(marker, ignoreCase = true)
        }
        if (hasReceiptMarker) return true

        val hasCrossBorderWeChatCompletion =
            joined.contains("Exchange Rate", ignoreCase = true) &&
                (joined.contains("Local Price", ignoreCase = true) || joined.contains("List Price", ignoreCase = true)) &&
                (joined.contains("WePoints", ignoreCase = true) || joined.contains("Back to vendor", ignoreCase = true))
        if (hasCrossBorderWeChatCompletion) return true

        val matchedStructuralLabels = linkedSetOf<String>()
        for (line in lines) {
            val normalizedLine = line.trimEnd(':', '：', '>', '›', '〉', '»', ' ').trim()
            for (label in BILL_DETAIL_STRUCTURAL_LABELS) {
                if (normalizedLine.equals(label, ignoreCase = true) || startsWithLabelBoundary(line, label)) {
                    matchedStructuralLabels.add(label)
                    break
                }
            }
        }
        return matchedStructuralLabels.size >= MIN_STRUCTURAL_LABELS &&
            matchedStructuralLabels.any { it in BILL_DETAIL_ONLY_LABELS }
    }

    private fun isNonCompletedTransactionLine(rawLine: String): Boolean {
        val trimmed = rawLine.trim()
        if (NON_COMPLETED_TRANSACTION_MARKERS.any { trimmed.equals(it, ignoreCase = true) }) {
            return true
        }
        val statusPrefix = STATUS_LABEL_PREFIXES.firstOrNull { startsWithLabelBoundary(trimmed, it) }
            ?: return false
        val value = trimmed.substring(statusPrefix.length).trimStart(':', '：', ' ').trim()
        return NON_COMPLETED_TRANSACTION_MARKERS.any { value.equals(it, ignoreCase = true) }
    }

    /**
     * Merges ML Kit OCR fragments for large display amounts such as:
     * `["-", "28.50"]`, `["－", "28", ".50"]`, `["-28", ".50"]`, `["-28.", "50"]`,
     * `["¥", "-", "28", ".50"]`, `["-", "¥", "28.50"]`, `["HK$", "6.63"]`.
     */
    private fun mergeSplitAmountTokens(lines: List<String>): List<String> {
        val result = mutableListOf<String>()
        var i = 0
        while (i < lines.size) {
            val merged = tryMergeAmountAt(lines, i)
            if (merged != null) {
                result.add(merged.text)
                i += merged.consumed
            } else {
                result.add(normalizeSignedStandaloneNumber(lines[i]))
                i++
            }
        }
        return result
    }

    private fun tryMergeAmountAt(lines: List<String>, startIndex: Int): MergedToken? {
        var idx = startIndex
        var sign = ""
        var currency = ""

        val first = lines[idx]
        if (first in STANDALONE_SIGNS) {
            sign = normalizeSignChar(first[0])
            idx++
            if (idx < lines.size && lines[idx] in STANDALONE_CURRENCY_SYMBOLS) {
                currency = normalizeSymbol(lines[idx])
                idx++
            }
        } else if (first in STANDALONE_CURRENCY_SYMBOLS) {
            currency = normalizeSymbol(first)
            idx++
            if (idx < lines.size && lines[idx] in STANDALONE_SIGNS) {
                sign = normalizeSignChar(lines[idx][0])
                idx++
            }
        }

        val coreToken = lines.getOrNull(idx) ?: return null
        val parsedCore = parseAmountCoreToken(coreToken) ?: return null
        if (parsedCore.sign.isNotEmpty()) {
            if (sign.isNotEmpty()) return null
            sign = parsedCore.sign
        }
        if (parsedCore.currency.isNotEmpty()) {
            if (currency.isNotEmpty()) return null
            currency = parsedCore.currency
        }
        var numberPart = parsedCore.number
        idx++

        // Attach split fractional part: `"-28"` + `".50"`, `"-28."` + `"50"`, `"-28"` + `"."` + `"50"`.
        if (!numberPart.contains('.')) {
            val next = lines.getOrNull(idx)
            if (next != null && SPLIT_DECIMAL_FRACTION_REGEX.matches(next)) {
                numberPart += next
                idx++
            } else if (next == ".") {
                val frac = lines.getOrNull(idx + 1)
                if (frac != null && SPLIT_FRACTION_DIGITS_REGEX.matches(frac)) {
                    numberPart += ".$frac"
                    idx += 2
                }
            }
        } else if (numberPart.endsWith('.')) {
            val frac = lines.getOrNull(idx)
            if (frac != null && SPLIT_FRACTION_DIGITS_REGEX.matches(frac)) {
                numberPart += frac
                idx++
            } else {
                return null
            }
        }

        val consumed = idx - startIndex
        if (consumed <= 1) return null

        val combined = "$sign$currency$numberPart"
        return MergedToken(text = combined, consumed = consumed)
    }

    private fun parseAmountCoreToken(token: String): ParsedCoreToken? {
        val trimmed = token.trim()
        CORE_CURRENCY_PREFIX_NUMBER_REGEX.matchEntire(trimmed)?.let { match ->
            val signBefore = match.groupValues[1].firstOrNull()?.let(::normalizeSignChar).orEmpty()
            val currency = normalizeSymbol(match.groupValues[2])
            val signAfter = match.groupValues[3].firstOrNull()?.let(::normalizeSignChar).orEmpty()
            if (signBefore.isNotEmpty() && signAfter.isNotEmpty()) return null
            return ParsedCoreToken(
                sign = signBefore.ifEmpty { signAfter },
                currency = currency,
                number = match.groupValues[4],
            )
        }
        CORE_BARE_NUMBER_REGEX.matchEntire(trimmed)?.let { match ->
            val sign = match.groupValues[1].firstOrNull()?.let(::normalizeSignChar).orEmpty()
            return ParsedCoreToken(
                sign = sign,
                currency = "",
                number = match.groupValues[2],
            )
        }
        return null
    }

    private fun normalizeSignedStandaloneNumber(line: String): String {
        val trimmed = line.trim()
        CORE_CURRENCY_PREFIX_NUMBER_REGEX.matchEntire(trimmed)?.let { match ->
            val signBefore = match.groupValues[1].firstOrNull()?.let(::normalizeSignChar).orEmpty()
            val currency = normalizeSymbol(match.groupValues[2])
            val signAfter = match.groupValues[3].firstOrNull()?.let(::normalizeSignChar).orEmpty()
            val number = match.groupValues[4]
            if (!number.endsWith('.') && !(signBefore.isNotEmpty() && signAfter.isNotEmpty())) {
                return "${signBefore.ifEmpty { signAfter }}$currency$number"
            }
        }
        CORE_BARE_NUMBER_REGEX.matchEntire(trimmed)?.let { match ->
            val sign = match.groupValues[1].firstOrNull()?.let(::normalizeSignChar).orEmpty()
            val number = match.groupValues[2]
            if (sign.isNotEmpty() && !number.endsWith('.')) {
                return "$sign$number"
            }
        }
        return trimmed
    }

    private fun normalizeSignChar(ch: Char): String = when (ch) {
        '+', '＋' -> "+"
        '-', '－', '−', '–', '—' -> "-"
        else -> ""
    }

    private fun normalizeSymbol(symbol: String): String {
        val trimmed = symbol.trim()
        return when (trimmed.uppercase()) {
            "￥" -> "¥"
            "HK$" -> "HK$ "
            "US$" -> "USD "
            "JP¥" -> "JP¥ "
            "RMB", "CNY" -> "¥"
            "HKD" -> "HK$ "
            "USD" -> "USD "
            "JPY" -> "JPY "
            "EUR" -> "EUR "
            "¥", "$", "€" -> trimmed
            else -> "$trimmed "
        }
    }

    private fun extractPrimaryAmount(lines: List<String>): ExtractedPrimaryAmount? {
        // 1a. On a refund receipt without a negative payment hero amount, prioritize explicit
        // refund-amount labels before original payment labels so amount and direction match.
        val isRefundReceipt = hasRefundStatusMarker(lines) && !hasNegativePrimaryAmountCandidate(lines)
        if (isRefundReceipt) {
            findLabeledAmount(lines, REFUND_AMOUNT_LABEL_PREFIXES)?.let { return it }
        }

        // 1b. Prefer amount attached to or right after explicit non-refund primary-amount labels.
        // Match the label before secondary-price checks so inline discount annotations such as
        // "实付¥80.00 (已优惠20.00元)" keep the paid amount.
        findLabeledAmount(lines, SORTED_AMOUNT_LABEL_PREFIXES)?.let { return it }

        // 2. Skip secondary price/balance/rate lines and pick first currency-annotated amount.
        for (i in lines.indices) {
            val line = lines[i]
            if (isSecondaryPriceContext(lines, i) || isSecondaryPriceContext(lines, i - 1)) continue
            if (EXCHANGE_RATE_FORMULA_REGEX.containsMatchIn(line)) continue
            extractCurrencyAnnotatedAmount(line, lineIndex = i)?.let { return it }
        }

        // 3. Signed decimal or signed integer amount (Alipay hero amounts like "-28.50", "-50", "+200.00").
        for (i in lines.indices) {
            val line = lines[i]
            if (isSecondaryPriceContext(lines, i) || isSecondaryPriceContext(lines, i - 1)) continue
            extractSignedBareAmount(line, lineIndex = i)?.let { return it }
        }

        // 4. Fallback: bare unsigned decimal amount on non-secondary lines.
        for (i in lines.indices) {
            val line = lines[i]
            if (isSecondaryPriceContext(lines, i) || isSecondaryPriceContext(lines, i - 1)) continue
            val trimmed = line.trim()
            if (BARE_UNSIGNED_DECIMAL_REGEX.matches(trimmed) && isPositiveNumber(trimmed)) {
                return ExtractedPrimaryAmount(
                    formattedAmount = "¥$trimmed",
                    sign = AmountSign.NONE,
                    lineIndex = i,
                )
            }
        }
        return null
    }

    private fun findLabeledAmount(
        lines: List<String>,
        sortedLabels: List<String>,
    ): ExtractedPrimaryAmount? {
        for (i in lines.indices) {
            val line = lines[i]
            val matchedPrefix = sortedLabels.firstOrNull { label ->
                startsWithAmountLabel(line, label)
            } ?: continue
            val inlineValue = line.substring(matchedPrefix.length).trimStart(':', '：', ' ').trim()
            if (inlineValue.isNotEmpty()) {
                extractSingleAmount(inlineValue, lineIndex = i)?.let { return it }
            }
            val nextLine = lines.getOrNull(i + 1)
            if (nextLine != null && !isSecondaryPriceLabel(nextLine)) {
                extractSingleAmount(nextLine, lineIndex = i + 1)?.let { return it }
            }
        }
        return null
    }

    private fun hasRefundStatusMarker(lines: List<String>): Boolean =
        lines.any { line ->
            REFUND_STATUS_MARKERS.any { marker -> line.contains(marker, ignoreCase = true) }
        }

    private fun hasNegativePrimaryAmountCandidate(lines: List<String>): Boolean {
        for (i in lines.indices) {
            val line = lines[i]
            if (isSecondaryPriceContext(lines, i) || isSecondaryPriceContext(lines, i - 1)) continue
            if (EXCHANGE_RATE_FORMULA_REGEX.containsMatchIn(line)) continue
            val currencyMatch = extractCurrencyAnnotatedAmount(line, lineIndex = i)
            if (currencyMatch?.sign == AmountSign.MINUS) return true
            val bareMatch = extractSignedBareAmount(line, lineIndex = i)
            if (bareMatch?.sign == AmountSign.MINUS) return true
        }
        return false
    }

    private fun extractSingleAmount(text: String, lineIndex: Int): ExtractedPrimaryAmount? {
        extractCurrencyAnnotatedAmount(text, lineIndex)?.let { return it }
        extractSignedBareAmount(text, lineIndex)?.let { return it }
        val trimmed = text.trim()
        if (BARE_UNSIGNED_DECIMAL_REGEX.matches(trimmed) && isPositiveNumber(trimmed)) {
            return ExtractedPrimaryAmount(
                formattedAmount = "¥$trimmed",
                sign = AmountSign.NONE,
                lineIndex = lineIndex,
            )
        }
        return null
    }

    private fun extractCurrencyAnnotatedAmount(text: String, lineIndex: Int): ExtractedPrimaryAmount? {
        val match = SIGNED_AMOUNT_WITH_CURRENCY_REGEX.find(text) ?: return null
        val raw = match.value.trim()
        val sign = detectLeadingOrInnerSign(raw)
        val strippedSign = raw.replace(SIGN_CHARS_REGEX, "").trim()
        val numberDigits = FIRST_NUMBER_IN_TEXT_REGEX.find(strippedSign)?.value ?: return null
        if (!isPositiveNumber(numberDigits)) return null
        return ExtractedPrimaryAmount(
            formattedAmount = normalizeMatchedAmount(strippedSign),
            sign = sign,
            lineIndex = lineIndex,
        )
    }

    private fun extractSignedBareAmount(text: String, lineIndex: Int): ExtractedPrimaryAmount? {
        val match = SIGNED_BARE_AMOUNT_REGEX.matchEntire(text.trim()) ?: return null
        val sign = when (normalizeSignChar(match.groupValues[1][0])) {
            "+" -> AmountSign.PLUS
            "-" -> AmountSign.MINUS
            else -> AmountSign.NONE
        }
        val numberPart = match.groupValues[2]
        val integerDigitsOnly = numberPart.substringBefore('.').replace(",", "")
        // Guard against long numeric serials or phone codes with leading signs.
        if (integerDigitsOnly.length > MAX_SIGNED_INTEGER_DIGITS) return null
        if (!isPositiveNumber(numberPart)) return null
        return ExtractedPrimaryAmount(
            formattedAmount = "¥$numberPart",
            sign = sign,
            lineIndex = lineIndex,
        )
    }

    private fun detectLeadingOrInnerSign(raw: String): AmountSign {
        val firstSignChar = raw.firstOrNull { it in SIGN_CHAR_SET } ?: return AmountSign.NONE
        return when (normalizeSignChar(firstSignChar)) {
            "+" -> AmountSign.PLUS
            "-" -> AmountSign.MINUS
            else -> AmountSign.NONE
        }
    }

    private fun isPositiveNumber(numberText: String): Boolean {
        val clean = numberText.replace(",", "").trim()
        return runCatching { BigDecimal(clean) > BigDecimal.ZERO }.getOrDefault(false)
    }

    private fun normalizeMatchedAmount(raw: String): String {
        val clean = raw.replace("￥", "¥").replace(MULTIPLE_SPACES_REGEX, " ").trim()
        return if (clean.startsWith("HK$", ignoreCase = true) && !clean.startsWith("HK$ ", ignoreCase = true)) {
            "HK$ ${clean.substring(3).trim()}"
        } else {
            clean
        }
    }

    private fun isSecondaryPriceLabel(text: String): Boolean {
        val trimmed = text.trimEnd(':', '：', '>', '›', '〉', '»', ' ').trim()
        return SECONDARY_AMOUNT_KEYWORDS.any { trimmed.contains(it, ignoreCase = true) }
    }

    private fun isSecondaryPriceContext(lines: List<String>, index: Int): Boolean {
        if (index !in lines.indices) return false
        val trimmed = lines[index].trimEnd(':', '：', '>', '›', '〉', '»', ' ').trim()
        // Exempt wallet product names only when they appear as the value of a payment-account label.
        if (trimmed in PAYMENT_WALLET_ACCOUNT_NAMES && isAccountLabelLine(lines.getOrNull(index - 1))) {
            return false
        }
        return isSecondaryPriceLabel(lines[index])
    }

    private fun isAccountLabelLine(line: String?): Boolean {
        if (line == null) return false
        val normalized = line.trimEnd(':', '：', '>', '›', '〉', '»', ' ').trim()
        return ACCOUNT_LABEL_PREFIXES.any { normalized.equals(it, ignoreCase = true) }
    }

    private fun extractMerchant(
        lines: List<String>,
        primaryAmountLineIndex: Int,
        metadataValueIndices: Set<Int>,
        navHeaderIndex: Int,
    ): String? {
        // 1. Explicit primary merchant labels (Merchant Name, 商户全称, 收款方全称, 收款方, 交易对方, 交易对象).
        extractLabeledValue(lines, PRIMARY_MERCHANT_LABELS, ::isValidMerchant)?.let {
            return cleanMerchantValue(it)
        }

        // 2. Alipay / receipt hero merchant title immediately preceding the primary amount line.
        extractHeaderMerchantBeforeAmount(
            lines = lines,
            primaryAmountLineIndex = primaryAmountLineIndex,
            metadataValueIndices = metadataValueIndices,
            navHeaderIndex = navHeaderIndex,
        )?.let { return cleanMerchantValue(it) }

        // 3. Product description label (商品说明).
        extractLabeledValue(lines, PRODUCT_MERCHANT_LABELS, ::isValidMerchant)?.let {
            return cleanMerchantValue(it)
        }

        // 4. Counterparty account label (对方账户).
        extractLabeledValue(lines, COUNTERPARTY_ACCOUNT_LABELS, ::isValidCounterpartyAccount)?.let {
            return cleanMerchantValue(it)
        }

        // 5. General fallback scan below the navigation header, skipping metadata values and status bar noise.
        val scanStart = if (navHeaderIndex >= 0) navHeaderIndex + 1 else 0
        for (i in scanStart until lines.size) {
            if (i in metadataValueIndices) continue
            val candidate = lines[i]
            if (isInlineMetadataRow(candidate) || isNonMerchantPriceLine(candidate)) continue
            if (isValidMerchant(candidate)) {
                return cleanMerchantValue(candidate)
            }
        }
        return null
    }

    private fun extractHeaderMerchantBeforeAmount(
        lines: List<String>,
        primaryAmountLineIndex: Int,
        metadataValueIndices: Set<Int>,
        navHeaderIndex: Int,
    ): String? {
        val lowerBound = maxOf(0, primaryAmountLineIndex - MAX_HEADER_LOOKBACK_LINES)
        for (i in (primaryAmountLineIndex - 1) downTo lowerBound) {
            if (i <= navHeaderIndex) break
            if (i in metadataValueIndices) continue
            val candidate = lines[i]
            if (isNavHeaderLine(candidate)) break
            if (isInlineMetadataRow(candidate) || isNonMerchantPriceLine(candidate)) continue
            if (isValidMerchant(candidate)) return candidate
        }
        return null
    }

    private fun isInlineMetadataRow(text: String): Boolean =
        ALL_METADATA_LABELS.any { startsWithLabelBoundary(text, it) }

    private fun isNonMerchantPriceLine(text: String): Boolean =
        isSecondaryPriceLabel(text) ||
            SORTED_AMOUNT_LABEL_PREFIXES.any { startsWithAmountLabel(text, it) } ||
            REFUND_AMOUNT_LABEL_PREFIXES.any { startsWithAmountLabel(text, it) } ||
            ORDER_AMOUNT_LABEL_PREFIXES.any { startsWithAmountLabel(text, it) }

    private fun extractAccount(lines: List<String>): String? {
        extractLabeledValue(lines, ACCOUNT_LABEL_PREFIXES, ::isValidAccountValue)?.let {
            return cleanTrailingChevron(it)
        }
        return lines.firstOrNull { line ->
            val cleaned = cleanTrailingChevron(line)
            ACCOUNT_KEYWORDS.any { cleaned.contains(it, ignoreCase = true) } &&
                cleaned.length <= 32 &&
                !isAmountOnly(cleaned) &&
                !isAnyMetadataLabel(cleaned) &&
                !isStatusBarNoise(cleaned) &&
                !cleaned.startsWith("Payment Method", ignoreCase = true)
        }?.let(::cleanTrailingChevron)
    }

    private fun normalizeAccount(account: String?, channelKind: CaptureChannelKind): String? {
        val cleaned = account?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return if (channelKind == CaptureChannelKind.ALIPAY && (cleaned == "账户余额" || cleaned == "余额")) {
            "支付宝余额"
        } else {
            cleaned
        }
    }

    private fun isValidAccountValue(raw: String): Boolean {
        val value = cleanTrailingChevron(raw)
        if (value.isBlank() || value.length > 36) return false
        if (value in UI_NOISE_LINES) return false
        if (isAmountOnly(value)) return false
        if (isAnyMetadataLabel(value)) return false
        if (isStatusBarNoise(value)) return false
        if (DATE_LIKE_REGEX.containsMatchIn(value)) return false
        return true
    }

    private fun collectNonMerchantMetadataValueIndices(lines: List<String>): Set<Int> {
        val indices = mutableSetOf<Int>()
        for (i in lines.indices) {
            val normalizedLine = lines[i].trimEnd(':', '：', '>', '›', '〉', '»', ' ').trim()
            if (NON_MERCHANT_METADATA_LABELS.any { normalizedLine.equals(it, ignoreCase = true) }) {
                if (i + 1 < lines.size) {
                    indices.add(i + 1)
                }
            }
        }
        return indices
    }

    private fun findNavHeaderIndex(lines: List<String>): Int =
        lines.indexOfFirst(::isNavHeaderLine)

    private fun isNavHeaderLine(line: String): Boolean {
        val trimmed = line.trim()
        return NAV_HEADER_MARKERS.any { trimmed.equals(it, ignoreCase = true) }
    }

    private fun extractLabeledValue(
        lines: List<String>,
        labels: List<String>,
        predicate: (String) -> Boolean,
    ): String? {
        val sortedLabels = labels.sortedByDescending { it.length }
        for (i in lines.indices) {
            val line = lines[i]
            val normalizedLine = line.trimEnd(':', '：', '>', '›', '〉', '»', ' ').trim()

            // 1. Exact label match first ("Merchant Name" must never be prefix-split into "Merchant" + "Name").
            if (sortedLabels.any { normalizedLine.equals(it, ignoreCase = true) }) {
                val next = lines.getOrNull(i + 1)
                if (next != null && predicate(next)) return next
                continue
            }

            // 2. Inline form: "商户全称：星巴克咖啡(静安寺店)" or "Merchant Name: 拼多多平台商户"
            for (label in sortedLabels) {
                if (startsWithLabelBoundary(line, label)) {
                    val candidate = line.substring(label.length).trimStart(':', '：', ' ').trim()
                    if (predicate(candidate)) return candidate
                }
            }
        }
        return null
    }

    private fun startsWithLabelBoundary(line: String, label: String): Boolean {
        if (!line.startsWith(label, ignoreCase = true) || line.length <= label.length) return false
        val nextChar = line[label.length]
        return nextChar == ':' || nextChar == '：' || nextChar == ' ' || nextChar == '\t'
    }

    private fun startsWithAmountLabel(line: String, label: String): Boolean {
        if (line.equals(label, ignoreCase = true) || startsWithLabelBoundary(line, label)) return true
        if (!line.startsWith(label, ignoreCase = true) || line.length <= label.length) return false
        val rest = line.substring(label.length)
        // Avoid matching ASCII word continuations such as "AmountDue" or "Totals".
        if (label.last().isAsciiLetter() && rest.first().isAsciiLetter()) return false
        return ATTACHED_AMOUNT_START_REGEX.containsMatchIn(rest)
    }

    private fun Char.isAsciiLetter(): Boolean = this in 'a'..'z' || this in 'A'..'Z'

    private fun isValidMerchant(text: String): Boolean {
        val trimmed = cleanTrailingChevron(text)
        if (trimmed.length < 2 || trimmed.length > MAX_MERCHANT_RAW_LENGTH) return false
        if (trimmed in UI_NOISE_LINES) return false
        if (trimmed in ALIPAY_CATEGORY_VALUES) return false
        if (isStatusBarNoise(trimmed)) return false
        if (isAnyMetadataLabel(trimmed)) return false
        if (RECEIPT_MARKERS.any { trimmed.equals(it, ignoreCase = true) }) return false
        if (isAmountOnly(trimmed)) return false
        if (ORDER_ID_VALUE_REGEX.matches(trimmed) && trimmed.count { it.isDigit() } >= 8) return false
        if (EXCHANGE_RATE_FORMULA_REGEX.containsMatchIn(trimmed)) return false
        if (DATE_LIKE_REGEX.containsMatchIn(trimmed)) return false
        if (ACCOUNT_KEYWORDS.any { trimmed.contains(it, ignoreCase = true) }) return false
        if (NOISE_SUBSTRINGS.any { trimmed.contains(it, ignoreCase = true) }) return false
        if (trimmed.startsWith("微信支付") || trimmed.startsWith("支付宝") || trimmed.startsWith("WeChat Pay", ignoreCase = true)) {
            return false
        }
        return true
    }

    private fun isValidCounterpartyAccount(text: String): Boolean {
        val trimmed = cleanTrailingChevron(text)
        if (trimmed.length < 2 || trimmed.length > MAX_MERCHANT_RAW_LENGTH) return false
        if (trimmed in UI_NOISE_LINES || isStatusBarNoise(trimmed) || isAnyMetadataLabel(trimmed)) return false
        if (isAmountOnly(trimmed) || DATE_LIKE_REGEX.containsMatchIn(trimmed)) return false
        return true
    }

    private fun isAnyMetadataLabel(text: String): Boolean {
        val normalized = text.trimEnd(':', '：', '>', '›', '〉', '»', ' ').trim()
        return ALL_METADATA_LABELS.any { normalized.equals(it, ignoreCase = true) }
    }

    private fun isStatusBarNoise(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed in STATUS_BAR_TOKENS) return true
        if (CLOCK_TIME_REGEX.matches(trimmed)) return true
        if (BATTERY_PERCENT_REGEX.matches(trimmed)) return true
        if (NET_SPEED_REGEX.matches(trimmed)) return true
        if (PUNCTUATION_ONLY_REGEX.matches(trimmed)) return true
        return false
    }

    private fun cleanTrailingChevron(text: String): String =
        text.trim().trimEnd('>', '›', '〉', '»', ' ').trim()

    private fun cleanMerchantValue(text: String): String =
        cleanTrailingChevron(text).take(MAX_MERCHANT_OUTPUT_LENGTH)

    private fun isAmountOnly(text: String): Boolean {
        val trimmed = text.trim()
        return SIGNED_AMOUNT_WITH_CURRENCY_REGEX.matches(trimmed) ||
            CORE_BARE_NUMBER_REGEX.matches(trimmed)
    }

    private fun resolveChannelKind(lines: List<String>): CaptureChannelKind {
        val nonMerchantLines = filterNonMerchantLines(lines)
        val nonMerchantText = nonMerchantLines.joinToString("\n")

        // 1. Prefer explicit platform header/brand lines (ignoring merchant/product lines).
        for (line in nonMerchantLines) {
            val trimmed = line.trim()
            if (isExplicitPlatformLine(trimmed, EXPLICIT_WECHAT_PLATFORMS)) {
                return CaptureChannelKind.WECHAT
            }
            if (isExplicitPlatformLine(trimmed, EXPLICIT_ALIPAY_PLATFORMS)) {
                return CaptureChannelKind.ALIPAY
            }
        }

        // 2. Strong channel-specific structural and wallet indicators.
        val hasWeChatWallet = nonMerchantText.contains("WePoints", ignoreCase = true) ||
            nonMerchantText.contains("零钱通") ||
            nonMerchantText.contains("零錢通") ||
            (nonMerchantText.contains("零钱") &&
                (nonMerchantText.contains("商户单号") || nonMerchantText.contains("交易单号")))
        if (hasWeChatWallet) return CaptureChannelKind.WECHAT

        val hasAlipayStrong = ALIPAY_STRONG_INDICATORS.any { nonMerchantText.contains(it, ignoreCase = true) } ||
            ((nonMerchantText.contains("商品说明") || nonMerchantText.contains("商品說明")) &&
                (nonMerchantText.contains("付款方式") ||
                    nonMerchantText.contains("创建时间") ||
                    nonMerchantText.contains("订单号") ||
                    nonMerchantText.contains("账单详情")))
        if (hasAlipayStrong) return CaptureChannelKind.ALIPAY

        // 3. Incidental platform keywords outside merchant/product fields.
        if (nonMerchantText.contains("WeChat", ignoreCase = true) || nonMerchantText.contains("微信")) {
            return CaptureChannelKind.WECHAT
        }
        if (nonMerchantText.contains("支付宝") || nonMerchantText.contains("Alipay", ignoreCase = true)) {
            return CaptureChannelKind.ALIPAY
        }

        if (nonMerchantText.contains("轉賬") || nonMerchantText.contains("轉帳") || nonMerchantText.contains("转账")) {
            return CaptureChannelKind.BANK_TRANSFER
        }
        return CaptureChannelKind.BANK_GENERIC
    }

    private fun isExplicitPlatformLine(line: String, prefixes: List<String>): Boolean =
        prefixes.any { prefix ->
            line.equals(prefix, ignoreCase = true) || startsWithLabelBoundary(line, prefix)
        }

    private fun filterNonMerchantLines(lines: List<String>): List<String> {
        val merchantLabelSet = (PRIMARY_MERCHANT_LABELS + PRODUCT_MERCHANT_LABELS + COUNTERPARTY_ACCOUNT_LABELS)
            .sortedByDescending { it.length }
        val result = mutableListOf<String>()
        var skipNext = false
        for (line in lines) {
            if (skipNext) {
                skipNext = false
                continue
            }
            val normalizedLine = line.trimEnd(':', '：', '>', '›', '〉', '»', ' ').trim()
            if (merchantLabelSet.any { normalizedLine.equals(it, ignoreCase = true) }) {
                result.add(line)
                skipNext = true
                continue
            }
            if (merchantLabelSet.any { startsWithLabelBoundary(line, it) }) {
                continue
            }
            result.add(line)
        }
        return result
    }

    private fun resolveTransactionDirection(
        sign: AmountSign,
        lines: List<String>,
    ): TransactionDirection {
        if (sign != AmountSign.MINUS && hasRefundStatusMarker(lines)) {
            return TransactionDirection.REFUND
        }
        if (sign == AmountSign.PLUS) return TransactionDirection.INCOME
        if (sign == AmountSign.NONE) {
            val hasOutgoingPayeeMarker = lines.any { line ->
                OUTGOING_PAYEE_MARKERS.any { line.contains(it, ignoreCase = true) }
            }
            if (!hasOutgoingPayeeMarker) {
                val isIncome = lines.any { line ->
                    INCOME_STATUS_MARKERS.any { marker -> line.contains(marker, ignoreCase = true) }
                }
                if (isIncome) return TransactionDirection.INCOME
            }
        }
        return TransactionDirection.EXPENSE
    }

    private fun formatChannelPrefix(
        channelKind: CaptureChannelKind,
        direction: TransactionDirection,
    ): String = when (channelKind) {
        CaptureChannelKind.ALIPAY -> when (direction) {
            TransactionDirection.EXPENSE -> "支付宝：付款成功"
            TransactionDirection.INCOME -> "支付宝：收款成功"
            TransactionDirection.REFUND -> "支付宝：退款成功"
        }

        CaptureChannelKind.WECHAT -> when (direction) {
            TransactionDirection.EXPENSE -> "微信支付：支付成功"
            TransactionDirection.INCOME -> "微信支付：收款成功"
            TransactionDirection.REFUND -> "微信支付：退款成功"
        }

        CaptureChannelKind.BANK_TRANSFER -> when (direction) {
            TransactionDirection.EXPENSE -> "银行：轉賬成功"
            TransactionDirection.INCOME -> "银行：入账成功"
            TransactionDirection.REFUND -> "银行：退款成功"
        }

        CaptureChannelKind.BANK_GENERIC -> when (direction) {
            TransactionDirection.EXPENSE -> "银行：交易成功"
            TransactionDirection.INCOME -> "银行：入账成功"
            TransactionDirection.REFUND -> "银行：退款成功"
        }
    }

    private enum class AmountSign {
        PLUS,
        MINUS,
        NONE,
    }

    private enum class TransactionDirection {
        EXPENSE,
        INCOME,
        REFUND,
    }

    private enum class CaptureChannelKind {
        ALIPAY,
        WECHAT,
        BANK_TRANSFER,
        BANK_GENERIC,
    }

    private data class ExtractedPrimaryAmount(
        val formattedAmount: String,
        val sign: AmountSign,
        val lineIndex: Int,
    )

    private data class MergedToken(
        val text: String,
        val consumed: Int,
    )

    private data class ParsedCoreToken(
        val sign: String,
        val currency: String,
        val number: String,
    )

    companion object {
        private const val MIN_STRUCTURAL_LABELS = 2
        private const val MAX_HEADER_LOOKBACK_LINES = 3
        private const val MAX_SIGNED_INTEGER_DIGITS = 7
        private const val MAX_MERCHANT_RAW_LENGTH = 60
        private const val MAX_MERCHANT_OUTPUT_LENGTH = 40

        private val SIGN_CHAR_SET = setOf('+', '-', '＋', '－', '−', '–', '—')
        private val STANDALONE_SIGNS = setOf("+", "-", "＋", "－", "−", "–", "—")

        private val STANDALONE_CURRENCY_SYMBOLS = setOf(
            "¥", "￥", "HK$", "US$", "JP¥", "$", "€", "RMB", "CNY", "HKD", "USD", "JPY", "EUR",
        )

        private val EXACT_CHAT_MARKERS = setOf(
            "发消息",
            "按住 说话",
            "按住说话",
            "切换到按住说话",
            "发送",
            "语音通话",
            "视频通话",
            "更多功能按钮",
        )

        private val NAV_HEADER_MARKERS = setOf(
            "账单详情",
            "賬單詳情",
            "微信支付凭证",
            "WeChat Pay HK Receipt",
            "WeChat Pay Receipt",
        )

        private val RECEIPT_MARKERS = listOf(
            "WeChat Pay HK Receipt",
            "WeChat Pay Receipt",
            "Payment Successful",
            "Paid Successfully",
            "Transaction Successful",
            "支付成功",
            "付款成功",
            "支付完成",
            "交易成功",
            "交易完成",
            "已支付",
            "等待确认收货",
            "等待確認收貨",
            "已确认收货",
            "已確認收貨",
            "扣款成功",
            "对方已收款",
            "對方已收款",
            "收款成功",
            "入账成功",
            "入賬成功",
            "退款成功",
            "已全额退款",
            "已退款",
            "转账成功",
            "轉賬成功",
            "轉帳成功",
            "自動轉賬",
            "自動轉帳",
            "微信支付凭证",
            "账单详情",
            "賬單詳情",
            "支付宝",
            "微信支付",
        )

        private val STATUS_LABEL_PREFIXES = listOf(
            "当前状态",
            "當前狀態",
            "交易状态",
            "交易狀態",
            "Status",
        )

        private val NON_COMPLETED_TRANSACTION_MARKERS = setOf(
            // Unpaid checkout actions and pending states.
            "确认付款",
            "確認付款",
            "立即付款",
            "立即支付",
            "确认支付",
            "確認支付",
            "去付款",
            "去支付",
            "提交订单",
            "提交訂單",
            "待付款",
            "待支付",
            "等待付款",
            "等待支付",
            "Pay Now",
            "Confirm Payment",
            "Submit Order",
            "Unpaid",
            "Pending Payment",
            // Failed, cancelled, or closed states.
            "交易关闭",
            "交易關閉",
            "已关闭",
            "已關閉",
            "支付失败",
            "支付失敗",
            "付款失败",
            "付款失敗",
            "交易失败",
            "交易失敗",
            "扣款失败",
            "扣款失敗",
            "已取消",
            "订单取消",
            "訂單取消",
            "订单已取消",
            "訂單已取消",
            "Payment Failed",
            "Transaction Failed",
            "Transaction Closed",
            "Closed",
            "Cancelled",
            "Canceled",
            "Failed",
        )

        private val BILL_DETAIL_ONLY_LABELS = setOf(
            "当前状态",
            "當前狀態",
            "账单分类",
            "賬單分類",
            "创建时间",
            "創建時間",
            "支付时间",
            "支付時間",
            "付款时间",
            "付款時間",
            "交易时间",
            "交易時間",
            "订单号",
            "訂單號",
            "商户订单号",
            "商戶訂單號",
            "商户单号",
            "商戶單號",
            "交易单号",
            "交易單號",
            "标签和备注",
            "標籤和備註",
            "对此订单有疑问",
            "對此訂單有疑問",
            "查看往来记录",
            "商家服务",
        )

        private val BILL_DETAIL_STRUCTURAL_LABELS = listOf(
            "当前状态",
            "當前狀態",
            "付款方式",
            "支付方式",
            "扣款账户",
            "扣款賬戶",
            "收/付款方式",
            "收款方式",
            "商品说明",
            "商品說明",
            "账单分类",
            "賬單分類",
            "创建时间",
            "創建時間",
            "支付时间",
            "支付時間",
            "付款时间",
            "付款時間",
            "交易时间",
            "交易時間",
            "订单号",
            "訂單號",
            "商户订单号",
            "商戶訂單號",
            "商户单号",
            "商戶單號",
            "交易单号",
            "交易單號",
            "收款方全称",
            "收款方全稱",
            "商户全称",
            "商戶全稱",
            "对方账户",
            "對方賬戶",
            "交易对象",
            "交易對象",
            "交易对方",
            "交易對方",
            "标签和备注",
            "標籤和備註",
            "对此订单有疑问",
            "對此訂單有疑問",
            "查看往来记录",
            "商家服务",
        )

        private val EXPLICIT_WECHAT_PLATFORMS = listOf(
            "WeChat Pay HK Receipt",
            "WeChat Pay Receipt",
            "WeChat Pay HK",
            "WeChat Pay",
            "微信支付凭证",
            "微信支付",
        )

        private val EXPLICIT_ALIPAY_PLATFORMS = listOf(
            "支付宝",
            "Alipay",
        )

        private val ALIPAY_STRONG_INDICATORS = listOf(
            "花呗",
            "花唄",
            "余额宝",
            "餘額寶",
            "亲情卡",
            "信用购",
            "账单分类",
            "賬單分類",
            "标签和备注",
            "標籤和備註",
            "对此订单有疑问",
            "對此訂單有疑問",
            "查看往来记录",
            "商家服务",
            "商户订单号",
            "商戶訂單號",
            "收款方全称",
            "收款方全稱",
        )

        private val REFUND_STATUS_MARKERS = listOf(
            "退款成功",
            "已全额退款",
            "已退款",
            "已退回",
            "退款到账",
            "退款入账",
            "Refunded",
            "Refund Successful",
        )

        private val OUTGOING_PAYEE_MARKERS = listOf(
            "对方已收款",
            "對方已收款",
        )

        private val INCOME_STATUS_MARKERS = listOf(
            "收款成功",
            "已入账",
            "已入賬",
            "入账成功",
            "入賬成功",
            "已到账",
            "已存入零钱",
            "已存入余额",
            "转入成功",
        )

        private val AMOUNT_LABEL_PREFIXES = listOf(
            "Amount",
            "Paid Amount",
            "Payment Amount",
            "Total",
            "实付金额",
            "實付金額",
            "实付",
            "實付",
            "支付金额",
            "支付金額",
            "付款金额",
            "付款金額",
            "交易金额",
            "交易金額",
            "收款金额",
            "收款金額",
            "金额",
            "金額",
        )

        private val REFUND_AMOUNT_LABEL_PREFIXES = listOf(
            "退款金额",
            "退款金額",
        )

        private val ORDER_AMOUNT_LABEL_PREFIXES = listOf(
            "订单金额",
            "訂單金額",
        )

        private val SORTED_AMOUNT_LABEL_PREFIXES = AMOUNT_LABEL_PREFIXES.sortedByDescending { it.length }

        private val PAYMENT_WALLET_ACCOUNT_NAMES = setOf(
            "余额宝",
            "餘額寶",
        )

        private val SECONDARY_AMOUNT_KEYWORDS = listOf(
            "Local Price",
            "List Price",
            "Original Price",
            "Exchange Rate",
            "FX Rate",
            "原价",
            "原價",
            "汇率",
            "匯率",
            "余额",
            "餘額",
            "可用额度",
            "可用額度",
            "优惠",
            "優惠",
            "折扣",
            "立减",
            "立減",
            "满减",
            "滿減",
            "红包抵扣",
            "积分抵扣",
            "手续费",
            "手續費",
            "退款金额",
            "退款金額",
            "WePoints",
        )

        private val PRIMARY_MERCHANT_LABELS = listOf(
            "Merchant Name",
            "Merchant",
            "Payee",
            "商户全称",
            "商戶全稱",
            "商户名称",
            "商戶名稱",
            "收款方全称",
            "收款方全稱",
            "收款方",
            "交易对方",
            "交易對方",
            "交易对象",
            "交易對象",
            "商户",
            "商戶",
            "商家",
        )

        private val PRODUCT_MERCHANT_LABELS = listOf(
            "商品说明",
            "商品說明",
        )

        private val COUNTERPARTY_ACCOUNT_LABELS = listOf(
            "对方账户",
            "對方賬戶",
        )

        private val ACCOUNT_LABEL_PREFIXES = listOf(
            "Payment Method",
            "Paid With",
            "付款方式",
            "支付方式",
            "扣款账户",
            "扣款賬戶",
            "收/付款方式",
            "收款方式",
            "退款方式",
            "退回方式",
        )

        private val NON_MERCHANT_METADATA_LABELS = listOf(
            "当前状态",
            "當前狀態",
            "付款方式",
            "支付方式",
            "扣款账户",
            "扣款賬戶",
            "收/付款方式",
            "收款方式",
            "退款方式",
            "账单分类",
            "賬單分類",
            "创建时间",
            "創建時間",
            "支付时间",
            "支付時間",
            "付款时间",
            "付款時間",
            "交易时间",
            "交易時間",
            "订单号",
            "訂單號",
            "商户订单号",
            "商戶訂單號",
            "商户单号",
            "商戶單號",
            "交易单号",
            "交易單號",
            "标签和备注",
            "標籤和備註",
            "收单机构",
            "支付优惠",
            "优惠明细",
            "Local Price",
            "List Price",
            "Original Price",
            "Exchange Rate",
        )

        private val ALL_METADATA_LABELS: List<String> = (
            PRIMARY_MERCHANT_LABELS +
                PRODUCT_MERCHANT_LABELS +
                COUNTERPARTY_ACCOUNT_LABELS +
                ACCOUNT_LABEL_PREFIXES +
                AMOUNT_LABEL_PREFIXES +
                REFUND_AMOUNT_LABEL_PREFIXES +
                NON_MERCHANT_METADATA_LABELS
            ).distinct()

        private val ACCOUNT_KEYWORDS = listOf(
            "BOCHK", "HSBC", "PayMe", "Octopus", "中银", "中銀", "汇丰", "滙豐", "匯豐",
            "恒生", "恆生", "招商银行", "招商銀行", "招行", "工商银行", "工商銀行", "工行",
            "建设银行", "建設銀行", "建行", "农业银行", "農業銀行", "农行", "交通银行", "交通銀行", "交行",
            "中国银行", "中國銀行", "中行", "邮储银行", "邮政储蓄", "浦发银行", "兴业银行", "民生银行",
            "光大银行", "广发银行", "平安银行", "中信银行",
            "零钱", "零錢", "花呗", "花唄", "余额宝", "餘額寶", "支付宝余额", "账户余额", "亲情卡",
            "信用卡", "储蓄卡", "儲蓄卡", "借记卡", "借記卡", "银行卡", "銀行卡",
        )

        private val STATUS_BAR_TOKENS = setOf(
            "5G", "5G+", "4G", "4G+", "3G", "2G", "LTE", "HD", "HD1", "HD2", "VoLTE",
            "Wi-Fi", "WiFi", "WLAN", "NFC", "VPN",
            "B/s", "KB/s", "MB/s", "GB/s", "K/s", "M/s",
        )

        private val ALIPAY_CATEGORY_VALUES = setOf(
            "餐饮美食",
            "交通出行",
            "日用百货",
            "服饰装扮",
            "数码电器",
            "运动户外",
            "文化休闲",
            "生活服务",
            "医疗健康",
            "教育培训",
            "住房物业",
            "转账红包",
            "信用借还",
            "投资理财",
            "人情往来",
            "爱车养车",
            "母婴亲子",
            "宠物",
            "其他",
            "添加",
            "添加备注",
            "添加标签",
        )

        private val UI_NOISE_LINES = setOf(
            "WeChat Pay HK Receipt",
            "WeChat Pay Receipt",
            "Amount",
            "Local Price",
            "List Price",
            "Exchange Rate",
            "Details",
            "Done",
            "Close",
            "Back",
            "View",
            "Back to vendor",
            "Back to Merchant",
            "完成",
            "返回",
            "关闭",
            "账单详情",
            "賬單詳情",
            "全部账单",
            "全部賬單",
            "账单分类",
            "賬單分類",
            "标签和备注",
            "標籤和備註",
            "当前状态",
            "當前狀態",
            "支付成功",
            "付款成功",
            "支付完成",
            "交易成功",
            "交易完成",
            "已支付",
            "等待确认收货",
            "等待確認收貨",
            "已确认收货",
            "已確認收貨",
            "扣款成功",
            "对方已收款",
            "對方已收款",
            "已收款",
            "收款成功",
            "退款成功",
            "已全额退款",
            "已退款",
            "已入账",
            "已到账",
            "已存入零钱",
            "已存入余额",
            "转账成功",
            "轉賬成功",
            "轉帳成功",
            "查看账单",
            "申请退款",
            "申请售后",
            "退款记录",
            "查看退款",
            "投诉",
            "举报",
            "发送给朋友",
            "对此订单有疑问",
            "對此訂單有疑問",
            "查看往来记录",
            "往来记录",
            "开发票",
            "開發票",
            "商家服务",
            "商家服務",
            "电子回单",
            "電子回單",
            "联系商户",
            "联系商家",
            "去评价",
            "再买一单",
            "再来一单",
            "记一笔",
            "管理",
            "展开",
            "收起",
            "更多",
            "分享",
        )

        private val NOISE_SUBSTRINGS = listOf(
            "WePoints",
            "订单号",
            "訂單號",
            "商户订单号",
            "商戶訂單號",
            "交易单号",
            "交易單號",
            "商户单号",
            "商戶單號",
            "当前状态",
            "當前狀態",
            "创建时间",
            "創建時間",
            "支付时间",
            "支付時間",
            "付款时间",
            "付款時間",
            "交易时间",
            "交易時間",
            "账单分类",
            "賬單分類",
            "标签和备注",
            "標籤和備註",
            "对此订单有疑问",
            "對此訂單有疑問",
            "查看往来记录",
            "商家服务",
            "开发票",
            "电子回单",
            "发送给朋友",
            "如有疑问",
            "客服",
            "评价",
            "优惠",
            "優惠",
            "立减",
            "積分",
            "积分",
            "余额",
            "餘額",
            "可用额度",
            "可用額度",
            "商品详情",
            "我的账单",
            "立即领取",
            "还款提醒",
            "账单已出",
            "收单机构",
        )

        private const val SIGN_GROUP = "([+\\-＋－−–—])"
        private const val CURRENCY_TOKEN =
            "(HK\\$|US\\$|JP¥|HKD|USD|JPY|EUR|RMB|CNY|人民幣|人民币|港幣|港币|港元|美元|美金|日元|日圓|日圆|歐元|欧元|¥|￥|\\$|€)"
        private const val NUMBER_BODY = "(?:\\d{1,3}(?:,\\d{3})*|\\d+)"

        private val SIGN_CHARS_REGEX = Regex("[+\\-＋－−–—]")
        private val MULTIPLE_SPACES_REGEX = Regex("\\s+")
        private val FIRST_NUMBER_IN_TEXT_REGEX = Regex("(?:\\d{1,3}(?:,\\d{3})*|\\d+)(?:\\.\\d{1,2})?")

        private val CORE_BARE_NUMBER_REGEX = Regex("^$SIGN_GROUP?\\s*($NUMBER_BODY(?:\\.\\d{0,2})?)$")
        private val CORE_CURRENCY_PREFIX_NUMBER_REGEX = Regex(
            "^$SIGN_GROUP?\\s*$CURRENCY_TOKEN\\s*$SIGN_GROUP?\\s*($NUMBER_BODY(?:\\.\\d{0,2})?)$",
            option = RegexOption.IGNORE_CASE,
        )
        private val SPLIT_DECIMAL_FRACTION_REGEX = Regex("^\\.\\d{1,2}$")
        private val SPLIT_FRACTION_DIGITS_REGEX = Regex("^\\d{1,2}$")

        private val SIGNED_BARE_AMOUNT_REGEX = Regex("^$SIGN_GROUP\\s*($NUMBER_BODY(?:\\.\\d{1,2})?)$")
        private val BARE_UNSIGNED_DECIMAL_REGEX = Regex("^$NUMBER_BODY\\.\\d{1,2}$")
        private val DATE_LIKE_REGEX = Regex("^\\d{4}[-/]\\d{1,2}[-/]\\d{1,2}")
        private val CLOCK_TIME_REGEX = Regex("^\\d{1,2}:\\d{2}(?::\\d{2})?$")
        private val BATTERY_PERCENT_REGEX = Regex("^\\d{1,3}%$")
        private val NET_SPEED_REGEX = Regex("^\\d+(?:\\.\\d+)?\\s*(?:B|KB|MB|GB|K|M)/s$", RegexOption.IGNORE_CASE)
        private val PUNCTUATION_ONLY_REGEX = Regex("^[<>〈〉‹›←→…•·⋮.:：\\-—–+*|/\\\\()\\[\\]{}\\s]+$")
        private val ORDER_ID_VALUE_REGEX = Regex("^[A-Za-z0-9_\\-]{12,}$")
        private val EXCHANGE_RATE_FORMULA_REGEX = Regex(
            "^\\d+(?:\\.\\d+)?\\s*[A-Z]{3}\\s*=\\s*\\d+(?:\\.\\d+)?\\s*[A-Z]{3}$",
            option = RegexOption.IGNORE_CASE,
        )

        private val ATTACHED_AMOUNT_START_REGEX = Regex(
            "^(?:$SIGN_GROUP\\s*(?:$CURRENCY_TOKEN\\s*)?\\d|$CURRENCY_TOKEN\\s*(?:$SIGN_GROUP\\s*)?\\d|\\d)",
            option = RegexOption.IGNORE_CASE,
        )

        private val SIGNED_AMOUNT_WITH_CURRENCY_REGEX = Regex(
            "(?:[+\\-＋－−–—]\\s*)?$CURRENCY_TOKEN\\s*(?:[+\\-＋－−–—]\\s*)?\\d+(?:,\\d{3})*(?:\\.\\d{1,2})?|" +
                "(?:[+\\-＋－−–—]\\s*)?\\d+(?:,\\d{3})*(?:\\.\\d{1,2})?\\s*(?:元|人民幣|人民币|港幣|港币|港元|美元|美金|日元|日圓|日圆|歐元|欧元|RMB|CNY|HKD|USD|JPY|EUR)",
            option = RegexOption.IGNORE_CASE,
        )
    }
}
