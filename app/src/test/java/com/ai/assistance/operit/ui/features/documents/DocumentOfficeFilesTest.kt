package com.ai.assistance.operit.ui.features.documents

import java.io.File
import java.nio.file.Files
import java.util.zip.ZipFile
import org.junit.After
import org.junit.Assert.*
import org.junit.Assume
import org.junit.Test
import org.json.JSONObject
import java.security.MessageDigest

class DocumentOfficeFilesTest {
    private val root = Files.createTempDirectory("kiyori-office-files-test-").toFile()
    private val privateRoot = File(root, "private")
    private val files = DocumentOfficeFiles(privateRoot)
    private val source = DocumentOfficeSource(File(root, "source.docx").absolutePath, DocumentKind.DOCX, "test-source", 7)
    private val descriptor = DocumentOfficeDescriptor(DocumentOfficeType.WRITER, 1, 2, emptySet())

    @After fun cleanup() { root.deleteRecursively() }

    private fun preparedOutput(revision: Long = 0L): DocumentOfficeSealedOutput {
        val attempt = files.begin(source, 3, DocumentOfficeFormat.DOCX, revision)
        writeOfficeFixture(File(attempt.candidatePath))
        return files.seal(attempt)
    }

    @Test fun `two edits from same source retain distinct content revisions after restart`() {
        val first = files.complete(preparedOutput(4), descriptor)
        val second = files.complete(preparedOutput(9), descriptor)
        val recovered = DocumentOfficeFiles(privateRoot)
        assertEquals(4L, recovered.verifiedExport(first.token).contentRevision)
        assertEquals(9L, recovered.verifiedExport(second.token).contentRevision)
        assertEquals(first.sourceRevision, second.sourceRevision)
        assertThrows(IllegalArgumentException::class.java) { files.begin(source, 3, DocumentOfficeFormat.DOCX, -1) }
    }

    @Test fun `legacy receipt remains readable without inventing content revision`() {
        val result = files.complete(preparedOutput(5), descriptor)
        val intentFile = File(privateRoot, "${result.token}/intent.json")
        val intent = JSONObject(intentFile.readText()).put("version", 1)
        intent.remove("contentRevision")
        intentFile.writeText(intent.toString(), Charsets.UTF_8)
        val completeFile = File(privateRoot, "${result.token}/complete.json")
        val hash = MessageDigest.getInstance("SHA-256").digest(intentFile.readBytes()).joinToString("") { "%02x".format(it) }
        completeFile.writeText(JSONObject(completeFile.readText()).put("version", 1).put("intentSha256", hash).toString(), Charsets.UTF_8)
        val legacy = DocumentOfficeFiles(privateRoot).verifiedExport(result.token)
        assertEquals(result.sha256, legacy.sha256)
        assertEquals(7L, legacy.sourceRevision)
        assertNull(legacy.contentRevision)
        assertEquals(1, JSONObject(intentFile.readText()).getInt("version"))
    }

    @Test fun `invalid or changed content revision cannot finalize a sealed candidate`() {
        for (invalid in listOf<Any>(-1L, 1.5, "4", JSONObject.NULL, 6L)) {
            val output = preparedOutput(4)
            val intentFile = File(privateRoot, "${output.attempt.token}/intent.json")
            intentFile.writeText(JSONObject(intentFile.readText()).put("contentRevision", invalid).toString(), Charsets.UTF_8)
            assertThrows(Exception::class.java) { files.complete(output, descriptor) }
            assertFalse(File(privateRoot, "${output.attempt.token}/complete.json").exists())
        }
    }

    @Test fun `completed record recovers with exact identity revision and fingerprint`() {
        val output = preparedOutput()
        val result = files.complete(output, descriptor)
        assertEquals("test-source", result.identity)
        assertEquals(7L, result.sourceRevision)
        assertEquals(3L, result.generation)
        assertEquals(64, result.sha256.length)
        assertEquals(result, DocumentOfficeFiles(privateRoot).verifiedExport(result.token))
    }

    @Test fun `partial and unverified records are never inferred successful after restart`() {
        val output = preparedOutput()
        val recovered = DocumentOfficeFiles(privateRoot)
        assertEquals(listOf(output.attempt.token), recovered.storedTokens())
        assertThrows(Exception::class.java) { recovered.verifiedExport(output.attempt.token) }
        File(privateRoot, "${output.attempt.token}/complete.json").writeText("{\"version\":")
        assertThrows(Exception::class.java) { recovered.verifiedExport(output.attempt.token) }
    }

