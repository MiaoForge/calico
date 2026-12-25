package com.calicoledger.app.work

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

object CalicoWorkScheduler {
    private const val FX_RATE_SYNC_WORK_NAME = "calico_fx_rate_sync"
    private const val MONTHLY_AI_REPORT_WORK_NAME = "calico_monthly_ai_report"

    fun schedulePeriodicJobs(context: Context) {
        val workManager = WorkManager.getInstance(context)

        val fxRequest = PeriodicWorkRequestBuilder<FxRateSyncWorker>(1, TimeUnit.DAYS)
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build(),
            )
            .build()
        workManager.enqueueUniquePeriodicWork(
            FX_RATE_SYNC_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            fxRequest,
        )

        val reportRequest = PeriodicWorkRequestBuilder<MonthlyAiReportWorker>(7, TimeUnit.DAYS)
            .build()
        workManager.enqueueUniquePeriodicWork(
            MONTHLY_AI_REPORT_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            reportRequest,
        )
    }
}
