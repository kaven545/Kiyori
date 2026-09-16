package com.ai.assistance.operit.api.chat.enhance

import com.ai.assistance.operit.api.chat.llmprovider.MediaLinkParser
import com.ai.assistance.operit.api.chat.llmprovider.ModelMediaInputCapabilities
import com.ai.assistance.operit.core.chat.hooks.PromptTurn
import com.ai.assistance.operit.core.chat.hooks.PromptTurnKind
import org.junit.Assert.*
import org.junit.Test

class ConversationInputProjectionTest {
    @Test fun expiredImagesAreDescribedWithoutMutatingRawHistory() {
        org.mockito.Mockito.mockStatic(android.util.Log::class.java).use {
            val old = PromptTurn(PromptTurnKind.ASSISTANT, "<link type=\"image\" id=\"missing-${java.util.UUID.randomUUID()}\"></link>")
            val result = ConversationInputProjection.historicalMedia(listOf(old, PromptTurn(PromptTurnKind.USER, "continue")), "continue", imageOnly)
            assertTrue(result.first().content.contains("no longer available"))
            assertTrue(old.content.contains("<link"))
        }
    }

    @Test fun xmlModeRemovesNativeReplayMetadataButKeepsVisibleToolFacts() {
        val native = PromptTurn(PromptTurnKind.ASSISTANT,
            "read done<meta provider=\"anthropic:content_blocks\">private</meta>")
        assertEquals("read done", ConversationInputProjection.toolMode(listOf(native), false).single().content)
        assertSame(native, ConversationInputProjection.toolMode(listOf(native), true).single())
    }

    @Test fun unsupportedExtensionMediaPreservesToolResultIdentityAndReportsContentWasNotRead() {
        val raw = com.ai.assistance.operit.data.model.ToolResult("render", true,
            com.ai.assistance.operit.core.tools.StringResultData("file generated <link type=\"video\" id=\"clip\"></link>"))
        val result = ToolExecutionManager.projectMediaResult(raw, imageOnly)
        assertEquals(raw.toolName, result.toolName)
        assertEquals(raw.success, result.success)
        assertTrue(result.result.toString().contains("file generated"))
        assertTrue(result.result.toString().contains("contents have not been read"))
        assertTrue(raw.result.toString().contains("<link"))
    }

    private val imageOnly = ModelMediaInputCapabilities(true, false, false)

    @Test fun oldFileAttachmentIsNotAssumedSupportedByImageOnlyProtocols() {
        val raw = "<link type=\"file\" id=\"document\" filename=\"report.pdf\"></link>"
        val projected = MediaLinkParser.describeUnavailableAttachments(raw, imageOnly)
        assertTrue(projected.contains("file input is disabled or unsupported"))
        assertTrue(MediaLinkParser.extractAttachmentTags(projected).isEmpty())
    }

    @Test fun xmlModePreservesRealResultsAndOrderWithoutNativeTypedTurns() {
        val history = listOf(
            PromptTurn(PromptTurnKind.USER, "read"),
            PromptTurn(PromptTurnKind.TOOL_CALL, "<tool name=\"read_file\"></tool>"),
            PromptTurn(PromptTurnKind.TOOL_RESULT, "<tool_result name=\"read_file\" status=\"error\"><content>disabled</content></tool_result>"),
        )
        assertSame(history, ConversationInputProjection.toolMode(history, true))
        val xml = ConversationInputProjection.toolMode(history, false)
        assertEquals(listOf(PromptTurnKind.USER, PromptTurnKind.ASSISTANT, PromptTurnKind.USER), xml.map { it.kind })
        assertEquals(history.map { it.content }, xml.map { it.content })
        assertEquals(PromptTurnKind.TOOL_RESULT, history.last().kind)
    }

    @Test fun poisonedHistoricalAudioDoesNotBlockNewTextAndOriginalIsUnchanged() {
        val old = PromptTurn(PromptTurnKind.ASSISTANT, "Prior tool result <link type=\"audio\" id=\"old\"></link>")
        val current = PromptTurn(PromptTurnKind.USER, "continue")
        val projected = ConversationInputProjection.historicalMedia(listOf(old, current), "continue", imageOnly)
        assertTrue(projected.first().content.contains("Media not provided"))
        assertTrue(projected.first().content.contains("contents have not been read"))
        assertTrue(MediaLinkParser.extractAttachmentTags(projected.first().content).isEmpty())
        assertSame(current, projected.last())
        assertEquals(1, MediaLinkParser.extractAttachmentTags(old.content).size)
    }

    @Test fun currentUnsupportedAttachmentIsNeverSilentlyRemovedEvenAfterHookChanges() {
        val current = PromptTurn(PromptTurnKind.USER, "hook prefix <link type=\"audio\" id=\"new\"></link>")
        val projected = ConversationInputProjection.historicalMedia(listOf(current), "original input", imageOnly)
        assertSame(current, projected.single())
        assertThrows(IllegalArgumentException::class.java) {
            MediaLinkParser.requireAvailableInput(projected.single().content, true, false, false)
        }
    }
}
