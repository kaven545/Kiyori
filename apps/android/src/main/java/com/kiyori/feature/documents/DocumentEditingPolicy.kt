package com.kiyori.feature.documents



internal data class DocumentMatch(val start: Int, val end: Int)
internal data class DocumentSearch(val query: String = "", val matchCase: Boolean = false, val wholeWord: Boolean = false)
internal data class DocumentSearchResult(val matches: List<DocumentMatch>, val truncated: Boolean = false)

/** 不执行用户正则；限制匹配对象数，避免单字符查询给大文件生成百万对象。 */
internal fun findDocumentMatches(text: String, options: DocumentSearch, limit: Int = 5000): DocumentSearchResult {
    if (options.query.isEmpty()) return DocumentSearchResult(emptyList())
    require(limit > 0)
    val matches = mutableListOf<DocumentMatch>()
    var offset = 0
    fun wordAt(index: Int) = index in text.indices && (text[index].isLetterOrDigit() || text[index] == '_')
    while (offset <= text.length - options.query.length) {
        val start = text.indexOf(options.query, offset, ignoreCase = !options.matchCase)
        if (start < 0) break
        val end = start + options.query.length
        if (!options.wholeWord || (!wordAt(start - 1) && !wordAt(end))) {
            if (matches.size == limit) return DocumentSearchResult(matches, truncated = true)
            matches += DocumentMatch(start, end)
        }
        offset = end
    }
    return DocumentSearchResult(matches)
}

internal fun replaceDocumentMatches(text: String, matches: List<DocumentMatch>, replacement: String): String {
    var previous = 0
    var size = text.length.toLong()
    matches.forEach {
        require(it.start >= previous && it.end in it.start..text.length) { "查找结果已失效" }
        size += replacement.length.toLong() - (it.end - it.start)
        previous = it.end
    }
    require(size in 0..Int.MAX_VALUE.toLong()) { "替换结果超出当前文本缓冲区的字符寻址范围" }
    val output = StringBuilder(size.toInt())
    previous = 0
    matches.forEach { output.append(text, previous, it.start).append(replacement); previous = it.end }
    output.append(text, previous, text.length)
    return output.toString().also(::validateEditableText)
}

internal fun documentLineOffset(text: String, line: Int): Int {
    require(line > 0) { "行号从 1 开始" }
    var offset = 0
    repeat(line - 1) {
        val next = text.indexOf('\n', offset)
        require(next >= 0) { "行号超出文档范围" }
        offset = next + 1
    }
    return offset
}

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
