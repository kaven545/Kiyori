package com.kiyori.feature.documents

import java.io.File
import java.net.URI
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser

internal const val DOCUMENT_OFFICE_TRUNCATION_NOTICE = "文字提取已达到上限，阅读、查找、统计和 AI 仅包含已提取部分。"

internal data class DocumentOfficeOutlineItem(
    val title: String,
    val depth: Int = 0,
    val partIndex: Int = 0,
    val progressFraction: Float = 0f,
    val subtitle: String? = null,
    val readingOffset: Int? = null,
)

internal data class DocumentOfficeSearchEntry(
    val text: String,
    val locationLabel: String,
    val partIndex: Int,
    val progressFraction: Float = 0f,
    val cellAddress: String? = null,
    val readingOffset: Int? = null,
)

internal data class DocumentOfficeReadingLocation(val section: Int, val character: Int)

internal data class DocumentOfficeSearchMatch(
    val locationLabel: String,
    val snippet: String,
    val partIndex: Int,
    val progressFraction: Float = 0f,
    val cellAddress: String? = null,
    val matchStartInSnippet: Int = 0,
    val matchLength: Int = 0,
    val readingLocation: DocumentOfficeReadingLocation? = null,
    val absoluteOffset: Int? = null,
)

internal data class DocumentOfficeCellData(
    val ref: String,
    val value: String,
    val formula: String? = null,
)

internal data class DocumentOfficeRowData(
    val rowNumber: Int,
    val cells: List<DocumentOfficeCellData>,
)

internal data class DocumentOfficeSheetData(
    val index: Int,
    val name: String,
    val rows: List<DocumentOfficeRowData>,
    val totalCells: Int,
    val formulaCount: Int,
)

internal data class DocumentOfficeSlideData(
    val index: Int,
    val title: String,
    val bodyLines: List<String>,
    val notes: String,
)

internal data class DocumentOfficeStats(
    val characters: Int,
    val nonSpaceCharacters: Int,
    val words: Int,
    val paragraphs: Int = 0,
    val sheets: Int = 0,
    val cells: Int = 0,
    val formulas: Int = 0,
    val slides: Int = 0,
    val notesSlides: Int = 0,
) {
    fun summaryLines(kind: DocumentKind): List<Pair<String, String>> = when (kind) {
        DocumentKind.DOCX -> listOf(
            "总字符数" to "$characters",
            "不含空格字符" to "$nonSpaceCharacters",
            "词数 / 字数估算" to "$words",
            "有效段落数" to "$paragraphs",
        )
        DocumentKind.XLSX -> listOf(
            "工作表数" to "$sheets",
            "非空单元格" to "$cells",
            "公式数量" to "$formulas",
            "文本字符数" to "$characters",
        )
        DocumentKind.PPTX -> listOf(
            "幻灯片页数" to "$slides",
            "含备注页数" to "$notesSlides",
            "总字符数" to "$characters",
            "词数 / 字数估算" to "$words",
        )
        else -> listOf("总字符数" to "$characters")
    }
}

/**
 * 办公文档（DOCX / XLSX / PPTX）的按需轻量文本与结构索引。
 * 只在用户触发查找、AI 助手、目录大纲、统计或移动阅读视图时按需构建，不影响文件打开速度；
 * 严格复用 [DocumentZipArchive] 的压缩炸弹、路径穿越与 XXE 防护边界。
 */
