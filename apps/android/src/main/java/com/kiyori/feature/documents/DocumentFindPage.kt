package com.kiyori.feature.documents

/** 计数、跳转和画布高亮必须来自同一次扫描。空闲、加载失败与没有命中是三种不同的状态。 */
internal data class DocumentFindState(
    val loading: Boolean = false,
    val error: String? = null,
    val page: DocumentFindPage? = null,
    val office: List<DocumentOfficeSearchMatch> = emptyList(),
    val officeMore: Boolean = false,
    val highlights: DocumentHighlights? = page?.highlights,
)

internal class DocumentHighlights(
    private val sections: DocumentSectionMap,
    private val hits: List<DocumentLiteralSearch.Hit>,
) {
    fun inSection(index: Int): List<DocumentMatch> =
        sections.clip(hits, index).map { DocumentMatch(it.start.toInt(), it.end.toInt()) }
}

internal class DocumentFindPage private constructor(
    val identity: String,
    val revision: Long,
    private val buffer: String?,
    private val offsets: DocumentSectionMap,
    private val result: DocumentLiteralSearch.Result,
) {
    val count get() = result.hits.size
    val truncated get() = result.truncated
    val highlights = DocumentHighlights(offsets, result.hits)

    fun canNavigateReading(): Boolean = buffer == null || offsets.length() == buffer.length.toLong()

    fun location(index: Int): DocumentSectionMap.Location = offsets.locate(result.hits[index].start)

    fun editorMatch(index: Int): DocumentMatch {
        check(buffer != null)
        val hit = result.hits[index]
        return DocumentMatch(hit.start.toInt(), hit.end.toInt())
    }

    fun belongsTo(document: WorkspaceDocument): Boolean =
        identity == document.id && revision == document.revision && buffer === document.text

    fun plan(document: WorkspaceDocument, index: Int?, replacement: String, checkpoint: Runnable): DocumentEditBatch {
        require(document.hasTextBuffer && belongsTo(document)) { "文档已改变，请重新查找" }
        require(index == null || index in result.hits.indices) { "查找结果已失效" }
        require(index != null || !truncated) { "匹配超过 5000 项，请缩小范围后再全部替换" }
        val selected = if (index == null) result.hits else listOf(result.hits[index])
        val byteLimit = if (document.kind == DocumentKind.TEXT) Long.MAX_VALUE else DOCUMENT_EDIT_LIMIT.toLong()
        return DocumentEditBatch.plan(document.text, selected, replacement, byteLimit, DOCUMENT_HISTORY_LIMIT, checkpoint)
    }

    companion object {
        fun scan(
            document: WorkspaceDocument,
            sections: List<DocumentSection>,
            search: DocumentSearch,
            checkpoint: Runnable = Runnable {},
        ): DocumentFindPage {
            val pattern = DocumentLiteralSearch(search.query, search.matchCase, search.wholeWord, checkpoint)
            val cursor = pattern.cursor(DOCUMENT_MATCH_LIMIT, checkpoint)
            val buffer = document.text.takeIf { document.hasTextBuffer }
            val offsets = DocumentSectionMap(IntArray(sections.size) { index ->
                if (index % 512 == 0) checkpoint.run()
                sections[index].textLength
            })
            if (buffer != null) {
                cursor.feed(buffer)
            } else {
                scanDocumentSections(sections, cursor, document.kind, checkpoint)
            }
            return DocumentFindPage(document.id, document.revision, buffer, offsets, cursor.finish())
        }
    }
}

internal const val DOCUMENT_MATCH_LIMIT = 5000
internal const val DOCUMENT_HISTORY_LIMIT = 4L * DOCUMENT_EDIT_LIMIT

/** -1 表示尚未选中。首次向下到第一条，首次向上到最后一条。 */
internal fun nextDocumentMatch(index: Int, count: Int, forward: Boolean): Int {
    if (count <= 0) return -1
    if (index !in 0 until count) return if (forward) 0 else count - 1
    return if (forward) (index + 1) % count else if (index == 0) count - 1 else index - 1
}

/** Office 索引自身的提取上限与本次查找的结果上限分别报告。 */
internal fun DocumentOfficeTextIndex.findPage(search: DocumentSearch, checkpoint: Runnable): DocumentFindState {
    val found = this.search(search.query, search.matchCase, search.wholeWord, limit = 201, checkpoint = checkpoint)
    val visible = found.take(200)
    val ranges = visible.mapNotNull { match ->
        match.absoluteOffset?.let { start ->
            DocumentLiteralSearch.Hit(start.toLong(), start.toLong() + match.matchLength)
        }
    }.sortedBy { it.start }
    val map = DocumentSectionMap(IntArray(sections.size) { sections[it].textLength })
    return DocumentFindState(
        office = visible,
        officeMore = found.size > visible.size,
        highlights = DocumentHighlights(map, ranges),
    )
}

internal fun scanDocumentSections(
    sections: List<DocumentSection>,
    cursor: DocumentLiteralSearch.Cursor,
    kind: DocumentKind,
    checkpoint: Runnable,
) {
    DocumentSectionReader(checkpoint).use { reader ->
        for ((index, section) in sections.withIndex()) {
            checkpoint.run()
            // 同一章节的物理分片连续。图片、章节与独立页面不制造跨页词。
            val separate = when (kind) {
                DocumentKind.CODE, DocumentKind.MARKDOWN -> false
                DocumentKind.TEXT, DocumentKind.EPUB -> section.chapterStart || section.image != null ||
                    sections.getOrNull(index - 1)?.image != null
                else -> true
            }
            if (separate && !cursor.boundary()) break
            val stored = section.stored
            val more = if (stored != null && section.text.isEmpty()) {
                reader.search(stored.file, stored.offset, stored.length, cursor)
            } else {
                require(section.text.length == section.textLength) { "正文分片长度已变化" }
                cursor.feed(section.text)
            }
            if (!more) break
        }
    }
}
