package com.kiyori.feature.chat.components.part

import com.kiyori.platform.util.ChatMarkupRegex
import com.kiyori.platform.util.SmokeAssessment
import com.kiyori.platform.util.markdown.MarkdownNodeStable
import com.kiyori.platform.util.markdown.MarkdownProcessorType
import com.kiyori.runtime.api.chat.llmprovider.DeepSeekWebSearchContract
import com.kiyori.runtime.api.chat.llmprovider.MediaLinkParser
import com.kiyori.runtime.api.chat.llmprovider.OpenAIHostedWebSearchContract
import com.kiyori.runtime.extensions.plugins.memory.MemoryToolPresentation
import com.kiyori.runtime.extensions.plugins.visualanswer.ToolPreview

/**
 * Lifecycle state of a single tool step in the execution trace (fixes A06 & BUG-07).
 */
enum class ToolStepStatus {
    RUNNING,
    SUCCESS,
    FAILED,
    UNKNOWN,
}

/**
 * Structured parameter key-value entry parsed from `<param name="...">...</param>`.
 */
data class ParsedToolParam(
    val name: String,
    val value: String,
)

/**
 * Unified timeline entry rendered inside an execution trace group (L1).
 */
sealed interface ExecutionTraceEntry {
    val stableKey: String

    data class ThinkingStep(
        override val stableKey: String,
        val nodeIndex: Int,
        val rawXml: String,
        val isStreaming: Boolean,
    ) : ExecutionTraceEntry

    data class PairedToolStep(
        override val stableKey: String,
        val toolNodeIndex: Int?,
        val resultNodeIndex: Int?,
        val callId: String?,
        val rawToolName: String,
        val displayToolName: String,
        val localizedTitle: String,
        val conciseParamSummary: String,
        val parsedParams: List<ParsedToolParam>,
        val rawToolXml: String,
        val rawResultXml: String?,
        val resultContent: String?,
        val status: ToolStepStatus,
        val isOrphanResult: Boolean,
        val isSpecializedResult: Boolean,
        val resultImageIds: List<String>,
        val assessment: SmokeAssessment? = null,
        val hasConflict: Boolean = false,
        val linkedByName: Boolean = false,
        val durationMs: Long? = null,
    ) : ExecutionTraceEntry
}

/**
 * Aggregated L0 summary metrics for a grouped trace slice.
 */
data class ExecutionTraceSummary(
    val hasThinking: Boolean,
    val toolCallCount: Int,
    val orphanResultCount: Int,
    val runningCount: Int,
    val failedCount: Int,
    val unknownCount: Int,
    val activeStepTitle: String?,
    val distinctToolNames: List<String>,
    val checkFailures: Int = 0,
    val reviewCount: Int = 0,
    val activeMemoryTitle: Int? = null,
    val totalDurationMs: Long = 0L,
)

/**
 * Pure, deterministic pairing resolver for `<think>`, `<tool>`, and `<tool_result>` nodes.
 *
 * Guarantees:
 * - Pairs by exact `provider_call_id` when present; falls back to sequential normalized-name pairing.
 * - Treats `provider_result_terminal="false"` as in-progress update (never premature success, A06).
 * - Treats missing `status` attribute on terminal results as [ToolStepStatus.UNKNOWN] (never fake success).
 * - Never collapses standalone `<tool_result>` into a bogus "0 calls" summary (B03).
 * - Redacts sensitive credentials from concise parameter previews (B02 / §12.2).
 */
object ToolCallPairingResolver {

    private val memoryIdentifiers = setOf(
        "title", "old_title", "new_title", "uuid", "action", "source_uuid", "target_uuid", "link_id", "phase",
    )
    private val attribute = Regex("""\s+([\w:-]+)\s*=\s*(?:"([^"]*)"|'([^']*)')""")

    private val paramTagRegex =
        Regex("""<param\s+name\s*=\s*"([^"]+)">([\s\S]*?)</param>""", RegexOption.IGNORE_CASE)

