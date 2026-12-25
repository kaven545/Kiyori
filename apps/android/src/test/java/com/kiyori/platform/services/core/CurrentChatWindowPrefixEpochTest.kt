package com.kiyori.platform.services.core

import com.ai.assistance.operit.data.model.ChatMessage
import com.kiyori.data.model.ChatHistoryPrefixEpochProvider
import com.kiyori.data.model.TailPatchedChatHistoryList
import com.kiyori.feature.chat.components.ChatRowsCache
import com.kiyori.platform.util.stream.stream
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * End-to-end verification of the real production [CurrentChatWindowController] -> [ChatRowsCache]
 * prefix-epoch pipeline.
 */
class CurrentChatWindowPrefixEpochTest {
    private val chatIdFlow = MutableStateFlow<String?>("chat-1")
    private val chatHistoryFlow = MutableStateFlow<List<ChatMessage>>(emptyList())
    private val controller = CurrentChatWindowController(chatIdFlow, chatHistoryFlow)

    private fun seedMessages(count: Int, startTimestamp: Long = 1_000L): List<ChatMessage> =
        List(count) { idx ->
            ChatMessage(
                sender = if (idx % 2 == 0) "user" else "ai",
                content = "msg-$idx",
                timestamp = startTimestamp + idx,
            )
        }

    private fun assertMatchesUncached(
        cache: ChatRowsCache,
        messages: List<ChatMessage>,
        shouldHideLastAiMessage: Boolean = false,
    ) {
        val tracked = cache.resolve(messages, shouldHideLastAiMessage = shouldHideLastAiMessage)
        val uncached = ChatRowsCache().resolve(messages.toList(), shouldHideLastAiMessage = shouldHideLastAiMessage)
        assertEquals(uncached.rows, tracked.rows)
    }

    @Test
    fun `tail streaming updates preserve prefixEpoch and hit O(1) cache path`() {
        val cache = ChatRowsCache()
        val activeStream = stream<String> {}
        val seed = seedMessages(60).toMutableList().apply {
            this[lastIndex] = last().copy(content = "chunk-0", contentStream = activeStream)
        }
        assertTrue(controller.applyMessages("chat-1", seed))

        val initialList = chatHistoryFlow.value
        assertTrue(initialList is TailPatchedChatHistoryList)
        val epochAfterLoad = (initialList as ChatHistoryPrefixEpochProvider).prefixEpoch
        assertEquals(epochAfterLoad, controller.currentPrefixEpoch())

        val initialProjection = cache.resolve(initialList, shouldHideLastAiMessage = false)
        assertEquals(60, initialProjection.rows.size)

        for (step in 1..15) {
            val updatedTail = seed.last().copy(content = "chunk-$step", contentStream = activeStream)
            assertTrue(controller.updateMessageAt("chat-1", seed.lastIndex, updatedTail))

            val currentList = chatHistoryFlow.value
            assertTrue(currentList is TailPatchedChatHistoryList)
            assertEquals(epochAfterLoad, (currentList as ChatHistoryPrefixEpochProvider).prefixEpoch)

            val projection = cache.resolve(currentList, shouldHideLastAiMessage = false)
            assertTrue(projection.isTailPatch)
            assertTrue(projection.usedConstantTimePrefixCheck)
            assertTrue("Expected <= 3 boundary checks, got ${projection.prefixChecksPerformed}", projection.prefixChecksPerformed <= 3)
            assertEquals(59, projection.unchangedPrefixCount)
            assertSame(initialProjection.rows[0], projection.rows[0])
            assertSame(initialProjection.rows[29], projection.rows[29])
            assertSame(initialProjection.rows[58], projection.rows[58])
            assertEquals("chunk-$step", projection.rows[59].message.content)

            val fresh = ChatRowsCache().resolve(currentList.toList(), shouldHideLastAiMessage = false)
            assertEquals(fresh.rows, projection.rows)
        }
    }

