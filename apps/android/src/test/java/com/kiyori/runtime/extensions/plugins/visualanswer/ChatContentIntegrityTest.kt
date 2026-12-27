package com.kiyori.runtime.extensions.plugins.visualanswer

import com.ai.assistance.operit.core.chat.hooks.PromptTurn
import com.ai.assistance.operit.core.chat.hooks.PromptTurnKind
import com.kiyori.platform.util.TtsCleaner
import com.kiyori.runtime.chat.ConversationSummaryTranscriptFormatter
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34])
class ChatContentIntegrityTest {
    private val ticks = "```"
    private val declaration =
        """{"v":1,"title":"销量","kind":"callout","summary":"增长","data":{"body":"示例数据"}}"""
    private fun copy(text: String) = VisualAnswerTextExtractor.cleanMessageForCopy(text)

    private fun assertSafeStatus(source: String, status: String) {
        assertEquals(status, copy(source))
        assertEquals(status, VisualAnswerTextExtractor.cleanMessageForCopy(source, includeVisualMarkdownTables = false))
        assertEquals(status, TtsCleaner.cleanForSpeech(source, emptyList()))
        assertEquals(status, ConversationSummaryTranscriptFormatter.formatMessageForSummary(source))
        val sanitized = ConversationSummaryTranscriptFormatter.sanitizeSummaryPromptTurns(
            listOf(PromptTurn(PromptTurnKind.ASSISTANT, source)),
        )
        assertEquals(status, sanitized.single().content.trim())
        assertEquals(sanitized, ConversationSummaryTranscriptFormatter.sanitizeSummaryPromptTurns(sanitized))
    }

    @Test fun completeJsonOnlyProjectsDataAfterItsOwnFenceCloses() {
        val open = "${ticks}kiyori-viz\n$declaration"
        val closed = "$open\n$ticks"
        assertTrue(copy(closed).contains("### 销量"))
        assertTrue(copy(closed).contains("示例数据"))
        assertEquals("销量。增长", TtsCleaner.cleanForSpeech(closed, emptyList()))
        assertEquals("销量。增长", ConversationSummaryTranscriptFormatter.formatMessageForSummary(closed))
        for (unclosed in listOf(open, "$open\n~~~", "`$closed", "$closed more", "$closed\r")) {
            assertSafeStatus(unclosed, "图示内容不完整")
        }
        assertEquals("Before\n\nAfter", copy("Before\n<think>\n$closed\n</think>\nAfter"))
    }

    @Test fun rejectedVisualDeclarationsRetainOnlyTheirStatusAcrossSummaryPasses() {
        val invalid = declaration.dropLast(1)
        val unsupported = declaration.replace("\"v\":1", "\"v\":2")
        assertSafeStatus("${ticks}kiyori-viz\n$invalid\n$ticks", "图表数据不完整")
        assertSafeStatus("${ticks}kiyori-viz\n$unsupported\n$ticks", "不支持的可视化协议版本")
        assertSafeStatus("${ticks}kiyori-viz\n$unsupported", "图示内容不完整")
        val limit = declaration + " ".repeat(49_152 - declaration.toByteArray(Charsets.UTF_8).size)
        assertTrue(copy("${ticks}kiyori-viz\r\n$limit\r\n$ticks").contains("### 销量"))
        assertSafeStatus("${ticks}kiyori-viz\r\n$limit \r\n$ticks", "图表数据不完整")
    }

    @Test fun literalVisualExamplesKeepTheirDelimitersAndLineEndingsWhileWidgetsStayPrivate() {
        val closed = "${ticks}kiyori-viz\r\n$declaration\r\n$ticks"
        val tilde = closed.replace(ticks, "~~~")
        val annotated = closed.replace("kiyori-viz", "kiyori-viz example")
        val wrapped = "${ticks}`markdown\r\n$closed\r\n${ticks}`"
        for (literal in listOf(tilde, annotated, wrapped)) {
            val example = "Before\r\n$literal\r\nAfter"
            assertEquals(example, copy(example))
            assertEquals(example, TtsCleaner.cleanForSpeech(example, emptyList()))
            assertEquals(example, ConversationSummaryTranscriptFormatter.formatMessageForSummary(example))
        }
        val xml = tilde.replace(declaration, "<tool>example</tool>")
        assertEquals(xml, copy(xml))
        for (marker in listOf("~~~", ticks)) {
            val widget = "${marker}kiyori-widget\nprivate content"
            assertSafeStatus(widget, "交互内容不完整")
            assertSafeStatus("$widget\n$marker", "交互演示")
        }
    }

    @Test fun protocolEnvelopesStayHiddenAcrossFencedBlocks() {
        val body = "Before\n<think>\n${ticks}xml\nprivate\n$ticks\n</think>\nAfter"
        assertEquals("Before\n\nAfter", copy(body))
        assertEquals("Before\n\nAfter", copy(body.replace("think", "tool_result_ab")))
        assertEquals("Before", copy("Before<think type=\"partial\">hidden"))
    }

