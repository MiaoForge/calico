package com.calicoledger.core.database.repository

import com.calicoledger.core.database.dao.AiInsightDao
import com.calicoledger.core.database.dao.CaptureLogDao
import com.calicoledger.core.database.dao.CurrencyRateDao
import com.calicoledger.core.database.dao.TransactionDao
import com.calicoledger.core.database.entity.AiInsightEntity
import com.calicoledger.core.database.entity.CaptureLogEntity
import com.calicoledger.core.database.entity.toDomain
import com.calicoledger.core.database.entity.toEntity
import com.calicoledger.core.model.CurrencyRate
import com.calicoledger.core.model.Transaction
import com.calicoledger.core.model.TransactionCategory
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RoomLedgerRepository @Inject constructor(
    private val transactionDao: TransactionDao,
    private val currencyRateDao: CurrencyRateDao,
    private val aiInsightDao: AiInsightDao,
    private val captureLogDao: CaptureLogDao,
    private val transactionRunner: TransactionRunner,
) : LedgerRepository {

    override fun observeConfirmedTransactions(): Flow<List<Transaction>> =
        transactionDao.observeAllConfirmed().map { entities -> entities.map { it.toDomain() } }

    override fun observePendingTransactions(): Flow<List<Transaction>> =
        transactionDao.observePendingConfirmation().map { entities -> entities.map { it.toDomain() } }

    override fun observeTransactionsInRange(startEpochMs: Long, endEpochMs: Long): Flow<List<Transaction>> =
        transactionDao.observeInRange(startEpochMs, endEpochMs).map { entities -> entities.map { it.toDomain() } }

    override fun observeAllTransactions(): Flow<List<Transaction>> =
        transactionDao.observeAll().map { entities -> entities.map { it.toDomain() } }

    override suspend fun getRecentTransactions(minTimestampEpochMs: Long): List<Transaction> =
        transactionDao.getRecentTransactions(minTimestampEpochMs).map { it.toDomain() }

    override suspend fun getTransactionById(id: String): Transaction? =
        transactionDao.getById(id)?.toDomain()

    override suspend fun saveTransaction(transaction: Transaction) {
        transactionDao.upsert(transaction.toEntity())
    }

    override suspend fun saveTransactionWithLog(transaction: Transaction, log: CaptureLogEntity) {
        transactionRunner.runInTransaction {
            transactionDao.upsert(transaction.toEntity())
            captureLogDao.insert(log)
        }
    }

    override suspend fun confirmTransaction(id: String, log: CaptureLogEntity?): Boolean =
        transactionRunner.runInTransaction {
            val updated = transactionDao.confirmTransaction(id) > 0
            if (updated && log != null) {
                captureLogDao.insert(log)
            }
            updated
        }

    override suspend fun updateTransactionCategoryAndNote(
        id: String,
        category: TransactionCategory,
        note: String?,
    ): Boolean = transactionDao.updateCategoryAndNote(id, category.name, note) > 0

    override suspend fun updateTransactionDetails(
        id: String,
        merchant: String,
        category: TransactionCategory,
        note: String?,
    ): Boolean = transactionDao.updateDetails(id, merchant, category.name, note) > 0

    override suspend fun dismissTransaction(id: String, log: CaptureLogEntity?): Boolean =
        transactionRunner.runInTransaction {
            val deleted = transactionDao.deleteById(id) > 0
            if (log != null) {
                captureLogDao.insert(log)
            }
            deleted
        }

    override suspend fun deleteTransaction(id: String): Boolean =
        transactionDao.deleteById(id) > 0

    override suspend fun importTransactions(transactions: List<Transaction>, log: CaptureLogEntity?) {
        if (transactions.isEmpty() && log == null) return
        transactionRunner.runInTransaction {
            if (transactions.isNotEmpty()) {
                transactionDao.upsertAll(transactions.map { it.toEntity() })
            }
            if (log != null) {
                captureLogDao.insert(log)
            }
        }
    }

    override fun observeCurrencyRates(): Flow<List<CurrencyRate>> =
        currencyRateDao.observeAll().map { entities -> entities.map { it.toDomain() } }

    override suspend fun getCurrencyRates(): List<CurrencyRate> =
        currencyRateDao.getAll().map { it.toDomain() }

    override suspend fun ensureDefaultRatesSeeded(nowEpochMs: Long): Boolean =
        transactionRunner.runInTransaction {
            val existingPairs = currencyRateDao.getAll()
                .map { it.baseCurrency to it.quoteCurrency }
                .toSet()
            val missing = DefaultCurrencyRates.seedRates(nowEpochMs)
                .filter { (it.baseCurrency.code to it.quoteCurrency.code) !in existingPairs }
            if (missing.isEmpty()) {
                false
            } else {
                currencyRateDao.upsertAll(missing.map { it.toEntity() })
                true
            }
        }

    // Updating exchange rates only writes currency_rates and never mutates historical transactions.
    override suspend fun upsertCurrencyRate(rate: CurrencyRate) {
        currencyRateDao.upsert(rate.toEntity())
    }

    override suspend fun upsertCurrencyRates(rates: List<CurrencyRate>) {
        if (rates.isEmpty()) return
        currencyRateDao.upsertAll(rates.map { it.toEntity() })
    }

    override fun observeAiInsight(monthKey: String): Flow<AiInsightEntity?> =
        aiInsightDao.observeByMonth(monthKey)

    override suspend fun getAiInsight(monthKey: String): AiInsightEntity? =
        aiInsightDao.getByMonth(monthKey)

    override suspend fun saveAiInsight(entity: AiInsightEntity) {
        aiInsightDao.upsert(entity)
    }

    override fun observeRecentCaptureLogs(limit: Int): Flow<List<CaptureLogEntity>> =
        captureLogDao.observeRecent(limit)

    override suspend fun recordCaptureLog(log: CaptureLogEntity) {
        captureLogDao.insert(log)
    }

    override suspend fun clearCaptureLogs() {
        captureLogDao.clearAll()
    }

    override suspend fun clearAllLedgerData() {
        transactionRunner.runInTransaction {
            transactionDao.deleteAll()
            captureLogDao.clearAll()
            aiInsightDao.deleteAll()
        }
    }
}
