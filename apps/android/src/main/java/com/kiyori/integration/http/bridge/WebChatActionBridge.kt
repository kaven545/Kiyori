package com.kiyori.integration.http.bridge

import com.kiyori.platform.services.ChatServiceCore
import com.kiyori.platform.services.core.MessageCoordinationDelegate

internal class WebChatActionBridge(
    private val core: ChatServiceCore
) {
    fun manuallyUpdateMemory(chatId: String? = null): MessageCoordinationDelegate.ManualActionDispatchResult {
        val targetChatId = chatId?.trim()?.takeIf { it.isNotEmpty() } ?: core.currentChatId.value
        return core.getMessageCoordinationDelegate().manuallyUpdateMemoryForChat(targetChatId)
    }

    fun manuallySummarizeConversation(chatId: String? = null): MessageCoordinationDelegate.ManualActionDispatchResult {
        val targetChatId = chatId?.trim()?.takeIf { it.isNotEmpty() } ?: core.currentChatId.value
        return core.getMessageCoordinationDelegate().manuallySummarizeConversationForChat(targetChatId)
    }
}
