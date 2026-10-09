package com.kiyori.runtime.api.chat.enhance

import java.io.IOException
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class ToolExecutionLifecycleTest {
    @Test fun cancelledCallerSettlesLedgerAndAuditWithoutExecutingAgain() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val stages = mutableListOf<String>()
        var identity: String? = null
        var executed = false
        val caller = launch {
            try {
                ToolExecutionLifecycle.acquire(claim = {
                    entered.complete(Unit)
                    release.await()
                    "identity"
                }, received = { identity = it })
                executed = true
            } catch (cancelled: CancellationException) {
                ToolExecutionLifecycle.settleFailure(cancelled,
                    ledger = { delay(1); assertEquals("identity", identity); stages.add("ledger") },
                    audit = { delay(1); stages.add("audit") }, failed = { _, _ -> fail("Unexpected cleanup error") })
                throw cancelled
            }
        }
        entered.await()
        caller.cancel()
        release.complete(Unit)
        caller.join()
        assertFalse(executed)
        assertEquals(listOf("ledger", "audit"), stages)
    }

    @Test fun cancelledBeforeClaimDoesNotAcquire() = runBlocking {
        var claims = 0
        val caller = launch {
            currentCoroutineContext().cancel()
            ToolExecutionLifecycle.acquire<String>(claim = { claims++; "identity" }, received = {})
        }
        caller.join()
        assertEquals(0, claims)
    }

    @Test fun ledgerFailureStillAttemptsAuditAndPreservesBothFailures() = runBlocking {
        val original = IOException("original execution")
        val ledger = IOException("ledger write")
        val audit = IOException("audit write")
        val reported = mutableListOf<String>()
        ToolExecutionLifecycle.settleFailure(original,
            ledger = { throw ledger }, audit = { throw audit }, failed = { label, _ -> reported.add(label) })
        assertEquals(listOf("ledger", "audit"), reported)
        assertEquals(2, original.suppressed.size)
        for ((index, expected) in listOf(ledger, audit).withIndex()) {
            val actual = original.suppressed[index]
            assertEquals(expected.javaClass, actual.javaClass)
            assertEquals(expected.message, actual.message)
            // 协程恢复可复制异常；验证保留真实原始 cause，不依赖恢复外层的引用身份。
            assertTrue(generateSequence(actual) { it.cause }.any { it === expected })
        }
        assertEquals("original execution", original.message)
    }

    @Test fun cleanupTimeoutDoesNotBlockOtherOwnerAndDiagnosticsCannotMaskOriginal() = runBlocking {
        val original = CancellationException("caller closed")
        val diagnostic = IOException("diagnostic failed")
        var audited = false
        ToolExecutionLifecycle.settleFailure(original, timeoutMs = 25,
            ledger = { awaitCancellation() }, audit = { audited = true },
            failed = { _, _ -> throw diagnostic })
        assertTrue(audited)
        assertTrue(original.suppressed.any { it is TimeoutCancellationException })
        assertTrue(original.suppressed.any { it === diagnostic })
    }

    @Test fun acquisitionTimeoutDoesNotPublishIdentity() = runBlocking {
        var received = false
        try {
            ToolExecutionLifecycle.acquire(timeoutMs = 25,
                claim = { awaitCancellation() }, received = { received = true })
            fail("Acquisition must time out")
        } catch (_: TimeoutCancellationException) { }
        assertFalse(received)
    }
}