    fun pairExecutionTrace(
        slice: List<MarkdownNodeStable>,
        startOffset: Int,
        isStreamingNode: (absoluteIndex: Int) -> Boolean,
    ): List<ExecutionTraceEntry> {
        val state = PairState()
        slice.forEachIndexed { i, node ->
            state.append(node, i, startOffset + i, isStreamingNode(startOffset + i))
        }
        return state.entries
    }

    /**
     * Scoped to one group and one renderer. Only finished nodes enter the prefix. A provisional
     * result may change status, conflict flags and name indexes, so preview it on a copy. Rollback
     * and same-length edits are detected by identity of the immutable node, never by text length.
     */
    internal class TraceIndex(private val startOffset: Int) {
        private var committed = PairState()
        private val prefix = ArrayList<MarkdownNodeStable>()

        @Synchronized
        fun resolve(
            nodes: List<MarkdownNodeStable>,
            liveNodeIndex: Int?,
            checkpoint: () -> Unit = {},
        ): List<ExecutionTraceEntry> {
            val fixedCount = if (liveNodeIndex == null) nodes.size
                else (liveNodeIndex - startOffset).coerceIn(0, nodes.size)
            if (prefix.size > fixedCount || prefix.indices.any { prefix[it] !== nodes[it] }) {
                committed = PairState()
                prefix.clear()
            }
            for (i in prefix.size until fixedCount) {
                checkpoint()
                committed.append(nodes[i], i, startOffset + i, isStreaming = false)
                prefix += nodes[i]
            }
            if (fixedCount == nodes.size) return committed.entries.toList()
            val preview = committed.copyForPreview()
            for (i in fixedCount until nodes.size) {
                checkpoint()
                preview.append(nodes[i], i, startOffset + i, isStreaming = startOffset + i == liveNodeIndex)
            }
            return preview.entries
        }
    }

    private class PairState {
        val entries = mutableListOf<ExecutionTraceEntry>()
        private val byId = mutableMapOf<String, Int>()
        private val ambiguous = mutableSetOf<String>()
        private val byName = mutableMapOf<String, LinkedHashSet<Int>>()
        private val assignedKeyCounts = mutableMapOf<String, Int>()

        private fun allocateStableKey(baseKey: String): String {
            val count = assignedKeyCounts[baseKey] ?: 0
            assignedKeyCounts[baseKey] = count + 1
            return if (count == 0) baseKey else "$baseKey#$count"
        }

        private fun stepAt(index: Int) = entries[index] as ExecutionTraceEntry.PairedToolStep

        private fun indexNames(index: Int, add: Boolean) {
            val step = stepAt(index)
            for (name in setOf(step.rawToolName.lowercase(), step.displayToolName.lowercase())) {
                if (add) byName.getOrPut(name) { linkedSetOf() }.add(index)
                else byName[name]?.remove(index)
            }
        }

        private fun conflict(index: Int) {
            indexNames(index, false)
            entries[index] = stepAt(index).copy(hasConflict = true)
        }

        fun copyForPreview() = PairState().also { preview ->
            preview.entries.addAll(entries)
            preview.byId.putAll(byId)
            preview.ambiguous.addAll(ambiguous)
            preview.assignedKeyCounts.putAll(assignedKeyCounts)
            byName.forEach { (name, indices) ->
                if (indices.isNotEmpty()) preview.byName[name] = LinkedHashSet(indices)
            }
        }

