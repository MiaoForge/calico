package com.calicoledger.app

import com.calicoledger.app.alert.CaptureAlertDecision
import com.calicoledger.app.alert.CaptureAlertPolicy
import com.calicoledger.app.alert.RecentDismissedGuard
import com.calicoledger.core.model.CaptureSource
import com.calicoledger.core.model.CurrencyCode
import com.calicoledger.core.model.Transaction
import com.calicoledger.core.model.TransactionCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptureAlertPolicyTest {

    private fun tx(
        id: String = "t1",
        merchant: String = "WeChat Pay",
        category: TransactionCategory = TransactionCategory.OTHER,
        originalAmountMinor: Long = 663L,
        originalCurrency: CurrencyCode = CurrencyCode.HKD,
        primaryAmountMinor: Long = 610L,
        isConfirmed: Boolean = false,
        isExpense: Boolean = true,
    ) = Transaction(
        id = id,
        originalAmountMinor = originalAmountMinor,
        originalCurrency = originalCurrency,
        fxRateSnapshot = "0.92",
        primaryAmountMinor = primaryAmountMinor,
        primaryCurrency = CurrencyCode.CNY,
        merchant = merchant,
        category = category,
        account = "中银香港 ****981",
        mergedSources = listOf(CaptureSource.BANK_SMS),
        timestampEpochMs = 1_735_200_000_000L,
        isConfirmed = isConfirmed,
        isExpense = isExpense,
    )

    @Test
    fun confirmedTransactionsNeverShowConfirmAlertOnMerge() {
        val prevGeneric = tx(merchant = "WeChat Pay", category = TransactionCategory.OTHER, isConfirmed = true)
        val enriched = prevGeneric.copy(
            merchant = "拼多多平台商户",
            category = TransactionCategory.SHOPPING,
            mergedSources = listOf(CaptureSource.BANK_SMS, CaptureSource.SCREENSHOT_OCR),
        )
        assertEquals(
            CaptureAlertDecision.NOTIFY_SILENT_ENRICH,
            CaptureAlertPolicy.decide(
                isMerged = true,
                previousTransaction = prevGeneric,
                mergedTransaction = enriched,
                alreadyAlerted = true,
            ),
        )

        val prevReal = tx(merchant = "星巴克咖啡", category = TransactionCategory.FOOD, isConfirmed = true)
        val redundantMerge = prevReal.copy(
            mergedSources = listOf(CaptureSource.BANK_SMS, CaptureSource.WECHAT_NOTIFICATION),
        )
        assertEquals(
            CaptureAlertDecision.SUPPRESS,
            CaptureAlertPolicy.decide(
                isMerged = true,
                previousTransaction = prevReal,
                mergedTransaction = redundantMerge,
                alreadyAlerted = true,
            ),
        )
    }

    @Test
    fun pendingTransactionsOnlyReAlertWhenEnrichedWithRealMerchantOrCategory() {
        val prevGeneric = tx(merchant = "WeChat Pay", category = TransactionCategory.OTHER, isConfirmed = false)

        // Already alerted merge with no new merchant/category info -> SUPPRESS.
        assertEquals(
            CaptureAlertDecision.SUPPRESS,
            CaptureAlertPolicy.decide(
                isMerged = true,
                previousTransaction = prevGeneric,
                mergedTransaction = prevGeneric.copy(
                    mergedSources = listOf(CaptureSource.BANK_SMS, CaptureSource.WECHAT_NOTIFICATION),
                ),
                alreadyAlerted = true,
            ),
        )

        // Already alerted merge that upgrades generic merchant -> SHOW_CONFIRM_ALERT.
        assertEquals(
            CaptureAlertDecision.SHOW_CONFIRM_ALERT,
            CaptureAlertPolicy.decide(
                isMerged = true,
                previousTransaction = prevGeneric,
                mergedTransaction = prevGeneric.copy(merchant = "拼多多平台商户"),
                alreadyAlerted = true,
            ),
        )

        // Already alerted merge that upgrades OTHER category -> SHOW_CONFIRM_ALERT.
        assertEquals(
            CaptureAlertDecision.SHOW_CONFIRM_ALERT,
            CaptureAlertPolicy.decide(
                isMerged = true,
                previousTransaction = prevGeneric,
                mergedTransaction = prevGeneric.copy(category = TransactionCategory.SHOPPING),
                alreadyAlerted = true,
            ),
        )

        // Never alerted pending merge -> SHOW_CONFIRM_ALERT.
        assertEquals(
            CaptureAlertDecision.SHOW_CONFIRM_ALERT,
            CaptureAlertPolicy.decide(
                isMerged = true,
                previousTransaction = prevGeneric,
                mergedTransaction = prevGeneric,
                alreadyAlerted = false,
            ),
        )
    }

    @Test
    fun recentDismissedGuardSuppressesMatchingAutoCapturesForFiveMinutes() {
        var now = 1_000_000L
        val guard = RecentDismissedGuard(ttlMs = 300_000L, clockMs = { now })

        val dismissed = tx(originalAmountMinor = 663L, primaryAmountMinor = 610L)
        guard.recordDismissed(dismissed)

        // Same original currency + amount within 5 minutes -> suppressed.
        now += 60_000L
        assertTrue(guard.isRecentlyDismissed(tx(id = "dup-1", originalAmountMinor = 663L, primaryAmountMinor = 615L)))

        // Same primary currency within 1 minor unit -> suppressed.
        assertTrue(
            guard.isRecentlyDismissed(
                tx(id = "dup-2", originalCurrency = CurrencyCode.CNY, originalAmountMinor = 611L, primaryAmountMinor = 611L),
            ),
        )

        // Opposite direction (income vs expense) -> not suppressed.
        assertFalse(guard.isRecentlyDismissed(tx(id = "income", isExpense = false)))

        // After 5 minutes expire -> allowed again.
        now += 240_001L
        assertFalse(guard.isRecentlyDismissed(tx(id = "after-ttl", originalAmountMinor = 663L, primaryAmountMinor = 610L)))
    }
}
