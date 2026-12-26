package com.calicoledger.capture.base

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.ZoneOffset

class CaptureDiagRecorderTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun appendsFastAndCompactsToMaxLinesWhenExceedingTrimThreshold() {
        val logFile = tempFolder.newFile("capture_diag.log")
        var fakeTime = 1_735_167_000_000L // 2024-12-25 22:50:00.000 UTC
        val recorder = CaptureDiagRecorder(
            diagFile = logFile,
            initialEnabled = true,
            maxLines = 3,
            trimThreshold = 5,
            clock = { fakeTime.also { fakeTime += 1_000L } },
            zoneId = ZoneOffset.UTC,
        )

        // 5 lines stay within threshold without compaction.
        repeat(5) { idx ->
            recorder.record("evt=$idx")
        }
        assertEquals(5, recorder.getLineCount())

        // 6th line exceeds trimThreshold (5) and compacts to newest maxLines (3).
        recorder.record("evt=5")
        assertEquals(3, recorder.getLineCount())

        val lines = recorder.readRecentLines(limit = 10)
        assertEquals(3, lines.size)
        assertTrue(lines[0].endsWith("| evt=3"))
        assertTrue(lines[1].endsWith("| evt=4"))
        assertTrue(lines[2].endsWith("| evt=5"))
        assertTrue(lines[2].matches(Regex("^\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}\\.\\d{3} \\| evt=5$")))
    }

    @Test
    fun supportsDynamicEnableToggleAndZeroWritesWhenDisabled() {
        val logFile = tempFolder.root.resolve("toggle_diag.log")
        val recorder = CaptureDiagRecorder(
            diagFile = logFile,
            initialEnabled = false,
            maxLines = 10,
            trimThreshold = 12,
            clock = { 1_735_167_000_000L },
            zoneId = ZoneOffset.UTC,
        )

        assertFalse(recorder.isEnabled())
        recorder.record("ignored while disabled")
        assertFalse(logFile.exists())
        assertEquals(0, recorder.getLineCount())

        recorder.setEnabled(true)
        assertTrue(recorder.isEnabled())
        recorder.record("first enabled")
        assertEquals(1, recorder.getLineCount())

        recorder.setEnabled(false)
        recorder.record("ignored again")
        assertEquals(1, recorder.getLineCount())
        assertEquals(1, recorder.readRecentLines().size)
        assertTrue(recorder.readRecentLines().single().endsWith("| first enabled"))
    }

    @Test
    fun throttlesIdenticalConsecutiveLinesWithinWindow() {
        val logFile = tempFolder.root.resolve("throttle_diag.log")
        var fakeTime = 1_735_167_000_000L
        val recorder = CaptureDiagRecorder(
            diagFile = logFile,
            initialEnabled = true,
            maxLines = 20,
            trimThreshold = 25,
            clock = { fakeTime },
            zoneId = ZoneOffset.UTC,
        )

        recorder.recordThrottled("a11y reason=EMPTY_NODES", dedupeWindowMs = 3_000L)
        fakeTime += 1_000L
        recorder.recordThrottled("a11y reason=EMPTY_NODES", dedupeWindowMs = 3_000L) // skipped
        fakeTime += 1_000L
        recorder.recordThrottled("a11y reason=CAPTURED", dedupeWindowMs = 3_000L) // different line -> kept
        fakeTime += 4_000L
        recorder.recordThrottled("a11y reason=CAPTURED", dedupeWindowMs = 3_000L) // past window -> kept

        val lines = recorder.readRecentLines()
        assertEquals(3, lines.size)
        assertTrue(lines[0].endsWith("| a11y reason=EMPTY_NODES"))
        assertTrue(lines[1].endsWith("| a11y reason=CAPTURED"))
        assertTrue(lines[2].endsWith("| a11y reason=CAPTURED"))
    }

    @Test
    fun exportsHeaderAndRecordedLinesFlattensNewlinesAndClears() {
        val logFile = tempFolder.root.resolve("nested/capture_diag.log")
        var fakeTime = 1_735_167_000_000L
        val recorder = CaptureDiagRecorder(
            diagFile = logFile,
            initialEnabled = true,
            maxLines = 10,
            trimThreshold = 15,
            clock = { fakeTime.also { fakeTime += 500L } },
            zoneId = ZoneOffset.UTC,
        )

        recorder.record("first")
        recorder.record("second\nline")
        recorder.record("third")

        val recent = recorder.readRecentLines(limit = 2)
        assertEquals(2, recent.size)
        assertTrue(recent[0].endsWith("| second line"))
        assertTrue(recent[1].endsWith("| third"))

        val export = recorder.buildExportText(headerLines = listOf("app=CalicoLedger", "version=0.1.0-rc2"))
        assertTrue(export.startsWith("app=CalicoLedger\nversion=0.1.0-rc2\n---\n"))
        assertTrue(export.contains("| first\n"))
        assertTrue(export.contains("| second line\n"))
        assertTrue(export.contains("| third\n"))

        recorder.clear()
        assertEquals(0, recorder.getLineCount())
        assertTrue(recorder.readRecentLines().isEmpty())
        assertFalse(logFile.exists())
    }
}
