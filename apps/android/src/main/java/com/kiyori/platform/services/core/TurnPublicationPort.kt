package com.kiyori.platform.services.core

import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.data.model.InputProcessingState

/**
 * Shared publication boundary allowing both the native Kiyori loop and external engine runners
 * (e.g. Codex) to persist user/assistant messages, stream text updates, and settle the shared
 * [ChatTurnSubmissionReceipt] without duplicating message storage or bypassing admission.
 */
interface TurnPublicationPort {
    suspend fun persistUserMessage(chatId: String, text: String): ChatMessage
    suspend fun allocateAssistantMessage(chatId: String, providerLabel: String, modelLabel: String): ChatMessage
    suspend fun updateAssistantMessage(chatId: String, message: ChatMessage)
    fun updateInputProcessingState(chatId: String, state: InputProcessingState)
    fun publishFinalReceipt(
        receipt: ChatTurnSubmissionReceipt,
        finalState: InputProcessingState,
        finalAssistantMessage: ChatMessage?,
    )
}
