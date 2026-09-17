package com.ai.assistance.operit.ui.features.documents

import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser
import java.io.File
import java.net.URI
import java.util.zip.ZipFile

/** 只在内存解析受限条目，不解压到路径、不执行脚本、不解析外部实体或网络资源。 */
internal class DocumentArchiveReader(file: File, private val textLimit: Int = DOCUMENT_READ_LIMIT) : AutoCloseable {
    private val zip = ZipFile(file)
    private var consumed = 0L
    private var remainingText = textLimit

    // 共享字符串可被大量单元格重复引用；解压预算不能代替最终文字预算。
    private fun <T> Iterable<T>.joinText(separator: String, transform: (T) -> String): String {
        val output = StringBuilder()
        forEachIndexed { index, value ->
            val part = transform(value)
            val delimiter = if (index == 0) "" else separator
            require(part.length.toLong() + delimiter.length + output.length <= remainingText) { "文档展开文字超过阅读上限" }
            output.append(delimiter).append(part)
        }
        return output.toString()
    }

    private fun sections(text: String): List<DocumentSection> {
        require(text.length <= remainingText) { "文档展开文字超过阅读上限" }
        remainingText -= text.length
        return documentTextSections(text)
    }

    init {
        try {
            val names = HashSet<String>()
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val name = entries.nextElement().name
                require(names.size < 10000) { "压缩包条目过多" }
                require(names.add(name)) { "压缩包有重复条目" }
                require(!name.startsWith('/') && '\\' !in name && name.split('/').none { it == ".." }) { "压缩包包含不安全路径" }
            }
        } catch (failure: Exception) { zip.close(); throw failure }
    }

    private fun read(path: String): String {
        val entry = requireNotNull(zip.getEntry(path)) { "文档缺少必要内容：$path" }
        require(entry.size in 0..DOCUMENT_READ_LIMIT.toLong()) { "文档条目超过读取上限" }
        val bytes = zip.getInputStream(entry).use { input ->
            val output = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                consumed += n
                require(consumed <= DOCUMENT_FILE_LIMIT && output.size() + n <= DOCUMENT_READ_LIMIT) { "文档解压内容超过读取上限" }
                output.write(buffer, 0, n)
            }
            output.toByteArray()
        }
        return decodeDocumentText(bytes)
    }

    private fun xml(path: String): Document {
        val source = read(path)
        require(!source.contains("<!DOCTYPE", true) && !source.contains("<!ENTITY", true)) { "文档包含不支持的 XML 声明" }
        return Jsoup.parse(source, "", Parser.xmlParser())
    }

    private fun elements(root: Element, name: String) = root.getAllElements().filter { it.tagName().substringAfter(':') == name }

    private fun resolve(base: String, relative: String): String {
        val uri = URI(null, null, base, null).resolve(relative).normalize()
        require(!uri.isAbsolute && uri.authority == null && uri.query == null && uri.fragment == null) { "不支持外部文档引用" }
        val path = uri.path
        require(!path.startsWith('/') && path.split('/').none { it == ".." } && '\\' !in path) { "文档引用超出包范围" }
        return path
    }

    fun read(kind: DocumentKind): DocumentContent = when (kind) {
        DocumentKind.EPUB -> epub()
        DocumentKind.DOCX -> {
            val root = xml("word/document.xml")
            val text = elements(root, "p").joinText("\n") { paragraph ->
                elements(paragraph, "t").joinText("") { it.wholeText() }
            }
            DocumentContent(sections(text), notice = "结构文字阅读，不代表原始排版；图片、公式、页眉等请通过办公套件预览。")
        }
        DocumentKind.PPTX -> presentation()
        DocumentKind.XLSX -> spreadsheet()
        else -> error("不是支持的文档压缩包")
    }

    private fun epub(): DocumentContent {
        require(zip.getEntry("META-INF/encryption.xml") == null) { "此 EPUB 含加密资源，当前无法读取" }
        val root = elements(xml("META-INF/container.xml"), "rootfile").firstOrNull()
        val packagePath = resolve("", requireNotNull(root).attr("full-path"))
        val book = xml(packagePath)
        val manifestItems = elements(book, "item")
        val manifest = manifestItems.associateBy { it.attr("id") }
        require(manifest.size == manifestItems.size && manifest.keys.none { it.isBlank() }) { "EPUB 清单标识重复或为空" }
        val navigation = DocumentEpubNavigation.read(book, packagePath, ::read)
        val requestedAnchors = navigation.mapNotNull { it.target }.groupBy { it.path }
        val targets = mutableMapOf<DocumentEpubReference, Pair<Int, Int>>()
        var sectionCount = 0
        val sections = elements(book, "itemref").flatMapIndexed { index, ref ->
            val item = requireNotNull(manifest[ref.attr("idref")]) { "EPUB 章节引用缺失" }
            require(item.attr("media-type") in setOf("application/xhtml+xml", "text/html")) { "EPUB 章节类型不支持" }
            val path = resolve(packagePath, item.attr("href"))
            require(DocumentEpubReference(path, null) !in targets) { "EPUB 阅读顺序包含重复章节" }
            val html = Jsoup.parse(read(path))
            html.select("script,style,noscript,iframe,object,svg").remove()
            html.select("br").forEach { it.before("\n") }
            html.select("p,div,h1,h2,h3,h4,h5,h6,li").forEach { it.after("\n") }
            val title = (html.selectFirst("h1,h2,h3")?.text()?.take(120)?.takeIf { it.isNotBlank() } ?: "第 ${index + 1} 节") +
                if (ref.attr("linear") == "no") " · 补充内容" else ""
            val projection = DocumentEpubNavigation.project(html.body(), requestedAnchors[path].orEmpty().mapNotNull { it.fragment }.toSet())
            val chapterSections = sections(projection.text).mapIndexed { part, section ->
                section.copy(title = if (part == 0) title else "$title · ${part + 1}")
            }
            targets[DocumentEpubReference(path, null)] = sectionCount to 0
            val starts = IntArray(chapterSections.size)
            for (part in 1 until starts.size) starts[part] = starts[part - 1] + chapterSections[part - 1].text.length
            projection.anchors.forEach { (anchor, offset) ->
                val found = starts.binarySearch(offset)
                val part = (if (found >= 0) found else -found - 2).coerceAtLeast(0)
                targets[DocumentEpubReference(path, anchor)] = sectionCount + part to (offset - starts[part])
            }
            sectionCount += chapterSections.size
            chapterSections
        }
        require(sections.isNotEmpty()) { "EPUB 没有可读章节" }
        val outline = navigation.map { item ->
            val target = item.target?.let { requireNotNull(targets[it]) { "EPUB 目录指向不存在的章节或锚点" } }
            DocumentOutlineEntry(item.title, target?.first, target?.second ?: 0, item.depth)
        }
        return DocumentContent(sections, notice = "按书籍章节顺序阅读文字；此视图不呈现图片、交互内容与原书样式。", outline = outline)
    }

    private fun relationships(path: String, base: String): Map<String, String> =
        elements(xml(path), "Relationship").filter { it.attr("TargetMode") != "External" }
            .associate { it.attr("Id") to resolve(base, it.attr("Target")) }

    private fun presentation(): DocumentContent {
        val targets = relationships("ppt/_rels/presentation.xml.rels", "ppt/presentation.xml")
        val slides = elements(xml("ppt/presentation.xml"), "sldId")
        val sections = slides.flatMapIndexed { index, slide ->
            val path = requireNotNull(targets[slide.attr("r:id")]) { "幻灯片引用缺失" }
            val text = elements(xml(path), "p").joinText("\n") { p -> elements(p, "t").joinText("") { it.wholeText() } }
            sections(text.takeIf { it.isNotBlank() } ?: "本页没有可提取的文字").mapIndexed { part, section ->
                section.copy(title = "幻灯片 ${index + 1}" + if (part > 0) " · ${part + 1}" else "")
            }
        }
        require(sections.isNotEmpty()) { "没有幻灯片" }
        return DocumentContent(sections, notice = "按幻灯片顺序显示文字；图片、布局与动画请通过办公套件检查。")
    }

    private fun spreadsheet(): DocumentContent {
        val shared = if (zip.getEntry("xl/sharedStrings.xml") != null) elements(xml("xl/sharedStrings.xml"), "si")
            .map { elements(it, "t").joinText("") { t -> t.wholeText() } } else emptyList()
        val targets = relationships("xl/_rels/workbook.xml.rels", "xl/workbook.xml")
        val sections = elements(xml("xl/workbook.xml"), "sheet").flatMap { sheet ->
            val path = requireNotNull(targets[sheet.attr("r:id")]) { "工作表引用缺失" }
            val text = elements(xml(path), "row").joinText("\n") { row ->
                elements(row, "c").joinText("  |  ") { cell ->
                    val raw = elements(cell, "v").firstOrNull()?.text().orEmpty()
                    val value = when (cell.attr("t")) {
                        "s" -> shared.getOrNull(raw.toIntOrNull() ?: -1) ?: error("共享字符串引用无效")
                        "inlineStr" -> elements(cell, "t").joinText("") { it.wholeText() }
                        else -> raw
                    }
                    val formula = elements(cell, "f").firstOrNull()?.text()
                    "${cell.attr("r")}: $value" + if (formula != null) " [公式 =$formula；缓存值未重算]" else ""
                }
            }
            sections(text).mapIndexed { index, section -> section.copy(title = sheet.attr("name") + if (index > 0) " · ${index + 1}" else "") }
        }
        require(sections.isNotEmpty()) { "没有工作表" }
        return DocumentContent(sections, notice = "显示单元格地址、存储值及公式；日期可能显示序列值，不计算公式或呈现图表。")
    }

    override fun close() = zip.close()
}
