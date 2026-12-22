package com.kiyori.runtime.engines.codex

import com.kiyori.capability.engines.ReconcileResult
import com.kiyori.capability.engines.ReconcileStatus
import com.kiyori.capability.engines.RunId
import kotlinx.coroutines.CancellationException
import org.json.JSONObject

/**
 * Reconciles uncertain Codex turns after process death or pipe disconnect using
 * `thread/turns/list` and `thread/items/list` cursor pagination.
 *
 * Matches locked Codex `rust-v0.178.0` protocol shape:
 * `{"data":[{"turnId":"t1","item":{"id":"m1","type":"agentMessage","text":"..."}}],"nextCursor":null}`
 * while remaining backward-compatible with flat `items` responses.
 * Never re-submits `turn/start` and never guesses turn ownership by text similarity.
 */
object CodexRecovery {
    private const val MAX_PAGES = 32
    private const val PAGE_LIMIT = 20

    private sealed interface TurnLookupResult {
        data class Found(val turn: JSONObject) : TurnLookupResult
        data object NotFound : TurnLookupResult
        data class Error(val code: String) : TurnLookupResult
    }

    private data class ItemCollectionResult(
        val finalText: String?,
        val incomplete: Boolean,
        val errorCode: String? = null,
    )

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

        val targetTurn = when (val lookup = findTurnPaginated(peer, threadId, knownRemoteTurnId)) {
            is TurnLookupResult.Found -> lookup.turn
            is TurnLookupResult.NotFound -> return ReconcileResult(
                runId = runId,
                status = ReconcileStatus.UNCERTAIN_MANUAL_CHECK,
                terminalCode = "REMOTE_TURN_NOT_FOUND",
            )
            is TurnLookupResult.Error -> return ReconcileResult(
                runId = runId,
                status = ReconcileStatus.UNCERTAIN_MANUAL_CHECK,
                terminalCode = lookup.code,
            )
        }

        val status = targetTurn.optString("status").lowercase()
        val collected = if (status == "completed" || status == "interrupted" || status == "failed") {
            collectFinalAgentText(peer, threadId, knownRemoteTurnId)
        } else {
            null
        }

        if (collected != null && collected.incomplete) {
            return ReconcileResult(
                runId = runId,
                status = ReconcileStatus.UNCERTAIN_MANUAL_CHECK,
                finalText = collected.finalText,
                terminalCode = collected.errorCode ?: "RECOVERY_ITEMS_INCOMPLETE",
            )
        }

        val finalText = collected?.finalText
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
    ): TurnLookupResult {
        var cursor: String? = null
        val seenCursors = HashSet<String>()
        for (page in 0 until MAX_PAGES) {
            val params = JSONObject()
                .put("threadId", threadId)
                .put("limit", PAGE_LIMIT)
                .put("itemsView", "notLoaded")
            if (cursor != null) params.put("cursor", cursor)
            val result = try {
                peer.request("thread/turns/list", params)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Throwable) {
                return TurnLookupResult.Error(classifyRpcError("TURNS_LIST_FAILED", error))
            }
            val turns = result.optJSONArray("data") ?: result.optJSONArray("turns")
            if (turns != null) {
                for (i in 0 until turns.length()) {
                    val turn = turns.optJSONObject(i) ?: continue
                    if (turn.optString("id") == targetTurnId) return TurnLookupResult.Found(turn)
                }
            }
            val nextCursor = extractNextCursor(result)
            if (nextCursor == null) return TurnLookupResult.NotFound
            if (!seenCursors.add(nextCursor)) return TurnLookupResult.Error("TURNS_CURSOR_CYCLE")
            cursor = nextCursor
        }
        return TurnLookupResult.Error("TURNS_PAGE_LIMIT_EXCEEDED")
    }

    private suspend fun collectFinalAgentText(
        peer: CodexRpcPeer,
        threadId: String,
        turnId: String,
    ): ItemCollectionResult {
        val seenItemIds = LinkedHashSet<String>()
        val finalPhaseChunks = mutableListOf<String>()
        val fallbackChunks = mutableListOf<String>()
        var cursor: String? = null
        val seenCursors = HashSet<String>()
        for (page in 0 until MAX_PAGES) {
            val params = JSONObject()
                .put("threadId", threadId)
                .put("turnId", turnId)
                .put("limit", PAGE_LIMIT)
            if (cursor != null) params.put("cursor", cursor)
            val result = try {
                peer.request("thread/items/list", params)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Throwable) {
                // Stop immediately on page failure; never repeat the failed request 32 times.
                val partial = (finalPhaseChunks.ifEmpty { fallbackChunks }).joinToString("\n").takeIf { it.isNotBlank() }
                return ItemCollectionResult(
                    finalText = partial,
                    incomplete = true,
                    errorCode = classifyRpcError("ITEMS_LIST_FAILED", error),
                )
            }
            val entries = result.optJSONArray("data") ?: result.optJSONArray("items")
            if (entries != null) {
                for (i in 0 until entries.length()) {
                    val rawEntry = entries.optJSONObject(i) ?: continue
                    val nestedItem = rawEntry.optJSONObject("item")
                    val entryTurnId = rawEntry.optString("turnId").takeIf { it.isNotBlank() }
                    if (entryTurnId != null && entryTurnId != turnId) continue
                    val item = nestedItem ?: rawEntry
                    if (item.optString("type") != "agentMessage") continue
                    val itemId = item.optString("id").takeIf { it.isNotBlank() }
                    if (itemId != null && !seenItemIds.add(itemId)) continue
                    val text = item.optString("text")
                    if (text.isEmpty()) continue
                    val phase = item.optString("phase").lowercase()
                    when (phase) {
                        "final_answer", "finalanswer", "final" -> finalPhaseChunks += text
                        "commentary", "progress" -> Unit // Progress commentary is not a final answer.
                        else -> fallbackChunks += text
                    }
                }
            }
            val nextCursor = extractNextCursor(result)
            if (nextCursor == null) {
                val chosen = (finalPhaseChunks.ifEmpty { fallbackChunks }).joinToString("\n").takeIf { it.isNotBlank() }
                return ItemCollectionResult(finalText = chosen, incomplete = false)
            }
            if (!seenCursors.add(nextCursor)) {
                val partial = (finalPhaseChunks.ifEmpty { fallbackChunks }).joinToString("\n").takeIf { it.isNotBlank() }
                return ItemCollectionResult(
                    finalText = partial,
                    incomplete = true,
                    errorCode = "ITEMS_CURSOR_CYCLE",
                )
            }
            cursor = nextCursor
        }
        val partial = (finalPhaseChunks.ifEmpty { fallbackChunks }).joinToString("\n").takeIf { it.isNotBlank() }
        return ItemCollectionResult(
            finalText = partial,
            incomplete = true,
            errorCode = "ITEMS_PAGE_LIMIT_EXCEEDED",
        )
    }

    private fun extractNextCursor(result: JSONObject): String? {
        if (result.has("nextCursor") && !result.isNull("nextCursor")) {
            return result.optString("nextCursor").trim().takeIf { it.isNotEmpty() }
        }
        if (result.has("cursor") && !result.isNull("cursor")) {
            return result.optString("cursor").trim().takeIf { it.isNotEmpty() }
        }
        return null
    }

    private fun classifyRpcError(prefix: String, error: Throwable): String =
        when (error) {
            is CodexRpcException -> "${prefix}_RPC_${error.code}"
            is kotlinx.coroutines.TimeoutCancellationException -> "${prefix}_TIMEOUT"
            else -> prefix
        }
}