        fun append(node: MarkdownNodeStable, localIdx: Int, absoluteIdx: Int, isStreaming: Boolean) {
            if (node.type != MarkdownProcessorType.XML_BLOCK) return
            val rawXml = node.content
            val rawTag = ChatMarkupRegex.extractOpeningTagName(rawXml)
            val tag = ChatMarkupRegex.normalizeToolLikeTagName(rawTag)

            when (tag) {
                "think", "thinking" -> {
                    entries +=
                        ExecutionTraceEntry.ThinkingStep(
                            stableKey = allocateStableKey("think-${node.stableId}"),
                            nodeIndex = absoluteIdx,
                            rawXml = rawXml,
                            isStreaming = isStreaming || !isXmlNodeClosed(rawXml, rawTag),
                        )
                }

                "tool" -> {
                    val openingTag = extractOpeningTagHeader(rawXml)
                    val rawToolName = extractAttr(openingTag, "name").orEmpty().ifBlank { "tool" }
                    val callId = extractAttr(openingTag, "provider_call_id")
                    val innerBody = extractInnerXmlBody(rawXml, rawTag)
                    val (displayName, normalizedParams) = normalizeToolDisplayForStrictProxy(rawToolName, innerBody)
                    val parsedParams = parseParams(normalizedParams)
                    val conciseSummary = if (MemoryToolPresentation.title(displayName) != null) {
                        // Never echo memory bodies or diary text into a collapsed trace pill.
                        val identifiers = parsedParams.filter { it.name in memoryIdentifiers }
                        buildRedactedConciseSummary(identifiers, "")
                    } else buildRedactedConciseSummary(parsedParams, normalizedParams)

                    val stableIdentity = if (callId != null) {
                        allocateStableKey("tool-call-$callId")
                    } else {
                        allocateStableKey("tool-node-${node.stableId}")
                    }
                    val step =
                        ExecutionTraceEntry.PairedToolStep(
                            stableKey = stableIdentity,
                            toolNodeIndex = absoluteIdx,
                            resultNodeIndex = null,
                            callId = callId,
                            rawToolName = rawToolName,
                            displayToolName = displayName,
                            localizedTitle = resolveHumanToolTitle(displayName),
                            conciseParamSummary = conciseSummary,
                            parsedParams = parsedParams,
                            rawToolXml = rawXml,
                            rawResultXml = null,
                            resultContent = null,
                            status = ToolStepStatus.RUNNING,
                            isOrphanResult = false,
                            isSpecializedResult = false,
                            resultImageIds = emptyList(),
                        )
                    val index = entries.size
                    entries += step
                    val previous = callId?.let { byId[it] }
                    if (previous != null) {
                        ambiguous += callId
                        conflict(previous)
                        conflict(index)
                    } else {
                        if (callId != null) byId[callId] = index
                        indexNames(index, true)
                    }
                }

                "tool_result" -> {
                    val openingTag = extractOpeningTagHeader(rawXml)
                    val rawToolName = extractAttr(openingTag, "name").orEmpty().ifBlank { "tool" }
                    val callId = extractAttr(openingTag, "provider_call_id")
                    val isTerminal = isTerminalResult(openingTag)
                    val rawStatus = extractAttr(openingTag, "status")?.trim()?.lowercase()
                    val durationMs = extractAttr(openingTag, "duration_ms")?.trim()?.toLongOrNull()?.takeIf { it >= 0L }
                    val resultContent = extractToolResultContent(rawXml)
                    val stepStatus = resolveResultStatus(isTerminal = isTerminal, rawStatus = rawStatus)
                    val (displayName, _) = normalizeToolDisplayForStrictProxy(rawToolName, "")
                    val imageIds = MediaLinkParser.extractImageLinkIds(resultContent)
                    val specialized = isSpecializedRichResult(rawToolName, displayName, stepStatus, resultContent)

                    val duplicateId = callId != null && callId in ambiguous
                    val exact = if (duplicateId) null else callId?.let { byId[it] }
                    if (exact != null) {
                        val prior = stepAt(exact)
                        if (prior.status != ToolStepStatus.RUNNING) {
                            // Late progress and idempotent replays cannot reopen a closed slot.
                            if (!isTerminal || (prior.status == stepStatus && prior.resultContent == resultContent)) {
                                return
                            }
                            conflict(exact)
                        }
                    }
                    val conflicting = duplicateId || (exact != null && stepAt(exact).hasConflict)
                    val matchedEntryPos = when {
                        conflicting -> null
                        exact != null -> exact
                        else -> {
                            val candidates = byName[displayName.lowercase()].orEmpty()
                            // Keep legacy FIFO only when neither side has an ID.
                            val first = candidates.firstOrNull()
                            when {
                                first == null -> null
                                callId == null && stepAt(first).callId == null -> first
                                candidates.size == 1 && (callId == null || stepAt(first).callId == null) -> first
                                else -> null
                            }
                        }
                    }
                    val prior = matchedEntryPos?.let { stepAt(it) }
                    val assessment = if (stepStatus == ToolStepStatus.SUCCESS) {
                        SmokeAssessment.parse(prior?.displayToolName ?: displayName, resultContent)
                    } else null
                    if (matchedEntryPos != null && prior != null) {
                        if (callId != null) byId[callId] = matchedEntryPos
                        entries[matchedEntryPos] =
                            prior.copy(
                                callId = prior.callId ?: callId,
                                linkedByName = prior.linkedByName || (exact == null && prior.callId != callId),
                                resultNodeIndex = absoluteIdx,
                                rawResultXml = rawXml,
                                resultContent = resultContent,
                                status = stepStatus,
                                assessment = assessment,
                                isSpecializedResult = specialized,
                                resultImageIds = imageIds,
                                durationMs = durationMs ?: prior.durationMs,
                            )
                        if (isTerminal) indexNames(matchedEntryPos, false)
                    } else {
                        if (!conflicting && callId != null) byId[callId] = entries.size
                        val orphanStableIdentity = if (callId != null && !conflicting) {
                            allocateStableKey("tool-call-$callId")
                        } else {
                            allocateStableKey("tool-node-${node.stableId}")
                        }
                        entries +=
                            ExecutionTraceEntry.PairedToolStep(
                                stableKey = orphanStableIdentity,
                                toolNodeIndex = null,
                                resultNodeIndex = absoluteIdx,
                                callId = callId,
                                rawToolName = rawToolName,
                                displayToolName = displayName,
                                localizedTitle = resolveHumanToolTitle(displayName),
                                conciseParamSummary = "",
                                parsedParams = emptyList(),
                                rawToolXml = "",
                                rawResultXml = rawXml,
                                resultContent = resultContent,
                                status = stepStatus,
                                isOrphanResult = true,
                                assessment = assessment,
                                hasConflict = conflicting,
                                isSpecializedResult = specialized,
                                resultImageIds = imageIds,
                                durationMs = durationMs,
                            )
                    }
                }
            }
        }
    }

