package com.ai.assistance.llama

import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit.SECONDS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class LlamaSessionCallsTest {
    private val events = CopyOnWriteArrayList<String>()
    private val calls = LlamaSessionCalls(
        handle = 17L,
        cancelNative = { events.add("cancel $it") },
        releaseNative = { events.add("release $it") }
    )

    @Test(timeout = 15_000)
    fun closeDuringTemplateRejectsWaitingModelWorkAndReleasesOnlyOnExit() {
        val entered = CountDownLatch(1)
        val waiting = CountDownLatch(1)
        val leave = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(2)
        try {
            val template = pool.submit {
                calls.withActiveCall { ptr ->
                    events.add("template $ptr")
                    entered.countDown()
                    check(leave.await(10, SECONDS))
                    events.add("exit")
                }
            }
            assertTrue(entered.await(5, SECONDS))
            val sampling = pool.submit {
                waiting.countDown()
                calls.withActiveCall { events.add("sampling $it") }
            }
            assertTrue(waiting.await(5, SECONDS))
            calls.release()
            calls.release()
            assertEquals(listOf("template 17"), events)
            leave.countDown()
            template.get(5, SECONDS)
            val failure = assertThrows(ExecutionException::class.java) { sampling.get(5, SECONDS) }
            assertTrue(failure.cause is IllegalStateException)
            assertEquals(listOf("template 17", "exit", "release 17"), events)
        } finally {
            leave.countDown()
            pool.shutdownNow()
        }
    }

    @Test(timeout = 15_000)
    fun cancellationDoesNotWaitForGenerationOrLeakIntoAnotherRequest() {
        val entered = CountDownLatch(1)
        val leave = CountDownLatch(1)
        val pool = Executors.newSingleThreadExecutor()
        try {
            val generation = pool.submit<Boolean> {
                calls.generate { ptr, cancelled ->
                    events.add("generate $ptr")
                    entered.countDown()
                    check(leave.await(10, SECONDS))
                    assertTrue(cancelled())
                    true
                }
            }
            assertTrue(entered.await(5, SECONDS))
            calls.cancel()
            calls.cancel()
            assertEquals(listOf("generate 17", "cancel 17"), events)
            leave.countDown()
            assertFalse(generation.get(5, SECONDS))
            assertTrue(calls.generate { _, cancelled -> !cancelled() })
            calls.release()
            calls.cancel()
            assertEquals(listOf("generate 17", "cancel 17", "release 17"), events)
        } finally {
            leave.countDown()
            pool.shutdownNow()
        }
    }

    @Test(timeout = 5_000)
    fun callbackCanCloseWithoutReenteringTheModelOrLosingTheOriginalException() {
        val failure = IllegalArgumentException("callback")
        val thrown = assertThrows(IllegalArgumentException::class.java) {
            calls.generate { ptr, cancelled ->
                events.add("enter $ptr")
                assertThrows(IllegalStateException::class.java) {
                    calls.withActiveCall { events.add("nested $it") }
                }
                calls.release()
                calls.release()
                assertTrue(cancelled())
                events.add("throw")
                throw failure
            }
        }
        assertSame(failure, thrown)
        calls.release()
        assertThrows(IllegalStateException::class.java) { calls.generate { _, _ -> true } }
        assertEquals(listOf("enter 17", "cancel 17", "throw", "release 17"), events)
    }

    @Test
    fun cleanupFailureIsSuppressedOnTheOriginalCallbackFailure() {
        val callbackFailure = IllegalArgumentException("callback")
        val cleanupFailure = IllegalStateException("cleanup")
        val session = LlamaSessionCalls(23L, {}, { throw cleanupFailure })
        val thrown = assertThrows(IllegalArgumentException::class.java) {
            session.generate { _, _ ->
                session.release()
                throw callbackFailure
            }
        }
        assertSame(callbackFailure, thrown)
        assertSame(cleanupFailure, thrown.suppressed.single())
        session.release()
    }

    @Test
    fun idleCloseRetiresTheHandleExactlyOnce() {
        calls.cancel()
        calls.release()
        calls.release()
        assertThrows(IllegalStateException::class.java) { calls.withActiveCall { it } }
        assertEquals(listOf("release 17"), events)
    }
}
