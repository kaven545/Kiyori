package com.kiyori.runtime.player

import kotlin.math.round

/** 100ms 的预览分桶兼顾缓存命中与帧定位；不能用数秒容差冒充当前目标。 */
internal fun playerSeekPreviewPosition(position: Double): Double = round(position * 10.0) / 10.0

internal fun playerSeekPreviewRange(target: Double, ranges: List<Pair<Double?, Double?>>): Pair<Double, Double>? =
    ranges.firstOrNull { (start, end) -> start != null && end != null && start.isFinite() && end.isFinite() && start <= target && target < end }
        ?.let { requireNotNull(it.first) to requireNotNull(it.second) }
