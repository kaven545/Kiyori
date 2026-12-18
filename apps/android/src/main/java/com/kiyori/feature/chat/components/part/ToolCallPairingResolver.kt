package com.kiyori.feature.chat.components.part

import com.kiyori.platform.util.ChatMarkupRegex
import com.kiyori.platform.util.markdown.MarkdownNodeStable
import com.kiyori.platform.util.markdown.MarkdownProcessorType
import com.kiyori.runtime.api.chat.llmprovider.DeepSeekWebSearchContract
import com.kiyori.runtime.api.chat.llmprovider.MediaLinkParser
import com.kiyori.runtime.api.chat.llmprovider.OpenAIHostedWebSearchContract
import com.kiyori.runtime.extensions.plugins.visualanswer.VisualAnswerTextExtractor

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

    private val paramTagRegex =
        Regex("""<param\s+name\s*=\s*"([^"]+)">([\s\S]*?)</param>""", RegexOption.IGNORE_CASE)

    fun pairExecutionTrace(
        slice: List<MarkdownNodeStable>,
        startOffset: Int,
        isStreamingNode: (absoluteIndex: Int) -> Boolean,
    ): List<ExecutionTraceEntry> {
        val entries = mutableListOf<ExecutionTraceEntry>()
        val openToolEntryIndices = mutableListOf<Int>()

        slice.forEachIndexed { localIdx, node ->
            if (node.type != MarkdownProcessorType.XML_BLOCK) return@forEachIndexed
            val absoluteIdx = startOffset + localIdx
            val rawXml = node.content
            val rawTag = ChatMarkupRegex.extractOpeningTagName(rawXml)
            val tag = ChatMarkupRegex.normalizeToolLikeTagName(rawTag)

            when (tag) {
                "think", "thinking" -> {
                    entries +=
                        ExecutionTraceEntry.ThinkingStep(
                            stableKey = "think-${node.stableId}-$localIdx",
                            nodeIndex = absoluteIdx,
                            rawXml = rawXml,
                            isStreaming = isStreamingNode(absoluteIdx) || !isXmlNodeClosed(rawXml, rawTag),
                        )
                }

                "tool" -> {
                    val openingTag = extractOpeningTagHeader(rawXml)
                    val rawToolName = extractAttr(openingTag, "name").orEmpty().ifBlank { "tool" }
                    val callId = extractAttr(openingTag, "provider_call_id")
                    val innerBody = extractInnerXmlBody(rawXml, rawTag)
                    val (displayName, normalizedParams) = normalizeToolDisplayForStrictProxy(rawToolName, innerBody)
                    val parsedParams = parseParams(normalizedParams)
                    val conciseSummary = buildRedactedConciseSummary(parsedParams, normalizedParams)

                    val step =
                        ExecutionTraceEntry.PairedToolStep(
                            stableKey = "tool-${callId ?: node.stableId}-$localIdx",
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
                    openToolEntryIndices += entries.size
                    entries += step
                }

                "tool_result" -> {
                    val openingTag = extractOpeningTagHeader(rawXml)
                    val rawToolName = extractAttr(openingTag, "name").orEmpty().ifBlank { "tool" }
                    val callId = extractAttr(openingTag, "provider_call_id")
                    val isTerminal = ChatMarkupRegex.isProviderTerminalToolResult(rawXml)
                    val rawStatus = extractAttr(openingTag, "status")?.trim()?.lowercase()
                    val resultContent = extractToolResultContent(rawXml)
                    val stepStatus = resolveResultStatus(isTerminal = isTerminal, rawStatus = rawStatus)
                    val (displayName, _) = normalizeToolDisplayForStrictProxy(rawToolName, "")
                    val imageIds = MediaLinkParser.extractImageLinkIds(resultContent)
                    val specialized = isSpecializedRichResult(rawToolName, displayName, stepStatus, resultContent)

                    // Match by exact provider_call_id first, then fallback to first open tool with same name.
                    val matchedEntryPos =
                        findMatchingOpenToolIndex(
                            entries = entries,
                            openIndices = openToolEntryIndices,
                            callId = callId,
                            rawToolName = rawToolName,
                            displayName = displayName,
                        )

                    if (matchedEntryPos != null) {
                        val existing = entries[matchedEntryPos] as ExecutionTraceEntry.PairedToolStep
                        entries[matchedEntryPos] =
                            existing.copy(
                                resultNodeIndex = absoluteIdx,
                                rawResultXml = rawXml,
                                resultContent = resultContent,
                                status = stepStatus,
                                isSpecializedResult = specialized,
                                resultImageIds = imageIds,
                            )
                        // Non-terminal progress keeps the slot open so the final terminal result updates the same step.
                        if (isTerminal) {
                            openToolEntryIndices.remove(matchedEntryPos)
                        }
                    } else {
                        entries +=
                            ExecutionTraceEntry.PairedToolStep(
                                stableKey = "orphan-result-${callId ?: node.stableId}-$localIdx",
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
                                isSpecializedResult = specialized,
                                resultImageIds = imageIds,
                            )
                    }
                }
            }
        }

        return entries
    }

    fun summarize(entries: List<ExecutionTraceEntry>): ExecutionTraceSummary {
        var hasThinking = false
        var toolCallCount = 0
        var orphanResultCount = 0
        var runningCount = 0
        var failedCount = 0
        var unknownCount = 0
        var activeStepTitle: String? = null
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
                    when (entry.status) {
                        ToolStepStatus.RUNNING -> {
                            runningCount++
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
            unknownCount = unknownCount,
            activeStepTitle = activeStepTitle,
            distinctToolNames = distinctNames.toList(),
        )
    }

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
        val pattern = Regex("""(?:^|\s)${Regex.escape(attrName)}\s*=\s*(?:"([^"]*)"|'([^']*)')""", RegexOption.IGNORE_CASE)
        val match = pattern.find(openingTag) ?: return null
        return match.groupValues[1].ifEmpty { match.groupValues[2] }.trim().takeIf { it.isNotEmpty() }
    }

    private fun findMatchingOpenToolIndex(
        entries: List<ExecutionTraceEntry>,
        openIndices: List<Int>,
        callId: String?,
        rawToolName: String,
        displayName: String,
    ): Int? {
        if (!callId.isNullOrBlank()) {
            openIndices.firstOrNull { idx ->
                (entries[idx] as? ExecutionTraceEntry.PairedToolStep)?.callId == callId
            }?.let { return it }
            // Also allow non-terminal progress followed by terminal result for same callId
            entries.indexOfLast { entry ->
                entry is ExecutionTraceEntry.PairedToolStep && entry.callId == callId
            }.takeIf { it >= 0 }?.let { return it }
        }
        return openIndices.firstOrNull { idx ->
            val step = entries[idx] as? ExecutionTraceEntry.PairedToolStep ?: return@firstOrNull false
            step.rawToolName.equals(rawToolName, ignoreCase = true) ||
                step.displayToolName.equals(displayName, ignoreCase = true)
        }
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

    private fun extractToolResultContent(xml: String): String {
        val contentMatch = ChatMarkupRegex.contentTag.find(xml)
        if (contentMatch != null) {
            return contentMatch.groupValues[1].trim()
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
                        val compactVal = param.value.replace(Regex("\\s+"), " ").trim().take(48)
                        "${param.name}: $compactVal"
                    }
            } else {
                rawParams.replace(Regex("\\s+"), " ").trim().take(80)
            }
        return VisualAnswerTextExtractor.redactSensitiveText(text)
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
            lower.contains("memory") -> "检索记忆"
            lower.contains("plan") -> "更新计划"
            lower.contains("use_package") -> "加载工具包"
            lower.contains("music") -> "音乐工具"
            lower.contains("bilibili") -> "哔哩哔哩"
            else -> toolName.ifBlank { "工具调用" }
        }
    }
}
