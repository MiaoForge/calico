package com.calicoledger.core.database

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import com.calicoledger.core.database.dao.AiInsightDao
import com.calicoledger.core.database.dao.CaptureLogDao
import com.calicoledger.core.database.dao.CurrencyRateDao
import com.calicoledger.core.database.dao.TransactionDao
import com.calicoledger.core.database.entity.AiInsightEntity
import com.calicoledger.core.database.entity.CaptureLogEntity
import com.calicoledger.core.database.entity.CurrencyRateEntity
import com.calicoledger.core.database.entity.TransactionEntity

@Database(
    entities = [
        TransactionEntity::class,
        CurrencyRateEntity::class,
        AiInsightEntity::class,
        CaptureLogEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class CalicoDatabase : RoomDatabase() {
    abstract fun transactionDao(): TransactionDao
    abstract fun currencyRateDao(): CurrencyRateDao
    abstract fun aiInsightDao(): AiInsightDao
    abstract fun captureLogDao(): CaptureLogDao

    companion object {
        const val DATABASE_NAME: String = "calico_ledger.db"

        // Register explicit, tested schema migrations here when incrementing database version.
        val MIGRATIONS: Array<Migration> = emptyArray()
    }
}
