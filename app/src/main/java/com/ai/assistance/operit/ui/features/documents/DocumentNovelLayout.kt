package com.ai.assistance.operit.ui.features.documents

/** 左右边距独立占用视口宽度；窄窗按原比例约束边距，至少保留半屏或 80dp 正文。 */
internal data class DocumentNovelHorizontalLayout(val left: Float, val width: Float, val right: Float)

internal fun documentNovelHorizontalLayout(viewport: Float, left: Int, right: Int): DocumentNovelHorizontalLayout {
    require(viewport.isFinite() && viewport > 0f)
    val safeLeft = left.coerceAtLeast(0).toFloat()
    val safeRight = right.coerceAtLeast(0).toFloat()
    val budget = viewport - minOf(80f, viewport / 2f)
    val scale = if (safeLeft + safeRight > budget) budget / (safeLeft + safeRight) else 1f
    val a = safeLeft * scale
    val b = safeRight * scale
    return DocumentNovelHorizontalLayout(a, viewport - a - b, b)
}

/** 正文排版只改变显示，不改原文与字符坐标；长段分片的续行不重复缩进。 */
internal data class DocumentNovelParagraph(val start: Int, val end: Int, val first: Boolean, val last: Boolean)

/** 空白与被隐藏标题映射到最近的可见正文；导航/逐句跟随不能逐段线性扫描整片。 */
internal fun documentNovelDisplayOffset(paragraphs: List<DocumentNovelParagraph>, offset: Int): Int {
    if (paragraphs.isEmpty()) return 0
    var low = 0
    var high = paragraphs.lastIndex
    while (low < high) {
        val mid = (low + high) ushr 1
        if (paragraphs[mid].end < offset) low = mid + 1 else high = mid
    }
    return offset.coerceIn(paragraphs[low].start, paragraphs[low].end)
}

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

internal data class DocumentAiChapter(val title: String, val text: String?, val characters: Long)

/** AI 的“本章”按真实目录边界取文；超限明确返回长度，不截成渲染分片冒充完整章节。 */
internal fun documentAiChapter(sections: List<DocumentSection>, chapters: List<DocumentOutlineEntry>,
    section: Int, offset: Int, limit: Int = DOCUMENT_AI_LIMIT): DocumentAiChapter {
    val index = documentChapterAt(chapters, section, offset)
    val coordinates = DocumentChapterProgress(sections, chapters)
    val range = coordinates.chapterRange(index)
    val count = (range.last + 1 - range.first).coerceAtLeast(0)
    val title = chapters.getOrNull(index)?.title ?: "正文"
    if (count > limit) return DocumentAiChapter(title, null, count)
    val text = buildString {
        for ((i, entry) in sections.withIndex()) {
            val start = coordinates.position(i, 0)
            val end = start + entry.textLength
            if (end <= range.first) continue
            if (start > range.last) break
            val body = entry.readText()
            append(body, (range.first - start).coerceAtLeast(0).toInt(),
                (range.last + 1 - start).coerceAtMost(body.length.toLong()).toInt())
        }
    }
    return DocumentAiChapter(title, text, count)
}
