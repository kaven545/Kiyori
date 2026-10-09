package com.kiyori.feature.documents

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
    val matched = records.filter {
        (if (favorites) it.favorite else !it.historyRemoved) && it.name.contains(query.trim(), ignoreCase = true) &&
            filter.matches(DocumentKind.detect(it.name)) && source.matches(it)
    }
    val ordered = when (sort) {
        DocumentListSort.RECENT -> matched
        DocumentListSort.NAME -> matched.sortedBy { it.name.lowercase(Locale.ROOT) }
        DocumentListSort.TYPE -> matched.sortedWith(compareBy<RecentDocument> { it.name.substringAfterLast('.', "").lowercase(Locale.ROOT) }
            .thenBy { it.name.lowercase(Locale.ROOT) })
    }
    return if (reverse) ordered.reversed() else ordered
}

/** 选择始终与当前可见投影相交，范围改变和记录删除都不能遗留隐藏目标。 */
internal fun visibleDocumentSelection(selected: Set<String>, records: List<RecentDocument>): Set<String> =
    selected.intersect(records.map { it.recordKey() }.toSet())

internal fun RecentDocument.parentLocation(): String? = source.takeIf {
    it.startsWith('/') && !it.contains("://")
}?.substringBeforeLast('/', "")?.ifEmpty { "/" }

internal fun RecentDocument.recordKey(): String = source + "\u0000" + environment.orEmpty()

internal fun RecentDocument.sourceLabel(): String = when {
    environment == "linux" -> "Linux 文件"
    !environment.isNullOrBlank() && environment != "android" -> "存储：$environment"
    source.startsWith("content:") -> "系统文件选择器"
    else -> "本机文件"
}
