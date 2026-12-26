package com.calicoledger.core.database.repository

import com.calicoledger.core.database.entity.AiInsightEntity
import com.calicoledger.core.database.entity.CaptureLogEntity
import com.calicoledger.core.model.CurrencyRate
import com.calicoledger.core.model.Transaction
import com.calicoledger.core.model.TransactionCategory
import kotlinx.coroutines.flow.Flow

interface LedgerRepository {
    fun observeConfirmedTransactions(): Flow<List<Transaction>>
    fun observePendingTransactions(): Flow<List<Transaction>>
    fun observeTransactionsInRange(startEpochMs: Long, endEpochMs: Long): Flow<List<Transaction>>
    fun observeAllTransactions(): Flow<List<Transaction>>

    suspend fun getRecentTransactions(minTimestampEpochMs: Long): List<Transaction>
    suspend fun getTransactionById(id: String): Transaction?

    suspend fun saveTransaction(transaction: Transaction)
    suspend fun saveTransactionWithLog(transaction: Transaction, log: CaptureLogEntity)
    suspend fun confirmTransaction(id: String, log: CaptureLogEntity? = null): Boolean
    suspend fun updateTransactionCategoryAndNote(id: String, category: TransactionCategory, note: String?): Boolean
    suspend fun updateTransactionDetails(
        id: String,
        merchant: String,
        category: TransactionCategory,
        note: String?,
    ): Boolean
    suspend fun dismissTransaction(id: String, log: CaptureLogEntity? = null): Boolean
    suspend fun deleteTransaction(id: String): Boolean
    suspend fun importTransactions(transactions: List<Transaction>, log: CaptureLogEntity? = null)

    fun observeCurrencyRates(): Flow<List<CurrencyRate>>
    suspend fun getCurrencyRates(): List<CurrencyRate>
    suspend fun ensureDefaultRatesSeeded(nowEpochMs: Long): Boolean
    suspend fun upsertCurrencyRate(rate: CurrencyRate)
    suspend fun upsertCurrencyRates(rates: List<CurrencyRate>)

    fun observeAiInsight(monthKey: String): Flow<AiInsightEntity?>
    suspend fun getAiInsight(monthKey: String): AiInsightEntity?
    suspend fun saveAiInsight(entity: AiInsightEntity)

    fun observeRecentCaptureLogs(limit: Int = 50): Flow<List<CaptureLogEntity>>
    suspend fun recordCaptureLog(log: CaptureLogEntity)
    suspend fun clearCaptureLogs()
    suspend fun clearAllLedgerData()
}
