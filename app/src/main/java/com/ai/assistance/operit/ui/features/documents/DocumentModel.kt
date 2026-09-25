package com.ai.assistance.operit.ui.features.documents

import java.nio.ByteBuffer
import java.util.Locale

/**
 * 编辑器不再以文件大小拒绝 TXT。NativeCodeEditor 只在用户进入编辑态时
 * 请求完整缓冲；阅读态仍使用 DocumentNovelStorage 的有界分段，避免打开大书
 * 就把整本正文复制进 Compose。该值仅保留给旧状态/草稿读取的单次安全预算，
 * 不能作为用户文件大小门槛。
 */
internal const val DOCUMENT_EDIT_LIMIT = 1024 * 1024
internal const val DOCUMENT_READ_LIMIT = 16 * 1024 * 1024
/** 代码和 Markdown 的内存读取预算；TXT/EPUB 的磁盘阅读不使用此上限。 */
internal const val DOCUMENT_TEXT_READ_LIMIT = 64 * 1024 * 1024
internal const val DOCUMENT_FILE_LIMIT = 64 * 1024 * 1024
internal const val DOCUMENT_AI_LIMIT = 24000

internal enum class DocumentKind(val label: String, val editable: Boolean = false) {
    TEXT("文本", true), CODE("代码", true), MARKDOWN("Markdown", true), EPUB("电子书"),
    PDF("PDF"), DOCX("Word 文档"), XLSX("Excel 工作簿"), PPTX("PowerPoint 演示文稿");

    val office: Boolean get() = this == DOCX || this == XLSX || this == PPTX

    companion object {
        fun detect(name: String): DocumentKind? = when (name.substringAfterLast('.', "").lowercase(Locale.ROOT)) {
            "md", "markdown", "mdown" -> MARKDOWN
            "txt", "log", "csv", "tsv" -> TEXT
            "epub" -> EPUB
            "pdf" -> PDF
            "docx" -> DOCX
            "xlsx" -> XLSX
            "pptx" -> PPTX
            "py", "js", "ts", "tsx", "jsx", "json", "jsonl", "yaml", "yml", "xml", "html", "htm",
            "css", "scss", "kt", "kts", "java", "c", "cpp", "h", "hpp", "rs", "go", "sh", "bash",
            "ps1", "sql", "toml", "ini", "cfg", "conf", "properties", "gradle", "dart", "mjs", "cjs", "svg" -> CODE
            else -> if (name.lowercase(Locale.ROOT) in setOf("readme", "license", "makefile", "dockerfile", ".gitignore", ".env")) CODE else null
        }
    }
}

internal data class DocumentSection(val title: String, val text: String, val markdown: List<DocumentMarkdownBlock> = emptyList(),
    val markdownChanges: List<DocumentMarkdownChange> = emptyList(), val markdownInlines: List<DocumentMarkdownSpan> = emptyList(),
    val stored: DocumentStoredText? = null, val chapterStart: Boolean = true,
    val image: DocumentNovelImage? = null,
    val startsMidParagraph: Boolean = false, val endsMidParagraph: Boolean = false) {
    val textLength: Int get() = stored?.length ?: text.length
    /** 仅供 IO dispatcher 使用；目录、进度与窗口预算只访问元数据。 */
    fun readText(): String = if (stored == null || text.isNotEmpty()) text else stored.read()
}
internal data class DocumentOutlineEntry(val title: String, val section: Int?, val offset: Int = 0, val depth: Int = 0)
internal data class DocumentContent(val sections: List<DocumentSection>, val text: String? = null, val notice: String? = null,
    val outline: List<DocumentOutlineEntry> = documentMarkdownOutline(sections), val readOnlyText: Boolean = false)
internal data class DocumentRevision(val identity: String, val revision: Long, val original: String, val replacement: String,
    val start: Int = 0, val end: Int = original.length) {
    fun applyTo(identity: String, revision: Long, current: String): String {
        require(this.identity == identity && this.revision == revision && start >= 0 && end in start..current.length &&
            current.substring(start, end) == original) {
            "文档已发生变化，请重新生成建议；旧建议不能覆盖当前内容"
        }
        return replaceDocumentMatches(current, listOf(DocumentMatch(start, end)), replacement)
    }
}

