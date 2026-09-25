package com.ai.assistance.operit.api.chat.llmprovider

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class OpenAIChatReasoningWhitespaceTest {
    @Test fun longReasoningKeepsWhitespaceAndMatchesFinalSnapshot() {
        val chunks = listOf("分析", " ", "下一步", "\n", "\t", "🙂", "\r\n").let { unit ->
            List(2000) { unit }.flatten()
        }
        val streamed = buildString {
            chunks.forEach { append(OpenAIResponseTerminalPolicy.chatReasoning(JSONObject().put("reasoning_content", it))) }
        }
        val complete = chunks.joinToString("")
        assertEquals(complete, streamed)
        assertEquals("", OpenAIResponseTerminalPolicy.missingChatSnapshotSuffix(streamed, complete))
        assertEquals("answer", OpenAIResponseTerminalPolicy.missingChatSnapshotSuffix(streamed, complete + "answer"))
    }

    @Test fun alternateFieldDoesNotReplaceValidWhitespace() {
        assertEquals("\n", OpenAIResponseTerminalPolicy.chatReasoning(
            JSONObject().put("reasoning_content", "\n").put("reasoning", "alternate")))
        assertEquals("alternate", OpenAIResponseTerminalPolicy.chatReasoning(JSONObject().put("reasoning", "alternate")))
        assertEquals("", OpenAIResponseTerminalPolicy.chatReasoning(JSONObject()))
    }
}
