package com.kiyori.runtime.api.chat.enhance

import com.ai.assistance.operit.core.tools.StringResultData
import com.ai.assistance.operit.data.model.ToolResult
import com.kiyori.platform.util.ChatMarkupRegex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StableToolResultLabelTest {
    private val result = ToolResult(
        toolName = "read_file",
        success = true,
        result = StringResultData("ok"),
    )

    @Test
    fun providerCallIdDeterminesTagNameAndFormattedResultIsRepeatable() {
        val first = ConversationMarkupManager.formatToolResultForMessage(result, "read_file", "call-1")
        val second = ConversationMarkupManager.formatToolResultForMessage(result, "read_file", "call-1")
        assertEquals(first, second)
        val other = ConversationMarkupManager.formatToolResultForMessage(result, "read_file", "call-2")
        assertNotEquals(first, other)
        val tag = ChatMarkupRegex.toolResultTagWithAttrs.find(first)!!.groupValues[1]
        assertTrue(Regex("tool_result_[A-Za-z0-9_]+").matches(tag))
        assertTrue(first.contains("provider_call_id=\"call-1\""))
    }

    @Test
    fun fallbackWithoutCallIdIsDeterministicAndLegacyRandomTagsStillParse() {
        val first = ConversationMarkupManager.formatToolResultForMessage(result)
        val second = ConversationMarkupManager.formatToolResultForMessage(result)
        assertEquals(first, second)

        val legacy =
            "<tool_result_Xy9Z name=\"read_file\" status=\"success\"><content>ok</content></tool_result_Xy9Z>"
        assertEquals(1, ChatMarkupRegex.toolResultTagWithAttrs.findAll(legacy).count())
        assertTrue(ChatMarkupRegex.xmlToolResultPattern.containsMatchIn(legacy))
        assertTrue(ChatMarkupRegex.containsToolResultTag(legacy))
        assertEquals("tool_result", ChatMarkupRegex.normalizeToolLikeTagName("tool_result_Xy9Z"))
    }

    @Test
    fun followUpModelHistoryUsesSameTagAndReplayAttributesAsPublishedResult() {
        val published = ConversationMarkupManager.formatToolResultForMessage(result, "read_file", "call-1")
        val followUp =
            ConversationMarkupManager.buildBoundedToolResultMessage(
                results = listOf(result),
                replayIdentities =
                    listOf(
                        ConversationMarkupManager.ToolResultReplayIdentity(
                            providerToolName = "read_file",
                            providerCallId = "call-1",
                        )
                    ),
            )
        assertEquals(published, followUp)
    }
}