internal data class DocumentOfficeTextIndex(
    val kind: DocumentKind,
    val sections: List<DocumentSection>,
    val outline: List<DocumentOfficeOutlineItem>,
    val searchEntries: List<DocumentOfficeSearchEntry>,
    val stats: DocumentOfficeStats,
    val sheets: List<DocumentOfficeSheetData> = emptyList(),
    val slides: List<DocumentOfficeSlideData> = emptyList(),
    val truncated: Boolean = false,
) {
    // 搜索和目录共用原始分段的字符坐标；不能用页进度乘分段数冒充阅读位置。
    private val readingSectionStarts by lazy {
        IntArray(sections.size + 1).also { starts ->
            sections.forEachIndexed { index, section -> starts[index + 1] = starts[index] + section.textLength }
        }
    }

    fun readingLocationAt(offset: Int): DocumentOfficeReadingLocation? {
        if (sections.isEmpty() || offset < 0 || offset > readingSectionStarts.last()) return null
        var low = 0
        var high = sections.lastIndex
        while (low < high) {
            val middle = (low + high + 1) / 2
            if (readingSectionStarts[middle] <= offset) low = middle else high = middle - 1
        }
        return DocumentOfficeReadingLocation(low, offset - readingSectionStarts[low])
    }

    fun aiContextFor(partIndex: Int, scope: String): String = when (kind) {
        DocumentKind.XLSX -> {
            if (scope == "全文") sections.joinToString("\n\n") { "【${it.title}】\n${it.text}" }
            else sections.getOrNull(partIndex)?.let { "【${it.title}】\n${it.text}" }
                ?: sections.firstOrNull()?.text.orEmpty()
        }
        DocumentKind.PPTX -> {
            if (scope == "全文") sections.joinToString("\n\n") { "【${it.title}】\n${it.text}" }
            else sections.getOrNull(partIndex)?.let { "【${it.title}】\n${it.text}" }
                ?: sections.firstOrNull()?.text.orEmpty()
        }
        DocumentKind.DOCX -> {
            if (scope == "全文") sections.joinToString("\n") { it.text }
            else sections.getOrNull(partIndex)?.text ?: sections.joinToString("\n") { it.text }
        }
        else -> sections.joinToString("\n") { it.text }
    }.let { if (truncated) "【$DOCUMENT_OFFICE_TRUNCATION_NOTICE】\n$it" else it }

    fun search(
        query: String,
        matchCase: Boolean = false,
        wholeWord: Boolean = false,
        limit: Int = 200,
        checkpoint: Runnable = Runnable {},
    ): List<DocumentOfficeSearchMatch> {
        val needle = query.trim()
        if (needle.isEmpty() || limit <= 0) return emptyList()
        val results = ArrayList<DocumentOfficeSearchMatch>()
        val pattern = DocumentLiteralSearch(needle, matchCase, wholeWord, checkpoint)
        for (entry in searchEntries) {
            checkpoint.run()
            if (results.size >= limit) break
            if (entry.text.length < needle.length) continue
            val cursor = pattern.cursor(limit - results.size, checkpoint)
            cursor.feed(entry.text)
            for (hit in cursor.finish().hits) {
                val match = DocumentMatch(hit.start.toInt(), hit.end.toInt())
                val snippetStart = DocumentTextRules.snippetStart(entry.text, match.start, 20)
                val snippetEnd = DocumentTextRules.snippetEnd(entry.text, match.end, 36)
                val prefix = if (snippetStart > 0) "…" else ""
                val suffix = if (snippetEnd < entry.text.length) "…" else ""
                val core = entry.text.substring(snippetStart, snippetEnd).replace('\n', ' ')
                results += DocumentOfficeSearchMatch(
                    locationLabel = entry.locationLabel,
                    snippet = prefix + core + suffix,
                    partIndex = entry.partIndex,
                    progressFraction = entry.progressFraction,
                    cellAddress = entry.cellAddress,
                    matchStartInSnippet = prefix.length + (match.start - snippetStart),
                    matchLength = match.end - match.start,
                    readingLocation = entry.readingOffset?.let { readingLocationAt(it + match.start) },
                    absoluteOffset = entry.readingOffset?.plus(match.start),
                )
            }
        }
        return results
    }
}

internal object DocumentOfficeTextIndexer {
    private const val MAX_TOTAL_CHARS = 1_500_000
    private const val MAX_CELLS_PER_SHEET = 30_000

