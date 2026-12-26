package com.calicoledger.app.capture

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import com.calicoledger.app.data.UserPreferencesRepository
import com.calicoledger.capture.base.CaptureChannelType
import com.calicoledger.capture.base.CaptureDiagRecorder
import com.calicoledger.capture.base.CaptureEventBus
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MediaStoreAutoScreenshotWatcher @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val preferencesRepository: UserPreferencesRepository,
    private val ocrEngine: MlKitScreenshotOcrEngine,
    private val eventBus: CaptureEventBus,
    private val diagRecorder: CaptureDiagRecorder,
) : AutoScreenshotWatcher {

    private var watchJob: Job? = null
    private var appScope: CoroutineScope? = null
    private var registeredObserver: ContentObserver? = null

    private val recentIdsLock = Any()
    private val processedMediaIds = object : LinkedHashMap<Long, Boolean>(24, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, Boolean>?): Boolean =
            size > MAX_RECENT_IDS
    }

    override fun start(scope: CoroutineScope) {
        appScope = scope
        if (watchJob?.isActive == true) return
        watchJob = scope.launch {
            preferencesRepository.preferences
                .map { prefs -> CaptureChannelType.SCREENSHOT_AUTO in prefs.enabledChannels }
                .distinctUntilChanged()
                .collect { enabled ->
                    if (enabled && hasMediaPermission()) {
                        registerObserver()
                    } else {
                        unregisterObserver()
                    }
                }
        }
    }

    private fun hasMediaPermission(): Boolean {
        val permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_IMAGES
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        return ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    }

    @Synchronized
    private fun registerObserver() {
        if (registeredObserver != null) return
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean, uri: Uri?) {
                appScope?.launch(Dispatchers.IO) {
                    handleMediaStoreChange(uri)
                }
            }
        }
        runCatching {
            context.contentResolver.registerContentObserver(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                true,
                observer,
            )
            registeredObserver = observer
            diagRecorder.record("screenshot watcher registered")
        }
    }

    @Synchronized
    private fun unregisterObserver() {
        val observer = registeredObserver ?: return
        runCatching {
            context.contentResolver.unregisterContentObserver(observer)
        }
        registeredObserver = null
        diagRecorder.record("screenshot watcher unregistered")
    }

    private suspend fun handleMediaStoreChange(changedUri: Uri?) {
        if (!hasMediaPermission()) {
            unregisterObserver()
            return
        }
        val candidate = queryScreenshotByUri(changedUri) ?: queryLatestScreenshot()
        if (candidate == null) {
            diagRecorder.record("screenshot onChange matchedCandidate=false")
            return
        }
        if (!markAsProcessingIfNew(candidate.id)) return

        // Brief wait so OEM screenshot writers finish flushing the PNG/JPEG bytes.
        delay(FILE_FLUSH_DELAY_MS)
        val outcome = ocrEngine.extractBillEvent(candidate.contentUri, candidate.dateAddedMs)
        val event = outcome.event ?: return
        eventBus.tryEmit(event)
    }

    private fun queryScreenshotByUri(uri: Uri?): ScreenshotCandidate? {
        if (uri == null) return null
        val id = runCatching { ContentUris.parseId(uri) }.getOrNull() ?: return null
        if (id < 0L) return null
        val projection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            arrayOf(
                MediaStore.Images.Media._ID,
                MediaStore.Images.Media.DISPLAY_NAME,
                MediaStore.Images.Media.RELATIVE_PATH,
                MediaStore.Images.Media.DATE_ADDED,
                MediaStore.Images.Media.IS_PENDING,
            )
        } else {
            arrayOf(
                MediaStore.Images.Media._ID,
                MediaStore.Images.Media.DISPLAY_NAME,
                MediaStore.Images.Media.DATE_ADDED,
            )
        }
        return runCatching {
            context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                if (!cursor.moveToFirst()) return@use null
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val pendingCol = cursor.getColumnIndex(MediaStore.Images.Media.IS_PENDING)
                    if (pendingCol >= 0 && cursor.getInt(pendingCol) != 0) return@use null
                }
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
                val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_ADDED)
                val relPathCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.Images.Media.RELATIVE_PATH)
                } else {
                    -1
                }
                val displayName = cursor.getString(nameCol).orEmpty()
                val relativePath = if (relPathCol >= 0) cursor.getString(relPathCol).orEmpty() else ""
                if (!isScreenshotPath(relativePath) && !isScreenshotPath(displayName)) return@use null
                val dateAddedSec = cursor.getLong(dateCol)
                val nowSec = System.currentTimeMillis() / 1_000L
                val effectiveMs = if (kotlin.math.abs(nowSec - dateAddedSec) <= LOOKBACK_SECONDS) {
                    dateAddedSec * 1_000L
                } else {
                    System.currentTimeMillis()
                }
                ScreenshotCandidate(id = id, contentUri = uri, dateAddedMs = effectiveMs)
            }
        }.getOrNull()
    }

    private fun queryLatestScreenshot(): ScreenshotCandidate? {
        val nowSeconds = System.currentTimeMillis() / 1_000L
        val minDateAddedSeconds = nowSeconds - LOOKBACK_SECONDS
        val projection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            arrayOf(
                MediaStore.Images.Media._ID,
                MediaStore.Images.Media.DISPLAY_NAME,
                MediaStore.Images.Media.RELATIVE_PATH,
                MediaStore.Images.Media.DATE_ADDED,
            )
        } else {
            arrayOf(
                MediaStore.Images.Media._ID,
                MediaStore.Images.Media.DISPLAY_NAME,
                MediaStore.Images.Media.DATE_ADDED,
            )
        }

        val selection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            "${MediaStore.Images.Media.DATE_ADDED} >= ? AND ${MediaStore.Images.Media.IS_PENDING} = 0"
        } else {
            "${MediaStore.Images.Media.DATE_ADDED} >= ?"
        }
        val selectionArgs = arrayOf(minDateAddedSeconds.toString())
        val sortOrder = "${MediaStore.Images.Media.DATE_ADDED} DESC"

        return runCatching {
            context.contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                sortOrder,
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
                val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_ADDED)
                val relPathCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.Images.Media.RELATIVE_PATH)
                } else {
                    -1
                }

                if (!cursor.moveToFirst()) return@use null
                val id = cursor.getLong(idCol)
                val displayName = cursor.getString(nameCol).orEmpty()
                val relativePath = if (relPathCol >= 0) cursor.getString(relPathCol).orEmpty() else ""
                val isScreenshot = isScreenshotPath(relativePath) || isScreenshotPath(displayName)
                if (!isScreenshot) return@use null

                val dateAddedMs = cursor.getLong(dateCol) * 1_000L
                val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
                ScreenshotCandidate(id = id, contentUri = uri, dateAddedMs = dateAddedMs)
            }
        }.getOrNull()
    }

    private fun isScreenshotPath(value: String): Boolean {
        val lower = value.lowercase()
        return lower.contains("screenshot") ||
            lower.contains("screen_shot") ||
            value.contains("截屏") ||
            value.contains("屏幕截图")
    }

    private fun markAsProcessingIfNew(id: Long): Boolean = synchronized(recentIdsLock) {
        if (processedMediaIds.containsKey(id)) {
            false
        } else {
            processedMediaIds[id] = true
            true
        }
    }

    private data class ScreenshotCandidate(
        val id: Long,
        val contentUri: Uri,
        val dateAddedMs: Long,
    )

    companion object {
        private const val LOOKBACK_SECONDS = 10L
        private const val FILE_FLUSH_DELAY_MS = 450L
        private const val MAX_RECENT_IDS = 20
    }
}
