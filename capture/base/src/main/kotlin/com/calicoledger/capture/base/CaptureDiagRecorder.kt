package com.calicoledger.capture.base

import android.content.Context
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileOutputStream
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Privacy-safe, user-controllable local diagnostic ring-buffer logger that works
 * in both Debug and Release builds so field issues can be diagnosed without adb.
 *
 * Callers must NEVER pass raw notification text, SMS text, OCR text, node text,
 * merchant names, card digits, balances, API keys, or amounts — only package names,
 * event types, counts, reason codes, and booleans.
 */
@Singleton
class CaptureDiagRecorder internal constructor(
    private val diagFile: File?,
    initialEnabled: Boolean = true,
    private val maxLines: Int = DEFAULT_MAX_LINES,
    private val trimThreshold: Int = DEFAULT_TRIM_THRESHOLD,
    private val clock: () -> Long = System::currentTimeMillis,
    zoneId: ZoneId = ZoneId.systemDefault(),
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) : this(
        diagFile = File(context.filesDir, DIAG_FILE_NAME),
        initialEnabled = true,
    )

    private val fileLock = Any()
    private val throttleLock = Any()
    private val timestampFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS").withZone(zoneId)

    @Volatile
    private var enabled: Boolean = initialEnabled

    private var lineCountInitialized: Boolean = false
    private var cachedLineCount: Int = 0

    private var lastThrottledLine: String? = null
    private var lastThrottledTimeMs: Long = Long.MIN_VALUE

    fun isEnabled(): Boolean = enabled

    fun setEnabled(enabled: Boolean) {
        this.enabled = enabled
    }

    fun record(line: String) {
        val safeLine = sanitizeLine(line)
        runCatching { Log.i(LOG_TAG, safeLine) }
        val targetFile = diagFile ?: return
        if (!enabled || maxLines <= 0) return

        val timestamp = timestampFormatter.format(Instant.ofEpochMilli(clock()))
        val entry = "$timestamp | $safeLine\n"
        synchronized(fileLock) {
            runCatching {
                ensureInitializedLocked(targetFile)
                targetFile.parentFile?.mkdirs()
                FileOutputStream(targetFile, true).use { stream ->
                    stream.write(entry.toByteArray(Charsets.UTF_8))
                    stream.flush()
                }
                cachedLineCount++
                if (cachedLineCount > effectiveTrimThreshold()) {
                    trimToMaxLinesLocked(targetFile)
                }
            }
        }
    }

    fun recordThrottled(line: String, dedupeWindowMs: Long = DEFAULT_THROTTLE_WINDOW_MS) {
        val safeLine = sanitizeLine(line)
        val nowMs = clock()
        val shouldSkip = synchronized(throttleLock) {
            val duplicate = safeLine == lastThrottledLine &&
                nowMs - lastThrottledTimeMs in 0L..dedupeWindowMs
            if (!duplicate) {
                lastThrottledLine = safeLine
                lastThrottledTimeMs = nowMs
            }
            duplicate
        }
        if (!shouldSkip) {
            record(safeLine)
        }
    }

    fun getLineCount(): Int {
        val targetFile = diagFile ?: return 0
        return synchronized(fileLock) {
            runCatching {
                ensureInitializedLocked(targetFile)
                cachedLineCount
            }.getOrDefault(0)
        }
    }

    fun readRecentLines(limit: Int = 50): List<String> {
        if (limit <= 0) return emptyList()
        val targetFile = diagFile ?: return emptyList()
        return synchronized(fileLock) {
            runCatching {
                if (!targetFile.exists()) return@runCatching emptyList()
                val allLines = targetFile.readLines(Charsets.UTF_8)
                cachedLineCount = allLines.size
                lineCountInitialized = true
                allLines.takeLast(limit)
            }.getOrDefault(emptyList())
        }
    }

    fun buildExportText(headerLines: List<String> = emptyList()): String {
        val targetFile = diagFile
        val recordedLines = if (targetFile == null) {
            emptyList()
        } else {
            synchronized(fileLock) {
                runCatching {
                    if (targetFile.exists()) targetFile.readLines(Charsets.UTF_8) else emptyList()
                }.getOrDefault(emptyList())
            }
        }

        return buildString {
            headerLines.forEach { header ->
                append(sanitizeLine(header))
                append('\n')
            }
            if (headerLines.isNotEmpty()) {
                append("---\n")
            }
            recordedLines.forEach { line ->
                append(line)
                append('\n')
            }
        }
    }

    fun clear() {
        val targetFile = diagFile ?: return
        synchronized(fileLock) {
            runCatching {
                if (targetFile.exists()) {
                    targetFile.delete()
                }
            }
            cachedLineCount = 0
            lineCountInitialized = true
        }
        synchronized(throttleLock) {
            lastThrottledLine = null
            lastThrottledTimeMs = Long.MIN_VALUE
        }
    }

    private fun ensureInitializedLocked(targetFile: File) {
        if (lineCountInitialized) return
        lineCountInitialized = true
        if (!targetFile.exists()) {
            cachedLineCount = 0
            return
        }
        val lines = targetFile.readLines(Charsets.UTF_8)
        if (lines.size > effectiveTrimThreshold()) {
            val trimmed = lines.takeLast(maxLines.coerceAtLeast(1))
            targetFile.writeText(trimmed.joinToString(separator = "\n", postfix = "\n"), Charsets.UTF_8)
            cachedLineCount = trimmed.size
        } else {
            cachedLineCount = lines.size
        }
    }

    private fun trimToMaxLinesLocked(targetFile: File) {
        val lines = if (targetFile.exists()) targetFile.readLines(Charsets.UTF_8) else emptyList()
        val keep = maxLines.coerceAtLeast(1)
        val trimmed = if (lines.size > keep) lines.takeLast(keep) else lines
        targetFile.writeText(trimmed.joinToString(separator = "\n", postfix = "\n"), Charsets.UTF_8)
        cachedLineCount = trimmed.size
    }

    private fun effectiveTrimThreshold(): Int = maxOf(trimThreshold, maxLines)

    private fun sanitizeLine(line: String): String =
        line.replace('\r', ' ').replace('\n', ' ')

    companion object {
        const val LOG_TAG = "CalicoCapture"
        const val DIAG_FILE_NAME = "capture_diag.log"
        const val DEFAULT_MAX_LINES = 2_000
        const val DEFAULT_TRIM_THRESHOLD = 2_400
        const val DEFAULT_THROTTLE_WINDOW_MS = 3_000L

        internal fun noOp(): CaptureDiagRecorder = CaptureDiagRecorder(
            diagFile = null,
            initialEnabled = false,
        )
    }
}
