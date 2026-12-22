package com.kiyori.runtime.engines.dsh

import com.kiyori.capability.engines.EngineEvent
import com.kiyori.capability.engines.EngineItemKind
import com.kiyori.capability.engines.EngineTerminalStatus
import com.kiyori.capability.engines.EngineUsageReport
import com.kiyori.capability.engines.PendingRequestRef
import com.kiyori.capability.engines.RunId
import com.kiyori.platform.engines.dsh.DshJournalCodec
import com.kiyori.platform.engines.dsh.DshProtocolConflictException
import com.kiyori.platform.engines.dsh.DshRawEvent
import com.kiyori.platform.engines.dsh.DshSurfaceOp
import java.security.MessageDigest
import org.json.JSONObject

/**
 * Pure deterministic event reducer for native DeepSeek Harness (DSH) sessions.
 *
 * Guarantees:
 * - Strict sessionId filtering and monotonic sequence number deduplication across reconnects.
 * - Detects same-seq different-content protocol conflicts via [DshJournalCodec.verifySeqDigest]
 *   and fails closed to `EngineTerminalStatus.UNCERTAIN` (`DSH_SEQ_CONTENT_CONFLICT`).
 * - Handles `surfaceOp` replacement cleanly without losing turn identity.
 * - Reports `last` and `total` usage fields honestly without duplicating one into the other.
 * - Matches `turn/end` against the active turn before declaring terminal status.
 */
