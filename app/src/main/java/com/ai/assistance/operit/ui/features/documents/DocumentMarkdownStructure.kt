package com.ai.assistance.operit.ui.features.documents

internal const val DOCUMENT_SECTION_LIMIT = 8192
internal const val DOCUMENT_MARKDOWN_RANGE_LIMIT = 131072
internal const val DOCUMENT_MARKDOWN_OUTLINE_LIMIT = 4096

internal enum class DocumentMarkdownStyle { HEADING, CODE, QUOTE, LIST, FENCE, BOLD, ITALIC, INLINE_CODE, LINK }

/** 坐标始终指向原分段的 UTF-16 字符；内容区以外是只在阅读视图隐藏的语法。 */
internal data class DocumentMarkdownBlock(
    val start: Int,
    val end: Int,
    val contentStart: Int,
    val contentEnd: Int,
    val style: DocumentMarkdownStyle,
    val level: Int = 0,
    val headingTitle: String? = null,
)

/**
 * 在完整原文上识别围栏，再投影到旧的物理分段。不能重新按真实标题分片：已有书签存的是分段索引。
 * 此处只处理顶层块，不把聊天 XML、远端图片或工具节点变成活动内容。
 */
internal fun documentMarkdownSections(text: String, sections: List<DocumentSection>): List<DocumentSection> {
    val blocks = List(sections.size) { mutableListOf<DocumentMarkdownBlock>() }
    var sectionIndex = 0
    var sectionStart = 0
    var rangeCount = 0
    var headingCount = 0
    fun emit(start: Int, end: Int, contentStart: Int, contentEnd: Int,
        style: DocumentMarkdownStyle, level: Int = 0, title: String? = null) {
        while (sectionIndex < sections.lastIndex && sectionStart + sections[sectionIndex].text.length <= start) {
            sectionStart += sections[sectionIndex++].text.length
        }
        var index = sectionIndex
        var base = sectionStart
        while (index < sections.size && base < end) {
            val boundary = base + sections[index].text.length
            val from = maxOf(start, base)
            val to = minOf(end, boundary)
            if (from < to) {
                require(++rangeCount <= DOCUMENT_MARKDOWN_RANGE_LIMIT) { "Markdown 样式过多（上限 131072 段），请拆分文档后阅读" }
                blocks[index] += DocumentMarkdownBlock(from - base, to - base,
                    contentStart.coerceIn(from, to) - base, contentEnd.coerceIn(from, to) - base,
                    style, level, title.takeIf { from == start })
            }
            base = boundary
            index++
        }
    }

    var offset = 0
    var fenceMarker: Char? = null
    var fenceLength = 0
    var fenceIndent = 0
    val atx = Regex("^(#{1,6})(?:[ \\t]+(.*)|$)")
    val list = Regex("^(?:[-+*][ \\t]+|[0-9]{1,9}[.)][ \\t]+)")
    while (offset < text.length) {
        val newline = text.indexOf('\n', offset).let { if (it < 0) text.length else it }
        val end = if (newline > offset && text[newline - 1] == '\r') newline - 1 else newline
        val line = text.substring(offset, end)
        val indent = line.takeWhile { it == ' ' }.length
        val body = line.substring(indent)
        val marker = body.firstOrNull()
        val run = if (marker == '`' || marker == '~') body.takeWhile { it == marker }.length else 0
        if (fenceMarker != null) {
            val closes = indent <= 3 && marker == fenceMarker && run >= fenceLength &&
                body.substring(run).all { it == ' ' || it == '\t' }
            if (closes) {
                emit(offset, end, end, end, DocumentMarkdownStyle.FENCE)
                fenceMarker = null
            } else {
                emit(offset, end, offset + minOf(indent, fenceIndent), end, DocumentMarkdownStyle.CODE)
            }
        } else if (indent <= 3 && run >= 3 && (marker != '`' || '`' !in body.substring(run))) {
            fenceMarker = marker
            fenceLength = run
            fenceIndent = indent
            emit(offset, end, end, end, DocumentMarkdownStyle.FENCE)
        } else if (indent <= 3) {
            val heading = atx.matchEntire(body)
            when {
                heading != null -> {
                    val contentStart = offset + indent + heading.groupValues[1].length +
                        body.drop(heading.groupValues[1].length).takeWhile { it == ' ' || it == '\t' }.length
                    val contentEnd = markdownHeadingContentEnd(text, contentStart, end)
                    val content = text.substring(contentStart, contentEnd)
                    val title = content.takeIf { it.isNotEmpty() }?.let {
                        require(++headingCount <= DOCUMENT_MARKDOWN_OUTLINE_LIMIT) { "Markdown 标题超过 4096 项，请拆分文档后阅读" }
                        documentSectionTitle(it)
                    }
                    emit(offset, end, contentStart, contentEnd,
                        DocumentMarkdownStyle.HEADING, heading.groupValues[1].length, title)
                }
                body.startsWith('>') -> {
                    val skip = if (body.length > 1 && body[1] == ' ') 2 else 1
                    emit(offset, end, offset + indent + skip, end, DocumentMarkdownStyle.QUOTE)
                }
                list.containsMatchIn(body) -> emit(offset, end, offset, end, DocumentMarkdownStyle.LIST)
            }
        }
        offset = if (newline < text.length) newline + 1 else text.length
    }
    return documentMarkdownInlines(text, sections.mapIndexed { index, section -> section.copy(markdown = blocks[index]) })
}

