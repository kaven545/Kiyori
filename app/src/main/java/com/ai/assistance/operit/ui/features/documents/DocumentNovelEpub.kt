package com.ai.assistance.operit.ui.features.documents

import java.io.File
import java.io.InputStreamReader
import java.io.PushbackInputStream
import java.io.Reader
import java.io.StringReader
import javax.xml.parsers.SAXParserFactory
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler

/** EPUB spine 内容用 SAX 连续投影到磁盘。单章和全书都不进入一个大 String/DOM。 */
internal fun readDocumentNovelEpub(file: File, store: File, checkActive: () -> Unit = {}): DocumentContent {
    val writer = DocumentNovelWriter(store)
    try {
        val targets = HashMap<DocumentEpubReference, Pair<Int, Int>>()
        val images = HashMap<Int, DocumentNovelImage>()
        lateinit var navigation: List<DocumentEpubNavigationItem>
        DocumentZipArchive(file, Long.MAX_VALUE, Long.MAX_VALUE, Int.MAX_VALUE).use { zip ->
            require(!zip.contains("META-INF/encryption.xml")) { "此 EPUB 含加密资源，当前无法读取" }
            fun read(path: String) = decodeDocumentText(zip.read(path))
            fun xml(path: String): org.jsoup.nodes.Document {
                val source = read(path)
                require(!source.contains("<!DOCTYPE", true) && !source.contains("<!ENTITY", true)) { "EPUB 包结构包含不支持的 XML 声明" }
                return Jsoup.parse(source, "", Parser.xmlParser())
            }
            fun elements(root: org.jsoup.nodes.Document, name: String) = root.getAllElements().filter { it.tagName().substringAfter(':') == name }
            val root = requireNotNull(elements(xml("META-INF/container.xml"), "rootfile").firstOrNull()) { "EPUB 缺少包入口" }
            val packagePath = DocumentEpubNavigation.reference("", root.attr("full-path")).path
            val book = xml(packagePath)
            val items = elements(book, "item")
            val manifest = items.associateBy { it.attr("id") }
            require(manifest.size == items.size && manifest.keys.none { it.isBlank() }) { "EPUB 清单标识重复或为空" }
            navigation = DocumentEpubNavigation.read(book, packagePath, ::read, entryLimit = Int.MAX_VALUE)
            val requested = navigation.mapNotNull { it.target }.groupBy { it.path }
            val imagePaths = items.filter { it.attr("media-type") in setOf("image/jpeg", "image/png", "image/gif", "image/webp") }
                .map { DocumentEpubNavigation.reference(packagePath, it.attr("href")).path }.toSet()
            writer.use {
                elements(book, "itemref").forEachIndexed { index, ref ->
                    checkActive()
                    val item = requireNotNull(manifest[ref.attr("idref")]) { "EPUB 章节引用缺失" }
                    require(item.attr("media-type") in setOf("application/xhtml+xml", "text/html")) { "EPUB 章节类型不支持" }
                    val path = DocumentEpubNavigation.reference(packagePath, item.attr("href")).path
                    val reference = DocumentEpubReference(path, null)
                    require(reference !in targets) { "EPUB 阅读顺序包含重复章节" }
                    val name = navigation.firstOrNull { it.target?.path == path }?.title ?: "第 ${index + 1} 节"
                    writer.chapter(name + if (ref.attr("linear") == "no") " · 补充内容" else "")
                    targets[reference] = writer.location()
                    val anchors = requested[path].orEmpty().mapNotNull { it.fragment }.toSet()
                    zip.open(path).use { stream ->
                        val input = PushbackInputStream(stream, 3)
                        val prefix = ByteArray(3)
                        val count = input.read(prefix)
                        if (count > 0) input.unread(prefix, 0, count)
                        val charset = when {
                            prefix[0] == 0xff.toByte() && prefix[1] == 0xfe.toByte() -> Charsets.UTF_16LE
                            prefix[0] == 0xfe.toByte() && prefix[1] == 0xff.toByte() -> Charsets.UTF_16BE
                            else -> Charsets.UTF_8
                        }
                        val factory = SAXParserFactory.newInstance().apply { isNamespaceAware = true }
                        val parser = factory.newSAXParser().xmlReader
                        parser.setFeature("http://xml.org/sax/features/external-general-entities", false)
                        parser.setFeature("http://xml.org/sax/features/external-parameter-entities", false)
                        parser.entityResolver = org.xml.sax.EntityResolver { _, _ -> InputSource(StringReader("")) }
                        var depth = 0
                        var body = false
                        var hidden = 0
                        var spacePending = false
                        var last: Char? = null
                        fun emit(char: Char) { writer.append(char); last = char }
                        fun line() { spacePending = false; if (last != null && last != '\n') emit('\n') }
                        val blocks = setOf("p", "div", "section", "h1", "h2", "h3", "h4", "h5", "h6", "li", "blockquote", "tr")
                        parser.contentHandler = object : DefaultHandler() {
                            override fun startElement(uri: String?, local: String?, qName: String?, attrs: Attributes) {
                                checkActive()
                                require(++depth <= 256) { "EPUB 正文嵌套过深" }
                                val tag = (local?.takeIf { it.isNotEmpty() } ?: qName.orEmpty().substringAfter(':')).lowercase()
                                if (tag == "body") body = true
                                if (!body) return
                                if (hidden > 0 || tag in setOf("script", "style", "noscript", "iframe", "object", "svg")) { hidden++; return }
                                if (tag in blocks || tag == "br") line()
                                listOfNotNull(attrs.getValue("id"), attrs.getValue("name").takeIf { tag == "a" }).distinct().filter { it in anchors }.forEach { anchor ->
                                    require(targets.put(DocumentEpubReference(path, anchor), writer.location()) == null) { "EPUB 章节包含重复锚点" }
                                }
                                if (tag == "img") {
                                    val alt = attrs.getValue("alt").orEmpty().trim()
                                    val src = attrs.getValue("src").orEmpty()
                                    val external = src.startsWith("//") || (src.isNotBlank() && java.net.URI(src).isAbsolute)
                                    val imagePath = if (src.isNotBlank() && !external) DocumentEpubNavigation.reference(path, src).path else null
                                    line()
                                    if (imagePath != null && imagePath in imagePaths) {
                                        // 图片独立成为惰性列表项，不能在一个章节项中同时解码几十张插图。
                                        writer.flush()
                                        images[writer.location().first] = DocumentNovelImage(file, imagePath, alt.ifBlank { "书内插图" })
                                        writer.append("[图片：${alt.ifBlank { "书内插图" }}]\n")
                                        writer.flush()
                                        last = '\n'
                                    } else {
                                        writer.append(if (external) "[外部图片未加载：${alt.ifBlank { "书内外链" }}]"
                                            else "[图片：${alt.ifBlank { "此图片格式暂不支持" }}]")
                                        emit('\n')
                                    }
                                }
                            }
                            override fun characters(chars: CharArray, start: Int, length: Int) {
                                checkActive()
                                if (!body || hidden > 0) return
                                for (i in start until start + length) {
                                    val char = chars[i]
                                    if (char == ' ' || char == '\n' || char == '\r' || char == '\t') spacePending = true
                                    else {
                                        if (spacePending && last != null && last != '\n') emit(' ')
                                        spacePending = false
                                        emit(char)
                                    }
                                }
                            }
                            override fun endElement(uri: String?, local: String?, qName: String?) {
                                val tag = (local?.takeIf { it.isNotEmpty() } ?: qName.orEmpty().substringAfter(':')).lowercase()
                                if (body && hidden > 0) hidden--
                                else if (body && tag in blocks) line()
                                if (tag == "body") body = false
                                depth--
                            }
                        }
                        parser.errorHandler = object : DefaultHandler() {
                            override fun error(e: org.xml.sax.SAXParseException) { throw e }
                            override fun fatalError(e: org.xml.sax.SAXParseException) { throw e }
                        }
                        DocumentEpubXmlReader(InputStreamReader(input, charset.newDecoder()).buffered()).use { reader ->
                            parser.parse(InputSource(reader))
                        }
                    }
                    // 无文字的资源仍保留可定位的占位，目录不能错指向下一章。
                    if (writer.location() == targets[reference]) writer.append("本节没有文字内容。\n")
                    writer.flush()
                }
            }
        }
        require(writer.sections.isNotEmpty()) { "EPUB 没有可读章节" }
        val outline = if (navigation.isEmpty()) writer.outline else navigation.map { entry ->
            val target = entry.target?.let { requireNotNull(targets[it]) { "EPUB 目录指向不存在的章节或锚点" } }
            // 尾锚点可能恰好落在最后一个磁盘分片之后，钳制到该分片末尾。
            val section = target?.first?.coerceAtMost(writer.sections.lastIndex)
            DocumentOutlineEntry(entry.title, section,
                if (target != null && target.first > writer.sections.lastIndex) writer.sections.last().textLength else target?.second ?: 0, entry.depth)
        }
        return DocumentContent(writer.sections.mapIndexed { index, section -> section.copy(image = images[index]) },
            notice = "EPUB · 文字与包内插图按需加载，原书 CSS 与交互内容不执行。", outline = outline)
    } catch (failure: Exception) {
        runCatching { writer.close() }
        store.delete()
        throw failure
    }
}

