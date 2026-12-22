package com.kiyori.runtime.engines.codex

import com.kiyori.capability.engines.EngineCompactionOrigin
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
    private val emittedCompactionItemIds = HashSet<String>()
    private var lastCompactionAtSequence: Int = -1
    private var eventSequence: Int = 0
    @Volatile
    private var activeTurnId: String? = null
    @Volatile
    private var confirmedModelId: String? = null
    @Volatile
    private var confirmedEffortId: String? = null
    @Volatile
    private var confirmedProviderId: String? = null
    @Volatile
    private var unknownNotificationCount: Int = 0
    @Volatile
    private var errorNotificationCount: Int = 0
    @Volatile
    private var reconnectNoticeCount: Int = 0
    @Volatile
    private var startedEmittedTurnId: String? = null

    fun setConfirmedThreadMetadata(modelId: String?, effortId: String?, providerId: String?) {
        confirmedModelId = modelId
        confirmedEffortId = effortId
        confirmedProviderId = providerId
    }

    fun currentTurnId(): String? = activeTurnId

    fun unknownNotificationsObserved(): Int = unknownNotificationCount

    @Synchronized
    fun assembledTextForItem(itemId: String): String = itemBuffers[itemId]?.toString().orEmpty()

    @Synchronized
    fun assembledFinalMessage(): String =
        itemBuffers.values.joinToString("\n") { it.toString() }.trim()

    @Synchronized
    fun reduceNotification(notification: CodexInboundMessage.Notification): List<EngineEvent> {
        val params = notification.params
        val msgThreadId = params.optString("threadId").ifBlank {
            params.optJSONObject("thread")?.optString("id").orEmpty()
        }
        if (msgThreadId.isNotBlank() && expectedThreadId.isNotBlank() && msgThreadId != expectedThreadId) {
            // Reject events belonging to another thread/registration.
            return emptyList()
        }

        val incomingTurn = params.optString("turnId")
        if (notification.method.startsWith("item/") && incomingTurn.isNotBlank() &&
            activeTurnId != null && incomingTurn != activeTurnId
        ) return emptyList()

        return when (notification.method) {
            "thread/started" -> emptyList()

            "turn/started" -> {
                val turnId = params.optJSONObject("turn")?.optString("id")
                    ?.takeIf { it.isNotBlank() }
                    ?: params.optString("turnId").takeIf { it.isNotBlank() }
                    ?: return emptyList()
                // Duplicate turn/started for the same turn is idempotent; foreign turn cannot hijack active ownership.
                if (activeTurnId != null) {
                    return emptyList()
                }
                activeTurnId = turnId
                startedEmittedTurnId = turnId
                listOf(
                    EngineEvent.Started(
                        runId = runId,
                        threadId = expectedThreadId.ifBlank { msgThreadId },
                        remoteTurnId = turnId,
                        hostEpoch = hostEpoch,
                        confirmedModelId = confirmedModelId,
                        confirmedEffortId = confirmedEffortId,
                        confirmedProviderId = confirmedProviderId,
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
                        toolName = extractItemToolName(type, item),
                        detailInput = extractItemInputPreview(type, item),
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

            "item/reasoning/summaryPartAdded" -> {
                val itemId = params.optString("itemId").ifBlank { "reasoning" }
                if (itemId in completedItems) return emptyList()
                listOf(EngineEvent.ReasoningDelta(runId = runId, itemId = itemId, delta = "\n", isSummary = true))
            }

            "item/reasoning/summaryTextDelta" -> {
                val itemId = params.optString("itemId").ifBlank { "reasoning" }
                val delta = params.optString("delta")
                if (delta.isEmpty() || itemId in completedItems) return emptyList()
                listOf(EngineEvent.ReasoningDelta(runId = runId, itemId = itemId, delta = delta, isSummary = true))
            }

            "item/reasoning/textDelta" -> {
                val itemId = params.optString("itemId").ifBlank { "reasoning" }
                val delta = params.optString("delta")
                if (delta.isEmpty() || itemId in completedItems) return emptyList()
                listOf(EngineEvent.ReasoningDelta(runId = runId, itemId = itemId, delta = delta, isSummary = false))
            }

            "item/plan/delta" -> {
                val itemId = params.optString("itemId").ifBlank { "plan" }
                val delta = params.optString("delta")
                if (delta.isEmpty() || itemId in completedItems) return emptyList()
                listOf(EngineEvent.PlanDelta(runId = runId, itemId = itemId, delta = delta))
            }

            "item/completed" -> {
                val item = params.optJSONObject("item") ?: return emptyList()
                val itemId = item.optString("id").takeIf { it.isNotBlank() } ?: return emptyList()
                val type = item.optString("type")
                val kind = mapItemKind(type)
                if (!completedItems.add(itemId)) return emptyList()
                val finalText = extractCompletedText(type, item)
                if (kind == EngineItemKind.AGENT_MESSAGE && finalText != null) {
                    // Calibrate buffer with authoritative final snapshot rather than appending again.
                    itemBuffers[itemId] = StringBuilder(finalText)
                }
                val completedState = resolveCompletedItemState(type, item)
                eventSequence++
                val events = mutableListOf<EngineEvent>(
                    EngineEvent.ItemUpsert(
                        runId = runId,
                        itemId = itemId,
                        kind = kind,
                        state = completedState,
                        safeSummary = buildSafeItemSummary(type, item),
                        finalText = finalText,
                        toolName = extractItemToolName(type, item),
                        detailInput = extractItemInputPreview(type, item),
                        detailOutput = extractItemOutputPreview(type, item),
                        // A view-only item points into the companion UID, never the host gallery.
                        imagePath = null,
                        imageBase64 = if (completedState == "COMPLETED") extractItemImageBase64(type, item) else null,
                    ),
                )
                if (kind == EngineItemKind.CONTEXT_COMPACTION && completedState == "COMPLETED" && emittedCompactionItemIds.add(itemId)) {
                    lastCompactionAtSequence = eventSequence
                    val origin = if (activeTurnId != null) EngineCompactionOrigin.AUTO else EngineCompactionOrigin.UNKNOWN
                    events += EngineEvent.ContextCompacted(
                        runId = runId,
                        summary = if (origin == EngineCompactionOrigin.AUTO) "引擎自动压缩上下文已完成" else "上下文压缩已完成",
                        origin = origin,
                        itemId = itemId,
                    )
                }
                events
            }

            "item/autoApprovalReview/started" -> {
                val itemId = params.optString("itemId").ifBlank { "review_${params.optString("reviewId").ifBlank { "auto" }}" }
                val reason = params.optString("summary").ifBlank { params.optString("reason").ifBlank { "自动风险评估中" } }
                listOf(
                    EngineEvent.ItemUpsert(
                        runId = runId,
                        itemId = itemId,
                        kind = EngineItemKind.AUTO_APPROVAL_REVIEW,
                        state = "IN_PROGRESS",
                        safeSummary = reason.take(140),
                        toolName = "codex_auto_review",
                        detailInput = reason.take(500),
                    ),
                )
            }

            "item/autoApprovalReview/completed" -> {
                val itemId = params.optString("itemId").ifBlank { "review_${params.optString("reviewId").ifBlank { "auto" }}" }
                val decision = params.optString("decision").ifBlank { params.optString("outcome").ifBlank { "reviewed" } }
                val rationale = params.optString("rationale").ifBlank { params.optString("reason") }
                val summary = listOf(decision, rationale).filter { it.isNotBlank() }.joinToString(" · ").take(180)
                listOf(
                    EngineEvent.ItemUpsert(
                        runId = runId,
                        itemId = itemId,
                        kind = EngineItemKind.AUTO_APPROVAL_REVIEW,
                        state = "COMPLETED",
                        safeSummary = summary.ifBlank { "自动审阅完成" },
                        toolName = "codex_auto_review",
                        detailOutput = summary.take(1000),
                    ),
                )
            }

            "item/commandExecution/outputDelta", "command/exec/outputDelta", "item/fileChange/outputDelta", "item/mcpToolCall/progress" -> {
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

            "thread/compacted" -> {
                // Legacy notification: deduplicate when canonical v2 contextCompaction item already fired right before.
                eventSequence++
                if (lastCompactionAtSequence >= 0 && eventSequence - lastCompactionAtSequence <= 2) {
                    emptyList()
                } else {
                    val summary = params.optString("summary").ifBlank { "上下文压缩已完成" }.take(240)
                    val origin = if (activeTurnId != null) EngineCompactionOrigin.AUTO else EngineCompactionOrigin.UNKNOWN
                    listOf(EngineEvent.ContextCompacted(runId = runId, summary = summary, origin = origin))
                }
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
                val usageObj = params.optJSONObject("tokenUsage")
                    ?: params.optJSONObject("token_usage")
                    ?: params
                val total = usageObj.optJSONObject("total")
                val last = usageObj.optJSONObject("last")
                val window = (usageObj.optNullableLong("modelContextWindow")
                    ?: usageObj.optNullableLong("model_context_window")
                    ?: params.optNullableLong("modelContextWindow")
                    ?: params.optNullableLong("model_context_window"))
                    ?.takeIf { it > 0L }
                listOf(
                    EngineEvent.UsageObserved(
                        runId = runId,
                        usage = EngineUsageReport(
                            totalInputTokens = total?.optNullableLong("inputTokens") ?: total?.optNullableLong("input_tokens"),
                            totalOutputTokens = total?.optNullableLong("outputTokens") ?: total?.optNullableLong("output_tokens"),
                            totalCachedInputTokens = total?.optNullableLong("cachedInputTokens") ?: total?.optNullableLong("cached_input_tokens"),
                            totalReasoningOutputTokens = total?.optNullableLong("reasoningOutputTokens") ?: total?.optNullableLong("reasoning_output_tokens"),
                            totalTokens = total?.optNullableLong("totalTokens") ?: total?.optNullableLong("total_tokens"),
                            lastInputTokens = last?.optNullableLong("inputTokens") ?: last?.optNullableLong("input_tokens"),
                            lastOutputTokens = last?.optNullableLong("outputTokens") ?: last?.optNullableLong("output_tokens"),
                            lastCachedInputTokens = last?.optNullableLong("cachedInputTokens") ?: last?.optNullableLong("cached_input_tokens"),
                            lastReasoningOutputTokens = last?.optNullableLong("reasoningOutputTokens") ?: last?.optNullableLong("reasoning_output_tokens"),
                            lastTokens = last?.optNullableLong("totalTokens") ?: last?.optNullableLong("total_tokens"),
                            modelContextWindow = window,
                            isPreCompaction = false,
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
                val completedTurnId = turnObj.optString("id").ifBlank { params.optString("turnId") }
                if (activeTurnId != null && completedTurnId.isNotBlank() && completedTurnId != activeTurnId) {
                    return emptyList()
                }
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
                val safeMsg = errorObj?.optString("message")?.let(CodexDynamicTools::redactSecrets)?.take(240)?.takeIf { it.isNotBlank() }
                listOf(
                    EngineEvent.Terminal(
                        runId = runId,
                        status = terminalStatus,
                        errorCode = errorCode,
                        safeMessage = safeMsg,
                    ),
                )
            }

            "error", "codex/event/error", "codex/event/stream_error" -> {
                // Ordinary error/reconnect notifications are observed and counted, never treated as terminal turn completion.
                errorNotificationCount++
                emptyList()
            }

            "codex/event/reconnect", "stream/reconnecting" -> {
                reconnectNoticeCount++
                emptyList()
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

    private fun resolveCompletedItemState(type: String, item: JSONObject): String {
        val rawStatus = item.optString("status").lowercase()
        if (rawStatus == "failed" || rawStatus == "declined" || rawStatus == "error" || rawStatus == "cancelled" || rawStatus == "canceled") {
            return "FAILED"
        }
        val successVal = item.opt("success")
        if (successVal is Boolean && !successVal) {
            return "FAILED"
        }
        if (type == "commandExecution" && item.has("exitCode") && !item.isNull("exitCode") && item.optInt("exitCode", 0) != 0) {
            return "FAILED"
        }
        // savedPath is private to the other UID. Only result can be imported into this gallery.
        if (type == "imageGeneration" && (!item.isNull("failure") || extractItemImageBase64(type, item) == null)) {
            return "FAILED"
        }
        return "COMPLETED"
    }

    private fun mapItemKind(type: String): EngineItemKind =
        when (type) {
            "agentMessage" -> EngineItemKind.AGENT_MESSAGE
            "commandExecution" -> EngineItemKind.COMMAND_EXECUTION
            "fileChange" -> EngineItemKind.FILE_CHANGE
            "webSearch" -> EngineItemKind.WEB_SEARCH
            "mcpToolCall" -> EngineItemKind.MCP_TOOL
            "dynamicToolCall" -> EngineItemKind.DYNAMIC_TOOL
            "imageGeneration" -> EngineItemKind.IMAGE_GENERATION
            "imageView" -> EngineItemKind.IMAGE_VIEW
            "collabAgentToolCall", "subAgentActivity" -> EngineItemKind.COLLAB_AGENT
            "contextCompaction" -> EngineItemKind.CONTEXT_COMPACTION
            "plan" -> EngineItemKind.PLAN
            "reasoning" -> EngineItemKind.REASONING_SUMMARY
            else -> EngineItemKind.OTHER
        }

    private fun extractCompletedText(type: String, item: JSONObject): String? {
        if (type == "reasoning") {
            val summaryArr = item.optJSONArray("summary")
            if (summaryArr != null && summaryArr.length() > 0) {
                val joined = buildString {
                    for (i in 0 until summaryArr.length()) {
                        val part = summaryArr.opt(i)
                        val txt = when (part) {
                            is String -> part
                            is JSONObject -> part.optString("text")
                            else -> ""
                        }
                        if (txt.isNotBlank()) {
                            if (isNotEmpty()) append("\n")
                            append(txt)
                        }
                    }
                }.trim()
                if (joined.isNotEmpty()) return joined
            }
            val contentArr = item.optJSONArray("content")
            if (contentArr != null && contentArr.length() > 0) {
                val joined = buildString {
                    for (i in 0 until contentArr.length()) {
                        val part = contentArr.opt(i)
                        val txt = when (part) {
                            is String -> part
                            is JSONObject -> part.optString("text")
                            else -> ""
                        }
                        if (txt.isNotBlank()) {
                            if (isNotEmpty()) append("\n")
                            append(txt)
                        }
                    }
                }.trim()
                if (joined.isNotEmpty()) return joined
            }
        }
        return item.optString("text").takeIf { it.isNotEmpty() }
    }

    private fun extractItemToolName(type: String, item: JSONObject): String? =
        when (type) {
            "webSearch" -> "openai_web_search"
            "commandExecution" -> "codex_exec"
            "fileChange" -> "apply_file"
            "dynamicToolCall" -> item.optString("tool").ifBlank { item.optString("name") }.takeIf { it.isNotBlank() }
            "mcpToolCall" -> item.optString("tool").ifBlank { item.optString("server") }.takeIf { it.isNotBlank() }
            "imageGeneration" -> "codex_image_gen"
            "imageView" -> "codex_image_view"
            "collabAgentToolCall", "subAgentActivity" -> "codex_subagent"
            else -> null
        }

    private fun extractItemInputPreview(type: String, item: JSONObject): String? =
        when (type) {
            "webSearch" -> {
                val query = item.optString("query").ifBlank {
                    item.optJSONObject("action")?.optString("query").orEmpty()
                }
                val url = item.optJSONObject("action")?.optString("url").orEmpty()
                listOf(query, url).filter { it.isNotBlank() }.joinToString(" · ").take(500).takeIf { it.isNotBlank() }
            }
            "commandExecution" -> item.optString("command").take(500).takeIf { it.isNotBlank() }
            "fileChange" -> {
                val changes = item.optJSONArray("changes")
                if (changes != null && changes.length() > 0) {
                    (0 until changes.length()).mapNotNull { changes.optJSONObject(it)?.optString("path")?.takeIf(String::isNotBlank) }
                        .joinToString(", ").take(500).takeIf { it.isNotBlank() }
                } else item.optString("path").take(500).takeIf { it.isNotBlank() }
            }
            "dynamicToolCall", "mcpToolCall" -> {
                val toolName = item.optString("tool").ifBlank { item.optString("name") }
                val rawArgs = item.opt("arguments")
                if (rawArgs is JSONObject) {
                    CodexDynamicTools.sanitizeInputPreview(toolName, rawArgs)
                } else {
                    rawArgs?.toString()?.let(CodexDynamicTools::redactSecrets)?.take(600)
                }
            }
            "imageGeneration" -> item.optString("revisedPrompt").ifBlank { item.optString("prompt") }.take(500).takeIf { it.isNotBlank() }
            else -> null
        }

    private fun extractItemOutputPreview(type: String, item: JSONObject): String? =
        when (type) {
            "webSearch" -> {
                val action = item.optJSONObject("action")
                val url = action?.optString("url").orEmpty()
                val query = item.optString("query").ifBlank { action?.optString("query").orEmpty() }
                val lines = buildList {
                    if (query.isNotBlank()) add("Query: $query")
                    if (url.isNotBlank()) add("URL: $url")
                    item.optJSONArray("results")?.let { results ->
                        add("返回 ${results.length()} 条结果")
                        for (i in 0 until minOf(results.length(), 5)) {
                            val entry = results.optJSONObject(i) ?: continue
                            val link = entry.optString("url")
                            if (link.startsWith("https://") || link.startsWith("http://")) {
                                add("${entry.optString("title").take(100)} ${link.take(320)}")
                            }
                        }
                    }
                }
                lines.joinToString("\n").take(1200).takeIf { it.isNotBlank() }
            }
            "commandExecution" -> item.optString("aggregatedOutput").ifBlank { item.optString("output") }
                .take(4000).takeIf { it.isNotBlank() }
            "fileChange" -> item.optString("status").takeIf { it.isNotBlank() }
            "dynamicToolCall", "mcpToolCall" -> {
                val items = item.optJSONArray("contentItems")
                if (items != null && items.length() > 0) {
                    (0 until items.length()).mapNotNull { items.optJSONObject(it)?.optString("text") }
                        .joinToString("\n").let(CodexDynamicTools::sanitizeOutputPreview).takeIf { it.isNotBlank() }
                } else item.opt("result")?.toString()?.let(CodexDynamicTools::sanitizeOutputPreview)
            }
            else -> null
        }

    private fun extractItemImageBase64(type: String, item: JSONObject): String? =
        if (type == "imageGeneration") {
            item.optString("result").takeIf { it.length > 64 }
        } else null

    private fun buildSafeItemSummary(type: String, item: JSONObject): String =
        when (type) {
            "webSearch" -> {
                val action = item.optJSONObject("action")
                val query = item.optString("query").ifBlank { action?.optString("query").orEmpty() }
                val host = action?.optString("url")?.takeIf { it.startsWith("https://") }
                    ?.let { runCatching { java.net.URI(it).host }.getOrNull() }
                listOfNotNull(query.takeIf { it.isNotBlank() }, host).joinToString(" · ").take(120).ifBlank { "Web" }
            }
            "agentMessage" -> "Assistant response"
            "commandExecution" -> item.optString("command").take(120).ifBlank { "Command execution" }
            "fileChange" -> item.optString("path").take(120).ifBlank { "File change" }
            "dynamicToolCall" -> item.optString("tool").ifBlank { item.optString("name") }.take(120).ifBlank { "Kiyori tool" }
            "mcpToolCall" -> item.optString("tool").take(120).ifBlank { "MCP tool call" }
            "imageGeneration" -> item.optString("revisedPrompt").ifBlank { item.optString("prompt") }.take(120).ifBlank { "Image generation" }
            "reasoning" -> "Reasoning"
            "contextCompaction" -> "Context compacted"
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

    private fun JSONObject.optNullableLong(key: String): Long? {
        if (!has(key) || isNull(key)) return null
        val raw = opt(key) ?: return null
        val parsed = when (raw) {
            is Number -> raw.toLong()
            is String -> raw.trim().toLongOrNull()
            else -> null
        }
        return parsed?.takeIf { it >= 0L }
    }

    private fun sha256Hex(value: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}
