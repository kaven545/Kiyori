package com.ai.assistance.operit.ui.features.documents

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** 只用于 OPC/文件事务测试，不能作为真实 LOK 打开或 Office 往返证据。 */
internal fun writeOfficeFixture(file: File, format: DocumentOfficeFormat = DocumentOfficeFormat.DOCX,
    replacements: Map<String, ByteArray> = emptyMap()) {
    val part = when (format) {
        DocumentOfficeFormat.DOCX -> "word/document.xml"
        DocumentOfficeFormat.XLSX -> "xl/workbook.xml"
        DocumentOfficeFormat.PPTX -> "ppt/presentation.xml"
    }
    val entries = linkedMapOf(
        "[Content_Types].xml" to """<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Override PartName="/$part" ContentType="${format.mainContentType}"/></Types>""".toByteArray(),
        "_rels/.rels" to """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="$part"/></Relationships>""".toByteArray(),
        part to "<test>transaction fixture</test>".toByteArray(),
    )
    entries.putAll(replacements)
    ZipOutputStream(file.outputStream()).use { zip -> entries.forEach { (name, bytes) ->
        zip.putNextEntry(ZipEntry(name)); zip.write(bytes); zip.closeEntry()
    } }
}
