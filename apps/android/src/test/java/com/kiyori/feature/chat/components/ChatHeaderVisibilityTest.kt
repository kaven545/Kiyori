package com.kiyori.feature.chat.components

import org.junit.Assert.*
import org.junit.Test

class ChatHeaderVisibilityTest {
    @Test fun badgeIncludesSingleBackgroundChatButSkipsOnlyCurrentChat() {
        val running = setOf("a")
        assertEquals(0, runningConversationBadge(running, "a"))
        assertEquals(1, runningConversationBadge(running, "b"))
        assertEquals(1, runningConversationBadge(running, null))
        assertEquals(2, runningConversationBadge(running + "b", "a"))
    }

    @Test fun metricRowsKeepOrderAroundLongValues() {
        val items = listOf("2/5", "10s", "no_tools / read_only", "ok", "3", "4")
        val rows = com.kiyori.feature.chat.components.visual.metricRows(items) { it.length <= 4 }
        assertEquals(items, rows.flatten())
        assertEquals(listOf(2, 1, 2, 1), rows.map { it.size })
        assertEquals(items.size, com.kiyori.feature.chat.components.visual.metricRows(items) { false }.size)
    }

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
