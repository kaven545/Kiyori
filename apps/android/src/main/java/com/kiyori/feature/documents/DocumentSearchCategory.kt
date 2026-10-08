package com.kiyori.feature.documents

import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.models.*
import com.kiyori.capability.files.FileManagerCategory
import com.kiyori.feature.files.models.*
import com.kiyori.feature.files.models.FileItem
import com.kiyori.feature.files.models.fileManagerExtension
import com.kiyori.feature.files.models.from

/** 只投影已有全量索引；旧 Office 按展示格式分类，不冒充工作台已能打开。 */
internal enum class DocumentSearchCategory(val label: String, val formats: List<String>) {
    WORD("Word", listOf("doc", "docx", "odt", "rtf")),
    SLIDES("演示", listOf("ppt", "pptx", "odp")),
    SHEET("表格", listOf("xls", "xlsx", "ods", "csv", "tsv")),
    PDF("PDF", listOf("pdf")),
    TEXT("文本", listOf("txt", "log", "md", "markdown", "mdown")),
    CODE("代码", emptyList()),
    BOOK("电子书", listOf("epub")),
    OTHER("其他", emptyList());

    companion object {
        fun from(file: FileItem): DocumentSearchCategory? {
            if (file.isDirectory) return null
            val extension = fileManagerExtension(file.displayName)
            entries.firstOrNull { extension in it.formats }?.let { return it }
            return when {
                DocumentKind.detect(file.displayName) == DocumentKind.CODE -> CODE
                FileManagerCategory.from(file) == FileManagerCategory.DOCUMENT -> OTHER
                else -> null
            }
        }
    }
}

internal fun documentSearchFiles(files: List<FileItem>, category: DocumentSearchCategory?,
    checkActive: () -> Unit = {}): List<FileItem> = files.filterIndexed { index, file ->
    if (index % 256 == 0) checkActive()
    val kind = DocumentSearchCategory.from(file)
    kind != null && (category == null || category == kind)
}
