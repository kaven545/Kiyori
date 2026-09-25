package com.ai.assistance.operit.ui.features.documents

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class DocumentNovelPresetLayoutTest {
    @Test fun `canonical glyph composition retains source offsets and paragraph boundaries`() {
        val source = "Café 😀\nÅ后的文字"
        val block = documentNovelTextBlocks(source, indent = 2).single()
        assertEquals("　　Café 😀\n　　Å后的文字", block.text)
        assertEquals(source.indexOf("é"), block.sourceOffset(block.text.indexOf('é')))
        assertEquals(source.indexOf("😀"), block.sourceOffset(block.text.indexOf("😀")))
        assertEquals(source.indexOf("后的"), block.sourceOffset(block.text.indexOf("后的")))
        assertEquals(source.length, block.end)
        assertEquals(2, block.paragraphs.size)
    }
    @Test fun `Chinese conversion keeps original coordinates including supplementary characters`() {
        val source = "頭髮與發展😀，閱讀體驗。\n第二段文字"
        val block = documentNovelTextBlocks(source, paragraphSpacing = 0, indent = 2).single()
        val converted = block.convertChinese(1)
        assertTrue(converted.text.contains("头发与发展😀，阅读体验。"))
        assertEquals(source.indexOf("第二段"), converted.sourceOffset(converted.text.indexOf("第二段")))
        assertEquals(source.indexOf("😀"), converted.sourceOffset(converted.text.indexOf("😀")))
        assertEquals(0, converted.sourceOffset(0))
        assertTrue(converted.sourceOffsets.asList().zipWithNext().all { (a, b) -> a <= b })
        assertEquals(converted.text.length + 1, converted.sourceOffsets.size)
        assertTrue(converted.convertChinese(2).text.contains("閱讀體驗"))
    }

    @Test fun `indentation is bounded and maps to paragraph start without changing the original`() {
        val text = "字".repeat(9000)
        val blocks = documentNovelTextBlocks(text, indent = 4)
        assertTrue(blocks.all { it.text.length <= 2048 })
        assertEquals(text, blocks.joinToString("") { it.text.replace("　", "") })
        assertEquals(4, blocks.sumOf { it.text.count { char -> char == '　' } })
        assertEquals(listOf(0, 0, 0, 0, 0), blocks.first().sourceOffsets.take(5))
    }

    @Test fun `information slots colors and imported font survive preset persistence`() {
        val info = DocumentNovelInfoStyle(headerMode = 1, footerMode = 2, headerMiddle = 7, footerTop = 31,
            color = 0xFF334455, dividerColor = 0xFF112233)
        val style = DocumentNovelStyle(info = info, fontPath = "private-font", chineseMode = 2).setShareLayout(false)
        val restored = DocumentNovelStyle.fromJson(style.selectPreset(1).selectPreset(0).json())
        assertEquals(info, restored.info)
        assertEquals("private-font", restored.fontPath)
        assertEquals(2, restored.chineseMode)
    }
    @Test fun `page bounds exclude both partial lines and forward turn includes the first hidden line`() {
        val lines = listOf(DocumentNovelPageLine(60f, 108f), DocumentNovelPageLine(108f, 156f),
            DocumentNovelPageLine(156f, 210f), DocumentNovelPageLine(210f, 258f))
        assertEquals(108f to 210f, documentNovelPageVisibleBounds(80f, 235f, lines))
        assertEquals(102f, documentNovelPageForwardOffset(108f, 235f, lines, 100f), .01f)
        assertEquals(108f to 258f, documentNovelPageVisibleBounds(108f, 258f, lines))
        // 边界处是段距空白时，直接从下一行接续，不重复按固定行高减一行。
        assertEquals(200f, documentNovelPageForwardOffset(0f, 190f,
            listOf(DocumentNovelPageLine(100f, 150f), DocumentNovelPageLine(200f, 250f)), 142f), .01f)
    }
    @Test fun `shared and per preset layouts survive switches and process recreation`() {
        var style = DocumentNovelStyle(textSize = 27, paragraphSpacing = 0)
        style = style.selectPreset(1)
        assertEquals(27, style.textSize)
        style = style.setShareLayout(false).copy(textSize = 31)
        style = style.selectPreset(2).copy(textSize = 18)
        style = DocumentNovelStyle.fromJson(style.json())
        assertEquals(31, style.selectPreset(1).textSize)
        style = style.setShareLayout(true)
        assertEquals(27, style.textSize)
        assertEquals(0, style.paragraphSpacing)
        assertEquals(18, style.setShareLayout(false).textSize)
        assertEquals(27, style.selectPreset(4).textSize)
    }

    @Test fun `custom preset removal shifts associated colors names and layout without corrupting selection`() {
        var style = DocumentNovelStyle().setShareLayout(false).addPreset().copy(textSize = 29)
        val first = style.preset
        style = style.addPreset().copy(textSize = 35)
        val second = style.preset
        val paper = DocumentPaperColors(0xFF123456, 0xFFEEEEEE, 0xFFBBBBBB)
        style = style.copy(presetNames = mapOf(second to "保留的预设"), customColors = mapOf(second * 2 to paper))
        style = DocumentNovelStyle.fromJson(style.json()).removePreset(first)
        assertEquals(first, style.preset)
        assertEquals("保留的预设", style.presetName())
        assertEquals(paper, style.colors())
        assertEquals(35, style.selectPreset(0).selectPreset(first).textSize)
        assertEquals(0, style.removePreset(first).preset)
    }

    @Test fun `legacy settings keep shared layout and built in presets`() {
        val style = DocumentNovelStyle.fromJson(JSONObject("{\"textSize\":28,\"paragraphSpacing\":0}"))
        assertTrue(style.shareLayout)
        assertEquals(6, style.presets().size)
        assertEquals(28, style.selectPreset(5).textSize)
    }

    @Test fun `hard storage splits retain paragraph continuity and text at their boundary`() {
        val file = Files.createTempFile("reader-continuation", ".reading").toFile()
        try {
            val writer = DocumentNovelWriter(file)
            writer.use { it.append("字".repeat(11999) + " 空格后的续文\n新段落") }
            val first = writer.sections[0]
            val last = writer.sections[1]
            assertFalse(first.startsMidParagraph)
            assertTrue(first.endsMidParagraph)
            assertTrue(last.startsMidParagraph)
            assertFalse(last.endsMidParagraph)
            val blocks = documentNovelTextBlocks(first.readText(), paragraphSpacing = 0,
                startsMidParagraph = first.startsMidParagraph, endsMidParagraph = first.endsMidParagraph)
            assertFalse(blocks.last().paragraphs.last().last)
            assertEquals(' ', blocks.last().text.last())
            val rest = documentNovelTextBlocks(last.readText(), paragraphSpacing = 0,
                startsMidParagraph = last.startsMidParagraph, endsMidParagraph = last.endsMidParagraph)
            assertFalse(rest.first().paragraphs.first().first)
            assertTrue(rest.last().paragraphs.last().first)
        } finally { file.delete() }
    }

    @Test fun `exact storage boundary at end of book is still a paragraph end`() {
        val file = Files.createTempFile("reader-exact-boundary", ".reading").toFile()
        try {
            val writer = DocumentNovelWriter(file)
            writer.use { it.append("字".repeat(12000)) }
            assertFalse(writer.sections.single().endsMidParagraph)
        } finally { file.delete() }
    }
}
