package com.kiyori.feature.chat.components.visual

import androidx.compose.ui.graphics.Color
import com.kiyori.runtime.extensions.plugins.visualanswer.*
import com.kiyori.ui.common.markdown.XmlRenderHostContext
import org.junit.Assert.*
import org.junit.Test

class VisualAnswerDataTest {
    @Test fun nearestUsesActualSpacingAndHandlesExtremeRange() {
        assertNotEquals("0", VisualAnswerParser.formatCompactNumber(0.000001))
        assertEquals(.5f, plotFraction(5.0, 5.0, 5.0), 0f)
        val axis = VisualXAxis(4, listOf(0.0, 1.0, 2.0, 100.0))
        assertEquals(2, axis.nearest(.04f))
        assertEquals(3, axis.nearest(.99f))
        assertEquals(0, VisualXAxis(1, null).nearest(-1f))
        assertEquals(.5f, VisualXAxis(3, listOf(-Double.MAX_VALUE, 0.0, Double.MAX_VALUE))[1], .0001f)
    }

    @Test fun copyIncludesEveryRowAndEscapesMarkdownCells() {
        val numbers = (1..40).joinToString(",")
        val data = """{"v":1,"id":"test","title":"趋势","kind":"line","data":{"x":[$numbers],"series":[{"name":"A|B","values":[$numbers]}]}}"""
        val copy = VisualAnswerTextExtractor.formatVisualFenceAsReadableText(data)
        assertTrue(copy.contains("A\\|B"))
        assertTrue(copy.contains("| 40 | 40 |"))
        assertEquals(42, copy.lines().count { it.startsWith("|") })
    }

    @Test fun identitySurvivesRendererChangesButNeverCrossesMessagesOrVariants() {
        val sessions = VisualAnswerSessions()
        val host = XmlRenderHostContext("MAIN", "one", 10)
        val original = sessions.session(host, 0, 0, "a", null)
        original.dataVisible = true
        assertTrue(sessions.session(host, 0, 0, "a", null).dataVisible)
        assertFalse(sessions.session(host.copy(chatId = "two"), 0, 0, "a", null).dataVisible)
        assertFalse(sessions.session(host.copy(messageRevision = 1), 0, 0, "a", null).dataVisible)
        assertFalse(sessions.session(host, 1, 0, "a", null).dataVisible)
        assertFalse(sessions.session(host, 0, 1, "a", null).dataVisible)
        assertFalse(sessions.session(host, 0, 0, "b", null).dataVisible)
    }

    @Test fun timelineCopiesAdjustedDurationsWithoutMovingIndependentTasks() {
        val spans = listOf(
            TimelineSpan("a", "A", 0.0, 4.0, "one"),
            TimelineSpan("b", "B", 4.0, 2.0, "one"),
            TimelineSpan("c", "C", 2.0, 1.0, "two"),
            TimelineSpan("d", "D", 8.0, 1.0, "one"),
        )
        val body = VisualBody.Timeline("s", spans, emptyList())
        val state = VisualAnswerSession(body)
        assertSame(body, state.currentBody(body))
        state.duration.doubleValue = 5.5
        val table = state.currentBody(body).dataTable()
        assertEquals(listOf("0", "5.5", "2", "8"), table.rows.map { it[2] })
        assertEquals("5.5", table.rows.first()[3])
    }

    @Test fun offlineContentIsIsolatedFromSpeechAndCannotCloseBootstrapWithSavedState() {
        val raw = "<script>hiddenExample()</script>"
        val widget = "~~~kiyori-widget\n$raw\n~~~"
        assertFalse(VisualAnswerTextExtractor.cleanMessageForCopy(widget).contains(raw))
        assertFalse(VisualAnswerTextExtractor.replaceVisualFencesForSpeechOrSummary(widget).contains(raw))
        assertTrue(VisualAnswerTextExtractor.cleanMessageForCopy(widget.replace("kiyori-widget", "html")).contains(raw))
        val doc = buildHardenedSandboxHtmlDocument(
            "<button>Try</button>", savedState = raw, textColor = Color.Black, surfaceColor = Color.White,
            primaryColor = Color.Blue, onPrimaryColor = Color.White, onSurfaceVariantColor = Color.Gray,
            outlineVariantColor = Color.Gray, errorColor = Color.Red, allowInlineScripts = true,
        )
        assertFalse(doc.contains("hiddenExample"))
        assertTrue(doc.contains("connect-src 'none'"))
        assertTrue(doc.contains("frame-src 'none'"))
        assertTrue(doc.indexOf("window.openai") in 0 until doc.indexOf("<button>"))
    }

    @Test fun ambiguousGraphIdsAreRejectedBeforeLayout() {
        val data = """{"v":1,"id":"test","title":"图","kind":"graph","data":{"nodes":[{"id":"a"},{"id":"a"}],"edges":[]}}"""
        assertTrue(VisualAnswerParser.parse(data) is VisualAnswerParseOutcome.Invalid)
    }
}
