package com.ai.assistance.operit.util

import org.junit.Assert.assertEquals
import org.junit.Test

class ChatUtilsThinkingEdgeTest {

    @Test fun metadataAttributesAndCaseAreHandledWithoutRemovingSimilarTags() {
        assertEquals("answer <searchable>keep</searchable>", ChatUtils.removeThinkingContent(
            "<THINK>private</THINK><search source=\"web\">hidden</search>answer <searchable>keep</searchable>"
        ))
        assertEquals("answer" to "private", ChatUtils.extractThinkingContent(
            "<THINKING>private</THINKING><SEARCH source=\"web\">hidden</SEARCH>answer"
        ))
    }

    @Test fun unclosedLongBlocksDoNotLeakIntoVisibleContent() {
        assertEquals("answer", ChatUtils.removeThinkingContent("answer<think>" + "x".repeat(200_000)))
        assertEquals("answer", ChatUtils.removeThinkingContent("answer<search source=\"web\">unfinished"))
        assertEquals("literal <thinking>unfinished" to "", ChatUtils.extractThinkingContent("literal <thinking>unfinished"))
    }

    @Test fun removeThinkingContent_handlesThinkingTagVariant() {
        assertEquals("answer", ChatUtils.removeThinkingContent("<thinking>x</thinking>answer"))
    }

    @Test fun extractThinkingContent_handlesNoSearchTag() {
        val result = ChatUtils.extractThinkingContent("<think>x</think>")
        assertEquals("", result.first)
        assertEquals("x", result.second)
    }

    @Test fun removeThinkingContent_handlesSearchOnlyContent() {
        assertEquals("", ChatUtils.removeThinkingContent("<search>x</search>"))
    }
}
