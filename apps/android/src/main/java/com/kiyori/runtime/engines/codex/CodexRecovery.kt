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

    data class AgentMessage(val id: String?, val text: String)

    private data class ItemCollectionResult(
        val messages: List<AgentMessage> = emptyList(),
        val finalText: String?,
        val incomplete: Boolean,
        val errorCode: String? = null,
        val partialUnknownPhaseOnly: Boolean = false,
    )

    suspend fun reconcileTurn(
        peer: CodexRpcPeer,
        runId: RunId,
        threadId: String,
        knownRemoteTurnId: String?,
        onFinalMessages: (List<AgentMessage>) -> Unit = {},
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

        // R06: If only unknown/unverified non-empty phase chunks existed with no final_answer
        // or standard phase-less agentMessage, do NOT overwrite prose as verified final text.
        val finalText = if (collected?.partialUnknownPhaseOnly == true) null else collected?.finalText
        // Reuse streamed item IDs so a recovered answer calibrates its segment exactly once.
        if (finalText != null && collected != null) onFinalMessages(collected.messages)
        val partialNoteCode = if (collected?.partialUnknownPhaseOnly == true) "PARTIAL_UNKNOWN_PHASE_ONLY" else null
        return when (status) {
            "completed" -> ReconcileResult(
                runId = runId,
                status = ReconcileStatus.COMPLETED_RECONCILED,
                finalText = finalText,
                terminalCode = partialNoteCode,
            )

            "interrupted" -> ReconcileResult(
                runId = runId,
                status = ReconcileStatus.INTERRUPTED_RECONCILED,
                finalText = finalText,
                terminalCode = partialNoteCode,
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
        val seenItemTextById = LinkedHashMap<String, String>()
        val finalPhaseChunks = mutableListOf<AgentMessage>()
        val standardNoPhaseChunks = mutableListOf<AgentMessage>()
        val unknownPhaseChunks = mutableListOf<String>()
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
                val partial = (finalPhaseChunks.ifEmpty { standardNoPhaseChunks }).joinToString("\n") { it.text }.takeIf { it.isNotBlank() }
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
                    val text = item.optString("text")
                    if (text.isEmpty()) continue
                    val itemId = item.optString("id").takeIf { it.isNotBlank() }
                    if (itemId != null) {
                        val prev = seenItemTextById.putIfAbsent(itemId, text)
                        if (prev != null) {
                            if (prev != text) {
                                return ItemCollectionResult(
                                    finalText = null,
                                    incomplete = true,
                                    errorCode = "ITEMS_DUPLICATE_ID_CONFLICT",
                                )
                            }
                            continue
                        }
                    }
                    val phase = if (item.has("phase") && !item.isNull("phase")) {
                        item.optString("phase").trim().lowercase()
                    } else {
                        ""
                    }
                    when (phase) {
                        "final_answer", "finalanswer", "final" -> finalPhaseChunks += AgentMessage(itemId, text)
                        "" -> standardNoPhaseChunks += AgentMessage(itemId, text) // Standard locked v2 final agentMessage omits phase.
                        "commentary", "progress", "plan" -> Unit // Mid-turn commentary is never a final answer.
                        else -> unknownPhaseChunks += text
                    }
                }
            }
            val nextCursor = extractNextCursor(result)
            if (nextCursor == null) {
                val messages = finalPhaseChunks.ifEmpty { standardNoPhaseChunks }
                val chosen = messages.joinToString("\n") { it.text }.takeIf { it.isNotBlank() }
                val unknownOnly = chosen == null && unknownPhaseChunks.isNotEmpty()
                return ItemCollectionResult(
                    messages = messages,
                    finalText = chosen,
                    incomplete = false,
                    partialUnknownPhaseOnly = unknownOnly,
                )
            }
            if (!seenCursors.add(nextCursor)) {
                val partial = (finalPhaseChunks.ifEmpty { standardNoPhaseChunks }).joinToString("\n") { it.text }.takeIf { it.isNotBlank() }
                return ItemCollectionResult(
                    finalText = partial,
                    incomplete = true,
                    errorCode = "ITEMS_CURSOR_CYCLE",
                )
            }
            cursor = nextCursor
        }
        val partial = (finalPhaseChunks.ifEmpty { standardNoPhaseChunks }).joinToString("\n") { it.text }.takeIf { it.isNotBlank() }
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
