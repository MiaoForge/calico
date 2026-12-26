package com.calicoledger.capture.privileged

import android.accessibilityservice.AccessibilityService
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.calicoledger.capture.base.CaptureEventBusEntryPoint
import dagger.hilt.android.EntryPointAccessors

class WeChatPaymentAccessibilityService : AccessibilityService() {

    private val extractor = WeChatPaymentNodeExtractor()

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val currentEvent = event ?: return
        val pkgName = currentEvent.packageName?.toString() ?: return
        if (pkgName !in WeChatPaymentNodeExtractor.PACKAGE_SOURCE_MAP) return

        val collectedTexts = mutableListOf<String>()
        rootInActiveWindow?.let { root ->
            collectNodeTexts(root, collectedTexts, depth = 0)
        }
        if (collectedTexts.isEmpty()) {
            currentEvent.source?.let { sourceNode ->
                collectNodeTexts(sourceNode, collectedTexts, depth = 0)
            }
        }
        // Fallback across interactive windows for floating payment overlays/dialogs.
        if (collectedTexts.isEmpty()) {
            windows?.forEach { window ->
                val root = window.root ?: return@forEach
                if (root.packageName?.toString() == pkgName) {
                    collectNodeTexts(root, collectedTexts, depth = 0)
                }
            }
        }

        val diagnostic = extractor.extractWithDiagnostics(
            packageName = pkgName,
            nodeTexts = collectedTexts,
            timestampEpochMs = System.currentTimeMillis(),
        )
        // Log strictly structured metadata only; never log raw screen or chat text.
        Log.d(
            LOG_TAG,
            "a11y pkg=$pkgName nodes=${diagnostic.rawNodeCount} reason=${diagnostic.reason} " +
                "pay=${diagnostic.hasPaymentMarker} amt=${diagnostic.hasAmountMarker}",
        )

        val capturedEvent = diagnostic.event ?: return
        val eventBus = runCatching {
            EntryPointAccessors.fromApplication(
                applicationContext,
                CaptureEventBusEntryPoint::class.java,
            ).captureEventBus()
        }.getOrNull() ?: return

        eventBus.tryEmit(capturedEvent)
    }

    override fun onInterrupt() {
        // No persistent state or queued feedback to interrupt.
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
        private const val LOG_TAG = "CalicoCapture"
        private const val MAX_TREE_DEPTH = 30
        private const val MAX_COLLECTED_NODES = 180
    }
}
