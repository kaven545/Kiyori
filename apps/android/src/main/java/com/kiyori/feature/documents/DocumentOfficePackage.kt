package com.kiyori.feature.documents

import java.io.File
import java.io.StringReader
import java.net.URI
import java.nio.ByteBuffer
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.SAXParseException
import org.xml.sax.helpers.DefaultHandler

internal enum class DocumentOfficeFormat(val extension: String, val kind: DocumentKind, val type: DocumentOfficeType,
    val mainContentType: String) {
    DOCX("docx", DocumentKind.DOCX, DocumentOfficeType.WRITER, "application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"),
    XLSX("xlsx", DocumentKind.XLSX, DocumentOfficeType.CALC, "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"),
    PPTX("pptx", DocumentKind.PPTX, DocumentOfficeType.IMPRESS, "application/vnd.openxmlformats-officedocument.presentationml.presentation.main+xml");

    companion object {
        fun forKind(kind: DocumentKind): DocumentOfficeFormat = requireNotNull(entries.firstOrNull { it.kind == kind }) {
            "原生办公工作副本只接受 DOCX、XLSX、PPTX"
        }
    }
}

/** 检查 OPC 包身份和全部 ZIP 字节，不把文字抽取当作 native 可打开或对象保真证明。 */
internal fun validateDocumentOfficePackage(file: File, format: DocumentOfficeFormat) {
    DocumentZipArchive(file, DOCUMENT_FILE_LIMIT.toLong(), 256L * 1024 * 1024).use { zip ->
        val relationships = officePackageXml(zip.read("_rels/.rels", 1024 * 1024))
        val relNs = "http://schemas.openxmlformats.org/package/2006/relationships"
        require(relationships.localName == "Relationships" && relationships.namespaceURI == relNs) { "办公包根关系无效" }
        val main = childElements(relationships).filter {
            it.localName == "Relationship" && it.namespaceURI == relNs && it.getAttribute("Type") in setOf(
                "http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument",
                "http://purl.oclc.org/ooxml/officeDocument/relationships/officeDocument")
        }.singleOrNull()
        requireNotNull(main) { "办公包必须有唯一主文档关系" }
        require(main.getAttribute("TargetMode") in setOf("", "Internal")) { "办公包主文档不能引用外部资源" }
        val part = officePackagePart(main.getAttribute("Target"))
        require(zip.contains(part)) { "办公包缺少主文档" }

        val types = officePackageXml(zip.read("[Content_Types].xml", 1024 * 1024))
        val typesNs = "http://schemas.openxmlformats.org/package/2006/content-types"
        require(types.localName == "Types" && types.namespaceURI == typesNs) { "办公包内容类型声明无效" }
        val declarations = childElements(types).filter { it.namespaceURI == typesNs }
        val overrides = declarations.filter { it.localName == "Override" && officePackagePart(it.getAttribute("PartName")) == part }
        require(overrides.size <= 1) { "办公包主文档类型重复" }
        val defaults = declarations.filter { it.localName == "Default" && it.getAttribute("Extension").equals(part.substringAfterLast('.'), true) }
        require(defaults.size <= 1) { "办公包默认类型重复" }
        val contentType = (overrides.singleOrNull() ?: defaults.singleOrNull())?.getAttribute("ContentType")
        require(contentType == format.mainContentType) { "办公包实际类型与 ${format.extension.uppercase()} 不一致" }
        zip.verifyAll()
    }
}

private fun officePackagePart(value: String): String {
    require(value.isNotBlank() && value.length <= 4096) { "办公包路径无效" }
    val uri = URI(value)
    require(!uri.isAbsolute && uri.authority == null && uri.query == null && uri.fragment == null) { "办公包引用越界" }
    val path = requireNotNull(uri.path).removePrefix("/")
    require('\\' !in path && '\u0000' !in path && path.split('/').none { it.isEmpty() || it == ".." || it == "." }) { "办公包引用越界" }
    return path
}