    @Test
    fun `non-sampled mid-history edit favorite toggle and variant switch advance prefixEpoch and never stale-cache`() {
        val cache = ChatRowsCache()
        val seed = seedMessages(50)
        controller.applyMessages("chat-1", seed)
        val initialProjection = cache.resolve(chatHistoryFlow.value, shouldHideLastAiMessage = false)
        val initialEpoch = controller.currentPrefixEpoch()

        // Index 7 is NOT a sampled boundary index (0, 24, 48).
        val nonSampledIndex = 7
        val editedMessage = seed[nonSampledIndex].copy(content = "edited-middle-7")
        assertTrue(controller.updateMessageAt("chat-1", nonSampledIndex, editedMessage))
        assertTrue(controller.currentPrefixEpoch() > initialEpoch)

        val afterEdit = cache.resolve(chatHistoryFlow.value, shouldHideLastAiMessage = false)
        assertFalse(afterEdit.isTailPatch)
        assertFalse(afterEdit.usedConstantTimePrefixCheck)
        assertEquals(nonSampledIndex, afterEdit.unchangedPrefixCount)
        assertEquals("edited-middle-7", afterEdit.rows[nonSampledIndex].message.content)
        assertSame(initialProjection.rows[0], afterEdit.rows[0])
        assertMatchesUncached(ChatRowsCache(), chatHistoryFlow.value)

        // Favorite toggle on another non-sampled index (13).
        val epochBeforeFav = controller.currentPrefixEpoch()
        val favMessage = chatHistoryFlow.value[13].copy(isFavorite = true)
        assertTrue(controller.updateMessageAt("chat-1", 13, favMessage))
        assertTrue(controller.currentPrefixEpoch() > epochBeforeFav)

        val afterFav = cache.resolve(chatHistoryFlow.value, shouldHideLastAiMessage = false)
        assertFalse(afterFav.usedConstantTimePrefixCheck)
        assertTrue(afterFav.rows[13].message.isFavorite)

        // Variant switch on non-sampled index (19) via full reload (applyLoadResult).
        val epochBeforeVariant = controller.currentPrefixEpoch()
        val reloadRequest = requireNotNull(controller.beginLoad("chat-1", ChatWindowLoadOperation.REFRESH))
        val reloaded = chatHistoryFlow.value.toMutableList().apply {
            this[19] = this[19].copy(variantCount = 3, selectedVariantIndex = 2, content = "variant-2")
        }
        assertTrue(controller.applyLoadResult(reloadRequest, CurrentChatWindowLoadResult(reloaded, false, false)))
        assertTrue(controller.currentPrefixEpoch() > epochBeforeVariant)
        assertTrue(chatHistoryFlow.value is TailPatchedChatHistoryList)

        val afterVariant = cache.resolve(chatHistoryFlow.value, shouldHideLastAiMessage = false)
        assertFalse(afterVariant.usedConstantTimePrefixCheck)
        assertEquals(2, afterVariant.rows[19].message.selectedVariantIndex)
        assertEquals("variant-2", afterVariant.rows[19].message.content)
        assertEquals(
            ChatRowsCache().resolve(chatHistoryFlow.value.toList(), shouldHideLastAiMessage = false).rows,
            afterVariant.rows,
        )
    }

