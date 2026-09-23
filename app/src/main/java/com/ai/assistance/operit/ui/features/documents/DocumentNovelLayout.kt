package com.ai.assistance.operit.ui.features.documents

/** 左右边距独立占用视口宽度；极窄窗口采用 Legado 同样的安全回退思想。 */
internal data class DocumentNovelHorizontalLayout(val left: Float, val width: Float, val right: Float)

internal fun documentNovelHorizontalLayout(viewport: Float, left: Int, right: Int): DocumentNovelHorizontalLayout {
    require(viewport.isFinite() && viewport > 0f)
    val safeLeft = left.coerceAtLeast(0).toFloat()
    val safeRight = right.coerceAtLeast(0).toFloat()
    val a = if (safeLeft + safeRight >= viewport) minOf(20f, viewport / 4f) else safeLeft
    val b = if (safeLeft + safeRight >= viewport) minOf(20f, viewport / 4f) else safeRight
    return DocumentNovelHorizontalLayout(a, viewport - a - b, b)
}

/** 正文排版只改变显示，不改原文与字符坐标；长段分片的续行不重复缩进。 */
internal data class DocumentNovelParagraph(val start: Int, val end: Int, val first: Boolean, val last: Boolean)

internal fun documentNovelParagraphs(text: String, heading: String? = null): List<DocumentNovelParagraph> = buildList {
    var start = 0
    var firstLine = true
    while (start < text.length) {
        var end = start
        while (end < text.length && text[end] != '\n' && text[end] != '\r') end++
        var a = start
        var b = end
        while (a < b && text[a].isWhitespace()) a++
        while (b > a && text[b - 1].isWhitespace()) b--
        if (a < b) {
            val isHeading = firstLine && heading != null && text.substring(a, b) == heading
            firstLine = false
            if (!isHeading) {
                var offset = a
                while (offset < b) {
                    var cut = minOf(offset + 2048, b)
                    if (cut < b && text[cut - 1].isHighSurrogate()) cut--
                    add(DocumentNovelParagraph(offset, cut, offset == a, cut == b))
                    offset = cut
                }
            }
        }
        start = end + 1
    }
    if (isEmpty()) add(DocumentNovelParagraph(text.length, text.length, false, true))
}

internal data class DocumentBookMatch(val section: Int, val start: Int, val end: Int, val preview: String)
internal data class DocumentBookSearch(val matches: List<DocumentBookMatch> = emptyList(), val truncated: Boolean = false)

/** 结果有界，扫描无整书字符串；取消在每段检查。 */
internal fun searchDocumentBook(sections: List<DocumentSection>, search: DocumentSearch, limit: Int = 500,
    checkActive: () -> Unit = {}): DocumentBookSearch {
    if (search.query.isBlank()) return DocumentBookSearch()
    require(search.query.length <= 1024) { "搜索关键词请控制在 1024 字符内" }
    val results = ArrayList<DocumentBookMatch>()
    var previous = ""
    sections.forEachIndexed { index, section ->
        checkActive()
        val text = section.readText()
        val prefix = if (!section.chapterStart) previous.takeLast(search.query.length + 1) else ""
        val searchable = prefix + text
        val found = findDocumentMatches(searchable, search, limit + prefix.length + 1)
        for (match in found.matches) {
            if (match.end <= prefix.length) continue
            if (results.size >= limit) return DocumentBookSearch(results, true)
            val crossing = match.start < prefix.length
            val start = if (crossing) previous.length - prefix.length + match.start else match.start - prefix.length
            results += DocumentBookMatch(if (crossing) index - 1 else index, start, start + search.query.length,
                searchable.substring((match.start - 24).coerceAtLeast(0), (match.end + 48).coerceAtMost(searchable.length)).replace('\n', ' '))
        }
        previous = text
    }
    return DocumentBookSearch(results)
}

internal fun documentChapterStarts(sections: List<DocumentSection>, outline: List<DocumentOutlineEntry>): List<DocumentOutlineEntry> =
    outline.filter { it.section != null }.ifEmpty {
        sections.mapIndexedNotNull { index, section -> if (section.chapterStart) DocumentOutlineEntry(section.title, index) else null }
    }.distinctBy { it.section to it.offset }.sortedWith(compareBy({ it.section }, { it.offset }))

/** 一个 spine 文件可以有多个目录锚点；不能仅用物理片段号判定当前章。 */
internal fun documentChapterAt(chapters: List<DocumentOutlineEntry>, section: Int, offset: Int): Int {
    var low = 0
    var high = chapters.size
    while (low < high) {
        val middle = (low + high) ushr 1
        val item = chapters[middle]
        if (item.section!! < section || item.section == section && item.offset <= offset) low = middle + 1 else high = middle
    }
    return (low - 1).coerceAtLeast(0)
}
