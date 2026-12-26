package com.kiyori.feature.chat.components

import org.junit.Assert.*
import org.junit.Test

class ChatHeaderVisibilityTest {
    @Test fun bothEndsRestoreAndMiddleKeepsHysteresis() {
        fun hide(at: Int, old: Boolean, limit: Int = 800) =
            shouldCollapseChatHeader(at, limit, false, false, old, 16, 120)
        for (at in listOf(0, 16, 784, 800)) assertFalse(hide(at, true))
        for (at in listOf(17, 120, 680, 783)) {
            assertFalse(hide(at, false))
            assertTrue(hide(at, true))
        }
        assertTrue(hide(400, false))
        assertFalse(hide(0, true, 0))
        assertFalse(hide(400, false, Int.MAX_VALUE))
    }

    @Test fun pagingEdgesDoNotOpenTheHeader() {
        assertTrue(shouldCollapseChatHeader(0, 800, true, false, false, 16, 120))
        assertTrue(shouldCollapseChatHeader(800, 800, false, true, false, 16, 120))
    }
}