    @Test fun `delivery intent is durable before completion and cannot be replayed after restart`() {
        val output = files.complete(preparedOutput(5), descriptor)
        val delivery = files.beginDelivery(output.token, "content://provider/document/copy")
        val directory = File(privateRoot, output.token)
        assertTrue(File(directory, "delivery-intent.json").isFile)
        assertFalse(File(directory, "delivered.json").exists())
        val restored = DocumentOfficeFiles(privateRoot)
        assertEquals(output, restored.verifiedExport(output.token))
        assertThrows(java.nio.file.FileAlreadyExistsException::class.java) { restored.beginDelivery(output.token, delivery.target) }
        files.completeDelivery(delivery)
        assertTrue(File(directory, "delivered.json").isFile)
        assertThrows(java.nio.file.FileAlreadyExistsException::class.java) { files.completeDelivery(delivery) }
    }

    @Test fun `delivery completion rejects changed destination intent or output`() {
        val output = files.complete(preparedOutput(), descriptor)
        val delivery = files.beginDelivery(output.token, "content://provider/copy")
        assertThrows(IllegalStateException::class.java) { files.completeDelivery(delivery.copy(target = "content://provider/other")) }
        File(output.path).appendText("changed")
        assertThrows(IllegalStateException::class.java) { files.completeDelivery(delivery) }
        assertFalse(File(privateRoot, "${output.token}/delivered.json").exists())
    }

    @Test fun `record listing distinguishes verified unknown delivered and incomplete without inventing success`() {
        val ready = files.complete(preparedOutput(), descriptor)
        val unknown = files.complete(preparedOutput(), descriptor)
        files.beginDelivery(unknown.token, "content://provider/unknown")
        val delivered = files.complete(preparedOutput(), descriptor)
        files.completeDelivery(files.beginDelivery(delivered.token, "content://provider/delivered"))
        val partial = preparedOutput()
        val rows = DocumentOfficeFiles(privateRoot).exportRecords().associateBy { it.token }
        assertEquals(DocumentOfficeDeliveryState.READY, rows.getValue(ready.token).state)
        assertEquals(DocumentOfficeDeliveryState.UNCONFIRMED, rows.getValue(unknown.token).state)
        assertEquals("content://provider/unknown", rows.getValue(unknown.token).target)
        assertEquals(DocumentOfficeDeliveryState.DELIVERED, rows.getValue(delivered.token).state)
        assertEquals(DocumentOfficeDeliveryState.INVALID, rows.getValue(partial.attempt.token).state)
        assertNull(rows.getValue(partial.attempt.token).output)
        File(privateRoot, "${delivered.token}/delivered.json").writeText("{}")
        assertEquals(DocumentOfficeDeliveryState.INVALID, files.exportRecords().single { it.token == delivered.token }.state)
        files.discardExport(partial.attempt.token)
        assertEquals(3, files.exportRecords().size)
    }

    @Test fun `tampered output and altered source intent both invalidate receipt`() {
        val first = files.complete(preparedOutput(), descriptor)
        File(first.path).appendText("modified")
        assertThrows(IllegalStateException::class.java) { files.verifiedExport(first.token) }
        val second = files.complete(preparedOutput(), descriptor)
        val intent = File(privateRoot, "${second.token}/intent.json")
        intent.writeText(intent.readText().replace("test-source", "other-source"))
        assertThrows(IllegalStateException::class.java) { files.verifiedExport(second.token) }
    }

    @Test fun `sealing and completion use create new and never overwrite existing results`() {
        val sealed = preparedOutput()
        val bytes = File(sealed.path).readBytes()
        assertThrows(java.nio.file.FileAlreadyExistsException::class.java) { files.seal(sealed.attempt) }
        assertArrayEquals(bytes, File(sealed.path).readBytes())
        files.complete(sealed, descriptor)
        assertThrows(java.nio.file.FileAlreadyExistsException::class.java) { files.complete(sealed, descriptor) }
    }

