package com.calicoledger.capture.base

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CaptureDiagRecorderTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun trimsRingBufferToMaxLinesKeepingNewestEntries() {
        val logFile = tempFolder.newFile("capture_diag.log")
        var fakeTime = 1_000L
        val recorder = CaptureDiagRecorder(
            diagFile = logFile,
            enabled = true,
            maxLines = 3,
            clock = { fakeTime++ },
        )

        repeat(5) { idx ->
            recorder.record("evt=$idx")
        }

        val lines = logFile.readLines(Charsets.UTF_8)
        assertEquals(
            listOf(
                "1002 | evt=2",
                "1003 | evt=3",
                "1004 | evt=4",
            ),
            lines,
        )
    }

    @Test
    fun performsZeroFileWritesWhenDisabled() {
        val logFile = tempFolder.root.resolve("disabled_diag.log")
        val recorder = CaptureDiagRecorder(
            diagFile = logFile,
            enabled = false,
            maxLines = 10,
        )

        recorder.record("a11y connected")
        recorder.record("notif listener connected")

        assertFalse(logFile.exists())
    }

    @Test
    fun preservesOrderAndFlattensEmbeddedNewlines() {
        val logFile = tempFolder.root.resolve("ordered/capture_diag.log")
        var fakeTime = 500L
        val recorder = CaptureDiagRecorder(
            diagFile = logFile,
            enabled = true,
            maxLines = 10,
            clock = { fakeTime++ },
        )

        recorder.record("first")
        recorder.record("second\nline")
        recorder.record("third")

        val lines = logFile.readLines(Charsets.UTF_8)
        assertEquals(
            listOf(
                "500 | first",
                "501 | second line",
                "502 | third",
            ),
            lines,
        )
    }
}
