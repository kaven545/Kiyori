package com.ai.assistance.operit.ui.common.markdown

import com.ai.assistance.operit.util.markdown.MarkdownNode
import com.ai.assistance.operit.util.markdown.MarkdownProcessorType
import com.ai.assistance.operit.util.markdown.SmartString
import org.junit.Assert.*
import org.junit.Test

class MarkdownSnapshotReuseTest {
    @Test fun `unchanged large tree reuses every stable snapshot`() {
        val root = MarkdownNode(MarkdownProcessorType.PLAIN_TEXT)
        repeat(2_000) { root.children.add(MarkdownNode(MarkdownProcessorType.PLAIN_TEXT, "paragraph $it")) }
        val original = root.toStableNode()
        repeat(20) { assertSame(original, root.toStableNode()) }
        root.children.last().content.append(" tail")
        val changed = root.toStableNode()
        assertNotSame(original, changed)
        original.children.dropLast(1).forEachIndexed { i, child -> assertSame(child, changed.children[i]) }
        assertEquals("paragraph 1999 tail", changed.children.last().content)
    }

    @Test fun `equal length edits and structural removal never reuse stale content`() {
        val node = MarkdownNode(MarkdownProcessorType.PLAIN_TEXT, "abc")
        val child = MarkdownNode(MarkdownProcessorType.INLINE_CODE, "old")
        node.children.add(child)
        val before = node.toStableNode()
        child.content.replace("new")
        assertEquals("new", node.toStableNode().children.single().content)
        assertEquals("old", before.children.single().content)
        node.content.clear(); node.content.append("xyz")
        assertEquals("xyz", node.toStableNode().content)
        node.children.clear()
        assertTrue(node.toStableNode().children.isEmpty())
        node.children.add(MarkdownNode(MarkdownProcessorType.PLAIN_TEXT, "last"))
        assertEquals("last", node.toStableNode().children.single().content)
    }

    @Test fun `buffer revision observes all mutation paths but empty append is free`() {
        val text = SmartString("abc")
        val start = text.revision
        text.append("")
        assertEquals(start, text.revision)
        text.truncate(2)
        assertTrue(text.revision > start)
        val truncated = text.revision
        text.append('c')
        assertTrue(text.revision > truncated)
        assertEquals("abc", text.toString())
        text.replace("xyz")
        assertEquals("xyz", text.toString())
    }
}
