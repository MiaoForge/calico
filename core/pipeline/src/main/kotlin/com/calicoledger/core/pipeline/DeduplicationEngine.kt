package com.calicoledger.core.pipeline

import com.calicoledger.core.model.CaptureSource
import com.calicoledger.core.model.Transaction
import com.calicoledger.core.model.TransactionCategory
import java.math.BigDecimal
import kotlin.math.abs

sealed interface DeduplicationResult {
    data class Unique(val transaction: Transaction) : DeduplicationResult

    data class Merged(
        val mergedTransaction: Transaction,
        val matchedExistingId: String,
        val absorbedTransactionId: String,
    ) : DeduplicationResult
}

class DeduplicationEngine(
    private val windowMs: Long = DEFAULT_WINDOW_MS,
    private val amountTolerance: BigDecimal = DEFAULT_AMOUNT_TOLERANCE,
    private val enrichmentWindowMs: Long = DEFAULT_ENRICHMENT_WINDOW_MS,
) {
    init {
        require(windowMs >= 0L) { "windowMs must be non-negative: $windowMs" }
        require(enrichmentWindowMs >= 0L) { "enrichmentWindowMs must be non-negative: $enrichmentWindowMs" }
        require(amountTolerance.signum() > 0) { "amountTolerance must be positive: $amountTolerance" }
    }

    fun deduplicate(
        candidate: Transaction,
        existingCandidates: List<Transaction>,
    ): DeduplicationResult {
        val bestMatch = existingCandidates
            .asSequence()
            .filter { existing -> isMatch(existing, candidate) }
            .minWithOrNull(
                compareBy<Transaction>(
                    { if (it.originalCurrency == candidate.originalCurrency) 0 else 1 },
                    { abs(it.timestampEpochMs - candidate.timestampEpochMs) },
                    { it.timestampEpochMs },
                ),
            )

        if (bestMatch == null) {
            return DeduplicationResult.Unique(candidate)
        }

        val merged = merge(existing = bestMatch, candidate = candidate)
        return DeduplicationResult.Merged(
            mergedTransaction = merged,
            matchedExistingId = bestMatch.id,
            absorbedTransactionId = candidate.id,
        )
    }

    private fun isMatch(existing: Transaction, candidate: Transaction): Boolean {
        if (existing.isExpense != candidate.isExpense) return false
        val timeDelta = abs(existing.timestampEpochMs - candidate.timestampEpochMs)
        val allowEnrichmentWindow = CaptureSource.SCREENSHOT_OCR in candidate.mergedSources &&
            isGenericMerchant(existing.merchant)
        val maxWindowMs = if (allowEnrichmentWindow) maxOf(windowMs, enrichmentWindowMs) else windowMs
        if (timeDelta > maxWindowMs) return false

        if (existing.originalCurrency == candidate.originalCurrency) {
            val originalDiff = existing.originalAmount.toBigDecimal()
                .subtract(candidate.originalAmount.toBigDecimal())
                .abs()
            if (originalDiff < amountTolerance) return true
        }

        if (existing.primaryCurrency == candidate.primaryCurrency) {
            val primaryDiff = existing.primaryAmount.toBigDecimal()
                .subtract(candidate.primaryAmount.toBigDecimal())
                .abs()
            if (primaryDiff < amountTolerance) return true
        }

        return false
    }

    private fun merge(existing: Transaction, candidate: Transaction): Transaction {
        val mergedSources = (existing.mergedSources + candidate.mergedSources).distinct()
        val chosenMerchant = pickRicherMerchant(existing.merchant, candidate.merchant)
        val chosenAccount = pickRicherAccount(existing.account, candidate.account)
        val chosenCategory = if (
            isGenericCategory(existing.category) &&
            !isGenericCategory(candidate.category)
        ) {
            candidate.category
        } else {
            existing.category
        }

        val preserveCandidateFx =
            existing.originalCurrency == existing.primaryCurrency &&
                candidate.originalCurrency != candidate.primaryCurrency

        val fxSource = if (preserveCandidateFx) candidate else existing
        val mergedNote = listOfNotNull(existing.note, candidate.note)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .takeIf { it.isNotEmpty() }
            ?.joinToString("；")

        return existing.copy(
            originalAmountMinor = fxSource.originalAmountMinor,
            originalCurrency = fxSource.originalCurrency,
            fxRateSnapshot = fxSource.fxRateSnapshot,
            primaryAmountMinor = fxSource.primaryAmountMinor,
            primaryCurrency = fxSource.primaryCurrency,
            merchant = chosenMerchant,
            category = chosenCategory,
            account = chosenAccount,
            mergedSources = mergedSources,
            timestampEpochMs = minOf(existing.timestampEpochMs, candidate.timestampEpochMs),
            note = mergedNote,
            isConfirmed = existing.isConfirmed || candidate.isConfirmed,
        )
    }

    private fun isGenericCategory(category: TransactionCategory): Boolean =
        category == TransactionCategory.OTHER ||
            category == TransactionCategory.INCOME ||
            category == TransactionCategory.OTHER_INCOME

    private fun pickRicherMerchant(first: String, second: String): String {
        val firstScore = merchantRichnessScore(first)
        val secondScore = merchantRichnessScore(second)
        return when {
            secondScore > firstScore -> second
            secondScore < firstScore -> first
            second.length > first.length -> second
            else -> first
        }
    }

    private fun merchantRichnessScore(raw: String): Int {
        val normalized = raw.trim()
        if (normalized.isEmpty()) return 0
        if (normalized in GENERIC_MERCHANTS) return 1
        return 10 + normalized.length
    }

    private fun pickRicherAccount(first: String, second: String): String {
        val firstScore = accountRichnessScore(first)
        val secondScore = accountRichnessScore(second)
        return when {
            secondScore > firstScore -> second
            secondScore < firstScore -> first
            second.length > first.length -> second
            else -> first
        }
    }

    private fun accountRichnessScore(raw: String): Int {
        val normalized = raw.trim()
        if (normalized.isEmpty() || normalized in GENERIC_ACCOUNTS) return 0
        var score = 5
        if (normalized.contains("****") || normalized.contains("尾号")) score += 20
        if (CARD_TYPE_KEYWORDS.any { normalized.contains(it, ignoreCase = true) }) score += 10
        if (BANK_OR_WALLET_KEYWORDS.any { normalized.contains(it, ignoreCase = true) }) score += 5
        return score
    }

    companion object {
        const val DEFAULT_WINDOW_MS: Long = 120_000L
        const val DEFAULT_ENRICHMENT_WINDOW_MS: Long = 10 * 60_000L
        val DEFAULT_AMOUNT_TOLERANCE: BigDecimal = BigDecimal("0.01")

        fun isGenericMerchant(merchant: String): Boolean {
            val normalized = merchant.trim()
            return normalized.isEmpty() || normalized in GENERIC_MERCHANTS
        }

        private val GENERIC_MERCHANTS = setOf(
            "未知商户",
            "商户",
            "消费",
            "支出",
            "微信支付",
            "微信商户",
            "WeChat Pay",
            "WeChat Pay HK",
            "财付通",
            "Tenpay",
            "支付宝",
            "支付宝商户",
            "Alipay",
            "AlipayHK",
            "银行卡消费",
            "银行卡",
            "扫码支付",
            "在线支付",
            "待补充",
        )

        private val GENERIC_ACCOUNTS = setOf(
            "未知账户",
            "银行卡",
            "支付账户",
            "默认账户",
        )

        private val CARD_TYPE_KEYWORDS = listOf("信用卡", "储蓄卡", "借记卡", "白金卡", "Credit", "Debit")
        private val BANK_OR_WALLET_KEYWORDS = listOf(
            "招商", "招行", "工商", "工行", "建设", "建行", "中国银行", "中行", "中银", "BOCHK",
            "交通", "交行", "农业", "农行", "汇丰", "HSBC", "微信零钱", "花呗", "余额宝", "八达通",
        )
    }
}