class DshEventReducer(
    private val runId: RunId,
    private val hostEpoch: Long,
    private val expectedSessionId: String,
    private val policyRevision: Long,
    private val confirmedModelId: String? = null,
    private val codec: DshJournalCodec = DshJournalCodec(),
) {
    private var lastProcessedSeq: Long = -1L
    private var activeTurnId: String? = null
    private var terminalEmitted: Boolean = false
    private var terminalStatus: EngineTerminalStatus? = null
    private var terminalErrorCode: String? = null
    private val pendingApprovalIds = LinkedHashSet<String>()
    private val textBuffer = StringBuilder()

    fun currentTurnId(): String? = activeTurnId

    fun lastSeq(): Long = lastProcessedSeq

    fun isTerminal(): Boolean = terminalEmitted

    fun terminalStatus(): EngineTerminalStatus? = terminalStatus

    fun terminalErrorCode(): String? = terminalErrorCode

    fun accumulatedText(): String = textBuffer.toString()

    fun hasPendingApproval(eventId: String): Boolean = eventId in pendingApprovalIds

    @Synchronized
    fun applySurfaceOp(op: DshSurfaceOp) {
        when (op) {
            DshSurfaceOp.REPLACE, DshSurfaceOp.CLEAR -> {
                textBuffer.setLength(0)
            }
            DshSurfaceOp.APPEND -> Unit
        }
    }

    @Synchronized
    fun reduce(raw: DshRawEvent): List<EngineEvent> {
        if (raw.sessionId.isNotBlank() && raw.sessionId != expectedSessionId) return emptyList()
        try {
            codec.verifySeqDigest(expectedSessionId, raw.seq, raw.type, raw.payload)
        } catch (conflict: DshProtocolConflictException) {
            if (terminalEmitted) return emptyList()
            terminalEmitted = true
            terminalStatus = EngineTerminalStatus.UNCERTAIN
            terminalErrorCode = conflict.code
            pendingApprovalIds.clear()
            return listOf(
                EngineEvent.Terminal(
                    runId = runId,
                    status = EngineTerminalStatus.UNCERTAIN,
                    errorCode = conflict.code,
                    safeMessage = "DSH 会话序列校验冲突，请核对结果",
                ),
            )
        }
        if (raw.seq <= lastProcessedSeq) return emptyList()
        lastProcessedSeq = raw.seq
        if (terminalEmitted) return emptyList()

        val p = raw.payload
        return when (raw.type) {
            "turn/start", "turn/started" -> {
                val turnId = p.optString("turnId").ifBlank { p.optString("id") }.ifBlank { "dsh_turn_${raw.seq}" }
                activeTurnId = turnId
                listOf(
                    EngineEvent.Started(
                        runId = runId,
                        threadId = expectedSessionId,
                        remoteTurnId = turnId,
                        hostEpoch = hostEpoch,
                        confirmedModelId = p.optString("model").takeIf { it.isNotBlank() } ?: confirmedModelId,
                        confirmedProviderId = "dsh_host",
                    ),
                )
            }

            "text/delta", "assistant/delta", "message/delta" -> {
                val delta = p.optString("delta").ifEmpty { p.optString("text") }
                if (delta.isEmpty()) return emptyList()
                val itemId = p.optString("itemId").ifBlank { "dsh_msg_${activeTurnId ?: "main"}" }
                textBuffer.append(delta)
                listOf(EngineEvent.TextDelta(runId = runId, itemId = itemId, delta = delta))
            }

            "reasoning/delta", "thinking/delta" -> {
                val delta = p.optString("delta").ifEmpty { p.optString("text") }
                if (delta.isEmpty()) return emptyList()
                val itemId = p.optString("itemId").ifBlank { "dsh_reason_${activeTurnId ?: "main"}" }
                listOf(EngineEvent.ReasoningDelta(runId = runId, itemId = itemId, delta = delta, isSummary = true))
            }

            "tool/start", "tool/started" -> {
                val itemId = p.optString("callId").ifBlank { p.optString("toolCallId") }.ifBlank { "dsh_tool_${raw.seq}" }
                val name = p.optString("tool").ifBlank { p.optString("name") }.ifBlank { "dsh_tool" }
                val input = p.opt("arguments")?.toString()?.take(800) ?: p.optString("input").take(800)
                listOf(
                    EngineEvent.ItemUpsert(
                        runId = runId,
                        itemId = itemId,
                        kind = EngineItemKind.DYNAMIC_TOOL,
                        state = "IN_PROGRESS",
                        safeSummary = name,
                        toolName = name,
                        detailInput = input.takeIf { it.isNotBlank() },
                    ),
                )
            }

            "tool/progress" -> {
                val itemId = p.optString("callId").ifBlank { p.optString("itemId") }.ifBlank { "dsh_tool" }
                val delta = p.optString("delta").ifBlank { p.optString("output") }
                if (delta.isEmpty()) emptyList() else listOf(
                    EngineEvent.ToolProgress(
                        runId = runId,
                        itemId = itemId,
                        message = delta.take(240),
                        outputDelta = delta.take(4096),
                    ),
                )
            }

            "tool/end", "tool/completed" -> {
                val itemId = p.optString("callId").ifBlank { p.optString("toolCallId") }.ifBlank { "dsh_tool_${raw.seq}" }
                val name = p.optString("tool").ifBlank { p.optString("name") }.ifBlank { "dsh_tool" }
                val ok = p.optBoolean(
                    "ok",
                    !p.optString("status").equals("failed", ignoreCase = true) &&
                        !p.optString("status").equals("error", ignoreCase = true),
                )
                val output = p.optString("output").ifBlank { p.optString("result") }.take(4000)
                listOf(
                    EngineEvent.ItemUpsert(
                        runId = runId,
                        itemId = itemId,
                        kind = EngineItemKind.DYNAMIC_TOOL,
                        state = if (ok) "COMPLETED" else "FAILED",
                        safeSummary = name,
                        toolName = name,
                        detailOutput = output.takeIf { it.isNotBlank() },
                    ),
                )
            }

            "approval/request" -> {
                val eventId = p.optString("eventId").ifBlank { p.optString("id") }
                if (eventId.isBlank()) return emptyList()
                pendingApprovalIds += eventId
                val summary = p.optString("summary").ifBlank { p.optString("reason") }
                    .ifBlank { p.optString("tool").ifBlank { "DSH 审批请求" } }
                val digest = sha256Hex("dsh|$expectedSessionId|$eventId|$summary")
                listOf(
                    EngineEvent.ApprovalRequested(
                        runId = runId,
                        request = PendingRequestRef(
                            hostEpoch = hostEpoch,
                            threadId = expectedSessionId,
                            turnId = activeTurnId.orEmpty(),
                            rpcId = eventId,
                            itemId = p.optString("callId").takeIf { it.isNotBlank() },
                            requestDigest = digest,
                            policyRevision = policyRevision,
                            requestKind = "dsh/approval",
                            summary = summary.take(256),
                            availableDecisions = listOf("accept", "decline"),
                        ),
                    ),
                )
            }

            "approval/resolved", "approval/cleared" -> {
                val eventId = p.optString("eventId").ifBlank { p.optString("id") }
                if (eventId.isBlank()) return emptyList()
                pendingApprovalIds.remove(eventId)
                listOf(
                    EngineEvent.ApprovalCleared(
                        runId = runId,
                        hostEpoch = hostEpoch,
                        rpcId = eventId,
                    ),
                )
            }

            "usage", "token/usage" -> {
                // Honestly distinguish `last` (per-turn) vs `total` (cumulative session) usage instead of duplicating.
                val lastObj = p.optJSONObject("last") ?: p.optJSONObject("turn")
                val totalObj = p.optJSONObject("total") ?: p.optJSONObject("session")
                val scope = p.optString("scope").trim().lowercase()
                val flatInput = p.optNullableLong("inputTokens") ?: p.optNullableLong("promptTokens")
                val flatOutput = p.optNullableLong("outputTokens") ?: p.optNullableLong("completionTokens")
                val flatCached = p.optNullableLong("cachedInputTokens") ?: p.optNullableLong("cacheReadTokens")
                val flatReasoning = p.optNullableLong("reasoningOutputTokens") ?: p.optNullableLong("reasoningTokens")
                val flatTotal = p.optNullableLong("totalTokens")
                val window = p.optNullableLong("contextWindow") ?: p.optNullableLong("modelContextWindow")

                val lastInput = lastObj?.optNullableLong("inputTokens") ?: lastObj?.optNullableLong("promptTokens")
                    ?: if (lastObj == null && totalObj == null && scope != "total") flatInput else null
                val lastOutput = lastObj?.optNullableLong("outputTokens") ?: lastObj?.optNullableLong("completionTokens")
                    ?: if (lastObj == null && totalObj == null && scope != "total") flatOutput else null
                val lastCached = lastObj?.optNullableLong("cachedInputTokens") ?: lastObj?.optNullableLong("cacheReadTokens")
                    ?: if (lastObj == null && totalObj == null && scope != "total") flatCached else null
                val lastReasoning = lastObj?.optNullableLong("reasoningOutputTokens") ?: lastObj?.optNullableLong("reasoningTokens")
                    ?: if (lastObj == null && totalObj == null && scope != "total") flatReasoning else null
                val lastTokens = lastObj?.optNullableLong("totalTokens")
                    ?: if (lastObj == null && totalObj == null && scope != "total") flatTotal else null

                val totalInput = totalObj?.optNullableLong("inputTokens") ?: totalObj?.optNullableLong("promptTokens")
                    ?: if (lastObj == null && totalObj == null && scope == "total") flatInput else null
                val totalOutput = totalObj?.optNullableLong("outputTokens") ?: totalObj?.optNullableLong("completionTokens")
                    ?: if (lastObj == null && totalObj == null && scope == "total") flatOutput else null
                val totalCached = totalObj?.optNullableLong("cachedInputTokens") ?: totalObj?.optNullableLong("cacheReadTokens")
                    ?: if (lastObj == null && totalObj == null && scope == "total") flatCached else null
                val totalReasoning = totalObj?.optNullableLong("reasoningOutputTokens") ?: totalObj?.optNullableLong("reasoningTokens")
                    ?: if (lastObj == null && totalObj == null && scope == "total") flatReasoning else null
                val totalTokens = totalObj?.optNullableLong("totalTokens")
                    ?: if (lastObj == null && totalObj == null && scope == "total") flatTotal else null

                listOf(
                    EngineEvent.UsageObserved(
                        runId = runId,
                        usage = EngineUsageReport(
                            totalInputTokens = totalInput,
                            totalOutputTokens = totalOutput,
                            totalCachedInputTokens = totalCached,
                            totalReasoningOutputTokens = totalReasoning,
                            totalTokens = totalTokens,
                            lastInputTokens = lastInput,
                            lastOutputTokens = lastOutput,
                            lastCachedInputTokens = lastCached,
                            lastReasoningOutputTokens = lastReasoning,
                            lastTokens = lastTokens,
                            modelContextWindow = window,
                        ),
                    ),
                )
            }

            "turn/end", "turn/completed" -> {
                val eventTurnId = p.optString("turnId").takeIf { it.isNotBlank() }
                if (activeTurnId != null && eventTurnId != null && eventTurnId != activeTurnId) {
                    return emptyList()
                }
                val reason = p.optString("status").ifBlank { p.optString("reason") }.lowercase()
                val status = when (reason) {
                    "completed", "ok", "done", "end_turn" -> EngineTerminalStatus.COMPLETED
                    "cancelled", "canceled", "interrupted", "aborted" -> EngineTerminalStatus.INTERRUPTED
                    "failed", "error" -> EngineTerminalStatus.FAILED
                    else -> EngineTerminalStatus.UNCERTAIN
                }
                val errorCode = p.optString("errorCode").takeIf { it.isNotBlank() }
                    ?: p.optJSONObject("error")?.optString("code")?.takeIf { it.isNotBlank() }
                val safeMsg = p.optString("message").takeIf { it.isNotBlank() }
                    ?: p.optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() }
                terminalEmitted = true
                terminalStatus = status
                terminalErrorCode = errorCode
                pendingApprovalIds.clear()
                listOf(
                    EngineEvent.Terminal(
                        runId = runId,
                        status = status,
                        errorCode = errorCode,
                        safeMessage = safeMsg?.take(240),
                    ),
                )
            }

            "error" -> {
                val fatal = p.optBoolean("fatal", true)
                if (!fatal) return emptyList()
                val errCode = p.optString("code").ifBlank { "DSH_HOST_ERROR" }
                terminalEmitted = true
                terminalStatus = EngineTerminalStatus.FAILED
                terminalErrorCode = errCode
                pendingApprovalIds.clear()
                listOf(
                    EngineEvent.Terminal(
                        runId = runId,
                        status = EngineTerminalStatus.FAILED,
                        errorCode = errCode,
                        safeMessage = p.optString("message").take(240).takeIf { it.isNotBlank() },
                    ),
                )
            }

            else -> emptyList()
        }
    }

    private fun JSONObject.optNullableLong(key: String): Long? {
        if (!has(key) || isNull(key)) return null
        val raw = opt(key) ?: return null
        return when (raw) {
            is Number -> raw.toLong()
            is String -> raw.trim().toLongOrNull()
            else -> null
        }?.takeIf { it >= 0L }
    }

    private fun sha256Hex(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
