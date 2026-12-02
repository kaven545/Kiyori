package com.kiyori.feature.documents

import java.io.File
import java.net.URI
import kotlin.math.max
import kotlin.math.min
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser

internal data class DocumentOfficeOutlineItem(
    val title: String,
    val depth: Int = 0,
    val partIndex: Int = 0,
    val progressFraction: Float = 0f,
    val subtitle: String? = null,
)

internal data class DocumentOfficeSearchEntry(
    val text: String,
    val locationLabel: String,
    val partIndex: Int,
    val progressFraction: Float = 0f,
    val cellAddress: String? = null,
)

internal data class DocumentOfficeSearchMatch(
    val locationLabel: String,
    val snippet: String,
    val partIndex: Int,
    val progressFraction: Float = 0f,
    val cellAddress: String? = null,
    val matchStartInSnippet: Int = 0,
    val matchLength: Int = 0,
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
    }

    fun search(
        query: String,
        matchCase: Boolean = false,
        wholeWord: Boolean = false,
        limit: Int = 200,
    ): List<DocumentOfficeSearchMatch> {
        val needle = query.trim()
        if (needle.isEmpty() || limit <= 0) return emptyList()
        val results = ArrayList<DocumentOfficeSearchMatch>()
        val searchSpec = DocumentSearch(query = needle, matchCase = matchCase, wholeWord = wholeWord)
        for (entry in searchEntries) {
            if (results.size >= limit) break
            val found = findDocumentMatches(entry.text, searchSpec, limit = limit - results.size)
            for (match in found.matches) {
                if (results.size >= limit) break
                val snippetStart = max(0, match.start - 20)
                val snippetEnd = min(entry.text.length, match.end + 36)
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

    private fun resolvePath(base: String, relative: String): String {
        val uri = URI(null, null, base, null).resolve(relative).normalize()
        require(!uri.isAbsolute && uri.authority == null && uri.query == null && uri.fragment == null) {
            "不支持外部文档引用"
        }
        val path = uri.path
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
        for ((idx, paragraph) in paragraphs.withIndex()) {
            if (idx % 128 == 0) checkActive()
            val text = elements(paragraph, "t").joinToString("") { it.wholeText() }.trim()
            if (text.isEmpty()) continue
            if (totalChars + text.length > MAX_TOTAL_CHARS) {
                truncated = true
                break
            }
            val headingDepth = detectDocxHeadingDepth(paragraph)
            nonBlankParagraphs += Triple(text, headingDepth, idx)
            totalChars += text.length
        }

        val fullText = StringBuilder()
        val outline = ArrayList<DocumentOfficeOutlineItem>()
        val searchEntries = ArrayList<DocumentOfficeSearchEntry>(nonBlankParagraphs.size)
        val totalP = nonBlankParagraphs.size.coerceAtLeast(1)
        var nonSpace = 0
        var words = 0
        nonBlankParagraphs.forEachIndexed { index, (text, headingDepth, _) ->
            val fraction = index.toFloat() / totalP.toFloat()
            if (headingDepth != null) {
                outline += DocumentOfficeOutlineItem(
                    title = text.take(80),
                    depth = headingDepth.coerceIn(0, 4),
                    partIndex = 0,
                    progressFraction = fraction,
                    subtitle = "第 ${index + 1} 段",
                )
            }
            searchEntries += DocumentOfficeSearchEntry(
                text = text,
                locationLabel = if (headingDepth != null) "标题 · ${text.take(18)}" else "第 ${index + 1} 段",
                partIndex = 0,
                progressFraction = fraction,
            )
            if (fullText.isNotEmpty()) fullText.append("\n")
            if (headingDepth != null) {
                fullText.append("#".repeat((headingDepth + 1).coerceIn(1, 3))).append(' ')
            }
            fullText.append(text)
            nonSpace += text.count { !it.isWhitespace() }
            words += countWords(text)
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
                paragraphs = nonBlankParagraphs.size,
            ),
            truncated = truncated,
        )
    }

    private fun detectDocxHeadingDepth(paragraph: Element): Int? {
        val pPr = paragraph.children().firstOrNull { it.tagName().substringAfter(':') == "pPr" } ?: return null
        val outlineLvl = pPr.children().firstOrNull { it.tagName().substringAfter(':') == "outlineLvl" }
            ?.attr("w:val")?.toIntOrNull()
        if (outlineLvl != null && outlineLvl in 0..5) return outlineLvl
        val style = pPr.children().firstOrNull { it.tagName().substringAfter(':') == "pStyle" }
            ?.attr("w:val")?.trim().orEmpty()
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
