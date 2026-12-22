package com.kiyori.runtime.engines.codex

import com.kiyori.capability.engines.ReconcileResult
import com.kiyori.capability.engines.ReconcileStatus
import com.kiyori.capability.engines.RunId
import org.json.JSONObject

/**
 * Reconciles uncertain Codex turns after process death or pipe disconnect using
 * `thread/read`, `thread/turns/list`, and `thread/items/list` cursor pagination.
 * Never re-submits `turn/start` and never guesses turn ownership by text similarity.
 */
object CodexRecovery {
    private const val MAX_PAGES = 32

    suspend fun reconcileTurn(
        peer: CodexRpcPeer,
        runId: RunId,
        threadId: String,
        knownRemoteTurnId: String?,
    ): ReconcileResult {
        if (threadId.isBlank() || knownRemoteTurnId.isNullOrBlank()) {
            return ReconcileResult(
                runId = runId,
                status = ReconcileStatus.UNCERTAIN_MANUAL_CHECK,
                terminalCode = "MISSING_REMOTE_TURN_MAPPING",
            )
        }

        val targetTurn = findTurnPaginated(peer, threadId, knownRemoteTurnId)
            ?: return ReconcileResult(
                runId = runId,
                status = ReconcileStatus.UNCERTAIN_MANUAL_CHECK,
                terminalCode = "REMOTE_TURN_NOT_FOUND",
            )

        val status = targetTurn.optString("status").lowercase()
        val finalText = if (status == "completed" || status == "interrupted" || status == "failed") {
            collectFinalAgentText(peer, threadId, knownRemoteTurnId)
        } else {
            null
        }

        return when (status) {
            "completed" -> ReconcileResult(
                runId = runId,
                status = ReconcileStatus.COMPLETED_RECONCILED,
                finalText = finalText,
            )

            "interrupted" -> ReconcileResult(
                runId = runId,
                status = ReconcileStatus.INTERRUPTED_RECONCILED,
                finalText = finalText,
            )

            "failed" -> ReconcileResult(
                runId = runId,
                status = ReconcileStatus.FAILED_RECONCILED,
                finalText = finalText,
                terminalCode = targetTurn.optJSONObject("error")?.optString("code") ?: "REMOTE_TURN_FAILED",
            )

            "inprogress", "running", "in_progress" -> ReconcileResult(
                runId = runId,
                status = ReconcileStatus.STILL_RUNNING,
            )

            else -> ReconcileResult(
                runId = runId,
                status = ReconcileStatus.UNCERTAIN_MANUAL_CHECK,
                terminalCode = "UNKNOWN_RECONCILE_STATUS:$status",
            )
        }
    }

    private suspend fun findTurnPaginated(
        peer: CodexRpcPeer,
        threadId: String,
        targetTurnId: String,
    ): JSONObject? {
        var cursor: String? = null
        repeat(MAX_PAGES) {
            val params = JSONObject().put("threadId", threadId)
            if (cursor != null) params.put("cursor", cursor)
            val result = runCatching { peer.request("thread/turns/list", params) }.getOrNull() ?: return null
            val turns = result.optJSONArray("turns") ?: result.optJSONArray("data")
            if (turns != null) {
                for (i in 0 until turns.length()) {
                    val turn = turns.optJSONObject(i) ?: continue
                    if (turn.optString("id") == targetTurnId) return turn
                }
            }
            val nextCursor = result.optString("nextCursor").takeIf { it.isNotBlank() }
                ?: result.optString("cursor").takeIf { it.isNotBlank() }
            if (nextCursor == null || nextCursor == cursor) return null
            cursor = nextCursor
        }
        return null
    }

    private suspend fun collectFinalAgentText(
        peer: CodexRpcPeer,
        threadId: String,
        turnId: String,
    ): String? {
        val chunks = mutableListOf<String>()
        var cursor: String? = null
        repeat(MAX_PAGES) {
            val params = JSONObject()
                .put("threadId", threadId)
                .put("turnId", turnId)
            if (cursor != null) params.put("cursor", cursor)
            val result = runCatching { peer.request("thread/items/list", params) }.getOrNull() ?: return@repeat
            val items = result.optJSONArray("items") ?: result.optJSONArray("data")
            if (items != null) {
                for (i in 0 until items.length()) {
                    val item = items.optJSONObject(i) ?: continue
                    if (item.optString("type") == "agentMessage") {
                        val text = item.optString("text")
                        if (text.isNotEmpty()) chunks += text
                    }
                }
            }
            val nextCursor = result.optString("nextCursor").takeIf { it.isNotBlank() }
            if (nextCursor == null || nextCursor == cursor) return chunks.joinToString("\n").takeIf { it.isNotBlank() }
            cursor = nextCursor
        }
        return chunks.joinToString("\n").takeIf { it.isNotBlank() }
    }
}
