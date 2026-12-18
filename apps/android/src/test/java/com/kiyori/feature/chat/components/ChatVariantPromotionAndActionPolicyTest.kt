package com.kiyori.feature.chat.components

import com.ai.assistance.operit.data.model.ChatMessageDisplayMode
import com.ai.assistance.operit.data.model.MessageEntity
import com.ai.assistance.operit.data.model.MessageVariantEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatVariantPromotionAndActionPolicyTest {

    @Test
    fun promoteToBaseEntity_transfersAll12ProviderUsageFieldsAndPreservesBaseIdentity() {
        val base =
            MessageEntity(
                messageId = 42L,
                chatId = "chat-1",
                sender = "ai",
                content = "Answer A",
                timestamp = 1_700_000_000L,
                orderIndex = 3,
                roleName = "Kiyori",
                selectedVariantIndex = 0,
                provider = "openai",
                modelName = "gpt-a",
                inputTokens = 100,
                outputTokens = 50,
                cachedInputTokens = 20,
                providerRequestCount = 2,
                providerUsageRequestCount = 2,
                providerCacheMetricRequestCount = 1,
                providerCacheMetricPromptTokens = 100L,
                providerTotalInputTokens = 100L,
                providerUncachedInputTokens = 80L,
                providerCacheReadTokens = 20L,
                providerCacheWriteTokens = 10L,
                providerOutputTokens = 50L,
                providerReasoningTokens = 30L,
                providerReasoningMetricRequestCount = 1,
                providerCacheWriteMetricRequestCount = 1,
                sentAt = 1000L,
                outputDurationMs = 500L,
                waitDurationMs = 200L,
                completedAt = 1700L,
                displayMode = ChatMessageDisplayMode.NORMAL.name,
                isFavorite = true,
            )

        val candidateB =
            MessageVariantEntity(
                variantId = 99L,
                chatId = "chat-1",
                messageTimestamp = 1_700_000_000L,
                variantIndex = 1,
                content = "Answer B",
                roleName = "",
                provider = "anthropic",
                modelName = "claude-b",
                inputTokens = 900,
                outputTokens = 300,
                cachedInputTokens = 0,
                providerRequestCount = 1,
                providerUsageRequestCount = 1,
                providerCacheMetricRequestCount = 0,
                providerCacheMetricPromptTokens = 0L,
                providerTotalInputTokens = 900L,
                providerUncachedInputTokens = 900L,
                providerCacheReadTokens = 0L,
                providerCacheWriteTokens = 0L,
                providerOutputTokens = 300L,
                providerReasoningTokens = 0L,
                providerReasoningMetricRequestCount = 0,
                providerCacheWriteMetricRequestCount = 0,
                sentAt = 2000L,
                outputDurationMs = 800L,
                waitDurationMs = 150L,
                completedAt = 2950L,
            )

        val promoted = candidateB.promoteToBaseEntity(base)

        // Base row identity, order, favorite, displayMode preserved
        assertEquals(42L, promoted.messageId)
        assertEquals("chat-1", promoted.chatId)
        assertEquals(3, promoted.orderIndex)
        assertEquals("Kiyori", promoted.roleName) // blank variant roleName keeps base roleName
        assertTrue(promoted.isFavorite)
        assertEquals(ChatMessageDisplayMode.NORMAL.name, promoted.displayMode)
        assertEquals(0, promoted.selectedVariantIndex)

        // All content, legacy token, timing, and all 12 provider usage fields replaced (including explicit zeros!)
        assertEquals("Answer B", promoted.content)
        assertEquals("anthropic", promoted.provider)
        assertEquals("claude-b", promoted.modelName)
        assertEquals(900, promoted.inputTokens)
        assertEquals(300, promoted.outputTokens)
        assertEquals(0, promoted.cachedInputTokens)
        assertEquals(1, promoted.providerRequestCount)
        assertEquals(1, promoted.providerUsageRequestCount)
        assertEquals(0, promoted.providerCacheMetricRequestCount)
        assertEquals(0L, promoted.providerCacheMetricPromptTokens)
        assertEquals(900L, promoted.providerTotalInputTokens)
        assertEquals(900L, promoted.providerUncachedInputTokens)
        assertEquals(0L, promoted.providerCacheReadTokens)
        assertEquals(0L, promoted.providerCacheWriteTokens)
        assertEquals(300L, promoted.providerOutputTokens)
        assertEquals(0L, promoted.providerReasoningTokens)
        assertEquals(0, promoted.providerReasoningMetricRequestCount)
        assertEquals(0, promoted.providerCacheWriteMetricRequestCount)
        assertEquals(2000L, promoted.sentAt)
        assertEquals(800L, promoted.outputDurationMs)
        assertEquals(150L, promoted.waitDurationMs)
        assertEquals(2950L, promoted.completedAt)
    }

    @Test
    fun resolveMessageActionDrawerLayout_aiReplyHasQuickGridFavoriteAndIsolatedDelete() {
        val layout =
            resolveMessageActionDrawerLayout(
                sender = "ai",
                isHiddenUserMessage = false,
                isLoading = false,
                isStreamingMessage = false,
                hasReadableText = true,
            )

        assertEquals(
            listOf(
                MessageDrawerActionId.QUICK_COPY,
                MessageDrawerActionId.SELECT_TEXT,
                MessageDrawerActionId.READ_ALOUD,
                MessageDrawerActionId.FAVORITE,
            ),
            layout.quickActions.map { it.id },
        )
        assertTrue(layout.flowActions.any { it.id == MessageDrawerActionId.COPY_PREVIEW })
        assertTrue(layout.flowActions.any { it.id == MessageDrawerActionId.REGENERATE })
        assertFalse(layout.flowActions.any { it.id == MessageDrawerActionId.ROLLBACK })
        assertNotNull(layout.destructiveAction)
        assertEquals(MessageDrawerActionId.DELETE, layout.destructiveAction?.id)
        assertTrue(layout.destructiveAction!!.isDestructive)
    }

    @Test
    fun resolveMessageActionDrawerLayout_hiddenUserOmitsTextActions() {
        val layout =
            resolveMessageActionDrawerLayout(
                sender = "user",
                isHiddenUserMessage = true,
                isLoading = false,
                isStreamingMessage = false,
                hasReadableText = false,
            )
        val allIds =
            (layout.quickActions + layout.flowActions + layout.manageActions + listOfNotNull(layout.destructiveAction))
                .map { it.id }
        assertFalse(MessageDrawerActionId.QUICK_COPY in allIds)
        assertFalse(MessageDrawerActionId.COPY_PREVIEW in allIds)
        assertFalse(MessageDrawerActionId.SELECT_TEXT in allIds)
        assertFalse(MessageDrawerActionId.READ_ALOUD in allIds)
        assertFalse(MessageDrawerActionId.EDIT in allIds)
        assertTrue(MessageDrawerActionId.VIEW_HIDDEN_ORIGINAL in allIds)
        assertTrue(MessageDrawerActionId.ROLLBACK in allIds)
    }

    @Test
    fun resolveMessageActionDrawerLayout_loadingDisablesMutationsWithReason() {
        val layout =
            resolveMessageActionDrawerLayout(
                sender = "ai",
                isHiddenUserMessage = false,
                isLoading = true,
                isStreamingMessage = false,
                hasReadableText = true,
            )
        val regen = layout.flowActions.first { it.id == MessageDrawerActionId.REGENERATE }
        val edit = layout.flowActions.first { it.id == MessageDrawerActionId.EDIT }
        assertFalse(regen.enabled)
        assertEquals(MessageDrawerActionItem.DisabledReason.STREAMING_OR_BUSY, regen.disabledReasonKey)
        assertFalse(edit.enabled)
        assertFalse(layout.destructiveAction!!.enabled)
    }

    @Test
    fun resolveMessageActionDrawerLayout_systemSenderReturnsEmpty() {
        val layout =
            resolveMessageActionDrawerLayout(
                sender = "system",
                isHiddenUserMessage = false,
                isLoading = false,
                isStreamingMessage = false,
                hasReadableText = true,
            )
        assertTrue(layout.quickActions.isEmpty())
        assertTrue(layout.flowActions.isEmpty())
        assertNull(layout.destructiveAction)
    }

    @Test
    fun hasVisibleStreamingContent_ignoresWhitespaceHiddenMetaAndHiddenThink() {
        assertFalse(hasVisibleStreamingContent("   \n\t ", showThinkingProcess = true))
        assertFalse(
            hasVisibleStreamingContent(
                "<meta type=\"gemini_thought_signature\">abc123</meta>  ",
                showThinkingProcess = true,
            ),
        )
        assertFalse(
            hasVisibleStreamingContent(
                "<think>internal thoughts</think>",
                showThinkingProcess = false,
            ),
        )
        assertTrue(
            hasVisibleStreamingContent(
                "<think>internal thoughts</think>",
                showThinkingProcess = true,
            ),
        )
        assertTrue(
            hasVisibleStreamingContent(
                "<think>internal</think>\nVisible answer",
                showThinkingProcess = false,
            ),
        )
    }
}
