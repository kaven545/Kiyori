package com.kiyori.runtime.chat

import com.kiyori.data.audit.ConversationAuditHasher
import com.kiyori.platform.util.ChatMarkupRegex

/**
 * Provider-visible projection for oversized tool results.
 *
 * The persisted ChatMessage remains the source of truth. This projection is only used while
 * preparing a summary request, so a large result cannot consume the whole summary context. The
 * result tag and its identity attributes stay intact; only the payload body is replaced by a
 * deterministic head/middle/tail view.
 */
data class ConversationToolResultPruningReport(
    val inspectedResultCount: Int = 0,
    val prunedResultCount: Int = 0,
    val originalPayloadChars: Long = 0L,
    val projectedPayloadChars: Long = 0L,
) {
    init {
        require(inspectedResultCount >= 0) { "inspectedResultCount must not be negative" }
        require(prunedResultCount >= 0) { "prunedResultCount must not be negative" }
        require(prunedResultCount <= inspectedResultCount) {
            "prunedResultCount must not exceed inspectedResultCount"
        }
        require(originalPayloadChars >= 0L) { "originalPayloadChars must not be negative" }
        require(projectedPayloadChars >= 0L) { "projectedPayloadChars must not be negative" }
        require(projectedPayloadChars <= originalPayloadChars) {
            "projectedPayloadChars must not exceed originalPayloadChars"
        }
    }

    val omittedPayloadChars: Long
        get() = originalPayloadChars - projectedPayloadChars

    operator fun plus(other: ConversationToolResultPruningReport): ConversationToolResultPruningReport =
        ConversationToolResultPruningReport(
            inspectedResultCount =
                saturatedIntSum(inspectedResultCount, other.inspectedResultCount),
            prunedResultCount = saturatedIntSum(prunedResultCount, other.prunedResultCount),
            originalPayloadChars =
                saturatedLongSum(originalPayloadChars, other.originalPayloadChars),
            projectedPayloadChars =
                saturatedLongSum(projectedPayloadChars, other.projectedPayloadChars),
        )

    private fun saturatedIntSum(left: Int, right: Int): Int =
        (left.toLong() + right.toLong()).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()

    private fun saturatedLongSum(left: Long, right: Long): Long =
        if (Long.MAX_VALUE - left < right) Long.MAX_VALUE else left + right
}

data class ConversationToolResultPruningResult(
    val content: String,
    val report: ConversationToolResultPruningReport,
)

object ConversationToolResultPruner {
    const val MAX_PAYLOAD_CHARS = 16_384
    const val DEFAULT_TOTAL_SUMMARY_TOOL_RESULT_CHARS = 120_000
    private const val MARKER_RESERVE = 128
    private const val HEAD_PAYLOAD_CHARS = 8_192
    private const val TAIL_PAYLOAD_CHARS = 4_096

    init {
        require(HEAD_PAYLOAD_CHARS + TAIL_PAYLOAD_CHARS < MAX_PAYLOAD_CHARS) {
            "Tool result projection must reserve space for its omission marker"
        }
    }

    fun pruneContent(content: String): ConversationToolResultPruningResult =
        pruneContent(content = content, maxPayloadChars = MAX_PAYLOAD_CHARS)

    fun pruneContent(
        content: String,
        maxPayloadChars: Int,
    ): ConversationToolResultPruningResult {
        if (content.isBlank()) {
            return ConversationToolResultPruningResult(
                content = content,
                report = ConversationToolResultPruningReport(),
            )
        }
        val effectiveLimit = maxPayloadChars.coerceIn(0, MAX_PAYLOAD_CHARS)

        var report = ConversationToolResultPruningReport()
        val projected =
            ChatMarkupRegex.toolResultAnyPattern.replace(content) { match ->
                val result = projectResultBlock(match.value, match.groups[2]!!.range.first - match.range.first - 1, effectiveLimit)
                report += result.report
                result.content
            }
        return ConversationToolResultPruningResult(content = projected, report = report)
    }