/** 倒序扫描避免不可信长空白触发非锚定正则的二次回溯。 */
private fun markdownHeadingContentEnd(text: String, start: Int, end: Int): Int {
    fun blank(index: Int) = text[index] == ' ' || text[index] == '\t'
    var trimmed = end
    while (trimmed > start && blank(trimmed - 1)) trimmed--
    var hashes = trimmed
    while (hashes > start && text[hashes - 1] == '#') hashes--
    if (hashes < trimmed && (hashes == start || blank(hashes - 1))) {
        trimmed = hashes
        while (trimmed > start && blank(trimmed - 1)) trimmed--
    }
    return trimmed
}

internal fun documentMarkdownOutline(sections: List<DocumentSection>): List<DocumentOutlineEntry> =
    sections.flatMapIndexed { index, section ->
        section.markdown.mapNotNull { block -> block.headingTitle?.let {
            DocumentOutlineEntry(it, index, block.contentStart, (block.level - 1).coerceAtLeast(0))
        } }
    }

internal data class DocumentMarkdownSpan(val start: Int, val end: Int, val style: DocumentMarkdownStyle, val level: Int,
    val target: String? = null)

internal class DocumentMarkdownProjection(
    val text: String,
    val spans: List<DocumentMarkdownSpan>,
    private val sourcePositions: IntArray,
) {
    fun displayOffset(sourceOffset: Int): Int = sourcePositions[sourceOffset.coerceIn(0, sourcePositions.lastIndex)]
}

/** 只为当前有界分段建立映射；隐藏的语法定位到相邻显示文字，末尾映射到合法 cursor 边界。 */
internal fun projectDocumentMarkdown(section: DocumentSection): DocumentMarkdownProjection {
    val source = section.text
    val positions = IntArray(source.length + 1)
    val display = StringBuilder(source.length)
    val spans = mutableListOf<DocumentMarkdownSpan>()
    val hidden = BooleanArray(source.length)
    var previousBlockEnd = 0
    section.markdown.forEach { block ->
        require(block.start >= previousBlockEnd && block.start <= block.contentStart && block.contentStart <= block.contentEnd &&
            block.contentEnd <= block.end && block.end <= source.length) { "Markdown 阅读结构与正文不一致" }
        hidden.fill(true, block.start, block.contentStart)
        hidden.fill(true, block.contentEnd, block.end)
        previousBlockEnd = block.end
    }
    val replacements = section.markdownChanges.filter { it.replacement.isNotEmpty() }.sortedBy { it.start }
    var replacementEnd = 0
    replacements.forEach { require(it.start >= replacementEnd); replacementEnd = it.end }
    section.markdownChanges.forEach {
        require(it.start >= 0 && it.end >= it.start && it.end <= source.length) { "Markdown 行内映射越界" }
        if (it.replacement.isEmpty()) hidden.fill(true, it.start, it.end)
    }
    var cursor = 0
    var replacementIndex = 0
    while (cursor < source.length) {
        positions[cursor] = display.length
        val replacement = replacements.getOrNull(replacementIndex)?.takeIf { it.start == cursor }
        if (replacement != null) {
            positions.fill(display.length, cursor, replacement.end)
            display.append(replacement.replacement)
            cursor = replacement.end; replacementIndex++
        } else { if (!hidden[cursor]) display.append(source[cursor]); cursor++ }
    }
    positions[source.length] = display.length
    section.markdown.forEach { block ->
        val start = positions[block.contentStart]; val end = positions[block.contentEnd]
        if (end > start) spans += DocumentMarkdownSpan(start, end, block.style, block.level)
    }
    section.markdownInlines.forEach { span ->
        require(span.start in 0..span.end && span.end <= source.length)
        val start = positions[span.start]; val end = positions[span.end]
        if (end > start) spans += span.copy(start = start, end = end)
    }
    return DocumentMarkdownProjection(display.toString(), spans, positions)
}