    fun summarize(entries: List<ExecutionTraceEntry>): ExecutionTraceSummary {
        var hasThinking = false
        var toolCallCount = 0
        var orphanResultCount = 0
        var runningCount = 0
        var failedCount = 0
        var checkFailures = 0
        var reviewCount = 0
        var unknownCount = 0
        var totalDurationMs = 0L
        var activeStepTitle: String? = null
        var activeMemoryTitle: Int? = null
        val distinctNames = LinkedHashSet<String>()

        for (entry in entries) {
            when (entry) {
                is ExecutionTraceEntry.ThinkingStep -> {
                    hasThinking = true
                    if (entry.isStreaming && activeStepTitle == null) {
                        activeStepTitle = "思考中"
                    }
                }
                is ExecutionTraceEntry.PairedToolStep -> {
                    if (entry.isOrphanResult) {
                        orphanResultCount++
                    } else {
                        toolCallCount++
                    }
                    distinctNames += entry.displayToolName
                    entry.durationMs?.takeIf { it > 0L }?.let { totalDurationMs += it }
                    if (entry.assessment?.failed == true) checkFailures++
                    if (entry.hasConflict || entry.assessment?.needsReview == true) reviewCount++
                    if (entry.hasConflict && entry.status == ToolStepStatus.RUNNING) continue
                    when (entry.status) {
                        ToolStepStatus.RUNNING -> {
                            runningCount++
                            activeMemoryTitle = entry.memoryTitleResource()
                            activeStepTitle =
                                if (entry.conciseParamSummary.isNotBlank()) {
                                    "${entry.localizedTitle} · ${entry.conciseParamSummary.take(28)}"
                                } else {
                                    entry.localizedTitle
                                }
                        }
                        ToolStepStatus.FAILED -> failedCount++
                        ToolStepStatus.UNKNOWN -> unknownCount++
                        ToolStepStatus.SUCCESS -> Unit
                    }
                }
            }
        }

        return ExecutionTraceSummary(
            hasThinking = hasThinking,
            toolCallCount = toolCallCount,
            orphanResultCount = orphanResultCount,
            runningCount = runningCount,
            failedCount = failedCount,
            checkFailures = checkFailures,
            reviewCount = reviewCount,
            unknownCount = unknownCount,
            activeStepTitle = activeStepTitle,
            activeMemoryTitle = activeMemoryTitle,
            distinctToolNames = distinctNames.toList(),
            totalDurationMs = totalDurationMs,
        )
    }

