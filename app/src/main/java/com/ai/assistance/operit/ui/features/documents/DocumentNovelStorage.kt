package com.ai.assistance.operit.ui.features.documents

import java.io.BufferedOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.InputStreamReader
import java.io.RandomAccessFile
import java.nio.charset.Charset
import java.nio.charset.CharacterCodingException

/** 私有派生文件，生命周期严格跟随 Workspace 的来源快照，不写原书。 */
internal fun documentNovelStore(snapshot: File) = File(snapshot.parentFile, snapshot.name + ".reading")

internal data class DocumentNovelImage(val archive: File, val path: String, val description: String)

internal data class DocumentStoredText(val file: File, val offset: Long, val length: Int) {
    fun read(): String = RandomAccessFile(file, "r").use { input ->
        input.seek(offset)
        val bytes = ByteArray(length * 2)
        input.readFully(bytes)
        String(bytes, Charsets.UTF_16BE)
    }
}

/** 全书只驻留标题和 Long 文件偏移；正文每段最多 12K 字符，避免一章撑大 Compose 的测量。 */
internal class DocumentNovelWriter(private val file: File) : AutoCloseable {
    private val output = DataOutputStream(BufferedOutputStream(file.outputStream()))
    val sections = ArrayList<DocumentSection>()
    val outline = ArrayList<DocumentOutlineEntry>()
    private val pending = StringBuilder()
    private var position = 0L
    private var title = "正文"
    private var first = true
    private var continuingParagraph = false
    var characters = 0L; private set

    fun chapter(name: String) {
        flush()
        title = documentSectionTitle(name)
        first = true
        outline += DocumentOutlineEntry(title, sections.size)
    }

    fun append(value: Char) {
        pending.append(value)
        characters++
        // 尽量在段尾分片，超长无换行段落也有界，代理对绝不拆开。
        if ((pending.length >= 8000 && value == '\n') || (pending.length >= 12000 && !value.isHighSurrogate()))
            flush(continuesParagraph = value != '\n' && value != '\r')
    }

    fun append(value: String) = value.forEach(::append)

    fun location(): Pair<Int, Int> = sections.size to pending.length

    fun flush(continuesParagraph: Boolean = false) {
        if (pending.isEmpty()) {
            if (!continuesParagraph && continuingParagraph) {
                sections[sections.lastIndex] = sections.last().copy(endsMidParagraph = false)
                continuingParagraph = false
            }
            return
        }
        if (first && outline.lastOrNull()?.section != sections.size) outline += DocumentOutlineEntry(title, sections.size)
        val body = pending.toString()
        output.write(body.toByteArray(Charsets.UTF_16BE))
        // 物理分片不是自然段。把边界事实随片段传下去，避免每 12K 字重复缩进、加段距或取消末行对齐。
        sections += DocumentSection(title, "", stored = DocumentStoredText(file, position, body.length), chapterStart = first,
            startsMidParagraph = continuingParagraph, endsMidParagraph = continuesParagraph)
        continuingParagraph = continuesParagraph
        position += body.length.toLong() * 2
        first = false
        pending.setLength(0)
    }

    override fun close() { try { flush() } finally { output.close() } }
}

internal val documentNovelHeading = Regex(
    "^(?:第[零〇一二三四五六七八九十百千万亿两壹贰叁肆伍陆柒捌玖拾佰仟0-9０-９]+[章节卷回部篇集].{0,80}|" +
        "(?:chapter|book|part)\\s+[0-9ivxlcdm]+(?:[\\s:：.、-].{0,80})?|(?:序章|楔子|序言|前言|引子|尾声|后记|終章|终章|番外)(?:[\\s:：、].{0,80})?)$",
    RegexOption.IGNORE_CASE)

/** BOM 优先；无 BOM 全流严格验证 UTF-8，失败才按中文 TXT 编码 GB18030 严格解码。
 * 不是用替换字符吞掉坏字节，选用编码会在文件信息展示；每次扫描都可以取消。
 */
internal fun documentNovelCharset(file: File, checkActive: () -> Unit = {}): Charset {
    val bom = file.inputStream().use { input -> ByteArray(3).also { input.read(it) } }
    if (bom[0] == 0xff.toByte() && bom[1] == 0xfe.toByte()) return Charsets.UTF_16LE
    if (bom[0] == 0xfe.toByte() && bom[1] == 0xff.toByte()) return Charsets.UTF_16BE
    if (bom.contentEquals(byteArrayOf(0xef.toByte(), 0xbb.toByte(), 0xbf.toByte()))) return Charsets.UTF_8
    try {
        InputStreamReader(file.inputStream(), Charsets.UTF_8.newDecoder()).use { reader ->
            val buffer = CharArray(8192)
            while (true) { checkActive(); if (reader.read(buffer) < 0) break }
        }
        return Charsets.UTF_8
    } catch (_: CharacterCodingException) { return Charset.forName("GB18030") }
}

internal fun readDocumentNovel(file: File, store: File, checkActive: () -> Unit = {}): DocumentContent {
    val charset = documentNovelCharset(file, checkActive)
    val writer = DocumentNovelWriter(store)
    try {
        writer.use {
            InputStreamReader(file.inputStream(), charset.newDecoder()).use { reader ->
                val buffer = CharArray(8192)
                val line = StringBuilder()
                var first = true
                var continuedLine = false
                fun flushLine() {
                    if (line.isEmpty()) return
                    val title = line.toString().trim()
                    if (!continuedLine && title.length <= 120 && documentNovelHeading.matches(title)) writer.chapter(title)
                    writer.append(line.toString())
                    line.setLength(0)
                }
                while (true) {
                    checkActive()
                    val count = reader.read(buffer)
                    if (count < 0) break
                    for (index in 0 until count) {
                        val char = buffer[index]
                        if (first) { first = false; if (char == '\uFEFF') continue }
                        require(char != '\u0000') { "文本含 NUL，无法作为小说读取；请核对文件编码" }
                        line.append(char)
                        if (char == '\n' || char == '\r') { flushLine(); continuedLine = false }
                        else if (line.length >= 12000 && !char.isHighSurrogate()) { flushLine(); continuedLine = true }
                    }
                }
                flushLine()
            }
        }
        return DocumentContent(writer.sections.ifEmpty { listOf(DocumentSection("正文", "")) },
            notice = "${charset.name()} · 正文按需读取，原文件保持不变。", outline = writer.outline, readOnlyText = true)
    } catch (failure: Exception) { store.delete(); throw failure }
}