/**
 * 一次性把当前文档交给办公 ToolPkg 的只读处理副本。
 *
 * ToolPkg 只消费 path；原始 URI、正文与修订仍由 DocumentWorkspace 持有。token、identity
 * 和 revision 让日志与后续回传能够判断这是不是同一次交接，避免把办公输出误认为原文已回写。
 */
internal data class DocumentOfficeHandoff(
    val token: String,
    val path: String,
    val name: String,
    val kind: DocumentKind,
    val identity: String,
    val revision: Long,
    val source: String,
    val environment: String?
) {
    fun routeArgs(): Map<String, Any?> = mapOf(
        "document_handoff_token" to token,
        "document_handoff_path" to path,
        "document_handoff_name" to name,
        "document_handoff_kind" to kind.name,
        "document_handoff_identity" to identity,
        "document_handoff_revision" to revision,
        "document_handoff_source" to source,
        "document_handoff_environment" to environment.orEmpty(),
        "document_handoff_read_only" to true,
    )
}

internal fun validateEditableText(text: String) {
    require('\u0000' !in text) { "文本包含二进制内容" }
}

internal fun decodeDocumentText(bytes: ByteArray): String {
    require(bytes.size <= DOCUMENT_TEXT_READ_LIMIT) { "文本超过 64 MiB 阅读上限" }
    val text = Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString().removePrefix("\uFEFF")
    require('\u0000' !in text) { "不是 UTF-8 文本；请先转换编码" }
    return text
}

/** 阅读分段保持全部字符；任何超长单行也不能制造一个无限大的 Compose Text。 */
internal fun documentTextSections(text: String, markdown: Boolean = false, sectionLimit: Int = DOCUMENT_SECTION_LIMIT): List<DocumentSection> {
    if (text.isEmpty()) return listOf(DocumentSection("正文", ""))
    val result = mutableListOf<DocumentSection>()
    var start = 0
    val heading = if (markdown) Regex("^#{1,6} +(.+)$") else documentNovelHeading
    var title = "正文"
    var offset = 0
    while (offset < text.length) {
        val newline = text.indexOf('\n', offset)
        val nextOffset = if (newline < 0) text.length else newline + 1
        val lineEnd = if (newline < 0) text.length else newline
        val nextTitle = if (lineEnd - offset <= 240) heading.find(text.substring(offset, lineEnd).trim())?.let {
            documentSectionTitle(if (markdown) it.groupValues[1] else it.value)
        } else null
        if (offset > start && (nextTitle != null || offset - start >= 12000)) {
            appendBoundedSections(result, title, text, start, offset, sectionLimit)
            start = offset
            title = nextTitle ?: "续读 ${result.size + 1}"
        } else if (offset == start && nextTitle != null) title = nextTitle
        offset = nextOffset
    }
    if (start < text.length) appendBoundedSections(result, title, text, start, text.length, sectionLimit)
    return if (markdown) documentMarkdownSections(text, result) else result
}

/** 标题只是展示摘要；不能把超长标题行复制到每一个续读分段，放大原文内存。 */
internal fun documentSectionTitle(text: String): String {
    if (text.length <= 240) return text
    val end = if (text[239].isHighSurrogate()) 239 else 240
    return text.take(end) + "…"
}

private fun appendBoundedSections(target: MutableList<DocumentSection>, title: String, text: String,
    from: Int, until: Int, sectionLimit: Int) {
    var start = from
    while (start < until) {
        require(target.size < sectionLimit) { "阅读分段超过 $sectionLimit 段，请拆分文档后打开" }
        var end = (start.toLong() + 24000).coerceAtMost(until.toLong()).toInt()
        if (end < until && text[end - 1].isHighSurrogate()) end--
        target += DocumentSection(if (start == from) title else "$title · 续", text.substring(start, end),
            chapterStart = start == from && !title.startsWith("续读 "))
        start = end
    }
}