    internal fun isTerminalResult(openingTag: String): Boolean =
        !extractAttr(openingTag, "provider_result_terminal").equals("false", ignoreCase = true)

    internal fun resolveResultStatus(isTerminal: Boolean, rawStatus: String?): ToolStepStatus {
        if (!isTerminal) return ToolStepStatus.RUNNING
        return when (rawStatus?.trim()?.lowercase()) {
            "success", "ok", "completed" -> ToolStepStatus.SUCCESS
            "error", "failed", "failure", "denied", "rejected", "timeout", "cancelled" -> ToolStepStatus.FAILED
            null, "" -> ToolStepStatus.UNKNOWN
            else -> ToolStepStatus.UNKNOWN
        }
    }

    /**
     * Extracts the opening tag header respecting quoted attribute values so a `>` inside
     * an attribute value does not truncate attribute scanning prematurely.
     */
    internal fun extractOpeningTagHeader(xml: String): String {
        val start = xml.indexOf('<')
        if (start < 0) return ""
        var quote: Char? = null
        var i = start + 1
        while (i < xml.length) {
            val ch = xml[i]
            if (quote != null) {
                if (ch == quote) quote = null
            } else {
                when (ch) {
                    '"', '\'' -> quote = ch
                    '>' -> return xml.substring(start, i + 1)
                }
            }
            i++
        }
        return xml.substring(start)
    }

    internal fun extractAttr(openingTag: String, attrName: String): String? {
        val match = attribute.findAll(openingTag).firstOrNull {
            it.groupValues[1].equals(attrName, ignoreCase = true)
        } ?: return null
        return match.groupValues[2].ifEmpty { match.groupValues[3] }.trim().takeIf { it.isNotEmpty() }
    }

    private fun extractInnerXmlBody(xml: String, rawTag: String?): String {
        val header = extractOpeningTagHeader(xml)
        if (header.isEmpty() || header.endsWith("/>")) return ""
        val afterOpen = xml.substring(xml.indexOf(header) + header.length)
        if (rawTag.isNullOrBlank()) return afterOpen.trim()
        val closeTag = "</$rawTag>"
        val closeIdx = afterOpen.lastIndexOf(closeTag, ignoreCase = true)
        return if (closeIdx >= 0) afterOpen.substring(0, closeIdx).trim() else afterOpen.trim()
    }

    internal fun extractToolResultContent(xml: String): String {
        val start = xml.indexOf("<content>", ignoreCase = true)
        if (start >= 0) {
            val body = start + "<content>".length
            val end = xml.indexOf("</content>", body, ignoreCase = true)
            if (end >= body) return xml.substring(body, end).trim()
        }
        val rawTag = ChatMarkupRegex.extractOpeningTagName(xml)
        return extractInnerXmlBody(xml, rawTag)
    }

    private fun isXmlNodeClosed(xml: String, rawTag: String?): Boolean {
        val trimmed = xml.trim()
        if (trimmed.endsWith("/>")) return true
        if (rawTag.isNullOrBlank()) return false
        return trimmed.contains("</$rawTag>", ignoreCase = true)
    }

    private fun parseParams(paramsXml: String): List<ParsedToolParam> {
        if (paramsXml.isBlank()) return emptyList()
        return paramTagRegex.findAll(paramsXml).map { match ->
            ParsedToolParam(
                name = match.groupValues[1].trim(),
                value = match.groupValues[2].trim(),
            )
        }.toList()
    }

