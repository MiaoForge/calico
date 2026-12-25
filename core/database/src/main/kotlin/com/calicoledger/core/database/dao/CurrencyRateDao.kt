package com.calicoledger.core.database.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.calicoledger.core.database.entity.CurrencyRateEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface CurrencyRateDao {
    @Query("SELECT * FROM currency_rates ORDER BY baseCurrency ASC, quoteCurrency ASC")
    fun observeAll(): Flow<List<CurrencyRateEntity>>

    @Query("SELECT * FROM currency_rates ORDER BY baseCurrency ASC, quoteCurrency ASC")
    suspend fun getAll(): List<CurrencyRateEntity>

    @Upsert
    suspend fun upsert(entity: CurrencyRateEntity)

    @Upsert
    suspend fun upsertAll(entities: List<CurrencyRateEntity>)
}
