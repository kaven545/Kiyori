package com.kiyori.capability.chat

internal data class DraftInput(
    val requestId: String,
    val source: String,
    val text: String,
)

internal interface DraftPort {
    fun claim(request: DraftInput): Boolean
    fun release(requestId: String)
    fun clearPendingDraftIfMatches(requestId: String): Boolean
}