    fun build(file: File, kind: DocumentKind, checkActive: () -> Unit = {}): DocumentOfficeTextIndex {
        require(kind.office) { "仅支持办公文档索引" }
        return DocumentZipArchive(file).use { zip ->
            when (kind) {
                DocumentKind.DOCX -> indexDocx(zip, checkActive)
                DocumentKind.XLSX -> indexXlsx(zip, checkActive)
                DocumentKind.PPTX -> indexPptx(zip, checkActive)
                else -> error("不支持的办公格式")
            }
        }
    }

    private fun readXml(zip: DocumentZipArchive, path: String): Document {
        val source = decodeDocumentText(zip.read(path))
        require(!source.contains("<!DOCTYPE", true) && !source.contains("<!ENTITY", true)) {
            "文档包含不支持的 XML 声明"
        }
        return Jsoup.parse(source, "", Parser.xmlParser())
    }

    private fun elements(root: Element, localName: String): List<Element> =
        root.getAllElements().filter { it.tagName().substringAfter(':') == localName }

    private fun resolvePath(base: String, relative: String, allowPackageRoot: Boolean = false): String {
        val uri = URI(null, null, base, null).resolve(relative).normalize()
        require(!uri.isAbsolute && uri.authority == null && uri.query == null && uri.fragment == null) {
            "不支持外部文档引用"
        }
        val path = uri.path.let { if (allowPackageRoot) it.removePrefix("/") else it }
        require(!path.startsWith('/') && path.split('/').none { it == ".." } && '\\' !in path) {
            "文档引用超出包范围"
        }
        return path
    }

    private fun relationships(zip: DocumentZipArchive, path: String, base: String): Map<String, String> {
        if (!zip.contains(path)) return emptyMap()
        return elements(readXml(zip, path), "Relationship")
            .filter { it.attr("TargetMode") != "External" }
            .mapNotNull { rel ->
                val target = rel.attr("Target")
                if (target.isBlank()) null else runCatching { rel.attr("Id") to resolvePath(base, target) }.getOrNull()
            }.toMap()
    }

    private fun countWords(text: String): Int {
        var count = 0
        var inAsciiWord = false
        for (ch in text) {
            when {
                Character.isIdeographic(ch.code) || ch in '\u4E00'..'\u9FFF' -> {
                    if (inAsciiWord) { count++; inAsciiWord = false }
                    count++
                }
                ch.isLetterOrDigit() || ch == '_' || ch == '\'' -> {
                    inAsciiWord = true
                }
                else -> {
                    if (inAsciiWord) { count++; inAsciiWord = false }
                }
            }
        }
        if (inAsciiWord) count++
        return count
    }

