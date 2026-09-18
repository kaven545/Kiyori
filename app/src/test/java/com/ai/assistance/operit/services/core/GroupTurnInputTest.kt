package com.ai.assistance.operit.services.core

import com.ai.assistance.operit.data.model.ChatMessage
import org.junit.Assert.assertEquals
import org.junit.Test

class GroupTurnInputTest {
    @Test fun removesOnlyThePersistedInputAndPreservesLaterMessages() {
        val earlier = ChatMessage(sender = "user", content = "same", timestamp = 1)
        val current = earlier.copy(timestamp = 2)
        val later = ChatMessage(sender = "ai", content = "async", timestamp = 3)
        assertEquals(listOf(earlier, later), historyWithoutCurrentGroupInput(listOf(earlier, current, later), current))
    }

    @Test fun subsequentMembersKeepTheOriginalUserInputInHistory() {
        val history = listOf(ChatMessage(sender = "user", content = "input", timestamp = 2))
        assertEquals(history, historyWithoutCurrentGroupInput(history, null))
        assertEquals(history, historyWithoutCurrentGroupInput(history, history.single().copy(timestamp = 9)))
    }
}