    @Test
    fun `applyFlags and snapshot preserve TailPatchedChatHistoryList and prefixEpoch`() {
        val cache = ChatRowsCache()
        val seed = seedMessages(40)
        controller.applyMessages("chat-1", seed, hasOlderPersistedHistory = false, hasNewerPersistedHistory = false)
        val beforeSnapshot = chatHistoryFlow.value
        val epochBeforeFlags = controller.currentPrefixEpoch()
        cache.resolve(beforeSnapshot, shouldHideLastAiMessage = false)

        val snapshot = requireNotNull(controller.snapshot("chat-1"))
        assertSame("snapshot() must preserve immutable list reference", beforeSnapshot, snapshot.messages)

        controller.applyFlags(
            snapshot = snapshot,
            result = CurrentChatWindowLoadResult(
                messages = snapshot.messages.toList(), // Even if result carries a plain copy, applyFlags must not overwrite flow.
                hasOlderPersistedHistory = true,
                hasNewerPersistedHistory = false,
            ),
        )

        assertSame("applyFlags() must never strip or overwrite chatHistoryFlow.value", beforeSnapshot, chatHistoryFlow.value)
        assertTrue(controller.hasOlderDisplayHistory.value)
        assertFalse(controller.hasNewerDisplayHistory.value)
        assertEquals(epochBeforeFlags, controller.currentPrefixEpoch())

        // Subsequent streaming tail update must still hit the O(1) prefix-epoch path.
        assertTrue(controller.updateMessageAt("chat-1", 39, seed.last().copy(content = "stream-after-flags")))
        val afterTail = cache.resolve(chatHistoryFlow.value, shouldHideLastAiMessage = false)
        assertTrue(afterTail.isTailPatch)
        assertTrue(afterTail.usedConstantTimePrefixCheck)
        assertEquals(3, afterTail.prefixChecksPerformed)
        assertEquals("stream-after-flags", afterTail.rows[39].message.content)
    }

    @Test
    fun `invalidateActiveRead cancels stale SQL reads without resetting TailPatchedChatHistoryList or prefixEpoch`() {
        val cache = ChatRowsCache()
        val seed = seedMessages(30)
        controller.applyMessages("chat-1", seed)
        val listBefore = chatHistoryFlow.value
        val epochBefore = controller.currentPrefixEpoch()
        cache.resolve(listBefore, shouldHideLastAiMessage = false)

        val pendingRead = requireNotNull(controller.beginLoad("chat-1", ChatWindowLoadOperation.OLDER))
        assertTrue(controller.isLoadingDisplayWindow.value)

        assertTrue(controller.invalidateActiveRead("chat-1"))
        assertFalse(controller.isLoadingDisplayWindow.value)
        assertNotNull(controller.loadFailure.value)
        assertTrue(requireNotNull(controller.loadFailure.value).historyChanged)
        assertFalse(controller.applyLoadResult(pendingRead, CurrentChatWindowLoadResult(seedMessages(10), true, false)))

        assertSame(listBefore, chatHistoryFlow.value)
        assertEquals(epochBefore, controller.currentPrefixEpoch())

        // Tail streaming update still hits O(1) path seamlessly.
        assertTrue(controller.updateMessageAt("chat-1", 29, seed.last().copy(content = "post-invalidate-tail")))
        val projection = cache.resolve(chatHistoryFlow.value, shouldHideLastAiMessage = false)
        assertTrue(projection.isTailPatch)
        assertTrue(projection.usedConstantTimePrefixCheck)
        assertEquals(3, projection.prefixChecksPerformed)
    }

