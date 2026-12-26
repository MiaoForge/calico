package com.calicoledger.capture.base

import android.content.Context
import android.content.pm.ApplicationInfo
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Debug-only, privacy-safe ring-buffer diagnostic logger for OEM ROMs where
 * logcat silences third-party INFO/DEBUG logs (e.g. persist.sys.log.ctrl=no).
 *
 * Callers must NEVER pass raw notification text, SMS text, node text, merchant
 * names, card digits, or amounts — only package names, event types, counts,
 * reason codes, and booleans.
 */
@Singleton
class CaptureDiagRecorder internal constructor(
    private val diagFile: File?,
    private val enabled: Boolean,
    private val maxLines: Int = DEFAULT_MAX_LINES,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) : this(
        diagFile = File(context.filesDir, DIAG_FILE_NAME),
        enabled = (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0,
    )

    private val fileLock = Any()

    fun record(line: String) {
        val safeLine = line.replace('\r', ' ').replace('\n', ' ')
        runCatching { Log.i(LOG_TAG, safeLine) }
        val targetFile = diagFile ?: return
        if (!enabled || maxLines <= 0) return

        val entry = "${clock()} | $safeLine"
        synchronized(fileLock) {
            runCatching {
                targetFile.parentFile?.mkdirs()
                val existing = if (targetFile.exists()) {
                    targetFile.readLines(Charsets.UTF_8)
                } else {
                    emptyList()
                }
                val updated = (existing + entry).let { lines ->
                    if (lines.size > maxLines) lines.takeLast(maxLines) else lines
                }
                targetFile.writeText(
                    updated.joinToString(separator = "\n", postfix = "\n"),
                    Charsets.UTF_8,
                )
            }
        }
    }

    companion object {
        const val LOG_TAG = "CalicoCapture"
        const val DIAG_FILE_NAME = "capture_diag.log"
        const val DEFAULT_MAX_LINES = 100

        internal fun noOp(): CaptureDiagRecorder = CaptureDiagRecorder(
            diagFile = null,
            enabled = false,
        )
    }
}
