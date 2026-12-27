package com.calicoledger.app.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import com.calicoledger.app.BuildConfig
import com.calicoledger.capture.base.CaptureDiagRecorder
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class GitHubAppUpdateManager @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val diagRecorder: CaptureDiagRecorder,
) : AppUpdateManager {

    override val isSelfUpdateSupported: Boolean = true

    private val json = Json { ignoreUnknownKeys = true }
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()
    private val downloadClient = httpClient.newBuilder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    override suspend fun checkForUpdate(includePrerelease: Boolean): UpdateCheckResult =
        withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url(RELEASES_API_URL)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "CalicoLedger/${BuildConfig.VERSION_NAME}")
                .build()

            try {
                httpClient.newCall(request).execute().use { response ->
                    when {
                        response.code == 404 -> {
                            diagRecorder.record("update check rc=$includePrerelease result=HTTP_404")
                            return@withContext UpdateCheckResult.Error("暂未找到发布记录，请稍后再试")
                        }

                        response.code == 403 -> {
                            diagRecorder.record("update check rc=$includePrerelease result=HTTP_403")
                            return@withContext UpdateCheckResult.Error("访问频率受限，请稍后再试")
                        }

                        !response.isSuccessful -> {
                            diagRecorder.record("update check rc=$includePrerelease result=HTTP_${response.code}")
                            return@withContext UpdateCheckResult.Error("检查更新失败，请稍后重试")
                        }
                    }

                    val body = response.body.string()
                    val releases = json.decodeFromString<List<GitHubReleaseDto>>(body)
                    val candidate = selectLatestUpdate(
                        currentVersionName = BuildConfig.VERSION_NAME,
                        releases = releases,
                        includePrerelease = includePrerelease,
                    )
                    if (candidate != null) {
                        diagRecorder.record("update check rc=$includePrerelease result=AVAILABLE tag=${candidate.tagName}")
                        UpdateCheckResult.Available(candidate)
                    } else {
                        diagRecorder.record("update check rc=$includePrerelease result=UP_TO_DATE")
                        UpdateCheckResult.UpToDate(BuildConfig.VERSION_NAME)
                    }
                }
            } catch (_: IOException) {
                diagRecorder.record("update check rc=$includePrerelease result=IO_ERROR")
                UpdateCheckResult.Error("网络连接失败，请检查网络后重试")
            } catch (_: SerializationException) {
                diagRecorder.record("update check rc=$includePrerelease result=PARSE_ERROR")
                UpdateCheckResult.Error("检查更新失败，请稍后重试")
            } catch (_: IllegalArgumentException) {
                diagRecorder.record("update check rc=$includePrerelease result=PARSE_ERROR")
                UpdateCheckResult.Error("检查更新失败，请稍后重试")
            } catch (_: Exception) {
                diagRecorder.record("update check rc=$includePrerelease result=PARSE_ERROR")
                UpdateCheckResult.Error("检查更新失败，请稍后重试")
            }
        }

    override fun downloadAndVerifyApk(candidate: UpdateCandidate): Flow<UpdateDownloadState> = flow {
        val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
        val targetFile = File(updatesDir, candidate.apkAssetName)
        if (targetFile.exists()) targetFile.delete()

        val downloadRequest = Request.Builder()
            .url(candidate.apkDownloadUrl)
            .header("User-Agent", "CalicoLedger/${BuildConfig.VERSION_NAME}")
            .build()

        try {
            diagRecorder.record("update download start tag=${candidate.tagName} size=${candidate.apkSizeBytes}")
            emit(UpdateDownloadState.Downloading(progressPercent = 0, downloadedBytes = 0L, totalBytes = candidate.apkSizeBytes))
            downloadClient.newCall(downloadRequest).execute().use { response ->
                if (!response.isSuccessful) {
                    diagRecorder.record("update download fail tag=${candidate.tagName} reason=HTTP_${response.code}")
                    emit(UpdateDownloadState.Failed("下载失败（HTTP ${response.code}），请稍后重试"))
                    return@flow
                }
                val body = response.body
                val totalBytes = body.contentLength().takeIf { it > 0L } ?: candidate.apkSizeBytes
                var downloadedBytes = 0L
                var lastReportedPercent = -1

                body.byteStream().use { input ->
                    targetFile.outputStream().use { output ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            downloadedBytes += read
                            val percent = if (totalBytes > 0L) {
                                ((downloadedBytes * 100L) / totalBytes).toInt().coerceIn(0, 100)
                            } else {
                                0
                            }
                            if (percent != lastReportedPercent) {
                                lastReportedPercent = percent
                                emit(UpdateDownloadState.Downloading(percent, downloadedBytes, totalBytes))
                            }
                        }
                        output.flush()
                    }
                }
            }

            emit(UpdateDownloadState.Verifying)
            val checksumsUrl = candidate.checksumsDownloadUrl
            if (checksumsUrl != null) {
                val checksumText = fetchText(checksumsUrl)
                if (checksumText == null) {
                    targetFile.delete()
                    diagRecorder.record("update verify fail tag=${candidate.tagName} reason=CHECKSUM_FETCH")
                    emit(UpdateDownloadState.Failed("校验文件获取失败，请重新下载"))
                    return@flow
                }
                val expectedHash = parseSha256FromChecksums(checksumText, candidate.apkAssetName)
                if (expectedHash == null) {
                    targetFile.delete()
                    diagRecorder.record("update verify fail tag=${candidate.tagName} reason=CHECKSUM_MISSING")
                    emit(UpdateDownloadState.Failed("安装包校验信息缺失，请重新下载"))
                    return@flow
                }
                val actualHash = computeSha256(targetFile)
                if (!actualHash.equals(expectedHash, ignoreCase = true)) {
                    targetFile.delete()
                    diagRecorder.record("update verify fail tag=${candidate.tagName} reason=SHA256_MISMATCH")
                    emit(UpdateDownloadState.Failed("安装包校验失败，请重新下载"))
                    return@flow
                }
            }

            diagRecorder.record("update download ready tag=${candidate.tagName} bytes=${targetFile.length()}")
            emit(UpdateDownloadState.ReadyToInstall(targetFile))
        } catch (_: IOException) {
            targetFile.delete()
            diagRecorder.record("update download fail tag=${candidate.tagName} reason=IO_ERROR")
            emit(UpdateDownloadState.Failed("下载中断，请检查网络后重试"))
        } catch (_: Exception) {
            targetFile.delete()
            diagRecorder.record("update download fail tag=${candidate.tagName} reason=UNEXPECTED")
            emit(UpdateDownloadState.Failed("更新下载失败，请稍后重试"))
        }
    }.flowOn(Dispatchers.IO)

    override fun canRequestPackageInstalls(): Boolean = runCatching {
        context.packageManager.canRequestPackageInstalls()
    }.getOrDefault(false)

    override fun createUnknownSourcesSettingsIntent(): Intent =
        Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}"),
        )

    override fun createInstallApkIntent(apkFile: File): Intent? = runCatching {
        val apkUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile,
        )
        Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(apkUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }.getOrNull()

    private fun fetchText(url: String): String? = runCatching {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "CalicoLedger/${BuildConfig.VERSION_NAME}")
            .build()
        httpClient.newCall(request).execute().use { response ->
            if (response.isSuccessful) response.body.string() else null
        }
    }.getOrNull()

    private fun computeSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private companion object {
        const val RELEASES_API_URL = "https://api.github.com/repos/MiaoForge/calico/releases?per_page=15"
    }
}
