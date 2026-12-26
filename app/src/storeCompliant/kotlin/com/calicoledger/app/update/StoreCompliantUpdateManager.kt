package com.calicoledger.app.update

import android.content.Intent
import com.calicoledger.app.BuildConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class StoreCompliantUpdateManager @Inject constructor() : AppUpdateManager {
    override val isSelfUpdateSupported: Boolean = false

    override suspend fun checkForUpdate(includePrerelease: Boolean): UpdateCheckResult =
        UpdateCheckResult.UpToDate(BuildConfig.VERSION_NAME)

    override fun downloadAndVerifyApk(candidate: UpdateCandidate): Flow<UpdateDownloadState> =
        flowOf(UpdateDownloadState.Failed("当前版本不支持应用内安装，请通过应用商店更新"))

    override fun canRequestPackageInstalls(): Boolean = false

    override fun createUnknownSourcesSettingsIntent(): Intent? = null

    override fun createInstallApkIntent(apkFile: File): Intent? = null
}
