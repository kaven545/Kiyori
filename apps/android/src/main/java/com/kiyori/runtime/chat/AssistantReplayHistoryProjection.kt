package com.kiyori.runtime.chat

import com.ai.assistance.operit.core.chat.hooks.PromptTurn
import com.ai.assistance.operit.core.chat.hooks.PromptTurnKind
import com.ai.assistance.operit.data.model.ChatMessage
import com.kiyori.platform.util.ChatMarkupRegex
import com.kiyori.runtime.api.chat.llmprovider.MediaLinkParser

enum class AssistantReplayHistoryProjectionReason {
    INCOMPLETE_TOOL_MARKUP,
    TOOL_CALL_WITHOUT_NAME,
    TOOL_RESULT_WITHOUT_NAME,
    TOOL_RESULT_WITHOUT_CALL,
    TOOL_CALL_BEFORE_RESULTS_COMPLETE,
    TOOL_TRANSACTION_TEXT_BOUNDARY,
    TOOL_RESULT_NAME_MISMATCH,
    TOOL_RESULT_CALL_ID_MISMATCH,
    MISSING_TOOL_RESULT,
}

/** Provider replay classification for a durable assistant projection. */
enum class AssistantReplayEligibility {
    NONE,
    LOCAL_ONLY_REASONING,
    REPLAYABLE,
}

data class AssistantReplayHistoryProjection(
    val content: String,
    val originalLength: Int,
    val truncationIndex: Int? = null,
    val reason: AssistantReplayHistoryProjectionReason? = null,
    val pendingToolCallCount: Int = 0,
    val pendingToolCalls: List<AssistantReplayPendingToolCall> = emptyList(),
    val reorderedTransactionCount: Int = 0,
    val crossMessageClosureEligible: Boolean = false,
    val hasReplacements: Boolean = false,
) {
    val changed: Boolean
        get() = hasReplacements || content.length != originalLength || reorderedTransactionCount > 0

    val truncated: Boolean
        get() = truncationIndex != null

    val removedCharacterCount: Int
        get() = (originalLength - content.length).coerceAtLeast(0)
}

class AssistantReplayHistoryProtocolException(
    val projection: AssistantReplayHistoryProjection,
    boundary: String,
) : IllegalStateException(
    "Assistant replay history is not closed at $boundary: " +
        "reason=${projection.reason}, pending=${projection.pendingToolCallCount}, " +
        "truncationIndex=${projection.truncationIndex}"
)

data class AssistantReplayPendingToolCall(
    val name: String,
    val providerCallId: String?,
    val acceptedResultNames: Set<String> = setOf(name),
)

data class AssistantReplayHistoryRepair(
    val message: ChatMessage,
    val projection: AssistantReplayHistoryProjection,
)

data class AssistantReplayHistoryRepairReport(
    val inspectedMessageCount: Int,
    val candidateCount: Int,
    val repairedMessageCount: Int,
    val removedCharacterCount: Int,
    val reorderedTransactionCount: Int,
)

/**
 * Builds the only model-replay-safe projection of a streamed assistant message.
 *
 * The live stream and audit log retain the original bytes. Durable chat history may expose only
 * complete call/result transactions because every provider adapter treats a user boundary with
 * open calls as a protocol violation. The projector never invents results or retries tools.
 */
object AssistantReplayHistoryProjector {
    /** 只为本轮尚未执行的完整调用组生成作废记录，不生成任何工具结果。 */
    fun invalidatedToolRoundMarker(content: String): String {
        val projection = project(content)
        require(projection.reason == AssistantReplayHistoryProjectionReason.MISSING_TOOL_RESULT)
        val start = requireNotNull(projection.truncationIndex)
        val calls = content.substring(start).trimEnd()
        // 参数内可以包含结果标签的源码。只有顶层结果才能证明本批已经开始执行。
        require(ChatMarkupRegex.toolOrToolResultBlock.findAll(ChatMarkupRegex.toolProtocolView(calls)).none {
            ChatMarkupRegex.isToolResultTagName(it.groupValues[1])
        })
        return "<meta name=\"kiyori_invalidated_tool_round\" sha256=\"${toolRoundHash(calls)}\"></meta>"
    }

