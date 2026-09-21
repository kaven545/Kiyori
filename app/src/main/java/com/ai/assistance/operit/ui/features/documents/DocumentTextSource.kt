package com.ai.assistance.operit.ui.features.documents

import java.io.InputStream
import java.io.InputStreamReader

/**
 * 大型 TXT 保留章节正文，不再同时保留输入 byte[]、整本 String 和第二份章节副本。
 * 参考分章缓冲阅读：解码缓冲与单段均有界，超长无换行内容也不能扩大临时缓冲。
 * 使用严格 UTF-8 decoder，坏编码明确失败，不能静默替换后显示为原文。
 */
internal fun readDocumentTextSections(input: InputStream, characterLimit: Int = 32 * 1024 * 1024,
    checkActive: () -> Unit = {}): List<DocumentSection> {
    require(characterLimit > 0)
    val result = ArrayList<DocumentSection>()
    val line = StringBuilder()
    val section = StringBuilder()
    var title = "正文"
    var total = 0L
    var first = true
    val heading = Regex("^第[零一二三四五六七八九十百千万两0-9]+[章节卷回部篇].{0,80}$")
    fun flushSection() {
        if (section.isEmpty()) return
        require(result.size < DOCUMENT_SECTION_LIMIT) { "阅读分段超过 8192 段，请拆分文档后打开" }
        result += DocumentSection(title, section.toString())
        section.setLength(0)
    }
    fun flushLine() {
        if (line.isEmpty()) return
        val nextTitle = if (line.length <= 120) heading.find(line.toString().trim())?.value else null
        if (section.isNotEmpty() && (nextTitle != null || section.length + line.length > 24000 || section.length >= 12000)) {
            flushSection()
            title = nextTitle ?: "续读 ${result.size + 1}"
        } else if (section.isEmpty() && nextTitle != null) title = nextTitle
        section.append(line)
        line.setLength(0)
    }
    InputStreamReader(input, Charsets.UTF_8.newDecoder()).use { reader ->
        val buffer = CharArray(8192)
        while (true) {
            checkActive()
            val count = reader.read(buffer)
            if (count < 0) break
            for (index in 0 until count) {
                val char = buffer[index]
                if (first) { first = false; if (char == '\uFEFF') continue }
                require(char != '\u0000') { "不是 UTF-8 文本；请先转换编码" }
                total++
                require(total <= characterLimit) { "正文超过当前窗口的阅读内存预算，请先关闭其他文档或拆分文件" }
                line.append(char)
                if (char == '\n' || (line.length >= 23999 && !char.isHighSurrogate())) flushLine()
            }
        }
    }
    flushLine()
    flushSection()
    return result.ifEmpty { listOf(DocumentSection("正文", "")) }
}
