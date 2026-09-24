package com.ai.assistance.operit.ui.features.documents

import org.junit.Assert.*
import org.junit.Test

class DocumentNovelReaderRefinementTest {
    @Test fun `dense short paragraphs have bounded nodes without dropping any non whitespace text`() {
        val text = (1..6000).joinToString("\n") { "字" }
        val blocks = documentNovelTextBlocks(text)
        assertTrue(blocks.size < 100)
        assertTrue(blocks.all { it.text.length <= 2048 && it.paragraphs.size <= 128 })
        assertEquals("字".repeat(6000), blocks.joinToString("") { it.text.replace("\n", "") })
        blocks.forEach { block ->
            assertEquals(block.text.length + 1, block.sourceOffsets.size)
            assertTrue(block.sourceOffsets.asList().zipWithNext().all { (a, b) -> a <= b })
            block.text.forEachIndexed { index, char ->
                if (char != '\n') assertEquals(char, text[block.sourceOffset(index)])
            }
        }
    }

    @Test fun `long paragraphs retain surrogate pairs and do not repeat first line indentation`() {
        val text = "😀".repeat(5000)
        val blocks = documentNovelTextBlocks(text)
        assertEquals(text, blocks.joinToString("") { it.text })
        assertEquals(1, blocks.sumOf { it.paragraphs.count { p -> p.first } })
        assertEquals(1, blocks.sumOf { it.paragraphs.count { p -> p.last } })
        blocks.forEach { block ->
            assertFalse(block.text.first().isLowSurrogate())
            assertFalse(block.text.last().isHighSurrogate())
            for (i in block.text.indices) assertEquals(i, block.displayOffset(block.sourceOffset(i)))
        }
    }

    @Test fun `hidden headings blank lines and final offsets map to visible text`() {
        val text = "第一章\r\n\r\n　　正文😀。\n\n 后文。\n"
        val block = documentNovelTextBlocks(text, "第一章").single()
        assertEquals("正文😀。\n\n后文。", block.text)
        assertEquals(0, block.displayOffset(0))
        assertEquals(text.indexOf("后文"), block.sourceOffset(block.text.indexOf("后文")))
        assertEquals(block.text.length, block.displayOffset(Int.MAX_VALUE))
        assertEquals(1, documentNovelTextBlocks("\n　\n").size)
    }

    @Test fun `input settings normalize and survive serialization without changing layout equality`() {
        val base = DocumentNovelStyle()
        val style = base.copy(presetNames = mapOf(1 to "纸张", 99 to "无效"), tapZone = 90, swipeThreshold = -1,
            hideStatusBar = true, hideNavigationBar = true, volumeKeys = true, reverseVolumeKeys = true,
            keyboardPaging = false, reverseTap = true, selectText = false, imageZoom = false, bookProgress = true).normalized()
        assertEquals(40, style.tapZone)
        assertEquals(5, style.swipeThreshold)
        assertEquals(mapOf(1 to "纸张"), style.presetNames)
        assertEquals(style, DocumentNovelStyle.fromJson(style.json()))
        assertTrue(base.layoutEquals(style))
        assertFalse(base.layoutEquals(style.copy(indent = 3)))
    }

    @Test fun `preset exchange preserves day night accent and explicit status icons`() {
        val day = DocumentPaperColors(0xFFEEEEEE, 0xFF101010, 0xFF444444, 0xFF125588, true)
        val night = DocumentPaperColors(0xFF111111, 0xFFEEEEEE, 0xFFAAAAAA, null, null)
        val decoded = documentNovelParsePreset(documentNovelPresetJson("测试", day, night))
        assertEquals(DocumentNovelPreset("测试", day, night), decoded)
        assertThrows(IllegalArgumentException::class.java) { documentNovelParsePreset("x".repeat(4097)) }
        assertNull(documentNovelParseColor("#12345"))
        assertNull(documentNovelParseColor("#GGFFFF"))
        assertEquals(0xFFAABBCC, documentNovelParseColor("#aabbcc"))
    }

    @Test fun `whole book seek ignores zero length illustrations and reaches final character`() {
        val sections = listOf(DocumentSection("A", "abc"), DocumentSection("image", ""), DocumentSection("B", "defgh"))
        val coordinates = DocumentChapterProgress(sections, listOf(DocumentOutlineEntry("A", 0), DocumentOutlineEntry("B", 2)))
        assertEquals(0L..7L, coordinates.bookRange)
        assertEquals(2 to 0, coordinates.seek(coordinates.bookRange, 3f / 8))
        assertEquals(2 to 4, coordinates.seek(coordinates.bookRange, 1f))
        assertEquals(.5f, coordinates.fraction(coordinates.bookRange, 2, 1), .0001f)
    }
}
