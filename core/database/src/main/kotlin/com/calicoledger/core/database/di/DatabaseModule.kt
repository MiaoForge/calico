package com.calicoledger.core.database.di

import android.content.Context
import androidx.room.Room
import com.calicoledger.core.database.CalicoDatabase
import com.calicoledger.core.database.dao.AiInsightDao
import com.calicoledger.core.database.dao.CaptureLogDao
import com.calicoledger.core.database.dao.CurrencyRateDao
import com.calicoledger.core.database.dao.TransactionDao
import com.calicoledger.core.database.repository.LedgerRepository
import com.calicoledger.core.database.repository.RoomLedgerRepository
import com.calicoledger.core.database.repository.RoomTransactionRunner
import com.calicoledger.core.database.repository.TransactionRunner
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideCalicoDatabase(
        @ApplicationContext context: Context,
    ): CalicoDatabase = Room.databaseBuilder(
        context,
        CalicoDatabase::class.java,
        CalicoDatabase.DATABASE_NAME,
    )
        .addMigrations(*CalicoDatabase.MIGRATIONS)
        .build()

    @Provides
    fun provideTransactionDao(database: CalicoDatabase): TransactionDao =
        database.transactionDao()

    @Provides
    fun provideCurrencyRateDao(database: CalicoDatabase): CurrencyRateDao =
        database.currencyRateDao()

    @Provides
    fun provideAiInsightDao(database: CalicoDatabase): AiInsightDao =
        database.aiInsightDao()

    @Provides
    fun provideCaptureLogDao(database: CalicoDatabase): CaptureLogDao =
        database.captureLogDao()

    @Provides
    @Singleton
    fun provideTransactionRunner(database: CalicoDatabase): TransactionRunner =
        RoomTransactionRunner(database)
}

@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryModule {

    @Binds
    @Singleton
    abstract fun bindLedgerRepository(
        impl: RoomLedgerRepository,
    ): LedgerRepository
}
