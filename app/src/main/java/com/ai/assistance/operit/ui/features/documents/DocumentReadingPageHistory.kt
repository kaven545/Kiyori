package com.ai.assistance.operit.ui.features.documents

/** 排版代际内的派生页边界；实际位置仍只由 LazyListState 持有，不写第二份阅读进度。 */
internal data class DocumentReadingPageAnchor(val section: Int, val offset: Int)

internal class DocumentReadingPageHistory(private val capacity: Int = 256) {
    private val edges = LinkedHashMap<DocumentReadingPageAnchor, DocumentReadingPageAnchor>()
    init { require(capacity > 0) }

    fun adjacent(anchor: DocumentReadingPageAnchor, direction: Int): DocumentReadingPageAnchor? =
        if (direction > 0) edges[anchor] else edges.entries.firstOrNull { it.value == anchor }?.key

    fun record(from: DocumentReadingPageAnchor, to: DocumentReadingPageAnchor, direction: Int) {
        if (from == to) return
        val left = if (direction > 0) from else to
        val right = if (direction > 0) to else from
        require(left.section < right.section || left.section == right.section && left.offset < right.offset)
        // 一个页首只能有一个前页；重排或显式跳转产生的新边界不能拼接旧链。
        edges.entries.removeAll { it.key == left || it.value == right }
        edges[left] = right
        while (edges.size > capacity) edges.remove(edges.keys.first())
    }

    fun clear() = edges.clear()
}
