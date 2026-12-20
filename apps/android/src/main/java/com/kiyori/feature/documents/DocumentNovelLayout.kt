package com.kiyori.feature.documents



/** 左右边距独立占用视口宽度；窄窗按原比例约束边距，至少保留半屏或 80dp 正文。 */
internal data class DocumentNovelHorizontalLayout(val left: Float, val width: Float, val right: Float)

/** 翻页边缘至少留出一整行高度；已有系统栏留白也计入，避免重复缩小正文区域。 */
internal fun documentNovelPageEdgeInset(lineHeightDp: Float, userMargin: Int, existingInsetDp: Float = 0f): Float {
    require(lineHeightDp.isFinite() && lineHeightDp > 0f)
    require(existingInsetDp.isFinite() && existingInsetDp >= 0f)
    return maxOf(userMargin.coerceAtLeast(0).toFloat(), lineHeightDp - existingInsetDp)
}

internal data class DocumentNovelPageLine(val top: Float, val bottom: Float, val image: Boolean = false)

// LazyList 的页首是整数像素，TextLayoutResult 的行边界是浮点数。绝对目标取整后最多
// 相差半像素；绘制与翻页必须共用此规则，否则 0.1px 的误差也会被当作整行越界。
internal const val DOCUMENT_PAGE_PIXEL_TOLERANCE = .501f

internal data class DocumentNovelVerticalLayout(val top: Float, val bottom: Float, val canFitLine: Boolean)

/** 系统栏/信息栏不可侵占；其余上下留白按比例收缩，至少给正文保留完整一行。 */
internal fun documentNovelVerticalLayout(height: Float, lineHeight: Float, protectedTop: Float, protectedBottom: Float,
    requestedTop: Float, requestedBottom: Float): DocumentNovelVerticalLayout {
    require(height.isFinite() && height >= 0f && lineHeight.isFinite() && lineHeight > 0f)
    require(listOf(protectedTop, protectedBottom, requestedTop, requestedBottom).all { it.isFinite() && it >= 0f })
    val room = height - protectedTop - protectedBottom
    if (room < lineHeight) return DocumentNovelVerticalLayout(protectedTop, protectedBottom, false)
    val extraTop = (requestedTop - protectedTop).coerceAtLeast(0f)
    val extraBottom = (requestedBottom - protectedBottom).coerceAtLeast(0f)
    val budget = room - lineHeight
    val scale = if (extraTop + extraBottom > budget) budget / (extraTop + extraBottom) else 1f
    return DocumentNovelVerticalLayout(protectedTop + extraTop * scale, protectedBottom + extraBottom * scale, true)
}

internal fun documentNovelPageAlignmentOffset(viewportTop: Float, lines: List<DocumentNovelPageLine>): Float? {
    if (lines.any { it.image && it.top <= viewportTop + DOCUMENT_PAGE_PIXEL_TOLERANCE && it.bottom > viewportTop }) return 0f
    val line = lines.asSequence().filter { it.bottom > viewportTop + DOCUMENT_PAGE_PIXEL_TOLERANCE }
        .minByOrNull { it.top } ?: return null
    // 页首落在段距或块间空白时也要前移到下一行；不能把这段留白变成一行空白页首。
    return (line.top - viewportTop).takeIf { kotlin.math.abs(it) > DOCUMENT_PAGE_PIXEL_TOLERANCE } ?: 0f
}

internal fun documentNovelPreviousPageAlignmentOffset(viewportTop: Float, lines: List<DocumentNovelPageLine>): Float? {
    if (lines.any { it.image && it.top <= viewportTop + DOCUMENT_PAGE_PIXEL_TOLERANCE && it.bottom > viewportTop }) return 0f
    val crossing = lines.firstOrNull { viewportTop > it.top + DOCUMENT_PAGE_PIXEL_TOLERANCE && viewportTop < it.bottom }
    if (crossing == null) return lines.filter { it.top >= viewportTop - DOCUMENT_PAGE_PIXEL_TOLERANCE }
        .minOfOrNull { it.top }?.minus(viewportTop)?.takeIf { it > DOCUMENT_PAGE_PIXEL_TOLERANCE }
    return lines.filter { it.top >= crossing.bottom - DOCUMENT_PAGE_PIXEL_TOLERANCE }.minOfOrNull { it.top }?.minus(viewportTop)
}

internal fun documentNovelPageForwardOffset(viewportTop: Float, viewportBottom: Float,
    lines: List<DocumentNovelPageLine>, fallback: Float): Float {
    // 长插图可以连续翻看；图片是阅读内容的边界，不能越过它直接找到后面的文字。
    val image = lines.firstOrNull { it.image && it.top < viewportBottom && it.bottom > viewportBottom + DOCUMENT_PAGE_PIXEL_TOLERANCE }
    if (image != null) return if (image.top > viewportTop + DOCUMENT_PAGE_PIXEL_TOLERANCE) image.top - viewportTop
        else viewportBottom - viewportTop
    return lines.asSequence().filter { it.bottom > viewportBottom + DOCUMENT_PAGE_PIXEL_TOLERANCE &&
        it.top > viewportTop + DOCUMENT_PAGE_PIXEL_TOLERANCE }.minByOrNull { it.top }
        ?.let { it.top - viewportTop } ?: fallback
}

