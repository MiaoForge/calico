package com.calicoledger.capture.privileged

import android.accessibilityservice.AccessibilityService
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.calicoledger.capture.base.CaptureDiagRecorder
import com.calicoledger.capture.base.CaptureEventBusEntryPoint
import com.calicoledger.capture.base.CheckoutSourceGroup
import dagger.hilt.android.EntryPointAccessors

class WeChatPaymentAccessibilityService : AccessibilityService() {

    private val extractor = WeChatPaymentNodeExtractor()

    override fun onServiceConnected() {
        super.onServiceConnected()
        recordDiag("a11y connected", lookupEntryPoint())
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val currentEvent = event ?: return
        val pkgName = currentEvent.packageName?.toString() ?: return
        if (pkgName !in WeChatPaymentNodeExtractor.PACKAGE_SOURCE_MAP) return

        val nowMs = System.currentTimeMillis()
        val collectedTexts = mutableListOf<String>()
        val activeRoot = rootInActiveWindow
        val interactiveWindows = windows
        activeRoot?.let { root ->
            collectNodeTexts(root, collectedTexts, depth = 0)
        }
        var diagnostic = extractor.extractWithDiagnostics(
            packageName = pkgName,
            nodeTexts = collectedTexts,
            timestampEpochMs = nowMs,
        )

        // Fallback across event.source and interactive windows for floating SDK checkout sheets
        // (e.g. WeChat OrderHandlerUI / UIPageFragmentActivity over third-party apps).
        if (diagnostic.event == null && diagnostic.checkoutDraft == null &&
            diagnostic.reason != "CHAT_SCREEN_REJECTED" && diagnostic.reason != "DEBOUNCED"
        ) {
            val fallbackTexts = mutableListOf<String>()
            currentEvent.text?.mapNotNull { it?.toString()?.trim()?.takeIf(String::isNotEmpty) }
                ?.forEach(fallbackTexts::add)
            currentEvent.source?.let { sourceNode ->
                collectNodeTexts(sourceNode, fallbackTexts, depth = 0)
            }
            interactiveWindows?.forEach { window ->
                val root = window.root ?: return@forEach
                if (root != activeRoot && root.packageName?.toString() == pkgName) {
                    collectNodeTexts(root, fallbackTexts, depth = 0)
                }
            }
            if (fallbackTexts.isNotEmpty()) {
                val fallbackDiag = extractor.extractWithDiagnostics(
                    packageName = pkgName,
                    nodeTexts = fallbackTexts,
                    timestampEpochMs = nowMs,
                )
                if (fallbackDiag.event != null || fallbackDiag.checkoutDraft != null || collectedTexts.isEmpty()) {
                    diagnostic = fallbackDiag
                }
            }
        }

        val entryPoint = lookupEntryPoint()

        val capturedEvent = diagnostic.event
        val checkoutDraft = diagnostic.checkoutDraft
        if (capturedEvent != null) {
            CheckoutSourceGroup.fromPackage(pkgName)?.let { group ->
                entryPoint?.pendingCheckoutDraftStore()?.clearGroup(group)
            }
            entryPoint?.captureEventBus()?.tryEmit(capturedEvent)
        } else if (checkoutDraft != null) {
            entryPoint?.pendingCheckoutDraftStore()?.recordDraft(checkoutDraft)
        }

        // Privacy-safe structured diagnostics at INFO level + rolling file log for OEM ROMs.
        // Throttle identical bursts (e.g. EMPTY_NODES) so the 2,000-line buffer stays useful.
        val diagLine = "a11y pkg=$pkgName evt=${currentEvent.eventType} activePkg=${activeRoot?.packageName} " +
            "winCount=${interactiveWindows?.size ?: -1} nodes=${diagnostic.rawNodeCount} " +
            "reason=${diagnostic.reason} pay=${diagnostic.hasPaymentMarker} " +
            "checkout=${diagnostic.hasCheckoutMarker} amt=${diagnostic.hasAmountMarker} " +
            "hasDraft=${checkoutDraft != null}"
        val recorder = entryPoint?.captureDiagRecorder()
        if (recorder != null) {
            recorder.recordThrottled(diagLine, dedupeWindowMs = 3_000L)
        } else {
            runCatching { Log.i(LOG_TAG, diagLine) }
        }
    }

    override fun onInterrupt() {
        // No persistent state or queued feedback to interrupt.
    }

    private fun lookupEntryPoint(): CaptureEventBusEntryPoint? = runCatching {
        EntryPointAccessors.fromApplication(
            applicationContext,
            CaptureEventBusEntryPoint::class.java,
        )
    }.getOrNull()

    private fun recordDiag(line: String, entryPoint: CaptureEventBusEntryPoint?) {
        val recorder = entryPoint?.captureDiagRecorder()
        if (recorder != null) {
            recorder.record(line)
        } else {
            runCatching { Log.i(LOG_TAG, line) }
        }
    }

    private fun collectNodeTexts(
        node: AccessibilityNodeInfo?,
        output: MutableList<String>,
        depth: Int,
    ) {
        if (node == null || depth > MAX_TREE_DEPTH || output.size >= MAX_COLLECTED_NODES) return
        node.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let(output::add)
        node.contentDescription?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let(output::add)

        val count = node.childCount
        for (i in 0 until count) {
            if (output.size >= MAX_COLLECTED_NODES) break
            collectNodeTexts(node.getChild(i), output, depth + 1)
        }
    }

    companion object {
        private const val LOG_TAG = CaptureDiagRecorder.LOG_TAG
        private const val MAX_TREE_DEPTH = 30
        private const val MAX_COLLECTED_NODES = 180
    }
}