    @Test
    fun `appendMessage handles both non-evicting and head-evicting windows while advancing prefixEpoch`() {
        val cache = ChatRowsCache()
        val seed = seedMessages(10, startTimestamp = 100L)
        controller.applyMessages("chat-1", seed)
        cache.resolve(chatHistoryFlow.value, shouldHideLastAiMessage = false)

        // 1. Non-evicting append.
        val epoch1 = controller.currentPrefixEpoch()
        val msg10 = ChatMessage(sender = "user", content = "msg-10", timestamp = 110L)
        assertTrue(
            controller.appendMessage(
                chatId = "chat-1",
                message = msg10,
                windowMessages = seed + msg10,
                hasOlderPersistedHistory = false,
                hasNewerPersistedHistory = false,
            ),
        )
        val epoch2 = controller.currentPrefixEpoch()
        assertTrue(epoch2 > epoch1)
        assertEquals(11, chatHistoryFlow.value.size)
        assertTrue(chatHistoryFlow.value is TailPatchedChatHistoryList)
        val afterAppend = cache.resolve(chatHistoryFlow.value, shouldHideLastAiMessage = false)
        assertFalse(afterAppend.isTailPatch)
        assertEquals("msg-10", afterAppend.rows.last().message.content)

        // 2. Head-evicting append (drops first 2 older messages).
        val msg11 = ChatMessage(sender = "ai", content = "msg-11", timestamp = 111L)
        val evictedWindow = chatHistoryFlow.value.drop(2) + msg11
        assertTrue(
            controller.appendMessage(
                chatId = "chat-1",
                message = msg11,
                windowMessages = evictedWindow,
                hasOlderPersistedHistory = true,
                hasNewerPersistedHistory = false,
            ),
        )
        val epoch3 = controller.currentPrefixEpoch()
        assertTrue(epoch3 > epoch2)
        assertTrue(controller.hasOlderDisplayHistory.value)
        assertEquals(evictedWindow, chatHistoryFlow.value)
        val afterEviction = cache.resolve(chatHistoryFlow.value, shouldHideLastAiMessage = false)
        assertFalse(afterEviction.usedConstantTimePrefixCheck)
        assertEquals(
            ChatRowsCache().resolve(evictedWindow, shouldHideLastAiMessage = false).rows,
            afterEviction.rows,
        )
    }

    @Test
    fun `pagination deletion clear and chat switches advance prefixEpoch and stay consistent`() {
        val cache = ChatRowsCache()
        val seed = seedMessages(25, startTimestamp = 500L)
        controller.applyMessages("chat-1", seed)
        cache.resolve(chatHistoryFlow.value, shouldHideLastAiMessage = false)

        // Pagination (OLDER prepends older messages).
        val epochBeforePage = controller.currentPrefixEpoch()
        val olderReq = requireNotNull(controller.beginLoad("chat-1", ChatWindowLoadOperation.OLDER))
        val olderWindow = seedMessages(5, startTimestamp = 100L) + seed
        assertTrue(controller.applyLoadResult(olderReq, CurrentChatWindowLoadResult(olderWindow, true, false)))
        assertTrue(controller.currentPrefixEpoch() > epochBeforePage)
        val afterPage = cache.resolve(chatHistoryFlow.value, shouldHideLastAiMessage = false)
        assertEquals(30, afterPage.rows.size)
        assertEquals(
            ChatRowsCache().resolve(olderWindow, shouldHideLastAiMessage = false).rows,
            afterPage.rows,
        )

        // Deletion (reload without middle message).
        val epochBeforeDelete = controller.currentPrefixEpoch()
        val afterDeleteList = olderWindow.filterIndexed { idx, _ -> idx != 12 }
        assertTrue(controller.applyMessages("chat-1", afterDeleteList))
        assertTrue(controller.currentPrefixEpoch() > epochBeforeDelete)
        val afterDelete = cache.resolve(chatHistoryFlow.value, shouldHideLastAiMessage = false)
        assertEquals(29, afterDelete.rows.size)
        assertEquals(
            ChatRowsCache().resolve(afterDeleteList, shouldHideLastAiMessage = false).rows,
            afterDelete.rows,
        )

        // Chat switch clears messages and advances epoch.
        val epochBeforeSwitch = controller.currentPrefixEpoch()
        controller.selectChat("chat-2")
        assertTrue(chatHistoryFlow.value.isEmpty())
        assertNotEquals(epochBeforeSwitch, controller.currentPrefixEpoch())
        assertTrue(cache.resolve(chatHistoryFlow.value, shouldHideLastAiMessage = false).rows.isEmpty())

        // Clear messages advances epoch.
        controller.applyMessages("chat-2", seedMessages(4))
        val epochBeforeClear = controller.currentPrefixEpoch()
        controller.clearMessages()
        assertTrue(chatHistoryFlow.value.isEmpty())
        assertTrue(controller.currentPrefixEpoch() > epochBeforeClear)
    }
}