/** 当前页只画完全落入内容视口的行；上下各保留纸色，而不是让半行进入安全边距。 */
internal fun documentNovelPageVisibleBounds(top: Float, bottom: Float, lines: List<DocumentNovelPageLine>): Pair<Float, Float> {
    val ordered = lines.filterNot { it.image }.sortedBy { it.top }
    val first = ordered.firstOrNull { it.bottom > top + DOCUMENT_PAGE_PIXEL_TOLERANCE }
    val start = when {
        first == null -> top
        first.top < top - DOCUMENT_PAGE_PIXEL_TOLERANCE -> first.bottom
        else -> minOf(top, first.top)
    }
    val crossing = ordered.firstOrNull { it.top < bottom && it.bottom > bottom + DOCUMENT_PAGE_PIXEL_TOLERANCE }
    val last = ordered.lastOrNull { it.bottom <= bottom + DOCUMENT_PAGE_PIXEL_TOLERANCE }
    val end = crossing?.top ?: maxOf(bottom, last?.bottom ?: bottom)
    return start to maxOf(start, end)
}

internal fun documentNovelPageBackwardOffset(viewportTop: Float, viewportBottom: Float,
    lines: List<DocumentNovelPageLine>, fallback: Float): Float {
    val target = viewportTop - (viewportBottom - viewportTop)
    // 前页必须容纳直到当前页首的全部完整行。向更早的行取整会把两页交界的一行漏掉。
    val boundary = lines.asSequence().map { it.top }
        .filter { it < viewportTop - DOCUMENT_PAGE_PIXEL_TOLERANCE && it >= target - DOCUMENT_PAGE_PIXEL_TOLERANCE }
        .minOrNull()
    return boundary?.minus(viewportTop)?.takeIf { it < -1f } ?: fallback
}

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

internal fun documentNovelParagraphs(text: String, heading: String? = null,
    startsMidParagraph: Boolean = false, endsMidParagraph: Boolean = false, chunkSize: Int = 2048): List<DocumentNovelParagraph> = buildList {
    var start = 0
    var firstLine = true
    while (start < text.length) {
        var end = start
        while (end < text.length && text[end] != '\n' && text[end] != '\r') end++
        var a = start
        var b = end
        if (start != 0 || !startsMidParagraph) while (a < b && text[a].isWhitespace()) a++
        if (end != text.length || !endsMidParagraph) while (b > a && text[b - 1].isWhitespace()) b--
        if (a < b) {
            val isHeading = firstLine && heading != null && text.substring(a, b) == heading
            firstLine = false
            if (!isHeading) {
                var offset = a
                while (offset < b) {
                    var cut = minOf(offset + chunkSize, b)
                    if (cut < b && text[cut - 1].isHighSurrogate()) cut--
                    add(DocumentNovelParagraph(offset, cut, offset == a && (start != 0 || !startsMidParagraph),
                        cut == b && (end != text.length || !endsMidParagraph)))
                    offset = cut
                }
            }
        }
        start = end + 1
    }
    if (isEmpty()) add(DocumentNovelParagraph(text.length, text.length, false, true))
}

internal data class DocumentBookMatch(
    val section: Int, val start: Int, val end: Int, val preview: String,
    val endSection: Int = section,
)
internal data class DocumentBookSearch(
    val matches: List<DocumentBookMatch> = emptyList(),
    val truncated: Boolean = false,
    val loading: Boolean = false,
    val error: String? = null,
)

/** 搜索只保留命中坐标。摘要只回读命中的分片，连续命中复用最近一次读取的内容。 */
internal fun searchDocumentBook(
    sections: List<DocumentSection>,
    search: DocumentSearch,
    limit: Int = 500,
    checkActive: () -> Unit = {},
): DocumentBookSearch {
    if (search.query.isBlank()) return DocumentBookSearch()
    require(search.query.length <= 1024) { "搜索关键词请控制在 1024 字符内" }
    val checkpoint = Runnable { checkActive() }
    val pattern = DocumentLiteralSearch(search.query, search.matchCase, search.wholeWord, checkpoint)
    val cursor = pattern.cursor(limit, checkpoint)
    scanDocumentSections(sections, cursor, DocumentKind.EPUB, checkpoint)
    val result = cursor.finish()
    val offsets = DocumentSectionMap(IntArray(sections.size) { index ->
        if (index % 512 == 0) checkActive()
        sections[index].textLength
    })
    var cachedIndex = -1
    var cached = ""
    fun load(index: Int): String {
        checkActive()
        if (cachedIndex != index) {
            cached = sections[index].readText()
            cachedIndex = index
        }
        return cached
    }
    val rows = result.hits.map { hit ->
        val first = offsets.locate(hit.start)
        val last = offsets.locate(hit.end - 1)
        val preview = buildString {
            for (index in first.section..last.section) {
                val body = load(index)
                val from = if (index == first.section) DocumentTextRules.snippetStart(body, first.offset, 24) else 0
                val to = if (index == last.section) DocumentTextRules.snippetEnd(body, last.offset + 1, 48) else body.length
                append(body, from, to)
            }
        }.replace('\n', ' ').replace('\r', ' ')
        DocumentBookMatch(first.section, first.offset, last.offset + 1, preview, last.section)
    }
    return DocumentBookSearch(rows, result.truncated)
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

/** 默认 AI 选段只取阅读锚点所在自然段；不把整个存储片段误当成当前屏幕。 */
internal fun documentNovelExcerpt(text: String, offset: Int): DocumentMatch? {
    if (text.isBlank()) return null
    var at = offset.coerceIn(0, text.lastIndex)
    while (at < text.lastIndex && (text[at] == '\n' || text[at] == '\r')) at++
    var start = at
    var end = at
    while (start > 0 && text[start - 1] != '\n' && text[start - 1] != '\r') start--
    while (end < text.length && text[end] != '\n' && text[end] != '\r') end++
    return DocumentMatch(start, end).takeIf { start < end }
}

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
