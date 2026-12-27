package com.calicoledger.app.capture

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import com.calicoledger.capture.base.CaptureDiagRecorder
import com.calicoledger.capture.base.ScreenshotBillParser
import com.calicoledger.capture.base.ScreenshotParseResult
import com.calicoledger.capture.base.ScreenshotRejectReason
import com.calicoledger.core.model.RawCaptureEvent
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class ScreenshotOcrOutcome(
    val event: RawCaptureEvent?,
    val lineCount: Int,
    val rejectReason: ScreenshotRejectReason? = null,
    val error: String? = null,
)

@Singleton
class MlKitScreenshotOcrEngine @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val screenshotBillParser: ScreenshotBillParser,
    private val diagRecorder: CaptureDiagRecorder,
) {
    private val recognizer by lazy {
        TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
    }

    suspend fun extractBillEvent(
        uri: Uri,
        timestampEpochMs: Long = System.currentTimeMillis(),
    ): ScreenshotOcrOutcome = withContext(Dispatchers.IO) {
        try {
            val image = InputImage.fromFilePath(context, uri)
            processImage(image = image, sourceTag = "screenshot", timestampEpochMs = timestampEpochMs)
        } catch (t: Throwable) {
            diagRecorder.record("ocr screenshot lines=0 matched=false error=true")
            ScreenshotOcrOutcome(event = null, lineCount = 0, error = t.message)
        }
    }

    suspend fun extractBillEvent(
        bitmap: Bitmap,
        timestampEpochMs: Long = System.currentTimeMillis(),
    ): ScreenshotOcrOutcome = withContext(Dispatchers.IO) {
        try {
            val image = InputImage.fromBitmap(bitmap, 0)
            processImage(image = image, sourceTag = "screen", timestampEpochMs = timestampEpochMs)
        } catch (t: Throwable) {
            diagRecorder.record("ocr screen lines=0 matched=false error=true")
            ScreenshotOcrOutcome(event = null, lineCount = 0, error = t.message)
        }
    }

    private suspend fun processImage(
        image: InputImage,
        sourceTag: String,
        timestampEpochMs: Long,
    ): ScreenshotOcrOutcome {
        val resultText: Text = suspendCancellableCoroutine { continuation ->
            recognizer.process(image)
                .addOnSuccessListener { visionText ->
                    if (continuation.isActive) {
                        continuation.resume(visionText)
                    }
                }
                .addOnFailureListener { error ->
                    if (continuation.isActive) {
                        continuation.resumeWithException(error)
                    }
                }
        }
        val lines = orderLinesVisually(resultText.textBlocks.flatMap { block -> block.lines })
        val parseResult = screenshotBillParser.parseOcrLinesDetailed(lines, timestampEpochMs)
        val event = (parseResult as? ScreenshotParseResult.Matched)?.event
        val rejectReason = (parseResult as? ScreenshotParseResult.Rejected)?.reason
        // Privacy-safe metadata only; never log OCR text, merchants, or amounts.
        diagRecorder.record(
            "ocr $sourceTag lines=${lines.size} matched=${event != null} reason=${rejectReason?.name ?: "OK"}",
        )
        return ScreenshotOcrOutcome(
            event = event,
            lineCount = lines.size,
            rejectReason = rejectReason,
        )
    }

    /**
     * Reorders ML Kit lines into natural visual reading order (top-to-bottom rows,
     * left-to-right within each row) so two-column receipt tables like
     * "Merchant Name | 拼多多平台商户" appear adjacent instead of split across blocks.
     */
    private fun orderLinesVisually(rawLines: List<Text.Line>): List<String> {
        if (rawLines.isEmpty()) return emptyList()
        val withBoxes = rawLines.map { line ->
            val box = line.boundingBox
            VisualLine(
                text = line.text.trim(),
                centerY = box?.centerY() ?: Int.MAX_VALUE,
                left = box?.left ?: 0,
                height = box?.height()?.coerceAtLeast(16) ?: 24,
            )
        }.filter { it.text.isNotEmpty() }

        val sortedByY = withBoxes.sortedWith(compareBy<VisualLine> { it.centerY }.thenBy { it.left })
        val rows = mutableListOf<MutableList<VisualLine>>()
        for (line in sortedByY) {
            val lastRow = rows.lastOrNull()
            if (lastRow == null) {
                rows.add(mutableListOf(line))
            } else {
                val anchor = lastRow.first()
                val tolerance = maxOf(anchor.height, line.height) * 0.65
                if (kotlin.math.abs(line.centerY - anchor.centerY) <= tolerance) {
                    lastRow.add(line)
                } else {
                    rows.add(mutableListOf(line))
                }
            }
        }
        return rows.flatMap { row -> row.sortedBy { it.left }.map { it.text } }
    }

    private data class VisualLine(
        val text: String,
        val centerY: Int,
        val left: Int,
        val height: Int,
    )
}
