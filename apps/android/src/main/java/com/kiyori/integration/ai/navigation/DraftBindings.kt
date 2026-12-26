package com.kiyori.integration.ai.navigation

import com.kiyori.app.ai.PendingChatDraftHandler
import com.kiyori.app.ai.PendingChatDraftRequest
import com.kiyori.capability.chat.DraftInput
import com.kiyori.capability.chat.DraftPort

internal object DraftBindings : DraftPort {
    override fun claim(request: DraftInput): Boolean =
        PendingChatDraftHandler.claim(
            PendingChatDraftRequest(
                requestId = request.requestId,
                source = request.source,
                text = request.text,
            ),
        )

    override fun release(requestId: String) =
        PendingChatDraftHandler.release(requestId)

    override fun clearPendingDraftIfMatches(requestId: String): Boolean =
        PendingChatDraftHandler.clearPendingDraftIfMatches(requestId)
}