    @Test fun copyRetainsCodeWhitespaceAndRealProseBetweenTools() {
        val fenced = "  ~~~txt\none\n\n\n\ntwo\n  ~~~"
        assertEquals(fenced, copy(fenced))
        assertEquals("Keep this", copy("<tool name=\"a\"/>Keep this<tool name=\"b\">hide</tool>"))
        assertEquals("Keep this", copy("<status/>Keep this<status>hide</status>"))
    }

    @Test fun exactBacktickRunsAndLiteralMarkersSurvive() {
        val example = "``a``` <tool>demo</tool> ``"
        assertEquals(example, copy(example))
        val literal = "\uE000KIYORI_INLINE_CODE_0\uE001"
        assertEquals("$literal `demo`", copy("$literal `demo`"))
        val list = (1..3000).joinToString(" ") { "`value$it`" }
        assertEquals(list, copy(list))
    }

    @Test fun speechRemovesInterruptedReasoningBeforeTheUsersXmlCleaner() {
        assertEquals("Answer", TtsCleaner.cleanForSpeech("Answer<THINK type=\"partial\">hidden", listOf("<[^>]+>")))
        assertEquals("Answer", TtsCleaner.cleanForSpeech("<tool/>Answer<tool>secret</tool>", emptyList()))
    }

    @Test fun summaryHooksCannotReintroduceRawWidgetOrVisualDataWithoutXml() {
        val body = "${ticks}kiyori-viz\n" +
            """{"v":1,"title":"Sales","kind":"callout","summary":"Rising","data":{"body":"raw payload"}}""" +
            "\n$ticks\n${ticks}kiyori-widget\nprivate script\n$ticks"
        val turns = PromptTurnKind.entries.map { PromptTurn(it, body) }
        val sanitized = ConversationSummaryTranscriptFormatter.sanitizeSummaryPromptTurns(turns)
        assertEquals(turns.size, sanitized.size)
        for (turn in sanitized) {
            assertTrue(turn.content.contains("Sales"))
            assertFalse(turn.content.contains("raw payload"))
            assertFalse(turn.content.contains("private script"))
        }
        assertEquals(sanitized, ConversationSummaryTranscriptFormatter.sanitizeSummaryPromptTurns(sanitized))
    }

    @Test fun escapedVisualTitlesRemainPlainTextInSummaryButAnnotatedExamplesAreLiteral() {
        val raw = """{"title":"\u003ctool_demo>","kind":"callout","data":{"body":"demo"}}"""
        val source = "${ticks}kiyori-viz\n$raw\n$ticks"
        val annotated = source.replace("kiyori-viz", "kiyori-viz example")
        assertEquals(annotated, copy(annotated))
        val sanitized = ConversationSummaryTranscriptFormatter.sanitizeSummaryPromptTurns(
            listOf(PromptTurn(PromptTurnKind.ASSISTANT, source)),
        ).single().content
        assertFalse(sanitized.contains("<tool_demo>"))
        assertTrue(sanitized.contains("&lt;tool_demo>"))
    }

    @Test fun visiblePreviewsBoundAfterMaskingAndKeepUnicodeIntact() {
        val input = "x".repeat(95) + " sk-" + "a".repeat(40)
        assertFalse(ToolPreview.compact(input, 105).contains("sk-"))
        assertEquals("abc", ToolPreview.compact("abc😀", 4))
        assertEquals("mode=manual", ToolPreview.compact("mode=manual", 30))
        val original = """<tool_result name="x"><content>{"password":"fictional-example"}</content></tool_result>"""
        val safe = ConversationSummaryTranscriptFormatter.formatMessageForSummary(original)
        assertTrue(safe.contains("[REDACTED]"))
        assertFalse(safe.contains("fictional-example"))
        assertTrue(original.contains("fictional-example"))
    }

    @Test fun toolSummariesDoNotDiscloseStructuredOrQuotedSecrets() {
        val examples = listOf(
            """{"api_key":"fictional-example","count":2}""",
            """{"secret":{"first":"x","second":["fictional-example"]},"count":2}""",
            """{"Authorization":"Bearer fictional-example"}""",
            """password="sample fictional-example" other=ok""",
            """Cookie: one=abc; two=fictional-example""",
            """https://example.org/?token=fictional-example&count=2""",
            """<param name="password">fictional-example</param>""",
        )
        for (example in examples) {
            val safe = VisualAnswerTextExtractor.redactSensitiveText(example)
            assertFalse(safe.contains("fictional-example"))
            assertTrue(safe.contains("[REDACTED]"))
            assertEquals(safe, VisualAnswerTextExtractor.redactSensitiveText(safe))
        }
        val text = """<tool name="test"><param name="password">fictional-example</param><param name="mode">manual</param></tool>"""
        val summary = ConversationSummaryTranscriptFormatter.formatMessageForSummary(text)
        assertFalse(summary.contains("fictional-example"))
        assertTrue(summary.contains("mode=manual"))
    }
}