/** 只把 HTML 命名实体转成字符引用，去掉外部公共 DTD；内部实体声明明确拒绝。
 * 缓冲仅限一个标记，避免为了兼容 EPUB 2 把整章 HTML 装入内存。
 */
internal class DocumentEpubXmlReader(private val source: Reader) : Reader() {
    private var replacement = ""
    private var index = 0
    private var first = true
    private var literalEnd: String? = null
    private var tail = ""
    override fun read(buffer: CharArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        var count = 0
        while (count < length) {
            if (index < replacement.length) { buffer[offset + count++] = replacement[index++]; continue }
            val next = source.read()
            if (next < 0) break
            val char = next.toChar()
            if (first) { first = false; if (char == '\uFEFF') continue }
            if (literalEnd != null) {
                buffer[offset + count++] = char
                tail = (tail + char).takeLast(3)
                if (tail == literalEnd) { literalEnd = null; tail = "" }
                continue
            }
            if (char == '&') {
                val entity = StringBuilder("&")
                while (entity.length < 40) {
                    val value = source.read(); if (value < 0) break
                    entity.append(value.toChar())
                    if (value.toChar() == ';' || value.toChar().isWhitespace()) break
                }
                val raw = entity.toString()
                val decoded = Parser.unescapeEntities(raw, false)
                replacement = if (raw == decoded || raw.startsWith("&#")) raw else decoded.codePoints().toArray().joinToString("") { "&#$it;" }
            } else if (char == '<') {
                val token = StringBuilder("<")
                val value = source.read()
                if (value >= 0) token.append(value.toChar())
                if (value == '!'.code) {
                    // 仅读取声明前缀；普通注释/CDATA 由 SAX 正常处理。
                    repeat(7) { val c = source.read(); if (c >= 0) token.append(c.toChar()) }
                    if (token.toString().startsWith("<!DOCTYPE", true)) {
                        var quote: Char? = null
                        while (true) {
                            val c = source.read(); require(c >= 0 && token.length < 8192) { "EPUB DTD 声明无效" }
                            val ch = c.toChar(); token.append(ch)
                            if (quote != null) { if (ch == quote) quote = null }
                            else when (ch) { '\'', '"' -> quote = ch; '[' -> throw IllegalArgumentException("EPUB 不支持内部实体声明"); '>' -> break }
                        }
                        replacement = ""
                    } else {
                        require(!token.toString().startsWith("<!ENTITY", true)) { "EPUB 不支持实体声明" }
                        replacement = token.toString()
                        literalEnd = when {
                            replacement.startsWith("<!--") && !replacement.contains("-->") -> "-->"
                            replacement == "<![CDATA[" -> "]]>"
                            else -> null
                        }
                        tail = replacement.takeLast(3)
                    }
                } else replacement = token.toString()
            } else { buffer[offset + count++] = char; continue }
            index = 0
        }
        return if (count == 0) -1 else count
    }
    override fun close() = source.close()
}
