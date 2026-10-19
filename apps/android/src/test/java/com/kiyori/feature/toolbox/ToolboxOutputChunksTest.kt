package com.kiyori.feature.toolbox

import com.kiyori.ui.components.toolboxOutputChunks

import org.junit.Assert.*
import org.junit.Test

class ToolboxOutputChunksTest {
    @Test fun boundariesPreserveSurrogatePairsLineEndingsAndEveryCharacter() {
        val original = "a".repeat(2999) + "😀" + "b".repeat(2997) + "\r\n" + "长输出".repeat(4000)
        val chunks = toolboxOutputChunks(original)
        assertEquals(original, chunks.joinToString(""))
        assertTrue(chunks.all { it.length <= 3000 })
        assertTrue(chunks.none { it.last().isHighSurrogate() || it.last() == '\r' })
        assertTrue(chunks.none { it.first().isLowSurrogate() || it.first() == '\n' })
    }

    @Test fun emptyAndMinimalChunksDoNotLoseContent() {
        assertTrue(toolboxOutputChunks("").isEmpty())
        val original = "😀\r\n中文"
        assertEquals(listOf("😀", "\r\n", "中文"), toolboxOutputChunks(original, 2))
    }
}