    private fun indexDocx(zip: DocumentZipArchive, checkActive: () -> Unit): DocumentOfficeTextIndex {
        checkActive()
        val root = readXml(zip, "word/document.xml")
        val paragraphs = elements(root, "p")
        val nonBlankParagraphs = ArrayList<Triple<String, Int?, Int>>()
        var totalChars = 0
        var truncated = false
        val noteReferences = LinkedHashMap<Pair<DocxNoteKind, Int>, DocxNoteReference>()
        val noteOrdinals = mutableMapOf<DocxNoteKind, Int>()
        var projectedBodyChars = 0
        for ((idx, paragraph) in paragraphs.withIndex()) {
            if (idx % 128 == 0) checkActive()
            val text = elements(paragraph, "t").joinToString("") { it.wholeText() }.trim()
            val headingDepth = if (text.isEmpty()) null else detectDocxHeadingDepth(paragraph)
            val prefixChars = (if (nonBlankParagraphs.isEmpty()) 0 else 1) +
                (if (headingDepth == null) 0 else (headingDepth + 1).coerceIn(1, 3) + 1)
            if (text.isNotEmpty() && (totalChars + text.length > MAX_TOTAL_CHARS ||
                    projectedBodyChars + prefixChars + text.length > MAX_TOTAL_CHARS)) {
                truncated = true
                break
            }
            val anchor = if (text.isEmpty()) (nonBlankParagraphs.size - 1).coerceAtLeast(0) else nonBlankParagraphs.size
            for ((elementIndex, element) in paragraph.getAllElements().withIndex()) {
                if (elementIndex % 128 == 0) checkActive()
                val kind = DocxNoteKind.entries.firstOrNull { isWordElement(element, it.reference) } ?: continue
                if (element.parents().firstOrNull { isWordElement(it, "p") } != paragraph) continue
                val id = wordAttribute(element, "id").trim().toIntOrNull()
                require(id != null) { "${kind.label}引用标识无效" }
                val ordinal = (noteOrdinals[kind] ?: 0) + 1
                noteOrdinals[kind] = ordinal
                noteReferences.putIfAbsent(kind to id, DocxNoteReference(kind, id, anchor, ordinal))
            }
            if (text.isEmpty()) continue
            nonBlankParagraphs += Triple(text, headingDepth, idx)
            totalChars += text.length
            projectedBodyChars += prefixChars + text.length
        }

        val fullText = StringBuilder()
        val outline = ArrayList<DocumentOfficeOutlineItem>()
        val searchEntries = ArrayList<DocumentOfficeSearchEntry>(nonBlankParagraphs.size)
        val totalP = nonBlankParagraphs.size.coerceAtLeast(1)
        var nonSpace = 0
        var words = 0
        var noteParagraphs = 0
        nonBlankParagraphs.forEachIndexed { index, (text, headingDepth, _) ->
            val fraction = index.toFloat() / totalP.toFloat()
            if (fullText.isNotEmpty()) fullText.append("\n")
            if (headingDepth != null) {
                fullText.append("#".repeat((headingDepth + 1).coerceIn(1, 3))).append(' ')
            }
            val readingOffset = fullText.length
            if (headingDepth != null) {
                outline += DocumentOfficeOutlineItem(
                    title = text.take(80),
                    depth = headingDepth.coerceIn(0, 4),
                    partIndex = 0,
                    progressFraction = fraction,
                    subtitle = "第 ${index + 1} 段",
                    readingOffset = readingOffset,
                )
            }
            searchEntries += DocumentOfficeSearchEntry(
                text = text,
                locationLabel = if (headingDepth != null) "标题 · ${text.take(18)}" else "第 ${index + 1} 段",
                partIndex = 0,
                progressFraction = fraction,
                readingOffset = readingOffset,
            )
            fullText.append(text)
            nonSpace += text.count { !it.isWhitespace() }
            words += countWords(text)
        }
        val notes = readDocxNotes(zip, noteReferences.values.toList(), checkActive)
        noteLoop@ for ((reference, note) in notes) {
            checkActive()
            var started = false
            for (paragraph in elements(note, "p").filter { isWordElement(it, "p") }) {
                checkActive()
                val text = docxNoteParagraphText(paragraph, checkActive)
                if (text.isEmpty()) continue
                val label = "${reference.kind.label} · 第 ${reference.ordinal} 处引用"
                val prefixLength = if (started) 1 else (if (fullText.isEmpty()) 0 else 1) + 3 + label.length + 1
                if (totalChars + text.length > MAX_TOTAL_CHARS || fullText.length + prefixLength + text.length > MAX_TOTAL_CHARS) {
                    truncated = true; break@noteLoop
                }
                if (!started) {
                    if (fullText.isNotEmpty()) fullText.append('\n')
                    fullText.append("## ").append(label).append('\n')
                    started = true
                } else fullText.append('\n')
                searchEntries += DocumentOfficeSearchEntry(text, label, 0,
                    progressFraction = reference.paragraph.toFloat() / totalP,
                    readingOffset = fullText.length)
                fullText.append(text)
                totalChars += text.length
                nonSpace += text.count { !it.isWhitespace() }
                words += countWords(text)
                noteParagraphs++
            }
        }
        val sections = if (fullText.isEmpty()) {
            listOf(DocumentSection("正文", "当前 Word 文档没有可提取的纯文本内容（可能为纯图片或扫描件）。"))
        } else {
            documentTextSections(fullText.toString(), markdown = true)
        }
        return DocumentOfficeTextIndex(
            kind = DocumentKind.DOCX,
            sections = sections,
            outline = outline,
            searchEntries = searchEntries,
            stats = DocumentOfficeStats(
                characters = totalChars,
                nonSpaceCharacters = nonSpace,
                words = words,
                paragraphs = nonBlankParagraphs.size + noteParagraphs,
            ),
            truncated = truncated,
        )
    }

