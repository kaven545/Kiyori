package com.kiyori.runtime.api.chat.llmprovider

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ConfigAdmissionTest {
    @Test
    fun windowCountsCollectionStartsAcrossLongConcurrencyWaits() = runTest {
        val clock = { testScheduler.currentTime }
        val limiter = SlidingWindowRateLimiter(2, clockMs = clock)
        val slots = Semaphore(1)
        val finish = CompletableDeferred<Unit>()
        val starts = mutableListOf<Long>()
        fun submit(first: Boolean = false) = launch {
            withRequestAdmission(limiter, slots) {
                starts.add(clock())
                if (first) finish.await()
            }
        }

        submit(first = true)
        advanceTimeBy(1_000)
        submit()
        advanceTimeBy(61_000)
        assertEquals(listOf(0L), starts)
        finish.complete(Unit)
        advanceTimeBy(1_000)
        submit()
        advanceTimeBy(1_000)
        submit()
        advanceTimeBy(57_999)
        runCurrent()
        assertEquals(listOf(0L, 62_000L, 63_000L), starts)
        assertEquals(1, slots.availablePermits)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(listOf(0L, 62_000L, 63_000L, 122_000L), starts)
        assertEquals(1, slots.availablePermits)
    }

    @Test
    fun cancelWaitingForConcurrencyAndCancelBeforeResumptionDoNotCharge() = runTest {
        val limiter = SlidingWindowRateLimiter(1, clockMs = { testScheduler.currentTime })
        val slots = Semaphore(1, acquiredPermits = 1)
        fun queue() = launch {
            withRequestAdmission(limiter, slots) { error("cancelled request entered") }
        }
        val waiting = queue()
        val handedOff = queue()
        runCurrent()
        waiting.cancelAndJoin()
        assertEquals(0, slots.availablePermits)
        slots.release()
        handedOff.cancelAndJoin()
        assertEquals(1, slots.availablePermits)
        assertEquals(0L, limiter.tryAcquire())
    }

    @Test
    fun cancelAtClockSampleReleasesOnlyConcurrency() = runTest {
        val slots = Semaphore(1)
        lateinit var request: Job
        val limiter = SlidingWindowRateLimiter(1, clockMs = {
            request.cancel()
            0L
        })
        request = launch {
            withRequestAdmission(limiter, slots) { error("cancelled before admission") }
        }
        runCurrent()
        assertTrue(request.isCancelled)
        assertEquals(1, slots.availablePermits)
        assertEquals(0L, limiter.tryAcquire(0L))
    }

    @Test
    fun cancelDuringCollectionOrWindowWaitAndDelegateFailureSettleOnce() = runTest {
        val slots = Semaphore(1)
        val limiter = SlidingWindowRateLimiter(1, clockMs = { testScheduler.currentTime })
        val active = launch { withRequestAdmission(limiter, slots) { awaitCancellation() } }
        runCurrent()
        assertEquals(0, slots.availablePermits)
        active.cancelAndJoin()
        assertEquals(60_000L, limiter.tryAcquire())
        val waiting = launch { withRequestAdmission(limiter, slots) { error("window not open") } }
        runCurrent()
        assertEquals(1, slots.availablePermits)
        waiting.cancelAndJoin()
        advanceTimeBy(60_000)
        val failure = runCatching {
            withRequestAdmission(limiter, slots) { error("delegate failure") }
        }.exceptionOrNull()
        assertEquals("delegate failure", failure?.message)
        assertEquals(60_000L, limiter.tryAcquire())
        assertEquals(1, slots.availablePermits)
    }
}
