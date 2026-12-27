package io.legado.app.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioPlayFocusPolicyTest {
    private val issued = mutableListOf<Any>()
    private val abandoned = mutableListOf<Any>()
    private var allowFocus = true
    private var failLock = false
    private var locks = 0
    private var acquisitions = 0
    private val focus = AudioPlayFocusPolicy<Any>(
        request = {
            val request = Any()
            issued.add(request)
            request.takeIf { allowFocus }
        },
        abandon = { abandoned.add(it) },
        acquireLocks = {
            locks += 1
            acquisitions += 1
            check(!failLock)
        },
        releaseLocks = { locks -= 1 },
    )

    private fun attempt() = AudioPlayAttempt("book", 3, "source")

    @Test
    fun denialNeverAcquiresLocksAndManualResumeRequestsAgain() {
        allowFocus = false
        assertFalse(focus.start(attempt(), ignoreFocus = false))
        assertNull(focus.current)
        assertEquals(0, acquisitions)
        assertTrue(abandoned.isEmpty())

        allowFocus = true
        assertTrue(focus.start(attempt(), ignoreFocus = false))
        focus.stop()
        allowFocus = false
        assertFalse(focus.start(attempt(), ignoreFocus = false))
        assertEquals(3, issued.size)
        assertSame(issued[1], abandoned.single())
        assertEquals(1, acquisitions)
        assertEquals(0, locks)
    }

    @Test
    fun transientLossKeepsOriginalRequestAndConsumesGainOnlyOnce() {
        val current = attempt()
        assertTrue(focus.start(current, ignoreFocus = false))
        assertFalse(focus.regain(current, "book", 3, "source"))
        assertTrue(focus.interrupt(current))
        assertFalse(focus.interrupt(current))
        assertFalse(focus.canPlay(current))
        assertEquals(0, locks)
        assertTrue(abandoned.isEmpty())
        assertTrue(focus.regain(current, "book", 3, "source"))
        assertFalse(focus.regain(current, "book", 3, "source"))
        assertTrue(focus.canPlay(current))
        assertEquals(2, acquisitions)
        assertEquals(1, locks)
        focus.stop()
        focus.stop()
        assertEquals(0, locks)
        assertSame(issued.single(), abandoned.single())
    }

    @Test
    fun explicitPauseDuringInterruptionRejectsLateGainEvenAfterSameSourceRestarts() {
        val old = attempt()
        focus.start(old, ignoreFocus = false)
        focus.interrupt(old)
        focus.stop()
        assertFalse(focus.regain(old, "book", 3, "source"))
        assertEquals(0, locks)
        assertSame(issued.single(), abandoned.single())

        val next = attempt()
        assertTrue(focus.start(next, ignoreFocus = false))
        assertFalse(focus.canPlay(old))
        assertFalse(focus.interrupt(old))
        assertTrue(focus.interrupt(next))
        assertFalse(focus.regain(old, "book", 3, "source"))
        assertTrue(focus.regain(next, "book", 3, "source"))
        assertTrue(focus.canPlay(next))
        focus.stop()
        assertEquals(issued, abandoned)
        assertEquals(0, locks)
    }

    @Test
    fun changedSelectionDiscardsInterruptedRequest() {
        for ((book, chapter, source) in listOf(
            Triple(null, 3, "source"),
            Triple("other", 3, "source"),
            Triple("book", 4, "source"),
            Triple("book", 3, "other"),
        )) {
            val old = attempt()
            focus.start(old, ignoreFocus = false)
            focus.interrupt(old)
            assertFalse(focus.regain(old, book, chapter, source))
            assertFalse(focus.regain(old, "book", 3, "source"))
            assertNull(focus.current)
            assertEquals(issued, abandoned)
            assertEquals(0, locks)
        }
    }

    @Test
    fun ignoreFocusReplacesExistingGrantWithoutRequestingAnother() {
        focus.start(attempt(), ignoreFocus = false)
        val next = attempt()
        assertTrue(focus.start(next, ignoreFocus = true))
        assertSame(issued.single(), abandoned.single())
        assertTrue(focus.canPlay(next))
        assertFalse(focus.interrupt(next))
        assertEquals(1, locks)
        focus.stop()
        assertEquals(0, locks)
        assertEquals(issued, abandoned)
    }

    @Test
    fun partialLockFailureReleasesLocksAndOriginalGrant() {
        failLock = true
        val error = runCatching { focus.start(attempt(), ignoreFocus = false) }.exceptionOrNull()
        assertTrue(error is IllegalStateException)
        assertNull(focus.current)
        assertEquals(0, locks)
        assertSame(issued.single(), abandoned.single())
    }
}
