package com.kiyori.feature.chat.components

import org.junit.Assert.assertEquals
import org.junit.Test

class MessageCopyTextTest {

    @Test fun cleanMessageContentForCopy_removesMultipleOpenAiReasoningMetadata() {
        val content =
            """
            <meta provider="openai:responses_reasoning">first-payload</meta>
            <tool name="run"><param name="command">pwd</param></tool>
            <meta provider="openai:responses_reasoning">second-payload</meta>
            final answer
            """.trimIndent()

        assertEquals("final answer", cleanMessageContentForCopy(content))
    }

    @Test fun cleanMessageContentForCopy_removesGeminiThoughtSignature() {
        val content = "prefix<meta provider=\"gemini:thought_signature\">signature</meta>suffix"

        assertEquals("prefixsuffix", cleanMessageContentForCopy(content))
    }

    @Test fun cleanMessageContentForCopy_preservesOtherMetaAndMarkdown() {
        val content = "<meta provider=\"other\">value</meta>\n**answer**"

        assertEquals(content, cleanMessageContentForCopy(content))
    }

    @Test fun cleanMessageContentForCopy_preservesHtmlMetaBeforeInternalMetadata() {
        val content =
            "<meta charset=\"utf-8\">visible" +
                "<meta provider=\"openai:responses_reasoning\">payload</meta>answer"

        assertEquals("<meta charset=\"utf-8\">visibleanswer", cleanMessageContentForCopy(content))
    }

    @Test fun cleanMessageContentForCopy_removesAnthropicContentBlocksMetadata() {
        val content =
            "answer<meta provider=\"anthropic:content_blocks\">payload</meta>"

        assertEquals("answer", cleanMessageContentForCopy(content))
    }

    @Test fun cleanMessageContentForCopy_removesGeminiContentPartsAndUserInternalTags() {
        val content =
            "<memory>internal memory</memory>" +
                "<proxy_sender name=\"Alice\" />" +
                "<reply_to sender=\"AI\" timestamp=\"123\">Replying to: \"prev\"</reply_to>" +
                "hello world" +
                "<meta provider=\"gemini:content_parts\">base64payload</meta>"

        assertEquals("hello world", cleanMessageContentForCopy(content))
    }

    @Test fun cleanMessageContentForReplyPreview_stripsThinkingToolsAndAngleBrackets() {
        val content =
            "<think>long private chain of thought</think>\n" +
                "<tool name=\"search\"><param name=\"q\">abc</param></tool>\n" +
                "Actual   answer\nwith <angle> brackets"

        assertEquals(
            "Actual answer with brackets",
            cleanMessageContentForReplyPreview(content, maxLength = 100),
        )
    }

    @Test fun cleanMessageContentForReplyPreview_truncatesWithEllipsis() {
        val content = "a".repeat(60)
        assertEquals("a".repeat(10) + "...", cleanMessageContentForReplyPreview(content, maxLength = 10))
    }
}
