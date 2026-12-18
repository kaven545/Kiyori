package com.kiyori.feature.chat.viewmodel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PendingMessageQueueStoreTest {
    @Test fun lateRestoreDoesNotRecreateDeletedChat() {
        val store = PendingMessageQueueStore()
        store.enqueue("chat", "pending", true)
        val item = store.states.value.getValue("chat").messages.single()
        store.remove("chat", item.id)
        store.removeChat("chat")
        store.restore("chat", item)
        assertFalse("chat" in store.states.value)
    }

    @Test fun outOfOrderCancellationRestoresOriginalQueueOrderWithoutDuplicates() {
        val store = PendingMessageQueueStore()
        listOf("first", "second", "third").forEach { store.enqueue("chat", it, true) }
        val items = store.states.value.getValue("chat").messages
        store.remove("chat", items[0].id)
        store.remove("chat", items[1].id)
        store.restore("chat", items[0])
        store.restore("chat", items[1])
        store.restore("chat", items[0])
        assertEquals(items, store.states.value.getValue("chat").messages)
    }

    @Test
    fun queueRemainsAvailableWhenAnotherChatIsVisited() {
        val store = PendingMessageQueueStore()

        store.enqueue(chatId = "chat-a", text = "send after reply", isQueueBlocked = true)

        assertFalse(store.consumeAutoDequeueSignal(chatId = "chat-b", isQueueBlocked = false))
        assertEquals(
            listOf("send after reply"),
            store.states.value.getValue("chat-a").messages.map { it.text }
        )
        assertTrue(store.consumeAutoDequeueSignal(chatId = "chat-a", isQueueBlocked = false))
    }

    @Test
    fun cancellingCurrentTurnConsumesOnlyTheNextAutoDequeue() {
        val store = PendingMessageQueueStore()

        store.enqueue(chatId = "chat-a", text = "first", isQueueBlocked = true)
        store.suppressNextAutoDequeue("chat-a")

        assertFalse(store.consumeAutoDequeueSignal(chatId = "chat-a", isQueueBlocked = false))
        assertFalse(store.consumeAutoDequeueSignal(chatId = "chat-a", isQueueBlocked = false))
    }

    @Test
    fun autoDequeueEligibilitySurvivesHeadRemovalAndClaimsAtomically() {
        val store = PendingMessageQueueStore()
        val first = store.enqueue(chatId = "chat-a", text = "first", isQueueBlocked = true)
        val second = store.enqueue(chatId = "chat-a", text = "second", isQueueBlocked = true)

        assertTrue(store.syncAutoDequeueEligibility("chat-a", isQueueBlocked = false))
        // 去抖等待期间删除首项后，资格保留，后续可领取第二项
        assertEquals(first, store.remove("chat-a", first.id))
        assertTrue(store.syncAutoDequeueEligibility("chat-a", isQueueBlocked = false))

        val claimed = store.claimHeadForAutoDequeue("chat-a", isQueueBlocked = false)
        assertEquals(second.id, claimed?.id)
        // 领取后自动出队资格消耗，不重复出队
        assertEquals(null, store.claimHeadForAutoDequeue("chat-a", isQueueBlocked = false))
    }

    @Test
    fun inPlaceEditPreservesIdOrderAttachmentsAndUnconfirmedIsNotAutoClaimed() {
        val store = PendingMessageQueueStore()
        val attachment = com.ai.assistance.operit.data.model.AttachmentInfo(
            filePath = "/tmp/demo.txt",
            fileName = "demo.txt",
            mimeType = "text/plain",
            fileSize = 12L,
        )
        val item = store.enqueue(
            chatId = "chat-a",
            text = "original",
            isQueueBlocked = true,
            attachments = listOf(attachment),
        )
        assertTrue(store.updateText("chat-a", item.id, "edited"))
        val updated = store.states.value.getValue("chat-a").messages.single()
        assertEquals(item.id, updated.id)
        assertEquals("edited", updated.text)
        assertEquals(listOf(attachment), updated.attachments)

        store.remove("chat-a", item.id)
        store.restore(
            "chat-a",
            updated,
            status = com.kiyori.feature.chat.components.style.input.common.PendingQueueItemStatus.UNCONFIRMED,
            statusMessage = "unconfirmed",
        )
        assertFalse(store.syncAutoDequeueEligibility("chat-a", isQueueBlocked = false))
    }
}
