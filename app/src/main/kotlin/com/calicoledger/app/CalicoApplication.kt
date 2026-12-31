package com.calicoledger.app

import android.app.Application
import android.os.Build
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.calicoledger.app.capture.AutoScreenshotWatcher
import com.calicoledger.app.data.AppForegroundTracker
import com.calicoledger.app.data.CaptureIngestionManager
import com.calicoledger.app.data.UserPreferencesRepository
import com.calicoledger.app.work.CalicoWorkScheduler
import com.calicoledger.capture.base.CalicoNotificationListenerService
import com.calicoledger.capture.base.CaptureDiagRecorder
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class CalicoApplication : Application(), Configuration.Provider {

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    @Inject
    lateinit var captureIngestionManager: CaptureIngestionManager

    @Inject
    lateinit var appForegroundTracker: AppForegroundTracker

    @Inject
    lateinit var autoScreenshotWatcher: AutoScreenshotWatcher

    @Inject
    lateinit var preferencesRepository: UserPreferencesRepository

    @Inject
    lateinit var diagRecorder: CaptureDiagRecorder

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

    override fun onCreate() {
        super.onCreate()
        installCrashRecorder()
        diagRecorder.record(
            "app start v=${BuildConfig.VERSION_NAME} code=${BuildConfig.VERSION_CODE} " +
                "store=${BuildConfig.IS_STORE_COMPLIANT} api=${Build.VERSION.SDK_INT}",
        )
        appScope.launch {
            preferencesRepository.preferences
                .map { it.diagLoggingEnabled }
                .distinctUntilChanged()
                .collect { enabled ->
                    diagRecorder.setEnabled(enabled)
                }
        }
        registerActivityLifecycleCallbacks(appForegroundTracker)
        captureIngestionManager.start(appScope)
        autoScreenshotWatcher.start(appScope)
        CalicoNotificationListenerService.requestRebindIfEnabled(this)
        CalicoWorkScheduler.schedulePeriodicJobs(this)
    }

    private fun installCrashRecorder() {
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            // Privacy-safe crash summary only: NEVER log throwable.message.
            val safeFrames = throwable.stackTrace
                .take(5)
                .joinToString(separator = " <- ") { frame ->
                    "${frame.className}.${frame.methodName}:${frame.lineNumber}"
                }
            runCatching {
                diagRecorder.record(
                    "crash thread=${thread.name} ex=${throwable.javaClass.simpleName} frames=$safeFrames",
                )
            }
            previousHandler?.uncaughtException(thread, throwable)
        }
    }
}
