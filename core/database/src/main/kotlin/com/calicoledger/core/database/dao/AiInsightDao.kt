package com.calicoledger.core.database.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.calicoledger.core.database.entity.AiInsightEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface AiInsightDao {
    @Query("SELECT * FROM ai_insights WHERE monthKey = :monthKey LIMIT 1")
    fun observeByMonth(monthKey: String): Flow<AiInsightEntity?>

    @Query("SELECT * FROM ai_insights WHERE monthKey = :monthKey LIMIT 1")
    suspend fun getByMonth(monthKey: String): AiInsightEntity?

    @Upsert
    suspend fun upsert(entity: AiInsightEntity)

    @Query("DELETE FROM ai_insights")
    suspend fun deleteAll()
}