    private fun toolRoundHash(content: String): String =
        java.security.MessageDigest.getInstance("SHA-256")
            .digest(content.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    /**
     * Classifies a projected assistant without inventing content. Thinking-only output is retained
     * as local evidence but must never become the next provider assistant turn.
     */
    fun eligibility(content: String): AssistantReplayEligibility =
        projectedEligibility(project(content), content)

    /** Use an already validated transaction projection instead of parsing it a second time. */
    internal fun projectedEligibility(
        projection: AssistantReplayHistoryProjection,
        original: String = projection.content,
    ): AssistantReplayEligibility {
        val contentWithoutThinking =
            ChatMarkupRegex.toolProtocolView(projection.content)
                .replace(ChatMarkupRegex.metaTag, " ")
                .replace(ChatMarkupRegex.statusTag, " ")
                .replace(ChatMarkupRegex.statusSelfClosingTag, " ")
                .trim()
        if (contentWithoutThinking.isNotBlank()) {
            return AssistantReplayEligibility.REPLAYABLE
        }
        if (original.contains("<think", ignoreCase = true) && projection.content.isNotBlank()) {
            return AssistantReplayEligibility.LOCAL_ONLY_REASONING
        }
        return AssistantReplayEligibility.NONE
    }

    fun isReplayable(content: String): Boolean =
        eligibility(content) == AssistantReplayEligibility.REPLAYABLE

    fun isDurable(content: String): Boolean = eligibility(content) != AssistantReplayEligibility.NONE

    fun replaySafeHistory(
        history: List<PromptTurn>,
        allowTypedToolHistory: Boolean,
    ): List<PromptTurn> =
        history.mapNotNull { turn ->
            if (turn.kind != PromptTurnKind.ASSISTANT) {
                turn
            } else {
                val visible = ChatMarkupRegex.toolProtocolView(turn.content)
                val contentWithoutCompleteCalls =
                    ChatMarkupRegex.toolCallPattern.replace(visible, "")
                val hasCompleteTypedToolCall =
                    (allowTypedToolHistory || turn.metadata[com.ai.assistance.operit.core.chat.hooks.XML_TOOL_HISTORY_METADATA] == true) &&
                        contentWithoutCompleteCalls != visible &&
                        !ChatMarkupRegex.containsToolTag(contentWithoutCompleteCalls)
                if (hasCompleteTypedToolCall) {
                    return@mapNotNull turn
                }
                val projection = project(turn.content)
                projection.content.takeIf { projectedEligibility(projection) == AssistantReplayEligibility.REPLAYABLE }
                    ?.let { safeContent -> turn.copy(content = safeContent) }
            }
        }

    fun project(content: String): AssistantReplayHistoryProjection {
        val visible = ChatMarkupRegex.toolProtocolView(content)
        val transactionCalls = mutableListOf<TransactionCall>()
        val resultRanges = mutableListOf<IntRange>()
        val replacements = mutableListOf<ContentReplacement>()
        val transactionMediaSuffixes = mutableListOf<String>()
        var transactionStart: Int? = null
        var resultsStarted = false
        var transactionResultsInProviderOrder = true
        var reorderedTransactionCount = 0
        var cursor = 0

        // A matcher per tag can repeatedly hand the whole message to Android ICU. Keep one
        // matcher per scan, and materialize the actual block only once (results can be huge).
        val markers = TOOL_LIKE_TAG_MARKER.toPattern().matcher(visible)
        val blocks = ChatMarkupRegex.toolOrToolResultBlock.toPattern().matcher(visible)
        while (cursor < content.length && markers.find(cursor)) {
            val markerStart = markers.start()
            val invalidation = if (content.startsWith("<meta", markerStart)) {
                INVALIDATED_TOOL_ROUND.matchAt(content, markerStart)
            } else null
            if (invalidation != null) {
                val start = transactionStart
                // 普通警告不能闭合调用。只移除哈希精确匹配且尚无任何结果的整个调用组；
                // 已执行、部分完成和内容被改写的组仍由下方严格协议拒绝。
                if (start != null && !resultsStarted && transactionCalls.isNotEmpty() &&
                    content.substring(cursor, markerStart).isBlank() &&
                    toolRoundHash(content.substring(start, markerStart).trimEnd()) == invalidation.groupValues[1]
                ) {
                    replacements.add(ContentReplacement(start..invalidation.range.last, ""))
                    transactionCalls.clear()
                    transactionStart = null
                    cursor = invalidation.range.last + 1
                    continue
                }
                // 孤立标记是无效元数据，不允许它影响后面的工具匹配。
                if (start == null) {
                    cursor = invalidation.range.last + 1
                    continue
                }
            }
            if (
                transactionCalls.isNotEmpty() &&
                    visible.substring(cursor, markerStart).isNotBlank()
            ) {
                val betweenResults = content.substring(cursor, markerStart)
                // 文件与预览工具将媒体链接放在结果信封外。只接纳紧随真实结果的纯媒体附件；
                // 等全部调用闭合后再移到事务末尾，避免附件被误判为 assistant 文本边界。
                if (
                    resultsStarted && MediaLinkParser.extractAttachmentTags(betweenResults).isNotEmpty() &&
                        MediaLinkParser.removeAttachmentLinks(betweenResults).isBlank()
                ) {
                    transactionMediaSuffixes.add(betweenResults)
                    replacements.add(
                        ContentReplacement(cursor until markerStart, "")
                    )
                } else {
                    return truncate(
                        content = content,
                        index = requireNotNull(transactionStart),
                        reason =
                            AssistantReplayHistoryProjectionReason.TOOL_TRANSACTION_TEXT_BOUNDARY,
                        transactionCalls = transactionCalls,
                        replacements = replacements,
                        reorderedTransactionCount = reorderedTransactionCount,
                    )
                }
            }
            if (!blocks.region(markerStart, visible.length).lookingAt()) {
                return truncate(
                    content = content,
                    index = transactionStart ?: markerStart,
                    reason = AssistantReplayHistoryProjectionReason.INCOMPLETE_TOOL_MARKUP,
                    transactionCalls = transactionCalls,
                    replacements = replacements,
                    reorderedTransactionCount = reorderedTransactionCount,
                )
            }

            val blockRange = markerStart until blocks.end()
            val blockText = blocks.group()
            val tagName = ChatMarkupRegex.extractOpeningTagName(blockText)
            when (ChatMarkupRegex.normalizeToolLikeTagName(tagName)) {
                "tool" -> {
                    if (resultsStarted) {
                        return truncate(
                            content = content,
                            index = requireNotNull(transactionStart),
                            reason =
                                AssistantReplayHistoryProjectionReason
                                    .TOOL_CALL_BEFORE_RESULTS_COMPLETE,
                            transactionCalls = transactionCalls,
                            replacements = replacements,
                            reorderedTransactionCount = reorderedTransactionCount,
                        )
                    }
                    val toolName = extractToolName(blockText)
                        ?: return truncate(
                            content = content,
                            index = transactionStart ?: blockRange.first,
                            reason =
                                AssistantReplayHistoryProjectionReason.TOOL_CALL_WITHOUT_NAME,
                            transactionCalls = transactionCalls,
                            replacements = replacements,
                            reorderedTransactionCount = reorderedTransactionCount,
                        )
                    if (transactionStart == null) {
                        transactionStart = blockRange.first
                    }
                    val provider = ChatMarkupRegex.callProvider(blockText)
                    val protocolName = ChatMarkupRegex.protocolToolName(toolName, provider)
                    transactionCalls.add(
                        TransactionCall(
                            directPackageName = toolName.takeIf { it != protocolName },
                            requireAliasId = provider.equals("DEEPSEEK", ignoreCase = true),
                            descriptor =
                                AssistantReplayPendingToolCall(
                                    name = protocolName,
                                    providerCallId = extractProviderCallId(blockText),
                                    acceptedResultNames = acceptedResultNames(toolName, blockText) + protocolName,
                                ),
                        )
                    )
                }

                "tool_result" -> {
                    val start = transactionStart ?: blockRange.first
                    if (transactionCalls.none { it.result == null }) {
                        return truncate(
                            content = content,
                            index = start,
                            reason =
                                AssistantReplayHistoryProjectionReason.TOOL_RESULT_WITHOUT_CALL,
                            transactionCalls = transactionCalls,
                            replacements = replacements,
                            reorderedTransactionCount = reorderedTransactionCount,
                        )
                    }
                    val resultCallId = extractProviderCallId(blockText)
                    val explicitProviderToolName = extractProviderToolName(blockText)
                    val displayName = extractToolName(blockText)
                    // 旧宿主将直接包调用的目标同时写入两个名称。只修订同批唯一 ID 且目标
                    // 完全一致的直接调用，不能覆盖显式 package_proxy 的冲突身份。
                    val legacyDirectCall =
                        if (resultCallId != null && explicitProviderToolName != null &&
                            displayName == explicitProviderToolName && ':' in explicitProviderToolName
                        ) {
                            transactionCalls.singleOrNull { it.descriptor.providerCallId == resultCallId }
                                ?.takeIf { it.result == null && it.directPackageName == displayName }
                        } else null
                    val resultName = legacyDirectCall?.descriptor?.name ?: explicitProviderToolName ?: displayName
                        ?: return truncate(
                            content = content,
                            index = start,
                            reason =
                                AssistantReplayHistoryProjectionReason.TOOL_RESULT_WITHOUT_NAME,
                            transactionCalls = transactionCalls,
                            replacements = replacements,
                            reorderedTransactionCount = reorderedTransactionCount,
                        )
                    val matchIndex =
                        findMatchingCallIndex(
                            calls = transactionCalls,
                            resultName = resultName,
                            resultCallId = resultCallId,
                            allowDisplayAlias = explicitProviderToolName == null,
                        )
                    if (matchIndex == CALL_ID_MISMATCH) {
                        return truncate(
                            content = content,
                            index = start,
                            reason =
                                AssistantReplayHistoryProjectionReason
                                    .TOOL_RESULT_CALL_ID_MISMATCH,
                            transactionCalls = transactionCalls,
                            replacements = replacements,
                            reorderedTransactionCount = reorderedTransactionCount,
                        )
                    }
                    if (matchIndex == NO_MATCH) {
                        return truncate(
                            content = content,
                            index = start,
                            reason =
                                AssistantReplayHistoryProjectionReason
                                    .TOOL_RESULT_NAME_MISMATCH,
                            transactionCalls = transactionCalls,
                            replacements = replacements,
                            reorderedTransactionCount = reorderedTransactionCount,
                        )
                    }
                    if (!ChatMarkupRegex.isProviderTerminalToolResult(blockText)) {
                        replacements.add(ContentReplacement(range = blockRange, value = ""))
                        resultsStarted = true
                        cursor = blockRange.last + 1
                        continue
                    }
                    resultsStarted = true
                    val nextProviderResultIndex =
                        transactionCalls.indexOfFirst { it.result == null }
                    if (matchIndex != nextProviderResultIndex) {
                        transactionResultsInProviderOrder = false
                    }
                    val matchedCall = transactionCalls[matchIndex].descriptor
                    val canonicalResult =
                        if (legacyDirectCall != null) {
                            val attribute = PROVIDER_TOOL_NAME_ATTRIBUTE.find(blockText.substringBefore('>'))
                            val value = requireNotNull(attribute?.groups?.get(1))
                            blockText.replaceRange(value.range, matchedCall.name)
                        } else if (explicitProviderToolName == null && resultName != matchedCall.name) {
                            addProviderToolNameAttribute(blockText, matchedCall.name)
                        } else {
                            blockText
                        }
                    transactionCalls[matchIndex].result =
                        MatchedToolResult(range = blockRange, value = canonicalResult)
                    resultRanges.add(blockRange)
                    if (transactionCalls.all { it.result != null }) {
                        val movedMedia = transactionMediaSuffixes.isNotEmpty()
                        if (transactionMediaSuffixes.isNotEmpty()) {
                            replacements.add(
                                ContentReplacement(
                                    (blockRange.last + 1)..blockRange.last,
                                    transactionMediaSuffixes.joinToString(""),
                                )
                            )
                            reorderedTransactionCount += 1
                            transactionMediaSuffixes.clear()
                        }
                        val resultsInCallOrder =
                            transactionCalls.map { requireNotNull(it.result).value }
                        val resultRangesInCallOrder =
                            transactionCalls.map { requireNotNull(it.result).range }
                        if (resultRangesInCallOrder != resultRanges) {
                            resultRanges.zip(resultsInCallOrder).forEach { (range, value) ->
                                replacements.add(ContentReplacement(range = range, value = value))
                            }
                            if (!movedMedia) reorderedTransactionCount += 1
                        } else {
                            transactionCalls.forEach { call ->
                                val result = requireNotNull(call.result)
                                if (result.value.length != result.range.last + 1 - result.range.first ||
                                !content.regionMatches(result.range.first, result.value, 0, result.value.length)
                            ) {
                                    replacements.add(
                                        ContentReplacement(
                                            range = result.range,
                                            value = result.value,
                                        )
                                    )
                                }
                            }
                        }
                        transactionCalls.clear()
                        resultRanges.clear()
                        transactionStart = null
                        resultsStarted = false
                        transactionResultsInProviderOrder = true
                    }
                }

                else -> {
                    return truncate(
                        content = content,
                        index = transactionStart ?: markerStart,
                        reason = AssistantReplayHistoryProjectionReason.INCOMPLETE_TOOL_MARKUP,
                        transactionCalls = transactionCalls,
                        replacements = replacements,
                        reorderedTransactionCount = reorderedTransactionCount,
                    )
                }
            }
            cursor = blockRange.last + 1
        }

        if (
            transactionCalls.any { it.result == null } &&
                visible.substring(cursor).isNotBlank()
        ) {
            return truncate(
                content = content,
                index = requireNotNull(transactionStart),
                reason = AssistantReplayHistoryProjectionReason.TOOL_TRANSACTION_TEXT_BOUNDARY,
                transactionCalls = transactionCalls,
                replacements = replacements,
                reorderedTransactionCount = reorderedTransactionCount,
                transactionResultsInProviderOrder = transactionResultsInProviderOrder,
            )
        }
        if (transactionCalls.any { it.result == null }) {
            return truncate(
                content = content,
                index = requireNotNull(transactionStart),
                reason = AssistantReplayHistoryProjectionReason.MISSING_TOOL_RESULT,
                transactionCalls = transactionCalls,
                replacements = replacements,
                reorderedTransactionCount = reorderedTransactionCount,
                transactionResultsInProviderOrder = transactionResultsInProviderOrder,
            )
        }
        return AssistantReplayHistoryProjection(
            content = applyReplacements(content, content.length, replacements),
            hasReplacements = replacements.isNotEmpty(),
            originalLength = content.length,
            reorderedTransactionCount = reorderedTransactionCount,
        )
    }

    fun requireClosed(content: String, boundary: String): String {
        val projection = project(content)
        if (projection.truncated) {
            throw AssistantReplayHistoryProtocolException(projection, boundary)
        }
        return projection.content
    }

    private fun findMatchingCallIndex(
        calls: List<TransactionCall>,
        resultName: String,
        resultCallId: String?,
        allowDisplayAlias: Boolean,
    ): Int {
        val unresolvedCalls = calls.withIndex().filter { it.value.result == null }
        fun acceptsResultName(call: TransactionCall): Boolean {
            val descriptor = call.descriptor
            if (resultName == descriptor.name) return true
            if (!allowDisplayAlias || resultName !in descriptor.acceptedResultNames) return false
            // 与请求编译保持一致。即使同名目标只剩一个，也不能用位置猜测 DeepSeek 代理身份。
            return !call.requireAliasId || (resultCallId != null && descriptor.providerCallId == resultCallId &&
                calls.count { it.descriptor.providerCallId == resultCallId } == 1)
        }
        if (resultCallId != null) {
            val unresolvedCallsWithIds =
                unresolvedCalls.filter { it.value.descriptor.providerCallId != null }
            if (unresolvedCallsWithIds.isNotEmpty()) {
                val identityMatch =
                    unresolvedCallsWithIds.firstOrNull {
                        it.value.descriptor.providerCallId == resultCallId
                    } ?: return CALL_ID_MISMATCH
                return if (acceptsResultName(identityMatch.value)) {
                    identityMatch.index
                } else {
                    NO_MATCH
                }
            }
        }
        return unresolvedCalls
            .firstOrNull { acceptsResultName(it.value) }
            ?.index
            ?: NO_MATCH
    }

    private fun acceptedResultNames(toolName: String, block: String): Set<String> {
        if (toolName != "package_proxy" && toolName != "proxy") {
            return setOf(toolName)
        }
        val proxiedName =
            TOOL_NAME_PARAM
                .find(block)
                ?.groupValues
                ?.getOrNull(1)
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
        return if (proxiedName == null) setOf(toolName) else setOf(toolName, proxiedName)
    }

    private fun extractToolName(block: String): String? =
        NAME_ATTRIBUTE
            .find(block.substringBefore('>'))
            ?.groupValues
            ?.getOrNull(1)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

    private fun extractProviderCallId(block: String): String? =
        PROVIDER_CALL_ID_ATTRIBUTE
            .find(block.substringBefore('>'))
            ?.groupValues
            ?.getOrNull(1)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

    private fun extractProviderToolName(block: String): String? =
        PROVIDER_TOOL_NAME_ATTRIBUTE
            .find(block.substringBefore('>'))
            ?.groupValues
            ?.getOrNull(1)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

    private fun truncate(
        content: String,
        index: Int,
        reason: AssistantReplayHistoryProjectionReason,
        transactionCalls: List<TransactionCall>,
        replacements: List<ContentReplacement>,
        reorderedTransactionCount: Int,
        transactionResultsInProviderOrder: Boolean = true,
    ): AssistantReplayHistoryProjection =
        AssistantReplayHistoryProjection(
            content = applyReplacements(content, index, replacements),
            originalLength = content.length,
            truncationIndex = index,
            reason = reason,
            pendingToolCallCount = transactionCalls.count { it.result == null },
            pendingToolCalls =
                transactionCalls.mapNotNull { call ->
                    call.descriptor.takeIf { call.result == null }
                },
            reorderedTransactionCount = reorderedTransactionCount,
            crossMessageClosureEligible =
                reason == AssistantReplayHistoryProjectionReason.MISSING_TOOL_RESULT &&
                    replacements.isEmpty() &&
                    transactionResultsInProviderOrder,
        )

    private fun addProviderToolNameAttribute(block: String, providerToolName: String): String {
        val openingTagEnd = block.indexOf('>')
        check(openingTagEnd >= 0) { "Complete tool result has no opening-tag boundary" }
        val attribute =
            " provider_tool_name=\"${escapeXmlAttribute(providerToolName)}\""
        return block.substring(0, openingTagEnd) + attribute + block.substring(openingTagEnd)
    }

    private fun escapeXmlAttribute(value: String): String =
        value
            .replace("&", "&amp;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")

    private fun applyReplacements(
        content: String,
        endExclusive: Int,
        replacements: List<ContentReplacement>,
    ): String {
        if (replacements.isEmpty()) return content.substring(0, endExclusive)
        // Edits are disjoint source ranges. Copy unchanged spans forward once instead of moving
        // the entire suffix for every removed progress report or reordered parallel result.
        val projected = StringBuilder(endExclusive)
        var cursor = 0
        val edits = replacements.sortedWith(compareBy({ it.range.first }, { it.range.last }))
        for (edit in edits) {
            if (edit.range.last >= endExclusive) continue
            check(edit.range.first >= cursor) { "Overlapping assistant replay edits" }
            projected.append(content, cursor, edit.range.first)
            projected.append(edit.value)
            cursor = edit.range.last + 1
        }
        return projected.append(content, cursor, endExclusive).toString()
    }

    private data class TransactionCall(
        val descriptor: AssistantReplayPendingToolCall,
        val directPackageName: String? = null,
        val requireAliasId: Boolean = false,
        var result: MatchedToolResult? = null,
    )

    private data class MatchedToolResult(
        val range: IntRange,
        val value: String,
    )

    private data class ContentReplacement(
        val range: IntRange,
        val value: String,
    )

    private val TOOL_LIKE_TAG_MARKER =
        Regex(
            "<meta name=\"kiyori_invalidated_tool_round\" sha256=\"[a-f0-9]{64}\"></meta>|</?(?:${ChatMarkupRegex.TOOL_RESULT_TAG_NAME_REGEX_SOURCE}|" +
                "${ChatMarkupRegex.TOOL_TAG_NAME_REGEX_SOURCE})\\b",
            RegexOption.IGNORE_CASE,
        )
    private val INVALIDATED_TOOL_ROUND =
        Regex("""<meta name="kiyori_invalidated_tool_round" sha256="([a-f0-9]{64})"></meta>""")
    private val PROVIDER_CALL_ID_ATTRIBUTE =
        Regex("""\bprovider_call_id\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val PROVIDER_TOOL_NAME_ATTRIBUTE =
        Regex("""\bprovider_tool_name\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val NAME_ATTRIBUTE =
        Regex("""(?:^|\s)name\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val TOOL_NAME_PARAM =
        Regex(
            """<param\s+name\s*=\s*["']tool_name["']\s*>([\s\S]*?)</param>""",
            RegexOption.IGNORE_CASE,
        )
    private const val NO_MATCH = -1
    private const val CALL_ID_MISMATCH = -2
}

object AssistantReplayHistoryRepairPolicy {
    fun excludedMessages(
        messages: List<ChatMessage>,
    ): List<ChatMessage> =
        messages.filter { message ->
            message.sender == "ai" &&
                message.variantCount == 1 &&
                message.selectedVariantIndex == 0 &&
                AssistantReplayHistoryProjector.eligibility(message.content) ==
                    AssistantReplayEligibility.NONE
        }

    fun plan(
        messages: List<ChatMessage>,
    ): List<AssistantReplayHistoryRepair> {
        val preservedCrossMessageIndices = mutableSetOf<Int>()
        return messages.mapIndexedNotNull { messageIndex, message ->
            if (message.sender != "ai" || messageIndex in preservedCrossMessageIndices) {
                return@mapIndexedNotNull null
            }
            val projection = AssistantReplayHistoryProjector.project(message.content)
            if (!projection.changed) {
                return@mapIndexedNotNull null
            }
            if (!projection.truncated) {
                return@mapIndexedNotNull AssistantReplayHistoryRepair(
                    message = message,
                    projection = projection,
                )
            }
            val followingClosure =
                findFollowingMessageClosure(messages, messageIndex, projection)
            if (followingClosure != null) {
                preservedCrossMessageIndices.add(messageIndex)
                preservedCrossMessageIndices.addAll(followingClosure)
                return@mapIndexedNotNull null
            }
            AssistantReplayHistoryRepair(message = message, projection = projection)
        }
    }

    /**
     * Recognizes legacy history where calls and their results were persisted in adjacent AI
     * messages. Only AI messages are eligible because the request compiler treats tool-like markup
     * in user or summary messages as ordinary text. Consumed result messages must also be preserved;
     * projecting them independently would misclassify their results as orphaned.
     */
    private fun findFollowingMessageClosure(
        messages: List<ChatMessage>,
        messageIndex: Int,
        projection: AssistantReplayHistoryProjection,
    ): Set<Int>? {
        if (
            projection.reason != AssistantReplayHistoryProjectionReason.MISSING_TOOL_RESULT ||
                projection.pendingToolCalls.isEmpty() ||
                !projection.crossMessageClosureEligible
        ) {
            return null
        }
        val pendingCalls = projection.pendingToolCalls.toMutableList()
        val consumedMessageIndices = linkedSetOf<Int>()
        for (followingIndex in (messageIndex + 1)..messages.lastIndex) {
            val message = messages[followingIndex]
            if (message.sender != "ai") {
                return null
            }
            val visible = ChatMarkupRegex.toolProtocolView(message.content)
            val blocks = ChatMarkupRegex.toolOrToolResultBlock.findAll(visible).toList()
            if (blocks.isEmpty()) {
                return null
            }
            consumedMessageIndices.add(followingIndex)
            var cursor = 0
            for (block in blocks) {
                if (
                    pendingCalls.isNotEmpty() &&
                        message.content.substring(cursor, block.range.first).isNotBlank()
                ) {
                    return null
                }
                when (
                    ChatMarkupRegex.normalizeToolLikeTagName(
                        ChatMarkupRegex.extractOpeningTagName(block.value)
                    )
                ) {
                    "tool" -> return null
                    "tool_result" -> {
                        if (!ChatMarkupRegex.isProviderTerminalToolResult(block.value)) {
                            return null
                        }
                        val resultName =
                            ChatMarkupRegex.extractToolResultProtocolName(block.value)
                            ?: return null
                        val resultCallId =
                            extractAttribute(block.value, PROVIDER_CALL_ID_ATTRIBUTE)
                        val matchIndex =
                            findPendingCallIndex(
                                pendingCalls = pendingCalls,
                                resultName = resultName,
                                resultCallId = resultCallId,
                                // Cross-message preservation cannot rewrite the result message.
                                // A legacy display alias therefore is not yet replay-safe here.
                                allowDisplayAlias = false,
                            )
                        // Cross-message history is preserved only when it already satisfies the
                        // FIFO result order consumed by Chat Completions-style providers.
                        if (matchIndex != 0) return null
                        pendingCalls.removeAt(0)
                        if (pendingCalls.isEmpty()) {
                            val remainingContent =
                                visible.substring(block.range.last + 1)
                            if (ChatMarkupRegex.containsAnyToolLikeTag(remainingContent)) {
                                return null
                            }
                            return consumedMessageIndices
                        }
                    }
                    else -> return null
                }
                cursor = block.range.last + 1
            }
            val unmatchedContent =
                ChatMarkupRegex.toolOrToolResultBlock.replace(visible, " ")
            if (ChatMarkupRegex.containsAnyToolLikeTag(unmatchedContent)) {
                return null
            }
            if (pendingCalls.isNotEmpty() && message.content.substring(cursor).isNotBlank()) {
                return null
            }
        }
        return null
    }

    private fun findPendingCallIndex(
        pendingCalls: List<AssistantReplayPendingToolCall>,
        resultName: String,
        resultCallId: String?,
        allowDisplayAlias: Boolean,
    ): Int {
        fun acceptsResultName(call: AssistantReplayPendingToolCall): Boolean =
            if (allowDisplayAlias) {
                resultName in call.acceptedResultNames
            } else {
                resultName == call.name
            }
        if (resultCallId != null && pendingCalls.any { it.providerCallId != null }) {
            val identityIndex = pendingCalls.indexOfFirst { it.providerCallId == resultCallId }
            if (identityIndex < 0) return -1
            return identityIndex.takeIf {
                acceptsResultName(pendingCalls[identityIndex])
            } ?: -1
        }
        return pendingCalls.indexOfFirst(::acceptsResultName)
    }

    private fun extractAttribute(block: String, pattern: Regex): String? =
        pattern
            .find(block.substringBefore('>'))
            ?.groupValues
            ?.getOrNull(1)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

    private val PROVIDER_CALL_ID_ATTRIBUTE =
        Regex("""\bprovider_call_id\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
}
