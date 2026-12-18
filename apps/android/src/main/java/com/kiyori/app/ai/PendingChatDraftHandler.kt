package com.kiyori.app.ai

import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * CHAT-11：结构化跨页草稿交接请求，携带唯一 requestId 与来源，
 * 处理方拿到实际新建 chatId 后定向写入草稿并 compare-and-clear 原请求。
 */
data class PendingChatDraftRequest(
    val requestId: String = UUID.randomUUID().toString(),
    val source: String = "external",
    val text: String,
)

object PendingChatDraftHandler {
    private val _pendingRequest = MutableStateFlow<PendingChatDraftRequest?>(null)
    val pendingRequest: StateFlow<PendingChatDraftRequest?> = _pendingRequest.asStateFlow()

    private val _pendingDraft = MutableStateFlow<String?>(null)
    val pendingDraft: StateFlow<String?> = _pendingDraft.asStateFlow()

    fun setPendingDraft(draft: String, source: String = "external"): String {
        val request = PendingChatDraftRequest(source = source, text = draft)
        _pendingRequest.value = request
        _pendingDraft.value = draft
        return request.requestId
    }

    fun clearPendingDraftIfMatches(requestId: String): Boolean {
        val current = _pendingRequest.value ?: return false
        if (current.requestId != requestId) return false
        _pendingRequest.value = null
        _pendingDraft.value = null
        return true
    }

    fun clearPendingDraft() {
        _pendingRequest.value = null
        _pendingDraft.value = null
    }
}
