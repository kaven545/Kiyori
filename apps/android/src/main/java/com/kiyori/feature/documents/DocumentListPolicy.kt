package com.kiyori.feature.documents

import androidx.compose.runtime.Immutable
import java.util.Locale

internal enum class DocumentListFilter(val label: String) {
    ALL("全部格式"), WORD("Word"), SHEET("表格"), SLIDES("演示"), PDF("PDF"), TEXT("文本"), CODE("代码"), BOOK("电子书");

    fun matches(kind: DocumentKind?): Boolean = when (this) {
        ALL -> true
        WORD -> kind == DocumentKind.DOCX
        SHEET -> kind == DocumentKind.XLSX
        SLIDES -> kind == DocumentKind.PPTX
        PDF -> kind == DocumentKind.PDF
        TEXT -> kind == DocumentKind.TEXT || kind == DocumentKind.MARKDOWN
        CODE -> kind == DocumentKind.CODE
        BOOK -> kind == DocumentKind.EPUB
    }
}

internal enum class DocumentListSort(val label: String) { RECENT("打开顺序"), NAME("名称"), TYPE("文件类型") }

internal enum class DocumentListSource(val label: String) {
    ALL("全部来源"), LOCAL("本机文件"), PICKER("系统文件选择器"), LINUX("Linux 文件"), OTHER("其他存储");

    fun matches(row: RecentDocument): Boolean = when (this) {
        ALL -> true
        LINUX -> row.environment == "linux"
        OTHER -> !row.environment.isNullOrBlank() && row.environment !in setOf("android", "linux")
        PICKER -> (row.environment.isNullOrBlank() || row.environment == "android") && row.source.startsWith("content:")
        LOCAL -> (row.environment.isNullOrBlank() || row.environment == "android") && !row.source.startsWith("content:")
    }
}

internal fun DocumentListSort.directionLabel(reverse: Boolean): String = when (this) {
    DocumentListSort.RECENT -> if (reverse) "最早打开在前" else "最近打开在前"
    else -> if (reverse) "降序 Z → A" else "升序 A → Z"
}

/** 列表只投影原记录；最近排序沿用 owner 顺序，不能伪造未持久化的访问时间。 */
internal fun projectDocumentRecords(records: List<RecentDocument>, query: String, favorites: Boolean,
    filter: DocumentListFilter, sort: DocumentListSort, source: DocumentListSource = DocumentListSource.ALL,
    reverse: Boolean = false): List<RecentDocument> {
    val trimmedQuery = query.trim()
    val matched = records.filter {
        matchesDocumentRecord(it, trimmedQuery, favorites, filter, source)
    }
    val ordered = when (sort) {
        DocumentListSort.RECENT -> matched
        DocumentListSort.NAME -> matched.sortedBy { it.name.lowercase(Locale.ROOT) }
        DocumentListSort.TYPE -> matched.sortedWith(compareBy<RecentDocument> { it.name.substringAfterLast('.', "").lowercase(Locale.ROOT) }
            .thenBy { it.name.lowercase(Locale.ROOT) })
    }
    return if (reverse) ordered.reversed() else ordered
}

/** 轻量计数投影：与 [projectDocumentRecords] 使用完全一致的过滤语义，但不分配结果列表也不执行排序。 */
internal fun countDocumentRecords(
    records: List<RecentDocument>,
    query: String,
    favorites: Boolean,
    filter: DocumentListFilter,
    source: DocumentListSource = DocumentListSource.ALL,
): Int {
    val trimmedQuery = query.trim()
    var count = 0
    for (row in records) {
        if (matchesDocumentRecord(row, trimmedQuery, favorites, filter, source)) count++
    }
    return count
}

private fun matchesDocumentRecord(
    row: RecentDocument,
    trimmedQuery: String,
    favorites: Boolean,
    filter: DocumentListFilter,
    source: DocumentListSource,
): Boolean {
    if (if (favorites) !row.favorite else row.historyRemoved) return false
    if (trimmedQuery.isNotEmpty() && !row.name.contains(trimmedQuery, ignoreCase = true)) return false
    if (filter != DocumentListFilter.ALL && !filter.matches(DocumentKind.detect(row.name))) return false
    if (source != DocumentListSource.ALL && !source.matches(row)) return false
    return true
}

/** 预解析的列表展示投影，消除每行每次重组重复解析扩展名、路径与阅读进度标签的开销。 */
@Immutable
internal data class DocumentLibraryDisplayItem(
    val row: RecentDocument,
    val recordKey: String,
    val kind: DocumentKind?,
    val kindLabel: String,
    val sourceLabel: String,
    val parentLocation: String?,
    val progressBadge: String?,
)

internal fun formatDocumentProgressBadge(row: RecentDocument, kind: DocumentKind?): String? {
    val sectionIndex = row.section
    val charOffset = row.character ?: row.offset
    return when (kind) {
        DocumentKind.PDF -> if (sectionIndex > 0) "第 ${sectionIndex + 1} 页" else null
        DocumentKind.PPTX -> if (sectionIndex > 0) "第 ${sectionIndex + 1} 页" else null
        DocumentKind.XLSX -> if (sectionIndex > 0) "工作表 ${sectionIndex + 1}" else null
        DocumentKind.EPUB -> if (sectionIndex > 0) "第 ${sectionIndex + 1} 章" else if (charOffset > 0) "已读" else null
        else -> when {
            sectionIndex > 0 -> "第 ${sectionIndex + 1} 节"
            charOffset > 0 -> "已阅读"
            else -> null
        }
    }
}

internal fun projectDocumentDisplayItems(records: List<RecentDocument>): List<DocumentLibraryDisplayItem> =
    records.map { row ->
        val kind = DocumentKind.detect(row.name)
        DocumentLibraryDisplayItem(
            row = row,
            recordKey = row.recordKey(),
            kind = kind,
            kindLabel = kind?.label ?: "文档",
            sourceLabel = row.sourceLabel(),
            parentLocation = row.parentLocation(),
            progressBadge = formatDocumentProgressBadge(row, kind),
        )
    }

/** 选择始终与当前可见投影相交，范围改变和记录删除都不能遗留隐藏目标。 */
internal fun visibleDocumentSelection(selected: Set<String>, records: List<RecentDocument>): Set<String> {
    if (selected.isEmpty() || records.isEmpty()) return emptySet()
    val visibleKeys = HashSet<String>(records.size * 2)
    for (row in records) visibleKeys.add(row.recordKey())
    return selected.filterTo(LinkedHashSet()) { it in visibleKeys }
}

internal fun RecentDocument.parentLocation(): String? = documentSourceParent(source)

internal fun RecentDocument.recordKey(): String = source + "\u0000" + environment.orEmpty()

internal fun RecentDocument.sourceLabel(): String = when {
    environment == "linux" -> "Linux 文件"
    !environment.isNullOrBlank() && environment != "android" -> "存储：$environment"
    source.startsWith("content:") -> "系统文件选择器"
    else -> "本机文件"
}
