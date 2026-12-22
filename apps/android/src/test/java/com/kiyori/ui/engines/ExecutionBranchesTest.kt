package com.kiyori.ui.engines

import com.ai.assistance.operit.data.model.ChatMessage
import org.junit.Assert.*
import org.junit.Test

class ExecutionBranchesTest {
    @Test fun onlyChosenVisibleMessagesBecomeDraft() {
        val history = (1..14).map { ChatMessage("user", "question-$it!\nbody", timestamp = it.toLong()) } +
            ChatMessage("tool", "hidden", timestamp = 15L) + ChatMessage("ai", "answer", timestamp = 16L)
        assertEquals("", branchDraft(history, 0))
        val recent = branchDraft(history, 1)
        assertTrue("answer" in recent && "hidden" !in recent && "question-5!" !in recent)
        val summary = branchDraft(history, 2)
        assertTrue("question-10!" in summary && "body" !in summary && "answer" !in summary)
        assertEquals(16, history.size)
    }
}
