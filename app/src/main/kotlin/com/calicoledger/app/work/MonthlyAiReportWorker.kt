package com.calicoledger.app.work

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.calicoledger.app.data.UserPreferencesRepository
import com.calicoledger.core.ai.AiInsightsEngine
import com.calicoledger.core.database.entity.toInsightEntity
import com.calicoledger.core.database.repository.LedgerRepository
import com.calicoledger.core.model.CurrencyConverter
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.flow.first
import java.time.YearMonth
import java.time.ZoneId

@HiltWorker
class MonthlyAiReportWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val ledgerRepository: LedgerRepository,
    private val preferencesRepository: UserPreferencesRepository,
    private val aiInsightsEngine: AiInsightsEngine,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        val currentMonth = YearMonth.now(zone)
        val previousMonth = currentMonth.minusMonths(1)

        val currentStart = currentMonth.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val currentEnd = currentMonth.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1L
        val prevStart = previousMonth.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val prevEnd = currentStart - 1L

        val prefs = preferencesRepository.current()
        val rates = ledgerRepository.getCurrencyRates()
        val converter = CurrencyConverter(rates, pivotCurrency = prefs.primaryCurrency)
        val currentTxns = ledgerRepository.observeTransactionsInRange(currentStart, currentEnd).first()
            .filter { it.isConfirmed }
        val prevTxns = ledgerRepository.observeTransactionsInRange(prevStart, prevEnd).first()
            .filter { it.isConfirmed }

        val result = aiInsightsEngine.generateMonthlyInsight(
            monthKey = currentMonth.toString(),
            currentMonthTxns = currentTxns,
            previousMonthTxns = prevTxns,
            primaryCurrency = prefs.primaryCurrency,
            secondaryCurrency = prefs.secondaryCurrency,
            converter = converter,
            generatedAtEpochMs = now,
        )
        ledgerRepository.saveAiInsight(result.report.toInsightEntity(updatedAtEpochMs = now))
        return Result.success()
    }
}
