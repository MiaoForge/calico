package com.calicoledger.app

import com.calicoledger.app.ui.components.CalicoToastManager
import com.calicoledger.app.ui.components.CalicoToastTone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CalicoToastManagerTest {

    @Test
    fun assignsSemanticDefaultDurationsByTone() {
        val manager = CalicoToastManager()
        manager.showInfo("信息")
        manager.showSuccess("成功")
        manager.showWarning("警告")
        val errorId = manager.showError("错误")

        assertTrue(CalicoToastTone.INFO.defaultDurationMs < CalicoToastTone.WARNING.defaultDurationMs)
        assertTrue(CalicoToastTone.SUCCESS.defaultDurationMs < CalicoToastTone.WARNING.defaultDurationMs)
        assertTrue(CalicoToastTone.WARNING.defaultDurationMs < CalicoToastTone.ERROR.defaultDurationMs)

        val visible = manager.messages.value
        assertEquals(CalicoToastManager.MAX_VISIBLE, visible.size)
        assertEquals(errorId, visible.last().id)
        assertEquals(CalicoToastTone.ERROR.defaultDurationMs, visible.last().durationMs)
    }

    @Test
    fun deduplicatesIdenticalMessageAndToneAndRefreshesId() {
        val manager = CalicoToastManager()
        val firstId = manager.showSuccess("已保存")
        val secondId = manager.showSuccess("已保存")

        assertEquals(1, manager.messages.value.size)
        assertTrue(firstId != secondId)
        assertEquals(secondId, manager.messages.value.single().id)

        // Same text with different tone stays distinct.
        manager.showWarning("已保存")
        assertEquals(2, manager.messages.value.size)
    }

    @Test
    fun boundsQueueToMaxThreeDroppingOldestAndSupportsDismissAndClear() {
        val manager = CalicoToastManager()
        manager.showInfo("m1")
        val id2 = manager.showInfo("m2")
        manager.showInfo("m3")
        manager.showInfo("m4")

        assertEquals(listOf("m2", "m3", "m4"), manager.messages.value.map { it.message })
        assertNull(manager.showInfo("   "))

        manager.dismiss(requireNotNull(id2))
        assertEquals(listOf("m3", "m4"), manager.messages.value.map { it.message })

        manager.clearAll()
        assertTrue(manager.messages.value.isEmpty())
    }
}
