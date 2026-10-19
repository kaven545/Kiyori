package com.kiyori.feature.toolbox.screens.texttospeech

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.kiyori.runtime.api.voice.TtsAudioFiles
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File
import java.io.Writer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.zip.ZipFile
import kotlinx.coroutines.*
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory

/** 只读 SAF 文件；不请求 OCR、不执行宏、不读取外链、不悄悄截断正文。 */
internal object TtsDocumentInput {
    suspend fun read(context: Context, uri: Uri, encoding: String, directory: File): Pair<String, String> = withContext(Dispatchers.IO) {
        val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        } ?: error("无法获取文件名，请重新选择")
        val extension = name.substringAfterLast('.', "").lowercase()
        require(extension in setOf("txt", "md", "docx", "pdf")) { "支持 TXT、Markdown、DOCX 和含文字的 PDF" }
        val source = File(directory, "input-document")
        context.contentResolver.openInputStream(uri)?.use { input ->
            source.outputStream().use { output ->
                val buffer = ByteArray(8192)
                var total = 0L
                while (true) {
                    ensureActive()
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    require(total <= 25L * 1024 * 1024) { "文件超过 25 MiB 上限" }
                    output.write(buffer, 0, count)
                }
                require(total > 0) { "文件为空" }
            }
        } ?: error("无法读取文件，请重新选择")
        val text = when (extension) {
            "pdf" -> {
                com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(context)
                PDDocument.load(source).use { pdf ->
                    require(!pdf.isEncrypted && pdf.currentAccessPermission.canExtractContent()) { "PDF 已加密或不允许提取文字" }
                    require(pdf.numberOfPages <= 500) { "PDF 超过 500 页，请拆分后重试" }
                    val writer = LimitedTextWriter()
                    PDFTextStripper().writeText(pdf, writer)
                    writer.toString()
                }
            }
            "docx" -> ZipFile(source).use { zip ->
                val entry = zip.getEntry("word/document.xml") ?: error("DOCX 缺少正文")
                require(entry.size in 1..16L * 1024 * 1024) { "DOCX 正文过大或结构无效" }
                val writer = LimitedTextWriter()
                zip.getInputStream(entry).use { input ->
                    val parser = XmlPullParserFactory.newInstance().newPullParser()
                    parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
                    parser.setInput(input, null)
                    var inText = false
                    while (parser.eventType != XmlPullParser.END_DOCUMENT) {
                        ensureActive()
                        when (parser.eventType) {
                            XmlPullParser.DOCDECL -> error("DOCX 不允许包含外部声明")
                            XmlPullParser.START_TAG -> when (parser.name) {
                                "t" -> inText = true
                                "tab" -> writer.append('\t')
                                "br" -> writer.append('\n')
                            }
                            XmlPullParser.TEXT -> if (inText) writer.append(parser.text)
                            XmlPullParser.END_TAG -> when (parser.name) {
                                "t" -> inText = false
                                "p" -> writer.append('\n')
                            }
                        }
                        // next() 会隐藏 DOCDECL，必须保留令牌以拒绝声明和实体输入。
                        parser.nextToken()
                    }
                }
                writer.toString()
            }
            else -> {
                val bytes = source.readBytes()
                val charset = when {
                    bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() -> Charsets.UTF_16LE
                    bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() -> Charsets.UTF_16BE
                    else -> Charset.forName(encoding)
                }
                val decoder = charset.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
                try { decoder.decode(java.nio.ByteBuffer.wrap(bytes)).toString().removePrefix("\uFEFF") }
                catch (error: java.nio.charset.CharacterCodingException) { error("文件编码不匹配，请选择正确编码后重新导入") }
            }
        }
        require(text.isNotBlank()) { "文件未提取到文字；扫描 PDF 请先识别为文字" }
        require(text.length <= TtsAudioFiles.MAX_TEXT_CHARS) { "正文超过 50,000 字符，请拆分文件；未截断原文" }
        name to text
    }

    private class LimitedTextWriter : Writer() {
        private val text = StringBuilder()
        override fun write(buffer: CharArray, offset: Int, length: Int) {
            require(text.length + length <= TtsAudioFiles.MAX_TEXT_CHARS) { "正文超过 50,000 字符，请拆分文件；未截断原文" }
            text.append(buffer, offset, length)
        }
        override fun flush() = Unit
        override fun close() = Unit
        override fun toString() = text.toString()
    }
}