    /**
     * Prunes a batch of messages under a shared total character budget for tool results.
     *
     * When a single turn accumulates dozens of parallel tool results (e.g. 40+ web searches),
     * per-result capping alone can still exceed a summary model's context window. This method
     * dynamically tightens the per-result cap while preserving deterministic head/tail excerpts
     * and accurate aggregate pruning telemetry.
     */
    fun pruneMessagesWithBudget(
        contents: List<String>,
        maxTotalToolResultChars: Int = DEFAULT_TOTAL_SUMMARY_TOOL_RESULT_CHARS,
    ): Pair<List<String>, ConversationToolResultPruningReport> {
        if (contents.isEmpty()) {
            return emptyList<String>() to ConversationToolResultPruningReport()
        }

        val lengths = ArrayList<Int>()
        for (content in contents) {
            if (content.isBlank()) continue
            for (match in ChatMarkupRegex.toolResultAnyPattern.findAll(content)) {
                val length = payloadIn(match.groupValues[2]).length
                if (length > 0) lengths.add(length.coerceAtMost(MAX_PAYLOAD_CHARS))
            }
        }

        // A short acknowledgement should not consume the same share as a long result.
        // Freeze short payloads first, then share the remainder among the unsatisfied
        // results. The cap includes omission markers and is independent of message order.
        val budget = maxTotalToolResultChars.coerceAtLeast(0)
        var perResultLimit = MAX_PAYLOAD_CHARS
        if (lengths.sumOf { it.toLong() } > budget.toLong()) {
            lengths.sort()
            var remaining = budget
            for ((index, length) in lengths.withIndex()) {
                val share = remaining / (lengths.size - index)
                if (length > share) {
                    perResultLimit = share
                    break
                }
                remaining -= length
            }
        }

        var aggregateReport = ConversationToolResultPruningReport()
        val projectedList =
            contents.map { content ->
                val result = pruneContent(content = content, maxPayloadChars = perResultLimit)
                aggregateReport += result.report
                result.content
            }
        return projectedList to aggregateReport
    }

    private fun payloadMatch(body: String) =
        ChatMarkupRegex.contentTag.find(body) ?: ChatMarkupRegex.errorTag.find(body)

    internal fun payloadIn(body: String): String = payloadMatch(body)?.groupValues?.get(1) ?: body

    private fun projectResultBlock(
        block: String,
        openingEnd: Int,
        maxPayloadChars: Int,
    ): ConversationToolResultPruningResult {
        val closingStart = block.lastIndexOf("</")
        if (openingEnd < 0 || closingStart <= openingEnd) {
            return ConversationToolResultPruningResult(
                content = block,
                report =
                    ConversationToolResultPruningReport(
                        inspectedResultCount = 1,
                    ),
            )
        }

        val body = block.substring(openingEnd + 1, closingStart)
        val payloadMatch = payloadMatch(body)
        val payload =
            payloadMatch?.groupValues?.getOrNull(1)
                ?: body
        val inspectedReport =
            ConversationToolResultPruningReport(
                inspectedResultCount = 1,
                originalPayloadChars = payload.length.toLong(),
                projectedPayloadChars = payload.length.toLong(),
            )
        if (payload.length <= maxPayloadChars) {
            return ConversationToolResultPruningResult(
                content = block,
                report = inspectedReport,
            )
        }

        val projectedPayload = excerpt(payload, maxPayloadChars)
        val projectedBody =
            if (payloadMatch == null) {
                projectedPayload
            } else {
                val payloadOpenEnd =
                    payloadMatch.range.first +
                        payloadMatch.value.indexOf('>') +
                        1
                val payloadCloseStart =
                    payloadMatch.range.first +
                        payloadMatch.value.lastIndexOf("</")
                body.replaceRange(
                    payloadOpenEnd,
                    payloadCloseStart,
                    projectedPayload,
                )
            }
        return ConversationToolResultPruningResult(
            content =
                block.substring(0, openingEnd + 1) +
                    projectedBody +
                    block.substring(closingStart),
            report =
                ConversationToolResultPruningReport(
                    inspectedResultCount = 1,
                    prunedResultCount = 1,
                    originalPayloadChars = payload.length.toLong(),
                    projectedPayloadChars = projectedPayload.length.toLong(),
                ),
        )
    }

    private fun excerpt(payload: String, limit: Int): String {
        if (limit == 0) return ""
        val fullMarker = limit >= MARKER_RESERVE
        val available =
            when {
                limit == MAX_PAYLOAD_CHARS -> HEAD_PAYLOAD_CHARS + TAIL_PAYLOAD_CHARS
                fullMarker -> limit - MARKER_RESERVE
                else -> limit - 1
            }
        var head = available * 2 / 3
        var tail = available - head
        if (head > 0 && payload[head - 1].isHighSurrogate()) head--
        if (tail > 0 && payload[payload.length - tail].isLowSurrogate()) tail--
        val omitted = payload.length - head - tail
        val marker = if (fullMarker) {
            "[tool_result_pruned omitted_chars=$omitted sha256=${ConversationAuditHasher.sha256(payload)}]"
        } else {
            "…"
        }
        return payload.take(head) + marker + payload.takeLast(tail)
    }
}
