package com.kiyori.platform.bilibili



/** 按服务端分集顺序分组；标题可能包含 PV/特别篇，因此不从标题猜测集号。 */
internal data class BiliEpisodeRange(val start: Int, val endExclusive: Int) {
    val label: String get() = "${start + 1}–$endExclusive"
}

internal fun biliEpisodeRanges(count: Int): List<BiliEpisodeRange> =
    (0 until count step 50).map { BiliEpisodeRange(it, minOf(it + 50, count)) }
