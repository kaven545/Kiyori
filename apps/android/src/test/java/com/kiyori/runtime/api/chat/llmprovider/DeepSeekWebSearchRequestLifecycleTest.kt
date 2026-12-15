package com.kiyori.runtime.api.chat.llmprovider

import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeepSeekWebSearchRequestLifecycleTest {
    @Test
    fun `lifecycle records attempts retry wait diagnostics and cancellation winner`() {
        var nowNs = 1_000_000_000L
        val lifecycle = DeepSeekWebSearchRequestLifecycle("dss_1") { nowNs }
        lifecycle.configureHttpTimeout(60_000L)
        lifecycle.markAttemptStarted(1)
        nowNs += 100_000_000L
        lifecycle.recordHttpElapsed(100L)
        lifecycle.markRetryWait(500L)
        lifecycle.markAttemptStarted(2)
        nowNs += 50_000_000L
        lifecycle.recordHttpElapsed(50L)
        lifecycle.markResponseReceived("req-abc")
        nowNs += 25_000_000L

        val snapshot = lifecycle.snapshot()
        assertEquals(2, snapshot.attempts)
        assertEquals(150L, snapshot.httpElapsedMs ?: -1L)
        assertEquals(500L, snapshot.retryWaitMs)
        assertEquals("req-abc", snapshot.providerRequestId)
        assertEquals(DeepSeekWebSearchSubmissionState.RESPONSE_STARTED, snapshot.submissionState)
        assertEquals(60_000L, snapshot.configuredTimeoutMs ?: -1L)
        assertEquals(175L, snapshot.elapsedMs)

        assertTrue(
            lifecycle.requestCancellation(
                DeepSeekWebSearchCancellationOwner.TOOLPKG,
                "user cancelled",
            ),
        )
        assertFalse(
            lifecycle.requestCancellation(
                DeepSeekWebSearchCancellationOwner.EXECUTION_OWNER,
                "second cancel ignored",
            ),
        )
        assertTrue(lifecycle.isCancellationRequested())
        val settlement = lifecycle.settle(DeepSeekWebSearchTerminalOutcome.SUCCESS)
        assertNotNull(settlement)
        requireNotNull(settlement)
        assertEquals(DeepSeekWebSearchTerminalOutcome.CANCELLED, settlement.outcome)
        assertEquals("toolpkg", settlement.cancelOwner)
        assertEquals("user cancelled", settlement.cancelReason)
        assertEquals(DeepSeekWebSearchRequestPhase.TERMINAL, settlement.snapshot.phase)
        assertNull(lifecycle.settle(DeepSeekWebSearchTerminalOutcome.SUCCESS))
        assertFalse(
            lifecycle.requestCancellation(
                DeepSeekWebSearchCancellationOwner.BRIDGE,
                "after terminal",
            ),
        )
        val cancellation = settlement.cancellationException()
        assertEquals(DeepSeekWebSearchErrorCode.REQUEST_CANCELLED, cancellation.code)
        assertEquals(2, cancellation.attempts)
        assertEquals(500L, cancellation.retryWaitMs ?: -1L)
        assertEquals("req-abc", cancellation.providerRequestId)
        assertEquals("toolpkg", cancellation.cancelOwner)
        assertEquals("response_started", cancellation.submissionState)
        assertFalse(cancellation.toJson("dss_1").toString().contains("secret"))
    }

    @Test
    fun `success settles once and rejects later cancellation`() {
        var nowNs = 0L
        val lifecycle = DeepSeekWebSearchRequestLifecycle("dss_ok") { nowNs }
        lifecycle.markAttemptStarted(1)
        nowNs += 10_000_000L
        val settlement = lifecycle.settle(DeepSeekWebSearchTerminalOutcome.SUCCESS)
        assertNotNull(settlement)
        requireNotNull(settlement)
        assertEquals(DeepSeekWebSearchTerminalOutcome.SUCCESS, settlement.outcome)
        assertEquals(null, settlement.cancelOwner)
        assertEquals(10L, settlement.snapshot.elapsedMs)
        assertNull(lifecycle.settle(DeepSeekWebSearchTerminalOutcome.FAILURE))
        assertFalse(
            lifecycle.requestCancellation(
                DeepSeekWebSearchCancellationOwner.TOOLPKG,
                "too late",
            ),
        )
        val diagnostics = lifecycle.executionDiagnostics()
        assertEquals(1, diagnostics.attempts)
        assertEquals(10L, diagnostics.totalElapsedMs)
    }

    @Test
    fun `ownership registry settles cancel versus success once and scopes call cancellation`() {
        val registry = DeepSeekWebSearchRequestOwnershipRegistry()
        val firstCancelCount = AtomicInteger()
        val secondCancelCount = AtomicInteger()
        val firstLifecycle = DeepSeekWebSearchRequestLifecycle("dss_first")
        val secondLifecycle = DeepSeekWebSearchRequestLifecycle("dss_second")
        registry.register("dss_first", "call-1", firstLifecycle) {
            firstCancelCount.incrementAndGet()
        }
        registry.register("dss_second", "call-2", secondLifecycle) {
            secondCancelCount.incrementAndGet()
        }

        assertEquals(1, registry.requestCancellationForCall("call-1", "chat stopped"))
        assertEquals(1, firstCancelCount.get())
        assertEquals(0, secondCancelCount.get())
        assertFalse(registry.requestCancellation("dss_first", "again"))
        val firstSettlement = registry.settle("dss_first", DeepSeekWebSearchTerminalOutcome.SUCCESS)
        assertNotNull(firstSettlement)
        requireNotNull(firstSettlement)
        assertEquals(DeepSeekWebSearchTerminalOutcome.CANCELLED, firstSettlement.outcome)
        assertEquals("execution_owner", firstSettlement.cancelOwner)
        assertNull(registry.settle("dss_first", DeepSeekWebSearchTerminalOutcome.SUCCESS))
        assertFalse(registry.requestCancellation("dss_first", "after terminal"))
        assertEquals(1, firstCancelCount.get())
        assertNull(registry.lifecycle("dss_first"))

        assertTrue(registry.requestCancellation("dss_second", "explicit"))
        assertEquals(1, secondCancelCount.get())
        assertFalse(registry.requestCancellation("dss_second", "again"))
        val secondSettlement = registry.settle("dss_second", DeepSeekWebSearchTerminalOutcome.FAILURE)
        assertNotNull(secondSettlement)
        requireNotNull(secondSettlement)
        assertEquals(DeepSeekWebSearchTerminalOutcome.CANCELLED, secondSettlement.outcome)
        assertEquals("toolpkg", secondSettlement.cancelOwner)

        val thirdLifecycle = DeepSeekWebSearchRequestLifecycle("dss_third")
        registry.register("dss_third", "call-3", thirdLifecycle) {}
        assertEquals(1, registry.cancelAll("bridge closed"))
        assertTrue(thirdLifecycle.isCancellationRequested())
    }
}
