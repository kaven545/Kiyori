package com.kiyori.feature.documents

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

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

    @Test fun `backup alone is recoverable but uncommitted temporary output is not`() {
        val root = java.nio.file.Files.createTempDirectory("record-test").toFile()
        try {
            val base = java.io.File(root, "draft.json")
            java.io.File(root, "draft.json.new").writeText("partial")
            assertFalse(hasDocumentRecord(base))
            java.io.File(root, "draft.json.bak").writeText("previous")
            assertTrue(hasDocumentRecord(base))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun `legacy records reject nontext fields and trailing payload`() {
        val invalid = listOf(
            """{"text":12,"savedText":"ok"}""",
            """{"text":"ok","savedText":false}""",
            """{"text":"ok","savedText":""} {}""",
        )
        invalid.forEach { raw ->
            assertThrows(IllegalArgumentException::class.java) { readDocumentTextDraft(raw.byteInputStream()) }
        }
    }

    @Test fun `bounded read probes only one extra byte and rejects stalled streams`() {
        val stream = ByteArrayInputStream(ByteArray(99))
        assertThrows(IllegalArgumentException::class.java) { readBounded(stream, 7) }
        assertEquals(91, stream.available())
        val stalled = object : java.io.InputStream() {
            override fun read(): Int = 0
            override fun read(bytes: ByteArray, offset: Int, length: Int): Int = 0
        }
        assertThrows(IllegalArgumentException::class.java) { readBounded(stalled, 3) }
    }
}
