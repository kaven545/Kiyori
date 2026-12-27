package com.kiyori.runtime.api.chat.library

import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryQueue67Test {
    @Test
    fun scanFailure() = runTest {
        val failures = mutableListOf<Pair<String?, Exception>>()
        val scan = MemoryAutoSaveScan { profile, error -> failures += profile to error }
        val serviceError = IllegalStateException("service")
        val markError = IOException("markProcessing")
        val repositoryError = IOException("repository")
        val submitted = mutableListOf<String>()
        var round = 0
        suspend fun poll() {
            assertTrue(scan.runUnlessBusy {
                round++
                if (round == 1) throw serviceError
                assertFalse(scan.runUnlessBusy { throw AssertionError("overlapping scan") })
                scan.forEachProfile(listOf("A", "B", "C")) { profile ->
                    if (round == 2 && profile == "B") throw repositoryError
                    if (round == 2 && profile == "A") throw markError
                    submitted += profile
                }
            })
        }

        poll()
        assertTrue(submitted.isEmpty())
        poll()
        assertEquals(listOf("C"), submitted)
        poll()
        assertEquals(listOf("C", "A", "B", "C"), submitted)
        assertEquals(listOf(null to serviceError, "A" to markError, "B" to repositoryError), failures)
    }

    @Test
    fun scanFailureDoesNotRepeatAnUnconfirmedSubmissionWithinTheRound() = runTest {
        val failures = mutableListOf<String?>()
        val scan = MemoryAutoSaveScan { profile, _ -> failures += profile }
        val submitted = mutableListOf<String>()
        scan.runUnlessBusy {
            scan.forEachProfile(listOf("A", "A", "B")) { profile ->
                submitted += profile
                if (profile == "A") throw IOException("confirmation unavailable")
            }
        }
        assertEquals(listOf("A", "B"), submitted)
        assertEquals(listOf("A"), failures)
    }

    @Test
    fun scanFailurePropagatesCancellationAndReleasesTheRound() = runTest {
        val scan = MemoryAutoSaveScan { _, _ -> throw AssertionError("reported cancellation") }
        val cancelled = CancellationException("stop")
        val visited = mutableListOf<String>()
        val thrown = try {
            scan.runUnlessBusy {
                scan.forEachProfile(listOf("A", "B")) { profile ->
                    visited += profile
                    throw cancelled
                }
            }
            null
        } catch (error: CancellationException) {
            error
        }
        assertSame(cancelled, thrown)
        assertEquals(listOf("A"), visited)

        val interrupted = launch {
            scan.runUnlessBusy {
                scan.forEachProfile(listOf("A", "B")) { profile ->
                    visited += profile
                    currentCoroutineContext().cancel()
                    throw IOException("interrupted")
                }
            }
        }
        interrupted.join()
        assertTrue(interrupted.isCancelled)
        assertTrue(scan.runUnlessBusy { visited += "next" })
        assertEquals(listOf("A", "A", "next"), visited)
    }
}
