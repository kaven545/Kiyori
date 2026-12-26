package com.kiyori.feature.chat.components.part

import com.kiyori.platform.util.markdown.MarkdownNodeStable
import com.kiyori.runtime.extensions.plugins.visualanswer.ToolPreview

internal const val TRACE_PREVIEW_ROWS = 3

/**
 * The renderer publishes immutable snapshots. Compare node references, including the middle
 * of the range. Equal lengths and stable IDs do not imply equal content after a revision.
 * Never ask List.equals to walk XML bodies on the UI thread.
 */
internal class TraceInput(
    val nodes: List<MarkdownNodeStable>,
    val liveIndex: Int?,
    val streaming: Boolean,
    val showThinking: Boolean,
) {
    override fun equals(other: Any?): Boolean =
        this === other || other is TraceInput &&
            liveIndex == other.liveIndex && streaming == other.streaming &&
            showThinking == other.showThinking && nodes.size == other.nodes.size &&
            nodes.indices.all { nodes[it] === other.nodes[it] }

    override fun hashCode(): Int = 31 * nodes.size + (liveIndex ?: -1)
}

internal fun traceExpanded(streaming: Boolean, manual: Boolean?): Boolean = manual ?: streaming

internal fun ExecutionTraceEntry.PairedToolStep.indicator(): ToolStepStatus =
    when {
        hasConflict -> ToolStepStatus.UNKNOWN
        assessment?.failed == true -> ToolStepStatus.FAILED
        assessment?.needsReview == true -> ToolStepStatus.UNKNOWN
        else -> status
    }

internal fun ExecutionTraceEntry.isFailure(): Boolean =
    this is ExecutionTraceEntry.PairedToolStep &&
        (status == ToolStepStatus.FAILED || assessment?.failed == true)

/** Bounded display values only. Do not hand raw inputs, outputs or thought text to the panel. */
internal data class TracePreviewItem(
    val ordinal: Int,
    val title: String?,
    val memoryTitle: Int?,
    val smoke: Boolean,
    val status: ToolStepStatus?,
    val durationMs: Long?,
    val fileName: String?,
)

private val fileOperations = setOf(
    "list_files", "find_files", "read_file", "read_file_part", "read_file_full",
    "read_file_binary", "grep_code", "grep_context", "write_file", "edit_file",
    "apply_file", "delete_file",
)

private fun ExecutionTraceEntry.previewItem(ordinal: Int): TracePreviewItem {
    val step = this as? ExecutionTraceEntry.PairedToolStep
    // Differentiate repeated file operations without showing full device paths, commands,
    // arbitrary parameters, provider errors or URLs. Skip oversized and ambiguous paths.
    val file = if (step != null && step.displayToolName.trim().lowercase() in fileOperations) {
        step.parsedParams.firstOrNull { it.name == "path" }?.value
            ?.takeIf { it.length in 1..512 && it.startsWith('/') && '?' !in it && '#' !in it }
            ?.trimEnd('/')?.substringAfterLast('/')
            ?.takeIf { it.isNotBlank() && it.none(Char::isISOControl) }
            ?.let { ToolPreview.compact(it, 40) }
    } else null
    return TracePreviewItem(
        ordinal = ordinal,
        title = step?.localizedTitle?.let { ToolPreview.compact(it, 64) },
        memoryTitle = step?.memoryTitleResource(),
        smoke = step?.assessment != null,
        status = step?.indicator(),
        durationMs = step?.durationMs,
        fileName = file ?: step?.takeIf { it.rawToolName.equals("use_package", ignoreCase = true) }
            ?.parsedParams?.singleOrNull { it.name == "package_name" }?.value
            ?.takeIf { it.matches(Regex("[a-zA-Z0-9_.-]{1,48}")) },
    )
}

/** A single publication keeps counts, filtering and rows on the same revision. */
internal class ExecutionTimeline(
    val entries: List<ExecutionTraceEntry>,
    val failures: List<ExecutionTraceEntry.PairedToolStep>,
    val summary: ExecutionTraceSummary,
    val successCount: Int,
    val pendingCount: Int = entries.count {
        it is ExecutionTraceEntry.PairedToolStep && it.indicator() == ToolStepStatus.UNKNOWN
    },
    private val ordinals: Map<String, Int> = buildMap(entries.size) {
        entries.forEachIndexed { index, entry -> put(entry.stableKey, index + 1) }
    },
) {
    val toolSteps = entries.count { it is ExecutionTraceEntry.PairedToolStep }
    val preview = (maxOf(0, entries.size - TRACE_PREVIEW_ROWS) until entries.size).map { index ->
        entries[index].previewItem(index + 1)
    }

    fun rows(failedOnly: Boolean): List<ExecutionTraceEntry> =
        if (failedOnly) failures else entries

    fun ordinalOf(entry: ExecutionTraceEntry): Int? = ordinals[entry.stableKey]
}

internal fun ToolCallPairingResolver.TraceIndex.timeline(
    input: TraceInput,
    checkpoint: () -> Unit = {},
): ExecutionTimeline {
    val paired = resolve(input.nodes, input.liveIndex, checkpoint)
    val visible = ArrayList<ExecutionTraceEntry>(paired.size)
    val failures = ArrayList<ExecutionTraceEntry.PairedToolStep>()
    val ordinals = HashMap<String, Int>(paired.size)
    var successes = 0
    var pending = 0
    for (entry in paired) {
        checkpoint()
        when (entry) {
            is ExecutionTraceEntry.ThinkingStep -> if (input.showThinking) {
                val resolved = if (!input.streaming && entry.isStreaming) entry.copy(isStreaming = false) else entry
                visible += resolved
                ordinals[resolved.stableKey] = visible.size
            }
            is ExecutionTraceEntry.PairedToolStep -> {
                // A stopped stream can leave a request without a terminal result. Never animate
                // a permanent spinner or infer success. Keep the original resolver and XML intact.
                val step = if (!input.streaming && entry.status == ToolStepStatus.RUNNING) {
                    entry.copy(status = ToolStepStatus.UNKNOWN)
                } else entry
                visible += step
                ordinals[step.stableKey] = visible.size
                if (step.isFailure()) failures += step
                when (step.indicator()) {
                    ToolStepStatus.SUCCESS -> successes++
                    ToolStepStatus.UNKNOWN -> pending++
                    ToolStepStatus.RUNNING, ToolStepStatus.FAILED -> Unit
                }
            }
        }
    }
    return ExecutionTimeline(
        entries = visible,
        failures = failures,
        summary = ToolCallPairingResolver.summarize(visible),
        successCount = successes,
        pendingCount = pending,
        ordinals = ordinals,
    )
}