    private enum class DocxNoteKind(val reference: String, val element: String, val label: String) {
        FOOTNOTE("footnoteReference", "footnote", "脚注"), ENDNOTE("endnoteReference", "endnote", "尾注"),
    }

    private data class DocxNoteReference(val kind: DocxNoteKind, val id: Int, val paragraph: Int, val ordinal: Int)

    private val wordNamespaces = setOf("http://schemas.openxmlformats.org/wordprocessingml/2006/main",
        "http://purl.oclc.org/ooxml/wordprocessingml/main")

    private fun namespace(element: Element, prefix: String): String {
        val attribute = if (prefix.isEmpty()) "xmlns" else "xmlns:$prefix"
        var owner: Element? = element
        while (owner != null) {
            if (owner.hasAttr(attribute)) return owner.attr(attribute)
            owner = owner.parent()
        }
        return ""
    }

    private fun isWordElement(element: Element, name: String): Boolean {
        val tag = element.tagName()
        return tag.substringAfter(':') == name && namespace(element, tag.substringBefore(':', "")) in wordNamespaces
    }

    private fun wordAttribute(element: Element, name: String): String {
        val matches = element.attributes().filter {
            ':' in it.key && it.key.substringAfter(':') == name && namespace(element, it.key.substringBefore(':')) in wordNamespaces
        }
        require(matches.size <= 1) { "Word 属性重复：$name" }
        return matches.firstOrNull()?.value.orEmpty()
    }

    private fun docxNoteParagraphText(paragraph: Element, checkActive: () -> Unit): String = buildString {
        for ((index, element) in paragraph.getAllElements().withIndex()) {
            if (index % 128 == 0) checkActive()
            // 文本框的嵌套段落单独遍历；同一个文字节点不能又计入外层段落。
            if (element.parents().firstOrNull { isWordElement(it, "p") } != paragraph) continue
            when {
                isWordElement(element, "t") -> append(element.wholeText())
                isWordElement(element, "tab") -> append('\t')
                isWordElement(element, "br") || isWordElement(element, "cr") -> append('\n')
            }
        }
    }.trim()

