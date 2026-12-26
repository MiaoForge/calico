package com.calicoledger.app.update

import android.content.Intent
import kotlinx.coroutines.flow.Flow
import java.io.File

sealed interface UpdateCheckResult {
    data class UpToDate(val currentVersion: String) : UpdateCheckResult
    data class Available(val candidate: UpdateCandidate) : UpdateCheckResult
    data class Error(val messageZh: String) : UpdateCheckResult
}

sealed interface UpdateDownloadState {
    data object Idle : UpdateDownloadState
    data class Downloading(
        val progressPercent: Int,
        val downloadedBytes: Long,
        val totalBytes: Long,
    ) : UpdateDownloadState

    data object Verifying : UpdateDownloadState
    data class ReadyToInstall(val apkFile: File) : UpdateDownloadState
    data class Failed(val messageZh: String) : UpdateDownloadState
}

interface AppUpdateManager {
    val isSelfUpdateSupported: Boolean

    suspend fun checkForUpdate(includePrerelease: Boolean): UpdateCheckResult

    fun downloadAndVerifyApk(candidate: UpdateCandidate): Flow<UpdateDownloadState>

    fun canRequestPackageInstalls(): Boolean

    fun createUnknownSourcesSettingsIntent(): Intent?

    fun createInstallApkIntent(apkFile: File): Intent?
}