private class OfficePackageElement(val localName: String, val namespaceURI: String, val attributes: Map<String, String>) {
    val children = mutableListOf<OfficePackageElement>()
    fun getAttribute(name: String): String = attributes[name].orEmpty()
}

private fun officePackageXml(bytes: ByteArray): OfficePackageElement {
    val charset = when {
        bytes.size >= 2 && bytes[0] == 0xff.toByte() && bytes[1] == 0xfe.toByte() -> Charsets.UTF_16LE
        bytes.size >= 2 && bytes[0] == 0xfe.toByte() && bytes[1] == 0xff.toByte() -> Charsets.UTF_16BE
        bytes.size >= 4 && bytes[0] == 0.toByte() && bytes[1] == '<'.code.toByte() -> Charsets.UTF_16BE
        bytes.size >= 4 && bytes[0] == '<'.code.toByte() && bytes[1] == 0.toByte() -> Charsets.UTF_16LE
        else -> Charsets.UTF_8
    }
    val source = charset.newDecoder().decode(ByteBuffer.wrap(bytes)).toString().removePrefix("\uFEFF")
    require(!source.contains("<!DOCTYPE", true) && !source.contains("<!ENTITY", true)) { "办公包 XML 不允许实体声明" }
    var root: OfficePackageElement? = null
    var depth = 0
    var count = 0
    val parser = SAXParserFactory.newInstance().apply {
        isNamespaceAware = true
        isValidating = false
    }.newSAXParser()
    // OPC 元数据只允许根与直接声明。流式检查深度/数量，避免先构建任意深的 DOM。
    parser.parse(InputSource(StringReader(source)), object : DefaultHandler() {
        override fun resolveEntity(publicId: String?, systemId: String?): InputSource = throw SAXException("办公包不能加载外部实体")
        override fun startElement(uri: String, localName: String, qName: String, attributes: Attributes) {
            require(++depth <= 2 && ++count <= 10000 && attributes.length <= 32) { "办公包 XML 结构超限" }
            val values = buildMap {
                for (index in 0 until attributes.length) {
                    val value = attributes.getValue(index)
                    require(value.length <= 4096) { "办公包 XML 属性超限" }
                    put(attributes.getQName(index), value)
                }
            }
            val element = OfficePackageElement(localName, uri, values)
            if (depth == 1) { require(root == null); root = element }
            else requireNotNull(root).children += element
        }
        override fun endElement(uri: String, localName: String, qName: String) { depth-- }
        override fun characters(chars: CharArray, start: Int, length: Int) {
            require((start until start + length).all { chars[it].isWhitespace() }) { "办公包元数据包含意外正文" }
        }
        override fun error(error: SAXParseException) = throw error
        override fun fatalError(error: SAXParseException) = throw error
    })
    return requireNotNull(root) { "办公包 XML 为空" }
}

private fun childElements(parent: OfficePackageElement): List<OfficePackageElement> = parent.children

