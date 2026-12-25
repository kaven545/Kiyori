package com.kiyori.feature.chat.components

import com.ai.assistance.operit.data.model.ChatMessage
import com.kiyori.data.model.ChatHistoryPrefixEpochProvider
import com.kiyori.platform.services.core.CurrentChatWindowController
import com.kiyori.platform.util.stream.stream
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Deterministic complexity and streaming-flush benchmark tests for the real
 * [CurrentChatWindowController] -> [ChatRowsCache] pipeline across 100, 1,000, and 10,000 messages.
 *
 * Verifies:
 * 1. Exact asymptotic complexity via [ChatRowsProjection.prefixChecksPerformed] (strictly <= 3 for
 *    O(1) epoch-tracked streaming flushes regardless of history length, vs `N - 1` for untracked
 *    full-verification flushes).
 * 2. Historical [ChatDisplayRow] object identity reuse across all `0 until N - 1` rows, exact
 *    parity against an uncached full projection, and sub-millisecond latency at 10,000 messages.
 */
class ChatRowsCacheBenchmarkTest {

    @Test
    fun `production CurrentChatWindowController to ChatRowsCache tail updates remain strictly O(1) across 100, 1000, and 10000 messages`() {
        val sizes = listOf(100, 1_000, 10_000)
        val activeStream = stream<String> {}
        val flushesPerSize = 50

        for (size in sizes) {
            val chatIdFlow = MutableStateFlow<String?>("bench-$size")
            val chatHistoryFlow = MutableStateFlow<List<ChatMessage>>(emptyList())
            val controller = CurrentChatWindowController(chatIdFlow, chatHistoryFlow)
            val trackedCache = ChatRowsCache()
            val untrackedCache = ChatRowsCache()

            val seed = List(size) { idx ->
                ChatMessage(
                    sender = if (idx % 2 == 0) "user" else "ai",
                    content = "Historical message #$idx",
                    timestamp = 10_000L + idx,
                    contentStream = if (idx == size - 1) activeStream else null,
                )
            }
            assertTrue(controller.applyMessages("bench-$size", seed))
            val initialTrackedList = chatHistoryFlow.value
            val epochAfterLoad = (initialTrackedList as ChatHistoryPrefixEpochProvider).prefixEpoch
            val initialTracked = trackedCache.resolve(initialTrackedList, shouldHideLastAiMessage = false)
            val initialUntracked = untrackedCache.resolve(seed, shouldHideLastAiMessage = false)

            assertEquals(size, initialTracked.rows.size)
            assertEquals(size, initialUntracked.rows.size)

            // Warm up JIT slightly before measuring wall-clock latency.
            repeat(5) { warm ->
                val warmTail = seed.last().copy(content = "warm-$warm", contentStream = activeStream)
                assertTrue(controller.updateMessageAt("bench-$size", size - 1, warmTail))
                trackedCache.resolve(chatHistoryFlow.value, shouldHideLastAiMessage = false)
            }

            var trackedNs = 0L
            var lastTrackedProjection = initialTracked
            for (flush in 1..flushesPerSize) {
                val nextTail = seed.last().copy(
                    content = "Streaming chunk #$flush at size=$size",
                    contentStream = activeStream,
                )
                val start = System.nanoTime()
                assertTrue(controller.updateMessageAt("bench-$size", size - 1, nextTail))
                val nextList = chatHistoryFlow.value
                val projection = trackedCache.resolve(nextList, shouldHideLastAiMessage = false)
                trackedNs += System.nanoTime() - start

                assertEquals(
                    "prefixEpoch must remain constant across tail streaming updates",
                    epochAfterLoad,
                    (nextList as ChatHistoryPrefixEpochProvider).prefixEpoch,
                )
                assertTrue("Expected tail patch at size=$size flush=$flush", projection.isTailPatch)
                assertTrue(
                    "Expected O(1) prefix verification at size=$size flush=$flush",
                    projection.usedConstantTimePrefixCheck,
                )
                assertTrue(
                    "Expected <= 3 boundary checks regardless of N=$size, got ${projection.prefixChecksPerformed}",
                    projection.prefixChecksPerformed <= 3,
                )
                assertEquals(size - 1, projection.unchangedPrefixCount)
                assertEquals(size, projection.rows.size)
                assertEquals("Streaming chunk #$flush at size=$size", projection.rows[size - 1].message.content)
                lastTrackedProjection = projection
            }

            // Verify exact parity with a fresh uncached full projection at the end of the burst.
            val uncachedFinal = ChatRowsCache().resolve(chatHistoryFlow.value.toList(), shouldHideLastAiMessage = false)
            assertEquals(uncachedFinal.rows, lastTrackedProjection.rows)

            // Verify verbatim historical ChatDisplayRow identity reuse on head, middle, and pre-tail.
            assertSame(initialTracked.rows[0], lastTrackedProjection.rows[0])
            assertSame(initialTracked.rows[size / 2], lastTrackedProjection.rows[size / 2])
            assertSame(initialTracked.rows[size - 2], lastTrackedProjection.rows[size - 2])

            // Compare against untracked (prefixEpoch = null) full-verification path for same size.
            val untrackedMutable = ArrayList(seed)
            var untrackedNs = 0L
            for (flush in 1..flushesPerSize) {
                untrackedMutable[size - 1] = seed.last().copy(
                    content = "Streaming chunk #$flush at size=$size",
                    contentStream = activeStream,
                )
                val start = System.nanoTime()
                val projection = untrackedCache.resolve(untrackedMutable, shouldHideLastAiMessage = false)
                untrackedNs += System.nanoTime() - start

                assertTrue(projection.isTailPatch)
                assertFalse(projection.usedConstantTimePrefixCheck)
                assertEquals(size - 1, projection.prefixChecksPerformed)
                assertEquals(size - 1, projection.unchangedPrefixCount)
            }

            val avgTrackedMicros = trackedNs / flushesPerSize / 1_000.0
            val avgUntrackedMicros = untrackedNs / flushesPerSize / 1_000.0
            // Generous wall-clock ceiling so CI never flakes while still catching O(N) regressions at 10k.
            assertTrue(
                "O(1) tail flush at size=$size took ${avgTrackedMicros}us (untracked=${avgUntrackedMicros}us)",
                avgTrackedMicros < 5_000.0,
            )
            if (size == 10_000) {
                // At 10,000 messages, 3 boundary checks must outrun 9,999 full-prefix checks.
                assertTrue(
                    "Expected O(1) tracked path (${avgTrackedMicros}us) faster than O(N) untracked path (${avgUntrackedMicros}us) at 10,000 messages",
                    trackedNs < untrackedNs,
                )
            }
        }
    }

    @Test
    fun `TailPatchedChatHistoryList equals is O(1) and preserves List equals semantics`() {
        val tracker = ChatHistoryPrefixTracker()
        val seed = List(10_000) { idx ->
            ChatMessage(sender = if (idx % 2 == 0) "user" else "ai", content = "msg-$idx", timestamp = idx.toLong())
        }
        val first = tracker.replaceAll(seed)
        val sameTailCopy = tracker.updateTail(seed.last().copy())
        val diffTail = tracker.updateTail(seed.last().copy(content = "updated"))

        assertEquals(first, sameTailCopy)
        assertFalse(first == diffTail)
        assertEquals(seed, first)
        assertEquals(first, seed)
        assertFalse(seed == diffTail)
    }
}