    @Test fun `tokens cannot escape private root and explicit discard preserves other exports`() {
        val first = files.complete(preparedOutput(), descriptor)
        val second = files.complete(preparedOutput(), descriptor)
        assertThrows(IllegalArgumentException::class.java) { files.discardExport("export-../source.docx") }
        assertThrows(IllegalArgumentException::class.java) { files.verifiedExport("/absolute") }
        files.discardExport(first.token)
        assertFalse(File(first.path).exists())
        assertEquals(second, files.verifiedExport(second.token))
    }

    @Test fun `record capacity stops allocation without deleting unconfirmed files`() {
        repeat(DOCUMENT_OFFICE_EXPORT_LIMIT) { files.begin(source, it.toLong(), DocumentOfficeFormat.DOCX) }
        val tokens = files.storedTokens()
        assertThrows(IllegalStateException::class.java) { files.begin(source, 20, DocumentOfficeFormat.DOCX) }
        assertEquals(tokens, files.storedTokens())
    }

    /** 输出配额是给导出用的；用它堵住打开会让文档在攒了输出之后彻底无法阅读。 */
    @Test fun `full export quota still allows opening a document`() {
        writeOfficeFixture(File(source.path))
        repeat(DOCUMENT_OFFICE_EXPORT_LIMIT) { files.begin(source, it.toLong(), DocumentOfficeFormat.DOCX) }
        assertThrows(IllegalStateException::class.java) { files.begin(source, 99, DocumentOfficeFormat.DOCX) }
        val prepared = files.prepare(source)
        assertTrue(prepared.token.startsWith("input-"))
        files.release(prepared)
    }

    @Test fun `export byte budget rejects further outputs before the count limit`() {
        var completed = 0
        // 稀疏文件只声明长度，配额按真实属性统计，不需要在测试里真的写出几百 MiB。
        while (files.exportUsage().bytes < DOCUMENT_OFFICE_EXPORT_BYTES) {
            val attempt = files.begin(source, completed.toLong(), DocumentOfficeFormat.DOCX)
            java.io.RandomAccessFile(attempt.candidatePath, "rw").use { it.setLength(DOCUMENT_FILE_LIMIT.toLong()) }
            completed++
        }
        assertTrue(completed < DOCUMENT_OFFICE_EXPORT_LIMIT)
        assertEquals(completed, files.exportUsage().count)
        assertThrows(IllegalStateException::class.java) { files.begin(source, 99, DocumentOfficeFormat.DOCX) }
    }

    /**
     * 进程被系统回收时 input 目录会留下。没有构造回收就会一直累积，直到打开任何办公文档都失败，
     * 而错误却指向输出记录。回收必须只动 input，不能顺手删掉待人工检查的输出。
     */
    @Test fun `orphan working copies are reclaimed on construction without touching exports`() {
        writeOfficeFixture(File(source.path))
        val retained = files.complete(preparedOutput(2), descriptor)
        val leaked = (0 until DOCUMENT_OFFICE_WORKING_LIMIT).map { files.prepare(source).token }
        assertEquals(leaked.sorted(), files.storedTokens().filter { it.startsWith("input-") })
        assertThrows(IllegalStateException::class.java) { files.prepare(source) }

        val restarted = DocumentOfficeFiles(privateRoot)
        assertEquals(listOf(retained.token), restarted.storedTokens())
        leaked.forEach { assertFalse(File(privateRoot, it).exists()) }
        assertEquals(retained, restarted.verifiedExport(retained.token))
        restarted.release(restarted.prepare(source))
    }

    @Test fun `delivered exports are cleared in bulk while other states survive`() {
        val ready = files.complete(preparedOutput(1), descriptor)
        val unconfirmed = files.complete(preparedOutput(2), descriptor)
        files.beginDelivery(unconfirmed.token, "content://provider/unconfirmed")
        val delivered = files.complete(preparedOutput(3), descriptor)
        files.completeDelivery(files.beginDelivery(delivered.token, "content://provider/delivered"))
        val invalid = preparedOutput(4).attempt.token

        assertEquals(listOf(delivered.token), files.discardDeliveredExports())
        assertEquals(listOf(ready.token, unconfirmed.token, invalid).sorted(), files.storedTokens())
        assertEquals(3, files.exportUsage().count)
        assertTrue(files.discardDeliveredExports().isEmpty())
    }

