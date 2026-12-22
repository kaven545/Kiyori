package com.kiyori.runtime.engines.codex

import com.kiyori.capability.engines.EngineEvent
import com.kiyori.capability.engines.EngineItemKind
import com.kiyori.capability.engines.EnginePlanStep
import com.kiyori.capability.engines.EngineTerminalStatus
import com.kiyori.capability.engines.EngineUsageReport
import com.kiyori.capability.engines.PendingRequestRef
import com.kiyori.capability.engines.RunId
import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONObject

/**
 * Deterministic reducer translating Codex App Server notifications and server requests into
 * domain [EngineEvent]s while enforcing thread/hostEpoch scoping, delta-to-snapshot calibration
 * (no duplicate text appends), bounded command output, and strict approval binding.
 */
class CodexEventReducer(
    private val runId: RunId,
    private val hostEpoch: Long,
    private val expectedThreadId: String,
    private val policyRevision: Long,
) {
    private val itemBuffers = LinkedHashMap<String, StringBuilder>()
    private val completedItems = HashSet<String>()
    private var activeTurnId: String? = null
    private var unknownNotificationCount: Int = 0

    fun currentTurnId(): String? = activeTurnId

    fun unknownNotificationsObserved(): Int = unknownNotificationCount

    fun assembledTextForItem(itemId: String): String = itemBuffers[itemId]?.toString().orEmpty()

    fun assembledFinalMessage(): String =
        itemBuffers.values.joinToString("\n") { it.toString() }.trim()

    fun reduceNotification(notification: CodexInboundMessage.Notification): List<EngineEvent> {
        val params = notification.params
        val msgThreadId = params.optString("threadId").ifBlank {
            params.optJSONObject("thread")?.optString("id").orEmpty()
        }
        if (msgThreadId.isNotBlank() && expectedThreadId.isNotBlank() && msgThreadId != expectedThreadId) {
            // Reject events belonging to another thread/registration.
            return emptyList()
        }

        return when (notification.method) {
            "thread/started" -> emptyList()

            "turn/started" -> {
                val turnId = params.optJSONObject("turn")?.optString("id")
                    ?.takeIf { it.isNotBlank() }
                    ?: params.optString("turnId").takeIf { it.isNotBlank() }
                    ?: return emptyList()
                activeTurnId = turnId
                listOf(
                    EngineEvent.Started(
                        runId = runId,
                        threadId = expectedThreadId.ifBlank { msgThreadId },
                        remoteTurnId = turnId,
                        hostEpoch = hostEpoch,
                    ),
                )
            }

            "item/started" -> {
                val item = params.optJSONObject("item") ?: return emptyList()
                val itemId = item.optString("id").takeIf { it.isNotBlank() } ?: return emptyList()
                if (itemId in completedItems) return emptyList()
                val type = item.optString("type")
                val kind = mapItemKind(type)
                if (kind == EngineItemKind.AGENT_MESSAGE) {
                    itemBuffers.getOrPut(itemId) { StringBuilder() }
                }
                listOf(
                    EngineEvent.ItemUpsert(
                        runId = runId,
                        itemId = itemId,
                        kind = kind,
                        state = "IN_PROGRESS",
                        safeSummary = buildSafeItemSummary(type, item),
                    ),
                )
            }

            "item/agentMessage/delta" -> {
                val itemId = params.optString("itemId").takeIf { it.isNotBlank() } ?: return emptyList()
                val delta = params.optString("delta")
                if (delta.isEmpty() || itemId in completedItems) return emptyList()
                // Never deduplicate identical consecutive deltas (e.g. "收到" + "收到" are both real output).
                itemBuffers.getOrPut(itemId) { StringBuilder() }.append(delta)
                listOf(EngineEvent.TextDelta(runId = runId, itemId = itemId, delta = delta))
            }

            "item/completed" -> {
                val item = params.optJSONObject("item") ?: return emptyList()
                val itemId = item.optString("id").takeIf { it.isNotBlank() } ?: return emptyList()
                val type = item.optString("type")
                val kind = mapItemKind(type)
                completedItems.add(itemId)
                val finalText = item.optString("text").takeIf { it.isNotEmpty() }
                if (kind == EngineItemKind.AGENT_MESSAGE && finalText != null) {
                    // Calibrate buffer with authoritative final snapshot rather than appending again.
                    itemBuffers[itemId] = StringBuilder(finalText)
                }
                listOf(
                    EngineEvent.ItemUpsert(
                        runId = runId,
                        itemId = itemId,
                        kind = kind,
                        state = "COMPLETED",
                        safeSummary = buildSafeItemSummary(type, item),
                        finalText = finalText,
                    ),
                )
            }

            "item/commandExecution/outputDelta", "item/mcpToolCall/progress" -> {
                val itemId = params.optString("itemId").ifBlank { "tool" }
                val delta = params.optString("delta").ifBlank { params.optString("message") }
                listOf(
                    EngineEvent.ToolProgress(
                        runId = runId,
                        itemId = itemId,
                        message = delta.take(256),
                        outputDelta = delta.take(4096),
                    ),
                )
            }

            "turn/plan/updated" -> {
                val steps = parsePlanSteps(params.optJSONArray("plan") ?: params.optJSONArray("steps"))
                listOf(EngineEvent.PlanChanged(runId = runId, steps = steps))
            }

            "turn/diff/updated" -> {
                val diff = params.optString("diff")
                val files = extractDiffFiles(diff)
                listOf(EngineEvent.DiffReady(runId = runId, unifiedDiff = diff, affectedFiles = files))
            }

            "thread/tokenUsage/updated" -> {
                val usageObj = params.optJSONObject("tokenUsage") ?: params
                val total = usageObj.optJSONObject("total")
                val last = usageObj.optJSONObject("last")
                listOf(
                    EngineEvent.UsageObserved(
                        runId = runId,
                        usage = EngineUsageReport(
                            totalInputTokens = total?.optNullableInt("inputTokens"),
                            totalOutputTokens = total?.optNullableInt("outputTokens"),
                            totalCachedInputTokens = total?.optNullableInt("cachedInputTokens"),
                            lastInputTokens = last?.optNullableInt("inputTokens"),
                            lastOutputTokens = last?.optNullableInt("outputTokens"),
                            lastCachedInputTokens = last?.optNullableInt("cachedInputTokens"),
                        ),
                    ),
                )
            }

            "serverRequest/resolved" -> {
                val rawReqId = params.opt("requestId") ?: return emptyList()
                listOf(
                    EngineEvent.ApprovalCleared(
                        runId = runId,
                        hostEpoch = hostEpoch,
                        rpcId = CodexRpcPeer.canonicalIdKey(rawReqId),
                    ),
                )
            }

            "turn/completed" -> {
                val turnObj = params.optJSONObject("turn") ?: JSONObject()
                val rawStatus = turnObj.optString("status").lowercase()
                val terminalStatus = when (rawStatus) {
                    "completed" -> EngineTerminalStatus.COMPLETED
                    "interrupted" -> EngineTerminalStatus.INTERRUPTED
                    "failed" -> EngineTerminalStatus.FAILED
                    else -> EngineTerminalStatus.UNCERTAIN
                }
                val errorObj = turnObj.optJSONObject("error")
                val errorCode = errorObj?.let {
                    // Preserve the normalized cause even when app-server nests the provider error.
                    val info = it.opt("codexErrorInfo")?.toString().orEmpty()
                    val details = it.optString("message") + info + it.optString("code")
                    when {
                        "subscription_sharing_usage_limit_exceeded" in details || "usageLimitExceeded" in info -> "USAGE_LIMIT"
                        "subscription_sharing_usage_unavailable" in details -> "USAGE_UNAVAILABLE"
                        else -> it.optString("code").takeIf { code -> code.matches(Regex("[a-zA-Z0-9_]{1,64}")) }
                    }
                }
                    ?: if (terminalStatus == EngineTerminalStatus.UNCERTAIN) "UNKNOWN_TURN_STATUS:$rawStatus" else null
                val safeMsg = errorObj?.optString("message")?.take(240)?.takeIf { it.isNotBlank() }
                listOf(
                    EngineEvent.Terminal(
                        runId = runId,
                        status = terminalStatus,
                        errorCode = errorCode,
                        safeMessage = safeMsg,
                    ),
                )
            }

            else -> {
                unknownNotificationCount++
                emptyList()
            }
        }
    }

    fun reduceServerRequest(request: CodexInboundMessage.ServerRequest): EngineEvent.ApprovalRequested? {
        val params = request.params
        val reqThreadId = params.optString("threadId").ifBlank { expectedThreadId }
        if (expectedThreadId.isNotBlank() && reqThreadId != expectedThreadId) {
            return null
        }
        val reqTurnId = params.optString("turnId").ifBlank { activeTurnId.orEmpty() }
        val itemId = params.optString("itemId").takeIf { it.isNotBlank() }
        val decisions = parseStringList(params.optJSONArray("availableDecisions"))
            .ifEmpty { listOf("accept", "decline") }
        val summary = params.optString("reason").takeIf { it.isNotBlank() }
            ?: params.optString("command").takeIf { it.isNotBlank() }
            ?: request.method
        val digest = sha256Hex("${request.method}|$reqThreadId|$reqTurnId|${itemId.orEmpty()}|${params}")

        return EngineEvent.ApprovalRequested(
            runId = runId,
            request = PendingRequestRef(
                hostEpoch = hostEpoch,
                threadId = reqThreadId,
                turnId = reqTurnId,
                rpcId = request.idKey,
                itemId = itemId,
                requestDigest = digest,
                policyRevision = policyRevision,
                requestKind = request.method,
                summary = summary.take(256),
                affectedPaths = parseStringList(params.optJSONArray("paths")),
                availableDecisions = decisions,
            ),
        )
    }

    private fun mapItemKind(type: String): EngineItemKind =
        when (type) {
            "agentMessage" -> EngineItemKind.AGENT_MESSAGE
            "commandExecution" -> EngineItemKind.COMMAND_EXECUTION
            "fileChange" -> EngineItemKind.FILE_CHANGE
            "webSearch" -> EngineItemKind.WEB_SEARCH
            "mcpToolCall" -> EngineItemKind.MCP_TOOL
            "plan" -> EngineItemKind.PLAN
            "reasoning" -> EngineItemKind.REASONING_SUMMARY
            else -> EngineItemKind.OTHER
        }

    private fun buildSafeItemSummary(type: String, item: JSONObject): String =
        when (type) {
            "webSearch" -> {
                val action = item.optJSONObject("action")
                val host = action?.optString("url")?.takeIf { it.startsWith("https://") }
                    ?.let { runCatching { java.net.URI(it).host }.getOrNull() }
                host?.take(120) ?: "Web"
            }
            "agentMessage" -> "Assistant response"
            "commandExecution" -> item.optString("command").take(120).ifBlank { "Command execution" }
            "fileChange" -> item.optString("path").take(120).ifBlank { "File change" }
            "mcpToolCall" -> item.optString("tool").take(120).ifBlank { "MCP tool call" }
            else -> type.ifBlank { "Engine item" }
        }

    private fun parsePlanSteps(array: JSONArray?): List<EnginePlanStep> {
        if (array == null) return emptyList()
        return buildList {
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                add(
                    EnginePlanStep(
                        id = obj.optString("id").ifBlank { "step_$i" },
                        title = obj.optString("step").ifBlank { obj.optString("title") },
                        status = obj.optString("status", "pending"),
                    ),
                )
            }
        }
    }

    private fun parseStringList(array: JSONArray?): List<String> {
        if (array == null) return emptyList()
        return buildList {
            for (i in 0 until array.length()) {
                val value = array.optString(i).trim()
                if (value.isNotEmpty()) add(value)
            }
        }
    }

    private fun extractDiffFiles(diff: String): List<String> =
        diff.lineSequence()
            .filter { it.startsWith("+++ b/") }
            .map { it.removePrefix("+++ b/").trim() }
            .distinct()
            .toList()

    private fun JSONObject.optNullableInt(key: String): Int? =
        opt(key)?.toString()?.toIntOrNull()?.takeIf { it >= 0 }

    private fun sha256Hex(value: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}
