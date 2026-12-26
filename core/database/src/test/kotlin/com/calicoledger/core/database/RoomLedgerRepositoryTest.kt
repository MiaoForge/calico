package com.calicoledger.core.database

import com.calicoledger.core.database.dao.AiInsightDao
import com.calicoledger.core.database.dao.CaptureLogDao
import com.calicoledger.core.database.dao.CurrencyRateDao
import com.calicoledger.core.database.dao.TransactionDao
import com.calicoledger.core.database.entity.AiInsightEntity
import com.calicoledger.core.database.entity.CaptureLogEntity
import com.calicoledger.core.database.entity.CaptureLogStatus
import com.calicoledger.core.database.entity.CurrencyRateEntity
import com.calicoledger.core.database.entity.TransactionEntity
import com.calicoledger.core.database.repository.RoomLedgerRepository
import com.calicoledger.core.database.repository.TransactionRunner
import com.calicoledger.core.model.CaptureSource
import com.calicoledger.core.model.CurrencyCode
import com.calicoledger.core.model.CurrencyRate
import com.calicoledger.core.model.Transaction
import com.calicoledger.core.model.TransactionCategory
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RoomLedgerRepositoryTest {

    private class FakeTransactionDao : TransactionDao {
        private val items = MutableStateFlow<Map<String, TransactionEntity>>(emptyMap())

        override fun observeAllConfirmed(): Flow<List<TransactionEntity>> =
            items.map { map -> map.values.filter { it.isConfirmed }.sortedByDescending { it.timestampEpochMs } }

        override fun observePendingConfirmation(): Flow<List<TransactionEntity>> =
            items.map { map -> map.values.filter { !it.isConfirmed }.sortedByDescending { it.timestampEpochMs } }

        override fun observeInRange(startEpochMs: Long, endEpochMs: Long): Flow<List<TransactionEntity>> =
            items.map { map ->
                map.values
                    .filter { it.timestampEpochMs in startEpochMs..endEpochMs }
                    .sortedByDescending { it.timestampEpochMs }
            }

        override fun observeAll(): Flow<List<TransactionEntity>> =
            items.map { map -> map.values.sortedByDescending { it.timestampEpochMs } }

        override suspend fun getRecentTransactions(minTimestampEpochMs: Long): List<TransactionEntity> =
            items.value.values.filter { it.timestampEpochMs >= minTimestampEpochMs }.sortedByDescending { it.timestampEpochMs }

        override suspend fun getById(id: String): TransactionEntity? = items.value[id]

        override suspend fun upsert(entity: TransactionEntity) {
            items.value = items.value + (entity.id to entity)
        }

        override suspend fun upsertAll(entities: List<TransactionEntity>) {
            items.value = items.value + entities.associateBy { it.id }
        }

        override suspend fun confirmTransaction(id: String): Int {
            val current = items.value[id] ?: return 0
            items.value = items.value + (id to current.copy(isConfirmed = true))
            return 1
        }

        override suspend fun updateCategoryAndNote(id: String, category: String, note: String?): Int {
            val current = items.value[id] ?: return 0
            items.value = items.value + (id to current.copy(category = category, note = note))
            return 1
        }

        override suspend fun updateDetails(id: String, merchant: String, category: String, note: String?): Int {
            val current = items.value[id] ?: return 0
            items.value = items.value + (id to current.copy(merchant = merchant, category = category, note = note))
            return 1
        }

        override suspend fun deleteById(id: String): Int {
            if (id !in items.value) return 0
            items.value = items.value - id
            return 1
        }

        override suspend fun deleteAll() {
            items.value = emptyMap()
        }
    }

    private class FakeCurrencyRateDao : CurrencyRateDao {
        private val items = MutableStateFlow<Map<Pair<String, String>, CurrencyRateEntity>>(emptyMap())

        override fun observeAll(): Flow<List<CurrencyRateEntity>> =
            items.map { map -> map.values.sortedWith(compareBy({ it.baseCurrency }, { it.quoteCurrency })) }

        override suspend fun getAll(): List<CurrencyRateEntity> =
            items.value.values.sortedWith(compareBy({ it.baseCurrency }, { it.quoteCurrency }))

        override suspend fun upsert(entity: CurrencyRateEntity) {
            items.value = items.value + ((entity.baseCurrency to entity.quoteCurrency) to entity)
        }

        override suspend fun upsertAll(entities: List<CurrencyRateEntity>) {
            items.value = items.value + entities.associateBy { it.baseCurrency to it.quoteCurrency }
        }
    }

    private class FakeAiInsightDao : AiInsightDao {
        private val items = MutableStateFlow<Map<String, AiInsightEntity>>(emptyMap())

        override fun observeByMonth(monthKey: String): Flow<AiInsightEntity?> = items.map { it[monthKey] }

        override suspend fun getByMonth(monthKey: String): AiInsightEntity? = items.value[monthKey]

        override suspend fun upsert(entity: AiInsightEntity) {
            items.value = items.value + (entity.monthKey to entity)
        }

        override suspend fun deleteAll() {
            items.value = emptyMap()
        }
    }

    private class FakeCaptureLogDao : CaptureLogDao {
        private val items = MutableStateFlow<List<CaptureLogEntity>>(emptyList())

        override fun observeRecent(limit: Int): Flow<List<CaptureLogEntity>> =
            items.map { list -> list.sortedByDescending { it.timestampEpochMs }.take(limit) }

        override suspend fun insert(entity: CaptureLogEntity) {
            items.value = items.value.filterNot { it.id == entity.id } + entity
        }

        override suspend fun clearAll() {
            items.value = emptyList()
        }
    }

    private var transactionCount = 0
    private val repository = RoomLedgerRepository(
        transactionDao = FakeTransactionDao(),
        currencyRateDao = FakeCurrencyRateDao(),
        aiInsightDao = FakeAiInsightDao(),
        captureLogDao = FakeCaptureLogDao(),
        transactionRunner = object : TransactionRunner {
            override suspend fun <R> runInTransaction(block: suspend () -> R): R {
                transactionCount++
                return block()
            }
        },
    )

    private fun samplePendingTx(id: String = "txn-pending") = Transaction(
        id = id,
        originalAmountMinor = 6800L,
        originalCurrency = CurrencyCode.HKD,
        fxRateSnapshot = "0.9235",
        primaryAmountMinor = 6280L,
        primaryCurrency = CurrencyCode.CNY,
        merchant = "Pacific Coffee",
        category = TransactionCategory.OTHER,
        account = "汇丰银行信用卡 ****3319",
        mergedSources = listOf(CaptureSource.BANK_SMS),
        timestampEpochMs = 1_735_167_000_000L,
        isConfirmed = false,
        isExpense = true,
    )

    @Test
    fun seedsDefaultRatesOnceWithoutOverwritingManualOverride() = runTest {
        assertTrue(repository.ensureDefaultRatesSeeded(nowEpochMs = 1_000L))
        assertEquals(4, repository.getCurrencyRates().size)

        val manualHkd = CurrencyRate(
            baseCurrency = CurrencyCode.HKD,
            quoteCurrency = CurrencyCode.CNY,
            rateDecimal = "0.9500",
            updatedAtEpochMs = 2_000L,
            isManualOverride = true,
        )
        repository.upsertCurrencyRate(manualHkd)

        assertFalse(repository.ensureDefaultRatesSeeded(nowEpochMs = 3_000L))
        val hkdAfter = repository.getCurrencyRates().first { it.baseCurrency == CurrencyCode.HKD }
        assertEquals("0.9500", hkdAfter.rateDecimal)
        assertTrue(hkdAfter.isManualOverride)
    }

    @Test
    fun updatingRatesNeverMutatesHistoricalTransactionSnapshots() = runTest {
        val original = samplePendingTx()
        repository.saveTransaction(original)
        repository.upsertCurrencyRate(
            CurrencyRate(CurrencyCode.HKD, CurrencyCode.CNY, "0.9999", updatedAtEpochMs = 9_000L, isManualOverride = true),
        )

        val loaded = repository.getTransactionById(original.id)
        assertNotNull(loaded)
        assertEquals(6280L, loaded?.primaryAmountMinor)
        assertEquals("0.9235", loaded?.fxRateSnapshot)
    }

    @Test
    fun confirmEditDismissAndImportRunAtomicallyWithLogs() = runTest {
        val tx = samplePendingTx("txn-1")
        val capturedLog = CaptureLogEntity(
            id = "log-1",
            source = CaptureSource.BANK_SMS.name,
            sanitizedPreview = "尾号****3319消费HK$ 68.00",
            status = CaptureLogStatus.CAPTURED.name,
            linkedTransactionId = tx.id,
            timestampEpochMs = 1_735_167_000_000L,
        )

        repository.saveTransactionWithLog(tx, capturedLog)
        assertEquals(1, repository.observePendingTransactions().first().size)
        assertEquals(0, repository.observeConfirmedTransactions().first().size)

        assertTrue(repository.updateTransactionCategoryAndNote(tx.id, TransactionCategory.FOOD, "出差早餐"))
        assertTrue(repository.confirmTransaction(tx.id))
        val confirmed = repository.observeConfirmedTransactions().first()
        assertEquals(1, confirmed.size)
        assertEquals(TransactionCategory.FOOD, confirmed.first().category)
        assertEquals("出差早餐", confirmed.first().note)

        val dismissedLog = capturedLog.copy(id = "log-2", status = CaptureLogStatus.DISMISSED.name)
        assertTrue(repository.dismissTransaction(tx.id, dismissedLog))
        assertNull(repository.getTransactionById(tx.id))

        val batch = listOf(samplePendingTx("b-1"), samplePendingTx("b-2"))
        repository.importTransactions(batch, capturedLog.copy(id = "log-3"))
        assertEquals(2, repository.observeAllTransactions().first().size)
        assertEquals(3, repository.observeRecentCaptureLogs(limit = 10).first().size)
        assertTrue("Expected multi-step mutations to execute inside TransactionRunner", transactionCount >= 4)
    }

    @Test
    fun clearAllLedgerDataClearsTransactionsLogsAndInsightsButKeepsRates() = runTest {
        repository.ensureDefaultRatesSeeded(nowEpochMs = 1_000L)
        repository.saveTransaction(samplePendingTx("t-1"))
        repository.recordCaptureLog(
            CaptureLogEntity(
                id = "log-1",
                source = CaptureSource.BANK_SMS.name,
                sanitizedPreview = "尾号****3319消费HK$ 68.00",
                status = CaptureLogStatus.CAPTURED.name,
                linkedTransactionId = "t-1",
                timestampEpochMs = 1_000L,
            ),
        )
        repository.saveAiInsight(
            AiInsightEntity(
                monthKey = "2026-12",
                summaryText = "本月支出平稳",
                monthlyReportJson = null,
                updatedAtEpochMs = 1_000L,
            ),
        )

        repository.clearAllLedgerData()

        assertTrue(repository.observeAllTransactions().first().isEmpty())
        assertTrue(repository.observeRecentCaptureLogs(limit = 10).first().isEmpty())
        assertNull(repository.getAiInsight("2026-12"))
        assertEquals(4, repository.getCurrencyRates().size)
    }
}
