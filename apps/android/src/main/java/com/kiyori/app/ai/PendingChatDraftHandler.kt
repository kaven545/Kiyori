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

    // 同一请求可能由重建后的界面再次观察。创建完成前只能有一个处理者。
    private val inFlight = mutableSetOf<String>()

    @Synchronized
    internal fun claim(request: PendingChatDraftRequest): Boolean =
        _pendingRequest.value == request && inFlight.add(request.requestId)

    @Synchronized
    internal fun release(requestId: String) {
        inFlight.remove(requestId)
    }

    private val _pendingDraft = MutableStateFlow<String?>(null)
    val pendingDraft: StateFlow<String?> = _pendingDraft.asStateFlow()

    @Synchronized
    fun setPendingDraft(draft: String, source: String = "external"): String {
        val request = PendingChatDraftRequest(source = source, text = draft)
        _pendingDraft.value = draft
        _pendingRequest.value = request
        return request.requestId
    }

    @Synchronized
    fun clearPendingDraftIfMatches(requestId: String): Boolean {
        val current = _pendingRequest.value ?: return false
        if (current.requestId != requestId) return false
        _pendingDraft.value = null
        _pendingRequest.value = null
        return true
    }

    @Synchronized
    fun clearPendingDraft() {
        _pendingDraft.value = null
        _pendingRequest.value = null
    }
}