    /** 注释只能来自正文的实际关系；不扫描同名孤立 ZIP 文件，也不吞掉错误而呈现缺失的正文。 */
    private fun readDocxNotes(zip: DocumentZipArchive, references: List<DocxNoteReference>, checkActive: () -> Unit): List<Pair<DocxNoteReference, Element>> {
        if (references.isEmpty()) return emptyList()
        checkActive()
        val relationshipsRoot = readXml(zip, "word/_rels/document.xml.rels").children().singleOrNull()
        require(relationshipsRoot != null && relationshipsRoot.tagName().substringAfter(':') == "Relationships" &&
            namespace(relationshipsRoot, relationshipsRoot.tagName().substringBefore(':', "")) == "http://schemas.openxmlformats.org/package/2006/relationships") {
            "注释关系内容类型无效"
        }
        val relationships = relationshipsRoot.children().filter { it.tagName().substringAfter(':') == "Relationship" &&
            namespace(it, it.tagName().substringBefore(':', "")) == "http://schemas.openxmlformats.org/package/2006/relationships" }
        val parts = mutableMapOf<DocxNoteKind, Map<Int, Element>>()
        for (kind in references.map { it.kind }.distinct()) {
            checkActive()
            val types = setOf("http://schemas.openxmlformats.org/officeDocument/2006/relationships/${kind.element}s",
                "http://purl.oclc.org/ooxml/officeDocument/relationships/${kind.element}s")
            val matches = relationships.filter { it.attr("Type") in types }
            require(matches.size == 1) { "${kind.label}必须有唯一的包内关系" }
            val relationship = matches.single()
            require(relationship.attr("TargetMode").isEmpty() || relationship.attr("TargetMode") == "Internal") { "不支持外部${kind.label}引用" }
            val target = relationship.attr("Target")
            require(target.isNotBlank()) { "${kind.label}关系缺少目标" }
            val root = readXml(zip, resolvePath("word/document.xml", target, allowPackageRoot = true))
            require(isWordElement(root.children().singleOrNull() ?: root, "${kind.element}s")) { "${kind.label}内容类型无效" }
            val notes = mutableMapOf<Int, Element>()
            for (note in elements(root, kind.element).filter { isWordElement(it, kind.element) }) {
                checkActive()
                val type = wordAttribute(note, "type")
                if (type in setOf("separator", "continuationSeparator", "continuationNotice")) continue
                require(type.isEmpty() || type == "normal") { "${kind.label}类型无效" }
                val id = wordAttribute(note, "id").trim().toIntOrNull()
                require(id != null && notes.put(id, note) == null) { "${kind.label}标识缺失或重复" }
            }
            parts[kind] = notes
        }
        return references.map { reference ->
            checkActive()
            reference to requireNotNull(parts[reference.kind]?.get(reference.id)) { "${reference.kind.label}引用缺少对应正文" }
        }
    }

    private fun detectDocxHeadingDepth(paragraph: Element): Int? {
        val pPr = paragraph.children().firstOrNull { it.tagName().substringAfter(':') == "pPr" } ?: return null
        val outlineLvl = pPr.children().firstOrNull { it.tagName().substringAfter(':') == "outlineLvl" }
            ?.let { wordAttribute(it, "val") }?.toIntOrNull()
        if (outlineLvl != null && outlineLvl in 0..5) return outlineLvl
        val style = pPr.children().firstOrNull { it.tagName().substringAfter(':') == "pStyle" }
            ?.let { wordAttribute(it, "val") }?.trim().orEmpty()
        if (style.isEmpty()) return null
        val headingMatch = Regex("^(?:Heading|heading|标题|Title)([1-6])?$").matchEntire(style)
        if (headingMatch != null) {
            val level = headingMatch.groupValues[1].toIntOrNull() ?: 1
            return (level - 1).coerceIn(0, 5)
        }
        val numericStyle = style.toIntOrNull()
        if (numericStyle != null && numericStyle in 1..4) return numericStyle - 1
        return null
    }

