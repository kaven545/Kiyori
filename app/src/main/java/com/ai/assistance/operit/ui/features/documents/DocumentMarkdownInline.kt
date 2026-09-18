package com.ai.assistance.operit.ui.features.documents

import org.commonmark.node.*
import org.commonmark.parser.IncludeSourceSpans
import org.commonmark.parser.Parser

internal data class DocumentMarkdownChange(val start: Int, val end: Int, val replacement: String = "")

private const val MARKDOWN_NESTING_LIMIT = 64
private val markdownEntity = Regex("&(?:#[xX][0-9a-fA-F]{1,6}|#[0-9]{1,7}|[a-zA-Z][a-zA-Z0-9]{1,31});")

/** 静态文档保留完整 EOF 语义；只消费 AST，不使用 HTML renderer，也不访问任何资源。 */
internal fun documentMarkdownInlines(source: String, sections: List<DocumentSection>): List<DocumentSection> {
    // 先限制可能生成节点的字符，再创建 AST。事后数节点无法阻止恶意短标记先耗尽内存。
    var complexity = 0
    for (char in source) if (char in "*_[]`~<>\\&!\n") {
        require(++complexity <= DOCUMENT_MARKDOWN_RANGE_LIMIT) { "Markdown 结构过于复杂（上限 131072 个语法字符或换行），请拆分文档后阅读" }
    }
    val parser = Parser.builder().includeSourceSpans(IncludeSourceSpans.BLOCKS_AND_INLINES)
        .maxOpenBlockParsers(MARKDOWN_NESTING_LIMIT + 1).maxInlineNesting(MARKDOWN_NESTING_LIMIT + 1).build()
    val root = parser.parse(source)
    val changes = mutableListOf<DocumentMarkdownChange>()
    val styles = mutableListOf<DocumentMarkdownSpan>()
    fun change(start: Int, end: Int, replacement: String = "") {
        require(start in 0..end && end <= source.length) { "Markdown 行内坐标无效" }
        if (start == end) return
        require(changes.size + styles.size < DOCUMENT_MARKDOWN_RANGE_LIMIT) { "Markdown 行内样式过多，请拆分文档后阅读" }
        changes += DocumentMarkdownChange(start, end, replacement)
    }
    fun style(start: Int, end: Int, kind: DocumentMarkdownStyle, target: String? = null) {
        if (start >= end) return
        require(changes.size + styles.size < DOCUMENT_MARKDOWN_RANGE_LIMIT) { "Markdown 行内样式过多，请拆分文档后阅读" }
        styles += DocumentMarkdownSpan(start, end, kind, 0, target)
    }
    fun text(node: Text) {
        val spans = node.sourceSpans
        val raw = spans.joinToString("") { source.substring(it.inputIndex, it.inputIndex + it.length) }
        if (raw == node.literal) return
        val decoded = StringBuilder(raw.length)
        for (span in spans) {
            var index = span.inputIndex
            val end = index + span.length
            while (index < end) {
                val char = source[index]
                val next = source.getOrNull(index + 1)
                if (char == '\\' && index + 1 < end && next != null &&
                    (next in '!'..'/' || next in ':'..'@' || next in '['..'`' || next in '{'..'~')) {
                    change(index, index + 1)
                    decoded.append(next); index += 2
                } else if (char == '&') {
                    val entity = markdownEntity.matchAt(source, index)?.takeIf { it.range.last < end }
                    val value = entity?.let {
                        if (it.value.startsWith("&#")) {
                            val number = it.value.substring(2, it.value.lastIndex)
                            val hexadecimal = number.startsWith('x', true)
                            val point = (if (hexadecimal) number.drop(1) else number).toInt(if (hexadecimal) 16 else 10)
                            // CommonMark 数字实体没有浏览器的 Windows-1252 重编码规则。
                            if (point == 0 || !Character.isValidCodePoint(point)) "\uFFFD" else String(Character.toChars(point))
                        } else org.jsoup.parser.Parser.unescapeEntities(it.value, false)
                    }
                    if (entity != null && value != null && value != entity.value) {
                        change(index, index + entity.value.length, value)
                        decoded.append(value); index += entity.value.length
                    } else { decoded.append(char); index++ }
                } else if (char == '\u0000') {
                    change(index, index + 1, "\uFFFD"); decoded.append('\uFFFD'); index++
                } else { decoded.append(char); index++ }
            }
        }
        if (decoded.toString() != node.literal && decoded.startsWith(node.literal)) {
            // SourceSpan 保留原行尾空白，而 Text.literal 已按 CommonMark 去除这些空白。
            // 只隐藏源码中的差额，不能 trim 掉字符实体有意生成的空格。
            val difference = decoded.length - node.literal.length
            val end = spans.last().let { it.inputIndex + it.length }
            val start = end - difference
            if (start >= spans.last().inputIndex && source.substring(start, end).all { it == ' ' || it == '\t' }) {
                change(start, end)
                decoded.setLength(node.literal.length)
            }
        }
        require(decoded.toString() == node.literal) { "Markdown 转义文字无法与原文对齐" }
    }
    data class Piece(var start: Int, var end: Int, var replacement: String? = null)
    fun code(node: Code, start: Int, end: Int) {
        var ticks = 0
        while (start + ticks < end && source[start + ticks] == '`') ticks++
        val contentStart = start + ticks
        val contentEnd = end - ticks
        change(start, contentStart); change(contentEnd, end)
        val pieces = mutableListOf<Piece>()
        var previous = contentStart
        for (span in node.sourceSpans) {
            val from = maxOf(contentStart, span.inputIndex)
            val to = minOf(contentEnd, span.inputIndex + span.length)
            if (from > previous && previous < contentEnd) pieces += Piece(previous, minOf(from, contentEnd), " ")
            if (from < to) pieces += Piece(from, to)
            previous = maxOf(previous, to)
        }
        fun value(piece: Piece) = piece.replacement ?: source.substring(piece.start, piece.end)
        val normalized = pieces.joinToString("") { value(it) }.replace('\u0000', '\uFFFD')
        val trim = normalized.startsWith(' ') && normalized.endsWith(' ') && normalized.any { it != ' ' }
        require((if (trim) normalized.substring(1, normalized.length - 1) else normalized) == node.literal) {
            "Markdown 行内代码无法与原文对齐"
        }
        if (trim) {
            val first = pieces.first { value(it).isNotEmpty() }
            if (first.replacement != null) first.replacement = first.replacement!!.drop(1)
            else { change(first.start, first.start + 1); first.start++ }
            val last = pieces.last { value(it).isNotEmpty() }
            if (last.replacement != null) last.replacement = last.replacement!!.dropLast(1)
            else { change(last.end - 1, last.end); last.end-- }
        }
        pieces.forEach { piece ->
            if (piece.replacement != null) change(piece.start, piece.end, piece.replacement!!)
            else for (index in piece.start until piece.end) if (source[index] == '\u0000') change(index, index + 1, "\uFFFD")
        }
        style(contentStart, contentEnd, DocumentMarkdownStyle.INLINE_CODE)
    }
    val pending = ArrayDeque<Pair<Node, Int>>()
    pending.add(root to 0)
    var nodes = 0
    while (pending.isNotEmpty()) {
        val (node, depth) = pending.removeLast()
        require(++nodes <= DOCUMENT_MARKDOWN_RANGE_LIMIT && depth <= MARKDOWN_NESTING_LIMIT) { "Markdown 节点或嵌套过多，请拆分文档后阅读" }
        // 图片保留整段源文字；不能隐藏 URL 后让读者误以为图片已加载。
        if (node is Image || node is HtmlBlock || node is HtmlInline) continue
        val spans = node.sourceSpans
        if (spans.isNotEmpty()) {
            val start = spans.first().inputIndex
            val end = spans.last().let { it.inputIndex + it.length }
            when (node) {
                is Emphasis -> {
                    change(start, start + node.openingDelimiter.length); change(end - node.closingDelimiter.length, end)
                    style(start, end, DocumentMarkdownStyle.ITALIC)
                }
                is StrongEmphasis -> {
                    change(start, start + node.openingDelimiter.length); change(end - node.closingDelimiter.length, end)
                    style(start, end, DocumentMarkdownStyle.BOLD)
                }
                is Code -> code(node, start, end)
                is Text -> text(node)
                is HardLineBreak -> if (source.substring(start, end) == "\\") change(start, end)
                is Link -> {
                    val first = node.firstChild?.sourceSpans?.firstOrNull()
                    val last = node.lastChild?.sourceSpans?.lastOrNull()
                    if (first != null && last != null) {
                        change(start, first.inputIndex); change(last.inputIndex + last.length, end)
                        style(first.inputIndex, last.inputIndex + last.length, DocumentMarkdownStyle.LINK, node.destination)
                    }
                }
                is LinkReferenceDefinition -> change(start, end)
            }
        }
        var child = node.lastChild
        while (child != null) { pending.add(child to depth + 1); child = child.previous }
    }
    val starts = IntArray(sections.size + 1)
    sections.forEachIndexed { index, section -> starts[index + 1] = starts[index] + section.text.length }
    require(starts.last() == source.length) { "Markdown 分段与原文不一致" }
    val localChanges = List(sections.size) { mutableListOf<DocumentMarkdownChange>() }
    val localStyles = List(sections.size) { mutableListOf<DocumentMarkdownSpan>() }
    fun distribute(start: Int, end: Int, emit: (Int, Int, Int) -> Unit) {
        var index = starts.binarySearch(start).let { if (it < 0) -it - 2 else it }
        while (index < sections.size && starts[index] < end) {
            emit(index, maxOf(start, starts[index]) - starts[index], minOf(end, starts[index + 1]) - starts[index])
            index++
        }
    }
    changes.forEach { edit -> distribute(edit.start, edit.end) { index, from, to ->
        localChanges[index] += DocumentMarkdownChange(from, to, edit.replacement.takeIf { starts[index] <= edit.start }.orEmpty())
    } }
    styles.forEach { span -> distribute(span.start, span.end) { index, from, to ->
        localStyles[index] += span.copy(start = from, end = to)
    } }
    return sections.mapIndexed { index, section ->
        val enriched = section.copy(markdownChanges = localChanges[index], markdownInlines = localStyles[index])
        if (section.markdown.none { it.headingTitle != null }) enriched else {
            // 在后台解析阶段生成展示标题；目录在主线程消费时不能重新投影整份文档。
            val projection = projectDocumentMarkdown(enriched)
            enriched.copy(markdown = enriched.markdown.map { block ->
                if (block.headingTitle == null) block else block.copy(headingTitle = documentSectionTitle(
                    projection.text.substring(projection.displayOffset(block.contentStart), projection.displayOffset(block.contentEnd))))
            })
        }
    }
}
