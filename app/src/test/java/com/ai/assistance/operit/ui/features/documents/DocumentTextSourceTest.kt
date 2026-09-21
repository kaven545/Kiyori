package com.ai.assistance.operit.ui.features.documents

import java.io.ByteArrayInputStream
import java.nio.charset.CharacterCodingException
import org.junit.Assert.*
import org.junit.Test

class DocumentTextSourceTest {
    @Test fun `streamed chapters preserve text newlines headings and surrogate boundaries`() {
        val text = "第一章 开始\r\n" + "汉字😀".repeat(20000) + "\n第二章 后续\n尾声"
        val sections = readDocumentTextSections(ByteArrayInputStream(("\uFEFF" + text).toByteArray()))
        assertEquals(text, sections.joinToString("") { it.text })
        assertTrue(sections.all { it.text.length <= 24000 && !it.text.last().isHighSurrogate() })
        assertEquals("第一章 开始", sections.first().title)
        assertEquals("第二章 后续", sections.last().title)
    }

    @Test fun `large novel is section only and cannot be mistaken for an empty editable buffer`() {
        val content = DocumentContent(listOf(DocumentSection("章", "正文")), readOnlyText = true)
        val document = WorkspaceDocument("id", "book.txt", "/book.txt", null, DocumentKind.TEXT,
            java.io.File("unused"), content)
        assertFalse(document.hasTextBuffer)
        assertFalse(document.editable)
        assertFalse(document.dirty)
        assertEquals("正文", document.currentText)
    }

    @Test fun `reader rejects malformed utf8 binary and over budget without partial success`() {
        assertThrows(CharacterCodingException::class.java) { readDocumentTextSections(ByteArrayInputStream(byteArrayOf(0xc3.toByte(), 0x28))) }
        assertThrows(IllegalArgumentException::class.java) { readDocumentTextSections("a\u0000b".byteInputStream()) }
        assertThrows(IllegalArgumentException::class.java) { readDocumentTextSections("12345".byteInputStream(), 4) }
        assertEquals("", readDocumentTextSections("".byteInputStream()).single().text)
    }

    @Test fun `cancelled reading stops at the next bounded decoder block`() {
        var checks = 0
        assertThrows(kotlinx.coroutines.CancellationException::class.java) {
            readDocumentTextSections("a".repeat(100000).byteInputStream(), checkActive = {
                if (++checks == 3) throw kotlinx.coroutines.CancellationException()
            })
        }
        assertEquals(3, checks)
    }

    @Test fun `multi megabyte novel completes with bounded sections`() {
        val line = "第一个故事正在继续，每一页都有新的文字。\n"
        val source = line.repeat(150000)
        val started = System.nanoTime()
        val sections = readDocumentTextSections(source.byteInputStream())
        assertEquals(source.length, sections.sumOf { it.text.length })
        assertTrue(sections.all { it.text.length <= 24000 })
        println("TXT sample bytes=${source.toByteArray().size} sections=${sections.size} elapsedMs=${(System.nanoTime() - started) / 1000000}")
    }
}
