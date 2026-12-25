package com.kiyori.ui.components

import androidx.compose.runtime.Immutable

/**
 * 连续可左右滑动切换的底栏页面分段：
 * 遇到跳转到独立页的底栏图标时自动中断分段，仅在相邻常规页面间允许互相滑动。
 */
@Immutable
internal data class KiyoriSwipeableTabSegment<T>(
    val tabs: List<T>,
)

internal fun <T> buildKiyoriSwipeableTabSegments(
    tabs: List<T>,
    isStandalone: (T) -> Boolean,
): List<KiyoriSwipeableTabSegment<T>> {
    val result = mutableListOf<KiyoriSwipeableTabSegment<T>>()
    var current = mutableListOf<T>()
    tabs.forEach { tab ->
        if (isStandalone(tab)) {
            if (current.isNotEmpty()) {
                result += KiyoriSwipeableTabSegment(current.toList())
                current = mutableListOf()
            }
        } else {
            current += tab
        }
    }
    if (current.isNotEmpty()) {
        result += KiyoriSwipeableTabSegment(current.toList())
    }
    return result
}

/**
 * 返回包含 [selected] 且长度 >= 2 的连续可滑分段；若当前为独立页或左右均被独立页隔断，则返回 null。
 */
internal fun <T> findKiyoriSwipeableSegmentFor(
    tabs: List<T>,
    selected: T,
    isStandalone: (T) -> Boolean,
): KiyoriSwipeableTabSegment<T>? {
    if (isStandalone(selected)) return null
    return buildKiyoriSwipeableTabSegments(tabs, isStandalone)
        .firstOrNull { segment -> segment.tabs.size >= 2 && selected in segment.tabs }
}
