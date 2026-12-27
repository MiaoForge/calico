package com.calicoledger.app.alert

import com.calicoledger.core.model.CurrencyCode
import com.calicoledger.core.model.Transaction
import com.calicoledger.core.model.TransactionCategory
import com.calicoledger.core.pipeline.DeduplicationEngine
import kotlin.math.abs

enum class CaptureAlertDecision {
    SHOW_CONFIRM_ALERT,
    NOTIFY_SILENT_ENRICH,
    SUPPRESS,
}

object CaptureAlertPolicy {
    fun decide(
        isMerged: Boolean,
        previousTransaction: Transaction?,
        mergedTransaction: Transaction,
        alreadyAlerted: Boolean,
    ): CaptureAlertDecision {
        if (!isMerged) {
            return if (!mergedTransaction.isConfirmed) {
                CaptureAlertDecision.SHOW_CONFIRM_ALERT
            } else {
                CaptureAlertDecision.SUPPRESS
            }
        }

        val merchantUpgraded = previousTransaction != null &&
            DeduplicationEngine.isGenericMerchant(previousTransaction.merchant) &&
            !DeduplicationEngine.isGenericMerchant(mergedTransaction.merchant)
        val categoryUpgraded = previousTransaction != null &&
            isGenericCategory(previousTransaction.category) &&
            !isGenericCategory(mergedTransaction.category)

        if (mergedTransaction.isConfirmed) {
            return if (merchantUpgraded) {
                CaptureAlertDecision.NOTIFY_SILENT_ENRICH
            } else {
                CaptureAlertDecision.SUPPRESS
            }
        }

        return if (!alreadyAlerted || merchantUpgraded || categoryUpgraded) {
            CaptureAlertDecision.SHOW_CONFIRM_ALERT
        } else {
            CaptureAlertDecision.SUPPRESS
        }
    }

    private fun isGenericCategory(category: TransactionCategory): Boolean =
        category == TransactionCategory.OTHER ||
            category == TransactionCategory.INCOME ||
            category == TransactionCategory.OTHER_INCOME
}

/**
 * Prevents auto-capture channels from resurrecting a bill that the user just dismissed
 * (e.g. when a bank SMS or duplicate notification arrives shortly after dismissing the card).
 */
class RecentDismissedGuard(
    private val ttlMs: Long = DEFAULT_TTL_MS,
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
    private val clockMs: () -> Long = System::currentTimeMillis,
) {
    private data class DismissedFingerprint(
        val isExpense: Boolean,
        val originalCurrency: CurrencyCode,
        val originalAmountMinor: Long,
        val primaryCurrency: CurrencyCode,
        val primaryAmountMinor: Long,
        val dismissedAtMs: Long,
    )

    private val entries = ArrayDeque<DismissedFingerprint>()

    @Synchronized
    fun recordDismissed(
        transaction: Transaction,
        nowMs: Long = clockMs(),
    ) {
        pruneExpired(nowMs)
        entries.addLast(
            DismissedFingerprint(
                isExpense = transaction.isExpense,
                originalCurrency = transaction.originalCurrency,
                originalAmountMinor = transaction.originalAmountMinor,
                primaryCurrency = transaction.primaryCurrency,
                primaryAmountMinor = transaction.primaryAmountMinor,
                dismissedAtMs = nowMs,
            ),
        )
        while (entries.size > maxEntries) {
            entries.removeFirst()
        }
    }

    @Synchronized
    fun isRecentlyDismissed(
        candidate: Transaction,
        nowMs: Long = clockMs(),
    ): Boolean {
        pruneExpired(nowMs)
        return entries.any { fp ->
            if (fp.isExpense != candidate.isExpense) return@any false
            val delta = nowMs - fp.dismissedAtMs
            if (delta !in 0L..ttlMs) return@any false

            val sameOriginal = fp.originalCurrency == candidate.originalCurrency &&
                fp.originalAmountMinor == candidate.originalAmountMinor
            val samePrimary = fp.primaryCurrency == candidate.primaryCurrency &&
                abs(fp.primaryAmountMinor - candidate.primaryAmountMinor) <= PRIMARY_TOLERANCE_MINOR
            sameOriginal || samePrimary
        }
    }

    private fun pruneExpired(nowMs: Long) {
        while (entries.isNotEmpty() && nowMs - entries.first().dismissedAtMs > ttlMs) {
            entries.removeFirst()
        }
    }

    companion object {
        const val DEFAULT_TTL_MS: Long = 5 * 60_000L
        const val DEFAULT_MAX_ENTRIES: Int = 30
        private const val PRIMARY_TOLERANCE_MINOR: Long = 1L
    }
}
