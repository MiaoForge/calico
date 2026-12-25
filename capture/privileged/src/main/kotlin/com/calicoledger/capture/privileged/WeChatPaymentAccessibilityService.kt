package com.calicoledger.capture.privileged

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.calicoledger.capture.base.CaptureEventBusEntryPoint
import dagger.hilt.android.EntryPointAccessors

class WeChatPaymentAccessibilityService : AccessibilityService() {

    private val extractor = WeChatPaymentNodeExtractor()

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val currentEvent = event ?: return
        val pkgName = currentEvent.packageName?.toString() ?: return
        if (pkgName != WeChatPaymentNodeExtractor.WECHAT_PACKAGE) return

        val rootNode = rootInActiveWindow ?: return
        val collectedTexts = mutableListOf<String>()
        try {
            collectNodeTexts(rootNode, collectedTexts, depth = 0)
        } finally {
            // Do not retain references to window nodes outside this callback.
        }

        val capturedEvent = extractor.extract(
            packageName = pkgName,
            nodeTexts = collectedTexts,
            timestampEpochMs = System.currentTimeMillis(),
        ) ?: return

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
        private const val MAX_TREE_DEPTH = 14
        private const val MAX_COLLECTED_NODES = 80
    }
}
