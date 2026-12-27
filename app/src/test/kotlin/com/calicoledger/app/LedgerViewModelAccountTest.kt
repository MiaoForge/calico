package com.calicoledger.app

import com.calicoledger.app.data.CaptureIngestionManager
import com.calicoledger.app.data.ManualAccountOptions
import com.calicoledger.app.data.PendingCapturePreview
import com.calicoledger.app.data.UserPreferences
import com.calicoledger.app.data.UserPreferencesRepository
import com.calicoledger.app.ui.components.CalicoToastManager
import com.calicoledger.app.ui.ledger.LedgerViewModel
import com.calicoledger.core.database.repository.LedgerRepository
import com.calicoledger.core.model.CaptureSource
import com.calicoledger.core.model.CurrencyCode
import com.calicoledger.core.model.CurrencyRate
import com.calicoledger.core.model.Transaction
import com.calicoledger.core.model.TransactionCategory
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LedgerViewModelAccountTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun sampleTx(
        id: String,
        account: String,
        isConfirmed: Boolean = true,
    ) = Transaction(
        id = id,
        originalAmountMinor = 4250L,
        originalCurrency = CurrencyCode.CNY,
        fxRateSnapshot = "1",
        primaryAmountMinor = 4250L,
        primaryCurrency = CurrencyCode.CNY,
        merchant = "星巴克",
        category = TransactionCategory.FOOD,
        account = account,
        mergedSources = listOf(CaptureSource.MANUAL),
        timestampEpochMs = 1_766_000_000_000L,
        isConfirmed = isConfirmed,
        isExpense = true,
    )

    @Test
    fun exposesMergedAccountsAndPersistsNewCustomAccount() = runTest(testDispatcher) {
        val confirmedFlow = MutableStateFlow(
            listOf(
                sampleTx("tx-1", account = "花呗"),
                sampleTx("tx-2", account = "微信零钱"),
                sampleTx("tx-3", account = "   "),
            ),
        )
        val pendingFlow = MutableStateFlow(
            listOf(sampleTx("tx-p1", account = "招商银行信用卡 ****8842", isConfirmed = false)),
        )
        val ratesFlow = MutableStateFlow(
            listOf(CurrencyRate(CurrencyCode.HKD, CurrencyCode.CNY, "0.9235", updatedAtEpochMs = 1_000L)),
        )
        val prefsFlow = MutableStateFlow(UserPreferences(customAccounts = listOf("八达通")))
        val previewFlow = MutableStateFlow<PendingCapturePreview?>(null)

        val ledgerRepository = mockk<LedgerRepository>(relaxed = true)
        every { ledgerRepository.observeConfirmedTransactions() } returns confirmedFlow
        every { ledgerRepository.observePendingTransactions() } returns pendingFlow
        every { ledgerRepository.observeCurrencyRates() } returns ratesFlow

        val preferencesRepository = mockk<UserPreferencesRepository>(relaxed = true)
        every { preferencesRepository.preferences } returns prefsFlow
        coEvery { preferencesRepository.addCustomAccount(any()) } answers {
            val candidate = firstArg<String>()
            prefsFlow.value = prefsFlow.value.copy(
                customAccounts = ManualAccountOptions.addCustomAccount(
                    prefsFlow.value.customAccounts,
                    candidate,
                ),
            )
        }

        val ingestionManager = mockk<CaptureIngestionManager>(relaxed = true)
        every { ingestionManager.latestPendingPreview } returns previewFlow

        val toastManager = CalicoToastManager()
        val viewModel = LedgerViewModel(
            ledgerRepository = ledgerRepository,
            preferencesRepository = preferencesRepository,
            ingestionManager = ingestionManager,
            toastManager = toastManager,
        )

        val collectJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect()
        }
        advanceUntilIdle()

        assertEquals(
            listOf(
                "微信零钱",
                "支付宝余额",
                "银行卡",
                "现金",
                "八达通",
                "花呗",
                "招商银行信用卡 ****8842",
            ),
            viewModel.uiState.value.availableAccounts,
        )

        // Blank custom account is ignored
        viewModel.addCustomAccount("   ")
        advanceUntilIdle()
        coVerify(exactly = 0) { preferencesRepository.addCustomAccount(any()) }

        // Adding a new custom account trims whitespace, persists it, and surfaces it in uiState
        viewModel.addCustomAccount("  中银   借记卡  ")
        advanceUntilIdle()
        coVerify(exactly = 1) { preferencesRepository.addCustomAccount("中银 借记卡") }
        assertTrue("中银 借记卡" in viewModel.uiState.value.availableAccounts)

        // Manual save with blank account falls back to default first available account ("微信零钱")
        val savedSlot = slot<Transaction>()
        coEvery { ledgerRepository.saveTransaction(capture(savedSlot)) } returns Unit
        val saved = viewModel.saveManualTransaction(
            isExpense = true,
            currency = CurrencyCode.CNY,
            amountText = "28.50",
            merchant = "拉面店",
            category = TransactionCategory.FOOD,
            account = "   ",
            note = null,
            timestampEpochMs = 1_766_000_000_000L,
        )
        advanceUntilIdle()

        assertTrue(saved)
        assertEquals("微信零钱", savedSlot.captured.account)

        collectJob.cancel()
    }
}
