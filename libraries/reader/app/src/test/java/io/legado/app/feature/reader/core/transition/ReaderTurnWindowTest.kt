package io.legado.app.feature.reader.core.transition

import io.legado.app.feature.reader.core.model.ReaderPage
import io.legado.app.feature.reader.core.model.ReaderPageId
import io.legado.app.feature.reader.core.model.ReaderPageWindow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderTurnWindowTest {
    private val a = ReaderPage(
        ReaderPageId(3, 5), "", "A", 800, 1200, 0f, 1200f, emptyList(), revision = 12,
    )
    private val b = a.copy(id = ReaderPageId(3, 6), text = "B")
    private val c = a.copy(id = ReaderPageId(3, 7), text = "C")
    private val window = ReaderPageWindow(current = a, next = b)
    private val mode = ReaderTransitionMode.COVER
    private val next = ReaderTurnDirection.NEXT
    private val commit = ReaderTransitionDecision(-800f, true)

    @Test
    fun visualRefreshKeepsTheTurnButRepaginationOfEitherSideDoesNot() {
        val turn = ReaderTurnWindow(1, window, mode, next)
        assertTrue(turn.matches(window.copy(
            current = a.copy(revision = 22, readAloudParagraphIndex = 1),
            next = b.copy(revision = 23),
        ), mode))
        for (change in listOf<(ReaderPage) -> ReaderPage>(
            { it.copy(widthPx = 799) },
            { it.copy(heightPx = 1199) },
            { it.copy(layoutRevision = 13) },
            { it.copy(isPlaceholder = true) },
            { it.copy(id = ReaderPageId(9, 0)) },
        )) {
            assertFalse(turn.matches(window.copy(current = change(a)), mode))
            assertFalse(turn.matches(window.copy(next = change(b)), mode))
        }
        assertFalse(turn.matches(window.copy(next = null), mode))
        assertFalse(turn.matches(window, ReaderTransitionMode.SLIDE))
    }

    @Test
    fun neighborMayLoadOnlyInTheExpectedDirectionAndChapter() {
        val chapterStart = b.copy(id = ReaderPageId(4, 0), layoutRevision = 29)
        val missing = window.copy(next = null)
        for (capture in listOf(missing, window.copy(next = chapterStart.copy(isPlaceholder = true)))) {
            val turn = ReaderTurnWindow(1, capture, mode, next)
            assertTrue(turn.matches(capture, mode))
            assertTrue(turn.matches(window.copy(next = chapterStart), mode))
            assertFalse(turn.matches(window.copy(next = chapterStart.copy(id = ReaderPageId(5, 0))), mode))
            assertFalse(turn.matches(window.copy(next = chapterStart.copy(id = ReaderPageId(4, 1))), mode))
            assertFalse(turn.matches(window.copy(next = c), mode))
        }
        val previous = ReaderPageWindow(
            previous = a.copy(id = ReaderPageId(2, 0), isPlaceholder = true),
            current = a.copy(id = ReaderPageId(3, 0)),
        )
        val reverse = ReaderTurnWindow(2, previous, mode, ReaderTurnDirection.PREVIOUS)
        assertTrue(reverse.matches(previous.copy(previous = a.copy(id = ReaderPageId(2, 24))), mode))
        assertFalse(reverse.matches(previous.copy(previous = a.copy(id = ReaderPageId(1, 24))), mode))
    }

    @Test
    fun streamedTailCanBecomeItsRealPageButCannotSkipOne() {
        val loading = window.copy(next = b.copy(isPlaceholder = true))
        val turn = ReaderTurnWindow(1, loading, mode, next)
        assertTrue(turn.matches(window.copy(next = b.copy(layoutRevision = 42)), mode))
        assertFalse(turn.matches(window.copy(next = c), mode))
        assertFalse(turn.matches(window.copy(next = b.copy(id = ReaderPageId(4, 0))), mode))
        val waiting = window.copy(current = a.copy(isPlaceholder = true))
        assertFalse(ReaderTurnWindow(2, waiting, mode, next).matches(window, mode))
    }

    @Test
    fun newlyLoadedTargetIsPinnedAgainstAnotherReflow() {
        val turns = ReaderTurnSession()
        val loading = window.copy(next = b.copy(isPlaceholder = true))
        val sequence = turns.begin(loading, mode, next)
        assertTrue(turns.accepts(window, mode))
        assertTrue(turns.settle(sequence, commit))
        val reflow = window.copy(next = b.copy(layoutRevision = 43))
        assertFalse(turns.accepts(reflow, mode))
        assertNull(turns.takeForCommit(sequence, reflow, mode))
    }

    @Test
    fun theFirstFinishConsumesTheDecisionAndLateCallbacksCannotEndAnotherTurn() {
        val turns = ReaderTurnSession()
        val first = turns.begin(window, mode, next)
        assertTrue(turns.settle(first, commit))
        assertEquals(next, turns.takeForCommit(first, window, mode))
        assertNull(turns.takeForCommit(first, window, mode))
        val secondWindow = ReaderPageWindow(previous = a, current = b, next = c)
        val second = turns.begin(secondWindow, mode, next)
        assertFalse(turns.settle(first, commit))
        assertNull(turns.takeForCommit(first, secondWindow, mode))
        assertTrue(turns.owns(second))
        assertTrue(turns.settle(second, commit))
        assertEquals(next, turns.takeForCommit(second, secondWindow, mode))
        assertNull(turns.active)
    }

    @Test
    fun cancellationReflowAndExternalAdvanceCannotRearmAnOldDecision() {
        for (animation in ReaderTransitionMode.entries.filter { it != ReaderTransitionMode.SCROLL }) {
            val turns = ReaderTurnSession()
            val bounce = turns.begin(window, animation, next)
            assertTrue(turns.settle(bounce, ReaderTransitionDecision(0f, false)))
            assertFalse(turns.settle(bounce, commit))
            assertNull(turns.takeForCommit(bounce, window, animation))
            val pending = turns.begin(window, animation, next)
            assertTrue(turns.settle(pending, commit))
            assertNull(turns.takeForCommit(pending, window.copy(current = a.copy(layoutRevision = 99)), animation))
            assertNull(turns.takeForCommit(pending, window, animation))
            val held = turns.begin(window, animation, next)
            turns.invalidate()
            assertFalse(turns.settle(held, commit))
            assertNull(turns.takeForCommit(held, ReaderPageWindow(a, b, c), animation))
        }
    }
}
