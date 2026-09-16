package com.ai.assistance.operit.api.chat.llmprovider

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.withContext
import org.junit.Assert.*
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class ModelProbeDeadlineTest {
    @Test fun timeoutCancelsUnderlyingBlockingRequestAndReturnsNoResult() = runTest {
        val socketClosed = CompletableDeferred<Unit>()
        val result = withModelProbeDeadline(100, { socketClosed.complete(Unit) }) {
            withContext(NonCancellable) { socketClosed.await() }
            "late answer"
        }
        assertNull(result)
        assertTrue(socketClosed.isCompleted)
    }

    @Test fun successDoesNotCancelService() = runTest {
        var cancelled = false
        assertEquals("done", withModelProbeDeadline(100, { cancelled = true }) { "done" })
        assertFalse(cancelled)
    }

    @Test fun callerCancellationReleasesUnderlyingRequest() = runTest {
        val socketClosed = CompletableDeferred<Unit>()
        val task = async {
            withModelProbeDeadline(10_000, { socketClosed.complete(Unit) }) {
                withContext(NonCancellable) { socketClosed.await() }
                awaitCancellation()
            }
        }
        runCurrent()
        task.cancel()
        task.join()
        assertTrue(task.isCancelled)
        assertTrue(socketClosed.isCompleted)
    }
}
