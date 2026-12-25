package com.calicoledger.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.calicoledger.core.database.entity.CaptureLogEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface CaptureLogDao {
    @Query("SELECT * FROM capture_logs ORDER BY timestampEpochMs DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<CaptureLogEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: CaptureLogEntity)

    @Query("DELETE FROM capture_logs")
    suspend fun clearAll()
}
