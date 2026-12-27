package com.kiyori.ui.common.composedsl

import java.util.concurrent.CountDownLatch
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class WebDecisionDispatchTest {
    @Test fun allNavigationDecisionsRetainTheirOriginalPayloads() {
        val target = "https://example.invalid/next"
        assertEquals("allow", parseComposeDslWebViewNavigationDecision("allow")?.action)
        assertEquals("cancel", parseComposeDslWebViewNavigationDecision(mapOf("action" to "cancel"))?.action)
        val rewrite = mapOf("action" to "rewrite", "url" to target, "headers" to mapOf("X-Test" to "one"))
        assertEquals(
            ComposeDslWebViewNavigationDecision("rewrite", target, mapOf("X-Test" to "one")),
            parseComposeDslWebViewNavigationDecision(rewrite),
        )
        assertEquals(
            ComposeDslWebViewNavigationDecision("external", target),
            parseComposeDslWebViewNavigationDecision(mapOf("action" to "external", "url" to target)),
        )
        assertNull(parseComposeDslWebViewNavigationDecision("rewrite"))
        assertNull(parseComposeDslWebViewNavigationDecision("unsupported"))
    }

    @Test fun deadlineIncludesQueueTimeAndCannotReopen() {
        var now = 34L
        val ticket = WebViewDispatchDeadline(10) { now }
        now += TimeUnit.MILLISECONDS.toNanos(9L)
        assertTrue(ticket.active())
        now += TimeUnit.MILLISECONDS.toNanos(1L)
        assertFalse(ticket.active())
        val cancelled = WebViewDispatchDeadline(100) { now }
        cancelled.close()
        assertFalse(cancelled.active())
    }

    @Test fun queuedActionDoesNotRunAfterWaiterTimesOut() {
        val lane = ComposeDslWebViewActionLane("test")
        val release = CountDownLatch(1)
        val entered = CountDownLatch(1)
        val stale = AtomicBoolean()
        try {
            assertTrue(lane.executeAsync {
                entered.countDown()
                release.await()
            })
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            assertThrows(TimeoutException::class.java) {
                lane.runBlocking(10) { stale.set(true) }
            }
            release.countDown()
            assertEquals("next", lane.runBlocking(5_000) { "next" })
            assertFalse(stale.get())
        } finally {
            release.countDown()
            lane.shutdown()
        }
        assertFalse(lane.executeAsync { stale.set(true) })
    }

    @Test fun renderCallbackCannotPublishAfterTheActionReturns() {
        val lane = ComposeDslWebViewActionLane("test")
        try {
            val canPublish = lane.runBlocking(5_000) { active ->
                assertTrue(active())
                active
            }
            assertFalse(canPublish())
        } finally {
            lane.shutdown()
        }
    }

    @Test fun changedPageRejectsQueuedActionAndAlreadyComputedReturnValue() {
        val lane = ComposeDslWebViewActionLane("test")
        val current = AtomicBoolean(false)
        val ran = AtomicBoolean()
        try {
            assertThrows(TimeoutException::class.java) {
                lane.runBlocking(5_000, current::get) { ran.set(true) }
            }
            assertFalse(ran.get())
            current.set(true)
            assertThrows(TimeoutException::class.java) {
                lane.runBlocking(5_000, current::get) { active ->
                    ran.set(true)
                    current.set(false)
                    assertFalse(active())
                    "stale"
                }
            }
            assertTrue(ran.get())
        } finally {
            lane.shutdown()
        }
    }

    @Test fun expiredReverseOperationDoesNotExecuteEvenIfAlreadyDequeued() {
        lateinit var dispatched: Runnable
        var removed: Runnable? = null
        var changes = 0
        assertThrows(TimeoutException::class.java) {
            awaitWebViewPost(0, post = { dispatched = it; true }, remove = { removed = it }) { done ->
                changes++
                done("late")
            }
        }
        assertSame(dispatched, removed)
        dispatched.run()
        assertEquals(0, changes)
    }

    @Test fun liveReverseOperationReturnsOnceAndQueueRejectionIsExplicit() {
        var changes = 0
        val result = awaitWebViewPost(5_000, post = { it.run(); true }, remove = {}) { done ->
            changes++
            done("ok")
        }
        assertEquals("ok", result)
        assertThrows(RejectedExecutionException::class.java) {
            awaitWebViewPost(5_000, post = { false }, remove = {}) { changes++ }
        }
        assertEquals(1, changes)
    }
}