    private fun indexXlsx(zip: DocumentZipArchive, checkActive: () -> Unit): DocumentOfficeTextIndex {
        checkActive()
        val shared = if (zip.contains("xl/sharedStrings.xml")) {
            elements(readXml(zip, "xl/sharedStrings.xml"), "si").map { si ->
                elements(si, "t").joinToString("") { it.wholeText() }
            }
        } else emptyList()
        val targets = relationships(zip, "xl/_rels/workbook.xml.rels", "xl/workbook.xml")
        val sheetElements = elements(readXml(zip, "xl/workbook.xml"), "sheet")
        val sheets = ArrayList<DocumentOfficeSheetData>(sheetElements.size)
        val sections = ArrayList<DocumentSection>(sheetElements.size)
        val outline = ArrayList<DocumentOfficeOutlineItem>(sheetElements.size)
        val searchEntries = ArrayList<DocumentOfficeSearchEntry>()
        var totalChars = 0
        var totalNonSpace = 0
        var totalCells = 0
        var totalFormulas = 0
        var truncated = false

        sheetElements.forEachIndexed { sheetIndex, sheetElement ->
            checkActive()
            val sheetName = sheetElement.attr("name").ifBlank { "工作表 ${sheetIndex + 1}" }
            val path = targets[sheetElement.attr("r:id")]
            val rows = ArrayList<DocumentOfficeRowData>()
            val sheetText = StringBuilder()
            var sheetCells = 0
            var sheetFormulas = 0
            if (path != null && zip.contains(path)) {
                val sheetDoc = readXml(zip, path)
                for (rowElement in elements(sheetDoc, "row")) {
                    if (sheetCells >= MAX_CELLS_PER_SHEET || totalChars >= MAX_TOTAL_CHARS) {
                        truncated = true
                        break
                    }
                    val rowNumber = rowElement.attr("r").toIntOrNull() ?: (rows.size + 1)
                    val cells = ArrayList<DocumentOfficeCellData>()
                    for (cell in elements(rowElement, "c")) {
                        val ref = cell.attr("r").ifBlank { continue }
                        val raw = elements(cell, "v").firstOrNull()?.text().orEmpty()
                        val value = when (cell.attr("t")) {
                            "s" -> shared.getOrNull(raw.toIntOrNull() ?: -1).orEmpty()
                            "inlineStr" -> elements(cell, "t").joinToString("") { it.wholeText() }
                            "b" -> if (raw == "1") "TRUE" else "FALSE"
                            else -> raw
                        }.trim()
                        val formula = elements(cell, "f").firstOrNull()?.text()?.trim()?.takeIf { it.isNotEmpty() }
                        if (value.isEmpty() && formula == null) continue
                        val display = value.ifEmpty { "=${formula.orEmpty()}" }
                        cells += DocumentOfficeCellData(ref, display, formula)
                        sheetCells++
                        totalCells++
                        if (formula != null) {
                            sheetFormulas++
                            totalFormulas++
                        }
                        if (totalChars + display.length <= MAX_TOTAL_CHARS) {
                            totalChars += display.length
                            totalNonSpace += display.count { !it.isWhitespace() }
                            searchEntries += DocumentOfficeSearchEntry(
                                text = display + (formula?.let { " (=$it)" } ?: ""),
                                locationLabel = "$sheetName · $ref",
                                partIndex = sheetIndex,
                                cellAddress = ref,
                            )
                        } else {
                            truncated = true
                        }
                    }
                    if (cells.isNotEmpty()) {
                        rows += DocumentOfficeRowData(rowNumber, cells)
                        if (sheetText.length < 180_000) {
                            if (sheetText.isNotEmpty()) sheetText.append('\n')
                            sheetText.append("第 $rowNumber 行: ")
                            sheetText.append(cells.joinToString(" | ") { "${it.ref}=${it.value}" })
                        }
                    }
                }
            }
            sheets += DocumentOfficeSheetData(sheetIndex, sheetName, rows, sheetCells, sheetFormulas)
            outline += DocumentOfficeOutlineItem(
                title = sheetName,
                depth = 0,
                partIndex = sheetIndex,
                subtitle = "${rows.size} 行 · $sheetCells 个单元格" + if (sheetFormulas > 0) " · $sheetFormulas 个公式" else "",
            )
            sections += DocumentSection(
                title = sheetName,
                text = sheetText.toString().ifBlank { "当前工作表无文本单元格。" },
            )
        }

        return DocumentOfficeTextIndex(
            kind = DocumentKind.XLSX,
            sections = sections.ifEmpty { listOf(DocumentSection("工作表", "暂无数据")) },
            outline = outline,
            searchEntries = searchEntries,
            stats = DocumentOfficeStats(
                characters = totalChars,
                nonSpaceCharacters = totalNonSpace,
                words = totalCells,
                sheets = sheets.size,
                cells = totalCells,
                formulas = totalFormulas,
            ),
            sheets = sheets,
            truncated = truncated,
        )
    }