/** 生成最小合规的 A4 OOXML DOCX 包，供新建空白 Word 文档进入原生 Writer 会话。 */
internal fun writeBlankDocxPackage(file: File, initialText: String = "") {
    validateEditableText(initialText)
    require(initialText.length <= 65536) { "初始文档内容超过长度限制" }
    val paragraphs = if (initialText.isEmpty()) listOf("") else initialText.split('\n')
    val bodyXml = buildString {
        paragraphs.forEach { line ->
            append("<w:p>")
            if (line.isNotEmpty()) {
                append("<w:r><w:t xml:space=\"preserve\">")
                append(escapeDocxXmlText(line))
                append("</w:t></w:r>")
            }
            append("</w:p>")
        }
        append("<w:sectPr>")
        append("<w:pgSz w:w=\"11906\" w:h=\"16838\"/>")
        append("<w:pgMar w:top=\"1440\" w:right=\"1440\" w:bottom=\"1440\" w:left=\"1440\" w:header=\"708\" w:footer=\"708\" w:gutter=\"0\"/>")
        append("</w:sectPr>")
    }
    val contentTypes = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
<Default Extension="xml" ContentType="application/xml"/>
<Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
<Override PartName="/word/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml"/>
</Types>"""
    val rootRels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
</Relationships>"""
    val docRels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
</Relationships>"""
    val stylesXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:styles xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
<w:docDefaults><w:rPrDefault><w:rPr><w:sz w:val="22"/><w:szCs w:val="22"/></w:rPr></w:rPrDefault><w:pPrDefault><w:pPr><w:spacing w:after="160" w:line="276" w:lineRule="auto"/></w:pPr></w:pPrDefault></w:docDefaults>
<w:style w:type="paragraph" w:default="1" w:styleId="Normal"><w:name w:val="Normal"/></w:style>
<w:style w:type="paragraph" w:styleId="Title"><w:name w:val="Title"/><w:basedOn w:val="Normal"/><w:rPr><w:b/><w:sz w:val="44"/></w:rPr></w:style>
<w:style w:type="paragraph" w:styleId="Subtitle"><w:name w:val="Subtitle"/><w:basedOn w:val="Normal"/><w:rPr><w:color w:val="595959"/><w:sz w:val="28"/></w:rPr></w:style>
<w:style w:type="paragraph" w:styleId="Heading1"><w:name w:val="heading 1"/><w:basedOn w:val="Normal"/><w:pPr><w:keepNext/><w:spacing w:before="240" w:after="120"/><w:outlineLvl w:val="0"/></w:pPr><w:rPr><w:b/><w:sz w:val="36"/></w:rPr></w:style>
<w:style w:type="paragraph" w:styleId="Heading2"><w:name w:val="heading 2"/><w:basedOn w:val="Normal"/><w:pPr><w:keepNext/><w:spacing w:before="200" w:after="100"/><w:outlineLvl w:val="1"/></w:pPr><w:rPr><w:b/><w:sz w:val="30"/></w:rPr></w:style>
<w:style w:type="paragraph" w:styleId="Heading3"><w:name w:val="heading 3"/><w:basedOn w:val="Normal"/><w:pPr><w:keepNext/><w:spacing w:before="160" w:after="80"/><w:outlineLvl w:val="2"/></w:pPr><w:rPr><w:b/><w:sz w:val="26"/></w:rPr></w:style>
<w:style w:type="paragraph" w:styleId="Heading4"><w:name w:val="heading 4"/><w:basedOn w:val="Normal"/><w:pPr><w:keepNext/><w:spacing w:before="140" w:after="60"/><w:outlineLvl w:val="3"/></w:pPr><w:rPr><w:b/><w:sz w:val="24"/></w:rPr></w:style>
</w:styles>"""
    val documentXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body>$bodyXml</w:body></w:document>"""
    file.parentFile?.mkdirs()
    ZipOutputStream(file.outputStream().buffered()).use { zip ->
        fun entry(path: String, xml: String) {
            zip.putNextEntry(ZipEntry(path))
            zip.write(xml.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
        entry("[Content_Types].xml", contentTypes)
        entry("_rels/.rels", rootRels)
        entry("word/_rels/document.xml.rels", docRels)
        entry("word/styles.xml", stylesXml)
        entry("word/document.xml", documentXml)
    }
    validateDocumentOfficePackage(file, DocumentOfficeFormat.DOCX)
}

private fun escapeDocxXmlText(value: String): String = buildString(value.length) {
    for (ch in value) {
        when (ch) {
            '&' -> append("&amp;")
            '<' -> append("&lt;")
            '>' -> append("&gt;")
            '"' -> append("&quot;")
            '\'' -> append("&apos;")
            else -> if (ch == '\t' || ch.code >= 0x20) append(ch)
        }
    }
}
