package com.kiyori.runtime.api.voice

import android.content.Context
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.*
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.Assert.*
import org.junit.Test
import org.mockito.kotlin.mock

@OptIn(ExperimentalCoroutinesApi::class)
class QueuedTtsPlaybackTest {
    // 合成仍在真实 IO 调度器运行。主线程串行执行，让停止与旧合成返回的顺序由门闩控制。
    private fun onSerialMain(block: suspend () -> Unit) {
        Executors.newSingleThreadExecutor().asCoroutineDispatcher().use { main ->
            Dispatchers.setMain(main)
            try {
                runBlocking { withTimeout(5_000L) { block() } }
            } finally {
                runBlocking(main) { yield() }
                Dispatchers.resetMain()
            }
        }
    }

    private suspend fun QueuedTtsPlayback.submit(text: String) =
        enqueue(text, false, null, null, emptyMap())

    @Test
    fun pausedPreparationResumesWithoutResubmission() = onSerialMain {
        val calls = AtomicInteger()
        val started = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        val queue = QueuedTtsPlayback(mock()) {
            calls.incrementAndGet()
            started.complete(Unit)
            finish.await()
            null
        }
        try {
            val first = queue.submit("first")
            started.await()
            assertTrue(queue.pause())
            assertTrue(queue.hasPendingOrPlaying)
            assertFalse(first.isCompleted)
            assertTrue(queue.resume())
            assertFalse(first.isCompleted)
            finish.complete(Unit)
            assertFalse(first.await())
            assertEquals(1, calls.get())
            assertFalse(queue.hasPendingOrPlaying)
        } finally {
            queue.shutdown()
        }
    }

    @Test
    fun lateAudioFromStoppedGenerationClosesOnceWithoutDecrementingNextSentence() = onSerialMain {
        val started = CompletableDeferred<Unit>()
        val returnOld = CompletableDeferred<Unit>()
        val oldClosed = CompletableDeferred<Unit>()
        val closes = AtomicInteger()
        val nextStarted = CompletableDeferred<Unit>()
        val finishNext = CompletableDeferred<Unit>()
        val queue = QueuedTtsPlayback(mock()) { request ->
            if (request.text == "old") {
                started.complete(Unit)
                withContext(NonCancellable) { returnOld.await() }
                QueuedTtsPlayback.Audio(File("old")) {
                    closes.incrementAndGet()
                    oldClosed.complete(Unit)
                }
            } else {
                nextStarted.complete(Unit)
                finishNext.await()
                null
            }
        }
        try {
            val old = queue.submit("old")
            started.await()
            queue.stop()
            val next = queue.submit("next")
            nextStarted.await()
            assertFalse(old.await())
            returnOld.complete(Unit)
            oldClosed.await()
            assertTrue(queue.hasPendingOrPlaying)
            assertFalse(next.isCompleted)
            finishNext.complete(Unit)
            assertFalse(next.await())
            assertFalse(queue.hasPendingOrPlaying)
            assertEquals(1, closes.get())
        } finally {
            returnOld.complete(Unit)
            queue.shutdown()
        }
    }

    @Test
    fun shutdownSettlesTheFullBufferAndClosesEveryUndeliveredAudio() = onSerialMain {
        val ready = CompletableDeferred<Unit>()
        val closed = CompletableDeferred<Unit>()
        val created = AtomicInteger()
        val returned = AtomicInteger()
        val queue = QueuedTtsPlayback(mock()) { request ->
            if (request.text == "head") awaitCancellation()
            // 队头正在准备，四句占满缓冲，还有一句卡在 send，最后一句仍在 requests。
            if (created.incrementAndGet() == 5) ready.complete(Unit)
            QueuedTtsPlayback.Audio(File(request.text)) {
                if (returned.incrementAndGet() == 5) closed.complete(Unit)
            }
        }
        try {
            val first = queue.submit("head")
            val tail = List(6) { queue.submit("tail-$it") }
            ready.await()
            queue.shutdown()
            assertFalse(first.await())
            tail.forEach { assertFalse(it.await()) }
            closed.await()
            assertEquals(5, created.get())
            assertEquals(5, returned.get())
            assertFalse(queue.hasPendingOrPlaying)
            assertFalse(queue.submit("after").await())
        } finally {
            queue.shutdown()
        }
    }

    @Test
    fun failedOrCancelledHeadInvalidatesPrefetchedTailWithoutRetry() = onSerialMain {
        for (failure in listOf(null, IOException("prepare failed"), CancellationException("interrupted"))) {
            val tailPrepared = CompletableDeferred<Unit>()
            val tailClosed = CompletableDeferred<Unit>()
            val closes = AtomicInteger()
            val headAttempts = AtomicInteger()
            val queue = QueuedTtsPlayback(mock()) { request ->
                when (request.text) {
                    "first" -> {
                        headAttempts.incrementAndGet()
                        tailPrepared.await()
                        if (failure != null) throw failure
                        null
                    }
                    "tail" -> {
                        tailPrepared.complete(Unit)
                        QueuedTtsPlayback.Audio(File("tail")) {
                            closes.incrementAndGet()
                            tailClosed.complete(Unit)
                        }
                    }
                    else -> null
                }
            }
            try {
                val first = queue.submit("first")
                val tail = queue.submit("tail")
                if (failure == null) {
                    assertFalse(first.await())
                } else {
                    val caught = runCatching { first.await() }.exceptionOrNull()
                    assertEquals(failure.javaClass, caught?.javaClass)
                    assertEquals(failure.message, caught?.message)
                }
                assertFalse(tail.await())
                tailClosed.await()
                assertEquals(1, closes.get())
                assertEquals(1, headAttempts.get())
                assertFalse(queue.hasPendingOrPlaying)
                assertFalse(queue.submit("next").await())
            } finally {
                queue.shutdown()
            }
        }
    }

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
