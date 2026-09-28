package com.ai.assistance.operit.core.player

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class MusicSourcePolicyTest {
    @Test fun `source completion keeps its result`() = runBlocking {
        assertEquals("ready", musicSourceCallWithin { "ready" })
    }

    @Test fun `own timeout becomes visible failure instead of cancellation`() = runBlocking {
        try {
            musicSourceCallWithin<String>(10) { awaitCancellation() }
            fail("Expected source timeout")
        } catch (failure: IllegalStateException) {
            assertEquals("音源请求超时，请检查网络和脚本后重试", failure.message)
        }
    }

    @Test fun `outer cancellation is never converted into source failure`() = runBlocking {
        try {
            withTimeout(10) { musicSourceCallWithin<String> { awaitCancellation() } }
            fail("Expected outer cancellation")
        } catch (_: TimeoutCancellationException) { /* 原样传播外层取消。 */ }
    }
}
