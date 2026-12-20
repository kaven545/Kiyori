package com.kiyori.feature.chat.components.visual

import com.kiyori.runtime.extensions.plugins.visualanswer.*
import org.junit.Assert.*
import org.junit.Test

class VisualDataIntegrityTest {
    @Test fun powersBindBeforeSignsAndAcceptSignedExponents() {
        fun eval(s: String) = SafeMathExpressionEvaluator.evaluate(s, emptyMap()).getOrThrow()
        assertEquals(-4.0, eval("-2^2"), 0.0)
        assertEquals(4.0, eval("(-2)^2"), 0.0)
        assertEquals(512.0, eval("2^3^2"), 0.0)
        assertEquals(0.25, eval("2^-2"), 0.0)
        assertEquals(0.00125, eval("1.25e-3"), 1e-14)
        assertEquals(2.0, eval("(".repeat(24) + "2" + ")".repeat(24)), 0.0)
        for (s in listOf("(".repeat(25) + "2" + ")".repeat(25), "1e", "1e+", "1e309", "0^-1", "sqrt(-1)")) {
            assertTrue(s, SafeMathExpressionEvaluator.evaluate(s, emptyMap()).isFailure)
        }
    }

    @Test fun invalidCoordinatesAndMultipleDocumentsNeverProduceAPlausibleGrid() {
        val grid = """{"v":1,"title":"Grid","kind":"grid","data":{"template":"shortest_path_v1","rows":3,"cols":4,"start":[0,0],"end":[1,2]}}"""
        assertTrue(VisualAnswerParser.parse(grid) is VisualAnswerParseOutcome.Ready)
        for (bad in listOf(
            grid + "{}", grid.replace("1,2", "1.5,2"), grid.replace("1,2", "4294967297,2"),
            grid.replace(":3,", ":3.5,"), grid.replace(":1,", ":1.5,"), grid.replace("1,2", "1,4"),
        )) assertTrue(bad, VisualAnswerParser.parse(bad) is VisualAnswerParseOutcome.Invalid)
    }

    @Test fun durationEditsBelongToOneSpanAndSurviveChangingSelection() {
        val original = VisualBody.Timeline("s", listOf(
            TimelineSpan("a", "Build", 0.0, 2.0, "one"),
            TimelineSpan("b", "Build", 0.0, 6.0, "two"),
            TimelineSpan("c", "Test", 6.0, 2.0, "two"),
        ), emptyList())
        val session = VisualAnswerSession(original)
        assertSame(original, session.currentBody(original))
        assertEquals(1, session.taskIndex.intValue)
        session.duration.doubleValue = 7.5
        session.taskIndex.intValue = 0
        session.duration.doubleValue = 3.0
        val table = session.currentBody(original).dataTable()
        assertEquals(listOf("3", "7.5", "2"), table.rows.map { it[3] })
        assertEquals(listOf("0", "0", "7.5"), table.rows.map { it[2] })
        session.resetTimeline()
        assertSame(original, session.currentBody(original))
    }

    @Test fun onlyContiguousSerialChainsMoveEvenWithShuffledInput() {
        val timeline = VisualBody.Timeline("s", listOf(
            TimelineSpan("b", "next", 2.0, 3.0, null),
            TimelineSpan("a", "start", 0.0, 2.0, null),
            TimelineSpan("c", "independent", 5.00000001, 3.0, null),
        ), emptyList())
        assertEquals(listOf(4.0, 0.0, 5.00000001), timeline.adjusted(listOf(3.0,4.0,3.0)).spans.map { it.start })
        val parallel = timeline.copy(spans = timeline.spans + TimelineSpan("d", "fork", 2.0, 1.0, null))
        assertEquals(2.0, parallel.adjusted(listOf(3.0,4.0,3.0,1.0)).spans.first().start, 0.0)
    }

    @Test fun matchingReviewIdsInDifferentTabsNeverShareCheckmarks() {
        val input = """{"v":1,"title":"Review","kind":"review","data":{"tabs":[{"items":[{"id":"a","title":"One","verified":true}]},{"items":[{"id":"a","title":"Two"}]}]}}"""
        val review = (VisualAnswerParser.parse(input) as VisualAnswerParseOutcome.Ready).spec.body
        val session = VisualAnswerSession(review)
        assertEquals(review, session.currentBody(review))
        session.checked[reviewItemKey(1, 0)] = true
        session.checked[reviewItemKey(0, 0)] = false
        assertEquals(listOf("□","✓"), session.currentBody(review).dataTable().rows.map { it[2] })
    }

    @Test fun sliderUsesTheSameSteppedValuesAndBothEndpoints() {
        val coarse = VisualSliderScale(0.0, 100.0, 30.0)
        assertEquals(30.0, coarse.move(0.0, 1), 0.0)
        assertEquals(90.0, coarse.move(100.0, -1), 0.0)
        assertEquals(100.0, coarse.move(90.0, 1), 0.0)
        assertEquals(100.0, coarse.at(1f), 0.0)
        assertEquals(90.0, coarse.at(.93f), 0.0)
        val fractional = VisualSliderScale(-0.1, 1.0, 0.1)
        assertEquals(0.2, fractional.move(0.3, -1), 0.0)
        assertEquals(0.3, fractional.move(0.2, 1), 0.0)
        assertEquals(0.3, fractional.at(fractional.fraction(.3)), 0.0)
    }
}
