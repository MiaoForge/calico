package com.calicoledger.app

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.calicoledger.app.data.AppForegroundTracker
import com.calicoledger.app.data.CaptureIngestionManager
import com.calicoledger.app.work.CalicoWorkScheduler
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import javax.inject.Inject

@HiltAndroidApp
class CalicoApplication : Application(), Configuration.Provider {

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    @Inject
    lateinit var captureIngestionManager: CaptureIngestionManager

    @Inject
    lateinit var appForegroundTracker: AppForegroundTracker

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

    override fun onCreate() {
        super.onCreate()
        registerActivityLifecycleCallbacks(appForegroundTracker)
        captureIngestionManager.start(appScope)
        CalicoWorkScheduler.schedulePeriodicJobs(this)
    }
}
