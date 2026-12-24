package com.kiyori.feature.chat.webview.workspace.editor

import android.app.Application
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 使用 Robolectric 真实 Android [android.text.SpannableStringBuilder] 验证增量索引、排版与撤销/重做，
 * 避免 Mockito mockConstruction 对百万级 charAt 反射拦截导致单测长达 90 秒以上，同时测试行为更贴近真机。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE, application = Application::class)
class EditorIncrementalLayoutTest {
    private fun assertMetadata(text: String, document: EditorDocument) {
        val reference = EditorDocument(text)
        assertEquals(text, document.textString())
        assertEquals(reference.lineCount(), document.lineCount())
        assertEquals(reference.maxLineCells, document.maxLineCells)
        repeat(reference.lineCount()) { line ->
            assertEquals(reference.getLineStart(line), document.getLineStart(line))
            assertEquals(reference.getLineEnd(line), document.getLineEnd(line))
        }
        for (offset in 0..text.length) assertEquals(reference.getLineForOffset(offset), document.getLineForOffset(offset))
    }

    private fun assertLayout(expected: EditorVisualLayout, actual: EditorVisualLayout) {
        assertEquals(expected.logicalLineCount, actual.logicalLineCount)
        assertEquals(expected.rowCount, actual.rowCount)
        expected.rows.zip(actual.rows).forEach { (a, b) ->
            assertEquals(a.copy(cellCheckpoints = intArrayOf()).toString(), b.copy(cellCheckpoints = intArrayOf()).toString())
            assertArrayEquals(a.cellCheckpoints, b.cellCheckpoints)
        }
    }

    @Test fun `random edits undo and redo preserve indexes and match full layout`() {
        for (wrap in listOf(true, false)) {
            val random = Random(473)
            var text = "第一行😀\r\nsecond\n\n尾行\n"
            val document = EditorDocument(text)
            var layout = EditorVisualLayout.build(text, wrap, 12)
            repeat(350) {
                val before = text
                val start = random.nextInt(text.length + 1)
                val end = random.nextInt(start, text.length + 1)
                val inserted = listOf("", "x", "\n", "\r\n", "中文😀", "long line ".repeat(30), "\t")[random.nextInt(7)]
                document.replaceRange(start, end, inserted)
                text = text.replaceRange(start, end, inserted)
                assertMetadata(text, document)
                layout = layout.updated(document.text(), document.lastChange!!, wrap, 12)
                assertLayout(EditorVisualLayout.build(text, wrap, 12), layout)
                assertSame(document.textString(), document.textString())
                assertTrue(document.undo())
                assertMetadata(before, document)
                layout = layout.updated(document.text(), document.lastChange!!, wrap, 12)
                assertLayout(EditorVisualLayout.build(before, wrap, 12), layout)
                assertTrue(document.redo())
                assertMetadata(text, document)
                layout = layout.updated(document.text(), document.lastChange!!, wrap, 12)
                assertLayout(EditorVisualLayout.build(text, wrap, 12), layout)
            }
        }
    }
}