    private fun buildRedactedConciseSummary(
        parsedParams: List<ParsedToolParam>,
        rawParams: String,
    ): String {
        val text =
            if (parsedParams.isNotEmpty()) {
                parsedParams
                    .filter { it.value.isNotBlank() }
                    .take(2)
                    .joinToString(" · ") { param ->
                        val compactVal = ToolPreview.compact(ToolPreview.parameter(param.name, param.value.take(1024)), 48)
                        "${param.name}: $compactVal"
                    }
            } else {
                ToolPreview.compact(rawParams, 80)
            }
        return text
    }

    private fun isSpecializedRichResult(
        rawToolName: String,
        displayName: String,
        status: ToolStepStatus,
        resultContent: String,
    ): Boolean {
        if (status == ToolStepStatus.RUNNING) return false
        val lower = displayName.lowercase()
        val rawLower = rawToolName.lowercase()
        return rawToolName.trim() == OpenAIHostedWebSearchContract.TOOL_NAME ||
            rawToolName.trim() == DeepSeekWebSearchContract.TOOL_NAME ||
            GenericWebSearchEvidenceParser.isSupportedTool(rawToolName) ||
            lower.contains("weather") ||
            lower.contains("qweather") ||
            lower.contains("web_search") ||
            lower.contains("search_web") ||
            lower.contains("academic") ||
            lower.contains("arxiv") ||
            lower.contains("screen_control") ||
            lower.contains("subagent") ||
            rawLower.contains("edit_file") ||
            rawLower.contains("apply_file") ||
            rawLower.contains("write_file") ||
            resultContent.contains("<diff>")
    }

    internal fun resolveHumanToolTitle(toolName: String): String {
        val lower = toolName.trim().lowercase()
        return when {
            lower == SmokeAssessment.TOOL -> "页面模拟检查"
            lower == "brave_search:news_search" -> "Brave 新闻搜索"
            lower == "brave_search:web_search" -> "Brave 网页搜索"
            lower == "brave_search:answers" -> "Brave 问答"
            lower == "brave_search:llm_context" -> "Brave 上下文检索"
            lower == "tavily_search:search" -> "Tavily 搜索"
            lower == "tavily_search:extract" -> "Tavily 内容提取"
            lower == "serpapi_search:search" -> "SerpApi 搜索"
            lower == "duckduckgo_search:search" -> "DuckDuckGo 搜索"
            lower == "zhipu_search:search" -> "智谱搜索"
            lower == OpenAIHostedWebSearchContract.TOOL_NAME ||
                lower == DeepSeekWebSearchContract.TOOL_NAME ||
                lower.contains("web_search") ||
                lower.contains("search_web") -> "网页搜索"
            lower.contains("academic") || lower.contains("arxiv") -> "学术检索"
            lower.contains("visit_web") || lower.contains("fetch") -> "浏览网页"
            lower.contains("read_file") -> "读取文件"
            lower.contains("list_files") || lower.contains("find_files") -> "查找文件"
            lower.contains("grep") -> "检索代码"
            lower.contains("edit_file") || lower.contains("write_file") || lower.contains("replace") -> "修改文件"
            lower.contains("delete_file") -> "删除文件"
            lower.contains("weather") || lower.contains("qweather") -> "查询天气"
            lower.contains("screen_control") -> "AI 控屏"
            lower.contains("subagent") -> "子智能体"
            lower.contains("terminal") || lower.contains("shell") || lower.contains("command") -> "执行命令"
            lower.contains("plan") -> "更新计划"
            lower.contains("use_package") -> "加载工具包"
            lower.contains("music") -> "音乐工具"
            lower.contains("bilibili") -> "哔哩哔哩"
            else -> toolName.ifBlank { "工具调用" }
        }
    }
}

internal fun ExecutionTraceEntry.PairedToolStep.memoryTitleResource(): Int? =
    MemoryToolPresentation.title(displayToolName) { key -> parsedParams.firstOrNull { it.name == key }?.value }
