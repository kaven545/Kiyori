package com.ai.assistance.operit.ui.features.documents

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.security.MessageDigest
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class DocumentOfficeTransferTest {
    private val root = Files.createTempDirectory("office-transfer-").toFile()
    private val bytes = "固定修订 中文😀\n".repeat(5000).toByteArray(Charsets.UTF_8)
    private val source = File(root, "verified.docx").apply { writeBytes(bytes) }
    private val output = DocumentOfficeExport("token", source.absolutePath, DocumentOfficeFormat.DOCX, "document", 0, 1,
        bytes.size.toLong(), MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }, 1, 1, 3)
    @After fun cleanup() { root.deleteRecursively() }

    @Test fun `copies exact bytes then reads target only after output closes`() {
        var closed = false
        val target = object : ByteArrayOutputStream() { override fun close() { closed = true; super.close() } }
        var readClosed = false
        transferDocumentOfficeOutput(output, { target }, {
            assertTrue(closed)
            object : ByteArrayInputStream(target.toByteArray()) { override fun close() { readClosed = true; super.close() } }
        })
        assertArrayEquals(bytes, target.toByteArray())
        assertTrue(readClosed)
    }

    @Test fun `truncated corrupted and overlong provider readbacks cannot claim delivery`() {
        for (actual in listOf(bytes.copyOf(bytes.size - 1), bytes.copyOf().also { it[0] = 0 }, bytes + byteArrayOf(1))) {
            assertThrows(IllegalStateException::class.java) {
                transferDocumentOfficeOutput(output, { ByteArrayOutputStream() }, { ByteArrayInputStream(actual) })
            }
        }
    }

    @Test fun `failed close and missing read permission preserve unknown rather than report success`() {
        var readBack = false
        assertThrows(IOException::class.java) {
            transferDocumentOfficeOutput(output, { object : ByteArrayOutputStream() {
                override fun close() { throw IOException("provider commit failed") }
            } }, { readBack = true; ByteArrayInputStream(bytes) })
        }
        assertFalse(readBack)
        assertThrows(SecurityException::class.java) {
            transferDocumentOfficeOutput(output, { ByteArrayOutputStream() }, { throw SecurityException("read denied") })
        }
    }

    @Test fun `changed source fails its fingerprint without proceeding to target readback`() {
        source.writeBytes(bytes.copyOf().also { it[0] = 0 })
        var readBack = false
        assertThrows(IllegalStateException::class.java) {
            transferDocumentOfficeOutput(output, { ByteArrayOutputStream() }, { readBack = true; ByteArrayInputStream(bytes) })
        }
        assertFalse(readBack)
    }

    @Test fun `zero length stream read still makes bounded progress`() {
        val target = ByteArrayOutputStream()
        transferDocumentOfficeOutput(output, { target }, {
            object : ByteArrayInputStream(bytes) {
                private var first = true
                override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                    if (first) { first = false; return 0 }
                    return super.read(buffer, offset, length)
                }
            }
        })
        assertArrayEquals(bytes, target.toByteArray())
    }
}
