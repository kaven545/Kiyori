package com.ai.assistance.operit.core.player

import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class MusicSourcePolicyTest {
    @Test fun `import messages never expose arbitrary exception content`() {
        val secret = "provider-error-marker"
        org.junit.Assert.assertFalse(musicSourceImportError(IllegalStateException(secret)).contains(secret))
        org.junit.Assert.assertEquals(MusicSourceFailure.CONNECTION.userMessage,
            musicSourceImportError(MusicSourceException(MusicSourceFailure.CONNECTION)))
    }

    @Test fun `stage timeout retains reason and does not become coroutine cancellation`() = runTest {
        try {
            musicSourceCallWithin(10, MusicSourceFailure.CONNECTION) { delay(20); true }
            fail("Expected connection timeout")
        } catch (failure: MusicSourceException) {
            org.junit.Assert.assertEquals(MusicSourceFailure.CONNECTION, failure.reason)
        }
    }
    @Test fun `source completion keeps its result`() = runBlocking {
        assertEquals("ready", musicSourceCallWithin { "ready" })
    }

    @Test fun `own timeout becomes visible failure instead of cancellation`() = runBlocking {
        try {
            musicSourceCallWithin<String>(10) { awaitCancellation() }
            fail("Expected source timeout")
        } catch (failure: IllegalStateException) {
            assertEquals(MusicSourceFailure.TIMEOUT.userMessage, failure.message)
        }
    }

    @Test fun `outer cancellation is never converted into source failure`() = runBlocking {
        try {
            withTimeout(10) { musicSourceCallWithin<String> { awaitCancellation() } }
            fail("Expected outer cancellation")
        } catch (_: TimeoutCancellationException) { /* 原样传播外层取消。 */ }
    }
}
