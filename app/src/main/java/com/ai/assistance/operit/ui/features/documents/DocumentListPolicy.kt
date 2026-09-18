package com.ai.assistance.operit.ui.features.documents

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

internal enum class DocumentListSort(val label: String) { RECENT("最近打开"), NAME("名称 A–Z"), TYPE("文件类型") }

/** 列表只投影原记录；最近排序沿用 owner 顺序，不能伪造未持久化的访问时间。 */
internal fun projectDocumentRecords(records: List<RecentDocument>, query: String, favorites: Boolean,
    filter: DocumentListFilter, sort: DocumentListSort): List<RecentDocument> {
    val matched = records.filter {
        (!favorites || it.favorite) && it.name.contains(query.trim(), ignoreCase = true) && filter.matches(DocumentKind.detect(it.name))
    }
    return when (sort) {
        DocumentListSort.RECENT -> matched
        DocumentListSort.NAME -> matched.sortedBy { it.name.lowercase(Locale.ROOT) }
        DocumentListSort.TYPE -> matched.sortedWith(compareBy<RecentDocument> { DocumentKind.detect(it.name)?.ordinal ?: Int.MAX_VALUE }
            .thenBy { it.name.lowercase(Locale.ROOT) })
    }
}

internal fun RecentDocument.recordKey(): String = source + "\u0000" + environment.orEmpty()

internal fun RecentDocument.sourceLabel(): String = when {
    environment == "linux" -> "Linux 文件"
    !environment.isNullOrBlank() && environment != "android" -> "存储：$environment"
    source.startsWith("content:") -> "系统文件选择器"
    else -> "本机文件"
}