    private fun indexPptx(zip: DocumentZipArchive, checkActive: () -> Unit): DocumentOfficeTextIndex {
        checkActive()
        val targets = relationships(zip, "ppt/_rels/presentation.xml.rels", "ppt/presentation.xml")
        val slideRefs = elements(readXml(zip, "ppt/presentation.xml"), "sldId")
        val slides = ArrayList<DocumentOfficeSlideData>(slideRefs.size)
        val sections = ArrayList<DocumentSection>(slideRefs.size)
        val outline = ArrayList<DocumentOfficeOutlineItem>(slideRefs.size)
        val searchEntries = ArrayList<DocumentOfficeSearchEntry>()
        var totalChars = 0
        var totalNonSpace = 0
        var totalWords = 0
        var notesCount = 0
        var truncated = false

        slideRefs.forEachIndexed { index, slideRef ->
            checkActive()
            val slidePath = targets[slideRef.attr("r:id")]
            val lines = ArrayList<String>()
            var notes = ""
            if (slidePath != null && zip.contains(slidePath)) {
                val slideDoc = readXml(zip, slidePath)
                for (p in elements(slideDoc, "p")) {
                    val line = elements(p, "t").joinToString("") { it.wholeText() }.trim()
                    if (line.isNotEmpty()) lines += line
                }
                val relsPath = slidePath.substringBeforeLast('/') + "/_rels/" + slidePath.substringAfterLast('/') + ".rels"
                val slideRels = relationships(zip, relsPath, slidePath)
                val notesPath = slideRels.values.firstOrNull { it.contains("notesSlides/") && zip.contains(it) }
                if (notesPath != null) {
                    val notesDoc = readXml(zip, notesPath)
                    notes = elements(notesDoc, "p")
                        .map { p -> elements(p, "t").joinToString("") { it.wholeText() }.trim() }
                        .filter { it.isNotEmpty() }
                        .joinToString("\n")
                    if (notes.isNotBlank()) notesCount++
                }
            }
            val title = lines.firstOrNull()?.take(60)?.ifBlank { null } ?: "第 ${index + 1} 页幻灯片"
            val body = if (lines.size > 1) lines.drop(1) else emptyList()
            slides += DocumentOfficeSlideData(index, title, body, notes)
            val combined = buildString {
                if (lines.isNotEmpty()) append(lines.joinToString("\n"))
                if (notes.isNotBlank()) {
                    if (isNotEmpty()) append("\n\n[演讲者备注]\n")
                    append(notes)
                }
            }
            if (totalChars + combined.length <= MAX_TOTAL_CHARS) {
                totalChars += combined.length
                totalNonSpace += combined.count { !it.isWhitespace() }
                totalWords += countWords(combined)
                if (combined.isNotBlank()) {
                    searchEntries += DocumentOfficeSearchEntry(
                        text = combined,
                        locationLabel = "第 ${index + 1} 页 · ${title.take(18)}",
                        partIndex = index,
                        progressFraction = index.toFloat() / slideRefs.size.coerceAtLeast(1).toFloat(),
                    )
                }
            } else {
                truncated = true
            }
            outline += DocumentOfficeOutlineItem(
                title = title,
                depth = 0,
                partIndex = index,
                progressFraction = index.toFloat() / slideRefs.size.coerceAtLeast(1).toFloat(),
                subtitle = if (notes.isNotBlank()) "第 ${index + 1} 页 · 含备注" else "第 ${index + 1} 页",
            )
            sections += DocumentSection(
                title = "第 ${index + 1} 页 · $title",
                text = combined.ifBlank { "本页没有可提取的文字。" },
            )
        }

        return DocumentOfficeTextIndex(
            kind = DocumentKind.PPTX,
            sections = sections.ifEmpty { listOf(DocumentSection("演示文稿", "暂无幻灯片")) },
            outline = outline,
            searchEntries = searchEntries,
            stats = DocumentOfficeStats(
                characters = totalChars,
                nonSpaceCharacters = totalNonSpace,
                words = totalWords,
                slides = slides.size,
                notesSlides = notesCount,
            ),
            slides = slides,
            truncated = truncated,
        )
    }
}
