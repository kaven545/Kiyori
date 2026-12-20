package com.kiyori.feature.chat.components.visual

import com.kiyori.runtime.extensions.plugins.visualanswer.VisualBody
import kotlin.math.abs
import kotlin.math.max

/**
 * The immutable declaration's ordinal identifies a span for this session. Labels can
 * repeat across lanes and IDs in historical payloads are not necessarily unique.
 * Compute in time order but keep the original order for hit testing and table export.
 */
internal fun VisualBody.Timeline.adjusted(durations: List<Double>): VisualBody.Timeline {
    require(durations.size == spans.size)
    if (spans.indices.all { spans[it].duration == durations[it] }) return this
    val result = spans.toMutableList()
    for (lane in spans.indices.groupBy { spans[it].lane }.values) {
        val sorted = lane.sortedBy { spans[it].start }
        var previousEnd = 0.0
        var shift = 0.0
        var parallelUntil = Double.NEGATIVE_INFINITY
        for ((position, index) in sorted.withIndex()) {
            val original = spans[index]
            val start = original.start
            val end = start + original.duration
            val nextStart = sorted.getOrNull(position + 1)?.let { spans[it].start }
            val length = durations[index]
            require(length.isFinite() && length >= 0.0)
            // With no dependency graph, do not infer links through overlaps, forks or gaps.
            val parallel = start < parallelUntil || (nextStart != null && (nextStart < end || nextStart == start))
            val adjacent = abs(start - previousEnd) <= 4 * Math.ulp(max(start, previousEnd))
            if (parallel || !adjacent) shift = 0.0
            val projected = if (shift == 0.0) start else (start + shift).coerceAtLeast(0.0)
            require((projected + length).isFinite())
            result[index] = original.copy(start = projected, duration = length)
            if (parallel) parallelUntil = max(parallelUntil, end)
            shift = if (parallel) 0.0 else shift + (length - original.duration)
            previousEnd = end
        }
    }
    return copy(spans = result)
}

internal fun timelineMaxDuration(initial: Double): Double = max(initial * 2.5, initial + 1.0)

internal fun reviewItemKey(tabIndex: Int, itemIndex: Int) = "review:$tabIndex:$itemIndex"
