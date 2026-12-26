package com.calicoledger.core.database.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.calicoledger.core.database.entity.TransactionEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface TransactionDao {
    @Query("SELECT * FROM transactions WHERE isConfirmed = 1 ORDER BY timestampEpochMs DESC")
    fun observeAllConfirmed(): Flow<List<TransactionEntity>>

    @Query("SELECT * FROM transactions WHERE isConfirmed = 0 ORDER BY timestampEpochMs DESC")
    fun observePendingConfirmation(): Flow<List<TransactionEntity>>

    @Query(
        """
        SELECT * FROM transactions
        WHERE timestampEpochMs >= :startEpochMs AND timestampEpochMs <= :endEpochMs
        ORDER BY timestampEpochMs DESC
        """,
    )
    fun observeInRange(startEpochMs: Long, endEpochMs: Long): Flow<List<TransactionEntity>>

    @Query("SELECT * FROM transactions ORDER BY timestampEpochMs DESC")
    fun observeAll(): Flow<List<TransactionEntity>>

    @Query(
        """
        SELECT * FROM transactions
        WHERE timestampEpochMs >= :minTimestampEpochMs
        ORDER BY timestampEpochMs DESC
        """,
    )
    suspend fun getRecentTransactions(minTimestampEpochMs: Long): List<TransactionEntity>

    @Query("SELECT * FROM transactions WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): TransactionEntity?

    @Upsert
    suspend fun upsert(entity: TransactionEntity)

    @Upsert
    suspend fun upsertAll(entities: List<TransactionEntity>)

    @Query("UPDATE transactions SET isConfirmed = 1 WHERE id = :id")
    suspend fun confirmTransaction(id: String): Int

    @Query("UPDATE transactions SET category = :category, note = :note WHERE id = :id")
    suspend fun updateCategoryAndNote(id: String, category: String, note: String?): Int

    @Query("UPDATE transactions SET merchant = :merchant, category = :category, note = :note WHERE id = :id")
    suspend fun updateDetails(id: String, merchant: String, category: String, note: String?): Int

    @Query("DELETE FROM transactions WHERE id = :id")
    suspend fun deleteById(id: String): Int

    @Query("DELETE FROM transactions")
    suspend fun deleteAll()
}