    @Test fun `zero oversized and symbolic input files are rejected without touching target`() {
        File(source.path).writeText("")
        assertThrows(IllegalArgumentException::class.java) { files.prepare(source) }
        java.io.RandomAccessFile(source.path, "rw").use { it.setLength(DOCUMENT_FILE_LIMIT.toLong() + 1) }
        assertThrows(IllegalArgumentException::class.java) { files.prepare(source) }
        val target = File(root, "real.docx").also { writeOfficeFixture(it) }
        val link = File(root, "link.docx").toPath()
        try { Files.createSymbolicLink(link, target.toPath()) }
        catch (unavailable: Exception) { Assume.assumeNoException("Host does not support test symlinks", unavailable) }
        val before = target.readBytes()
        assertThrows(IllegalArgumentException::class.java) { files.prepare(source.copy(path = link.toString())) }
        assertArrayEquals(before, target.readBytes())
        assertTrue(files.storedTokens().isEmpty())
    }

    @Test fun `three OOXML identities accept their own package and reject extension disguise`() {
        DocumentOfficeFormat.entries.forEach { format ->
            val file = File(root, "sample.${format.extension}")
            writeOfficeFixture(file, format)
            validateDocumentOfficePackage(file, format)
            val other = DocumentOfficeFormat.entries.first { it != format }
            assertThrows(IllegalArgumentException::class.java) { validateDocumentOfficePackage(file, other) }
        }
    }

    @Test fun `UTF16 metadata is parsed with same package identity rules`() {
        val file = File(root, "utf16.docx")
        writeOfficeFixture(file)
        val types = ZipFile(file).use { zip -> zip.getInputStream(zip.getEntry("[Content_Types].xml")).readBytes().toString(Charsets.UTF_8) }
        writeOfficeFixture(file, replacements = mapOf("[Content_Types].xml" to ("\uFEFF" + types).toByteArray(Charsets.UTF_16LE)))
        validateDocumentOfficePackage(file, DocumentOfficeFormat.DOCX)
    }

    @Test fun `external missing and traversal main relationships are rejected`() {
        val file = File(root, "invalid.docx")
        writeOfficeFixture(file)
        val relationships = ZipFile(file).use { zip -> zip.getInputStream(zip.getEntry("_rels/.rels")).readBytes().toString(Charsets.UTF_8) }
        listOf("https://example.com/document.xml", "../word/document.xml", "missing.xml", "word/document.xml#fragment").forEach { target ->
            writeOfficeFixture(file, replacements = mapOf("_rels/.rels" to relationships.replace("word/document.xml", target).toByteArray()))
            assertThrows(Exception::class.java) { validateDocumentOfficePackage(file, DocumentOfficeFormat.DOCX) }
        }
    }

    @Test fun `DOCTYPE malformed and deeply nested metadata fail before native load`() {
        val file = File(root, "unsafe.docx")
        listOf("<!DOCTYPE Types [<!ENTITY x SYSTEM 'file:///secret'>]><Types/>", "<Types><", "<a>".repeat(10000) + "</a>".repeat(10000)).forEach { xml ->
            writeOfficeFixture(file, replacements = mapOf("[Content_Types].xml" to xml.toByteArray()))
            assertThrows(Exception::class.java) { validateDocumentOfficePackage(file, DocumentOfficeFormat.DOCX) }
        }
    }

    @Test fun `central directory CRC corruption is rejected even when inflater returns bytes`() {
        val file = File(root, "crc.docx")
        writeOfficeFixture(file)
        val bytes = file.readBytes()
        val central = (0 until bytes.size - 4).first { bytes[it] == 0x50.toByte() && bytes[it + 1] == 0x4b.toByte() && bytes[it + 2] == 1.toByte() && bytes[it + 3] == 2.toByte() }
        bytes[central + 16] = (bytes[central + 16].toInt() xor 1).toByte()
        file.writeBytes(bytes)
        assertThrows(IllegalArgumentException::class.java) { validateDocumentOfficePackage(file, DocumentOfficeFormat.DOCX) }
    }

    @Test fun `shared ZIP guard rejects alias paths and verifies actual decompression budget`() {
        val file = File(root, "zip.docx")
        writeOfficeFixture(file, replacements = mapOf("word/../other.xml" to "x".toByteArray()))
        assertThrows(IllegalArgumentException::class.java) { DocumentZipArchive(file).close() }
        writeOfficeFixture(file, replacements = mapOf("large.bin" to ByteArray(4000)))
        assertThrows(IllegalArgumentException::class.java) { DocumentZipArchive(file, 5000, 1000).use { it.verifyAll() } }
    }
}
