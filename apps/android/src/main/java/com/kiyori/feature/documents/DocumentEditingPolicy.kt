package com.kiyori.feature.documents

internal data class DocumentMatch(val start: Int, val end: Int)
internal data class DocumentSearch(val query: String = "", val matchCase: Boolean = false, val wholeWord: Boolean = false)
internal data class DocumentSearchResult(val matches: List<DocumentMatch>, val truncated: Boolean = false)

/** 与磁盘扫描、Office 摘要使用同一套匹配规则。 */
internal fun findDocumentMatches(
    text: String,
    options: DocumentSearch,
    limit: Int = DOCUMENT_MATCH_LIMIT,
): DocumentSearchResult {
    if (options.query.isEmpty()) return DocumentSearchResult(emptyList())
    val cursor = DocumentLiteralSearch(options.query, options.matchCase, options.wholeWord) {}.cursor(limit) {}
    cursor.feed(text)
    val result = cursor.finish()
    return DocumentSearchResult(result.hits.map { DocumentMatch(it.start.toInt(), it.end.toInt()) }, result.truncated)
}

internal fun replaceDocumentMatches(text: String, matches: List<DocumentMatch>, replacement: String): String {
    val spans = matches.map { DocumentLiteralSearch.Hit(it.start.toLong(), it.end.toLong()) }
    val batch = DocumentEditBatch.plan(text, spans, replacement, Long.MAX_VALUE, DOCUMENT_HISTORY_LIMIT) {}
    return batch.apply(text, false) {}.also(::validateEditableText)
}

internal fun documentLineOffset(text: String, line: Int): Int = DocumentTextRules.lineOffset(text, line)

internal data class DocumentTemplate(val title: String, val name: String, val description: String, val text: String)
internal val documentTemplates = listOf(
    DocumentTemplate("Word 文档", "新建文档.docx", "标准 A4 排版，支持原生富文本编辑与导出", ""),
    DocumentTemplate("空白文本", "未命名.txt", "记录想法与纯文本", ""),
    DocumentTemplate("Markdown 笔记", "笔记.md", "标题、清单与结构化写作", "# 新笔记\n\n## 要点\n\n- \n"),
    DocumentTemplate("Python 脚本", "main.py", "创建代码文件，不自动运行", "def main():\n    pass\n\n\nif __name__ == \"__main__\":\n    main()\n"),
    DocumentTemplate("JSON 配置", "config.json", "结构化配置与数据", "{\n  \"name\": \"\"\n}\n"),
    DocumentTemplate("会议纪要", "会议纪要.md", "议题、结论与后续行动", "# 会议纪要\n\n## 议题\n\n## 结论\n\n## 待办\n\n- [ ] \n"),
)

/**
 * 编辑与阅读版式偏好。新增字段必须给缺省值：旧 `state.json` 不含这些键时要原样加载，
 * 边界收敛统一走 [DocumentWorkspace.updateEditorPreferences] 的 `coerceIn`，不另开第二条通道。
 */
internal data class DocumentEditorPreferences(
    val fontSize: Int = 15, val lineNumbers: Boolean = true, val symbolBar: Boolean = true,
    val lineSpacing: Float = 1.65f, val readingWidth: Int = 720,
    val paper: DocumentPaperTheme = DocumentPaperTheme.SYSTEM,
    val readingMargin: Int = 24,
    val keepScreenOn: Boolean = false,
    val paragraphSpacing: Int = 8,
    val paragraphIndent: Int = 2,
    val letterSpacing: Float = 0f,
    val serif: Boolean = false,
    val bold: Boolean = false,
    val justify: Boolean = true,
    val tapToTurn: Boolean = false,
    val brightness: Float = -1f,
    val novel: DocumentNovelStyle = DocumentNovelStyle(),
)

internal data class DocumentBookmark(val source: String, val environment: String?, val section: Int, val offset: Int, val title: String,
    val character: Int? = null)
internal data class DocumentExportTicket(val identity: String, val revision: Long)
