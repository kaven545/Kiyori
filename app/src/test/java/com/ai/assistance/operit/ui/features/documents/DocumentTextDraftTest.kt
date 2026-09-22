package com.ai.assistance.operit.ui.features.documents

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException

class DocumentTextDraftTest {
    @Test fun `large draft round trips without old fourteen MiB recovery limit`() {
        // 每条 5 字符，UTF-16 记录后为 18 MB，明确超过旧实现 14 MiB 的 JSON 恢复预算。
        val text = "小说😀\r\n".repeat(1_800_000)
        val output = ByteArrayOutputStream()
        writeDocumentTextDraft(output, DocumentTextDraft(JSONObject().put("kind", "TEXT"), text, "original"))
        assertTrue(output.size() > 14 * DOCUMENT_EDIT_LIMIT)
        val restored = readDocumentTextDraft(ByteArrayInputStream(output.toByteArray()))
        assertEquals(text, restored.text)
        assertEquals("original", restored.saved)
        assertEquals("TEXT", restored.metadata.getString("kind"))
    }

    @Test fun `old JSON remains recoverable and truncated version two is rejected`() {
        val json = JSONObject().put("text", "\u0001旧正文😀").put("savedText", "old").toString()
        assertEquals("\u0001旧正文😀", readDocumentTextDraft(json.byteInputStream()).text)
        val output = ByteArrayOutputStream()
        writeDocumentTextDraft(output, DocumentTextDraft(JSONObject(), "test", "old"))
        val bytes = output.toByteArray()
        assertThrows(EOFException::class.java) { readDocumentTextDraft(ByteArrayInputStream(bytes.copyOf(bytes.size - 1))) }
    }

    @Test fun `tiny edits in large text have tiny undo payload and retain surrogate pairs`() {
        val before = "正文".repeat(1_000_000) + "😀结尾"
        val after = before.dropLast(4) + "😃新结尾"
        val change = DocumentTextEdit.between(before, after)
        assertTrue(change.length < 20)
        assertEquals(after, change.apply(before, false))
        assertEquals(before, change.apply(after, true))
    }
}
