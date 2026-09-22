package com.ai.assistance.operit.ui.features.chat.webview.workspace.editor

import android.text.SpannableStringBuilder
import org.junit.Assert.*
import org.junit.Test
import org.mockito.Mockito
import kotlin.random.Random

class EditorIncrementalLayoutTest {
    /** Android 容器由等价的字符操作替身提供；实际索引、增量排版与历史代码均直接执行。 */
    private fun withBuffer(block: () -> Unit) {
        Mockito.mockConstruction(SpannableStringBuilder::class.java, { context ->
            val text = StringBuilder(context.arguments().firstOrNull()?.toString().orEmpty())
            // 逐字符读写会产生几十万次调用；stubOnly 只保留答案，不记录调用，避免测试 JVM 堆耗尽。
            Mockito.withSettings().stubOnly().defaultAnswer { invocation ->
                when (invocation.method.name) {
                    "length" -> text.length
                    "charAt" -> text[invocation.getArgument<Int>(0)]
                    "subSequence" -> text.substring(invocation.getArgument(0), invocation.getArgument(1))
                    "toString" -> text.toString()
                    "replace" -> {
                        text.replace(invocation.getArgument(0), invocation.getArgument(1), invocation.getArgument<CharSequence>(2).toString())
                        invocation.mock
                    }
                    else -> Mockito.RETURNS_DEFAULTS.answer(invocation)
                }
            }
        }).use { block() }
    }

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

    @Test fun `random edits undo and redo preserve indexes and match full layout`() = withBuffer {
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
