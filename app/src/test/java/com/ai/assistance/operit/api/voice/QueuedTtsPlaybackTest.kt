package com.ai.assistance.operit.api.voice

import android.content.Context
import kotlinx.coroutines.*
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.Assert.*
import org.junit.Test
import org.mockito.kotlin.mock

@OptIn(ExperimentalCoroutinesApi::class)
class QueuedTtsPlaybackTest {
    @Test fun `stop cancels preparation completes abandoned sentences and leaves worker reusable`() = runBlocking {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val started = CompletableDeferred<Unit>()
        val cancelled = CompletableDeferred<Unit>()
        val context: Context = mock()
        val queue = QueuedTtsPlayback(context) { request ->
            if (request.text == "old") {
                started.complete(Unit)
                try { awaitCancellation() } finally { cancelled.complete(Unit) }
            }
            null
        }
        try {
            val old = queue.enqueue("old", false, null, null, emptyMap())
            withTimeout(5000) { started.await() }
            val waiting = queue.enqueue("waiting", false, null, null, emptyMap())
            queue.pause()
            queue.stop()
            withTimeout(5000) { cancelled.await(); assertFalse(old.await()); assertFalse(waiting.await()) }
            val next = queue.enqueue("new", false, null, null, emptyMap())
            withTimeout(5000) { assertFalse(next.await()) }
        } finally { queue.shutdown(); Dispatchers.resetMain() }
    }
}
