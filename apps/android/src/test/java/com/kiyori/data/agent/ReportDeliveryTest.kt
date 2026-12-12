package com.kiyori.data.agent

import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ReportDeliveryTest {
    @get:Rule val temp = TemporaryFolder()
    private val root get() = temp.root.canonicalPath
    private val bytes = "# 校对\n\n    原文\n".toByteArray()

    @Test fun onlyNewDirectChildAndFullDigest() = runBlocking {
        for (bad in listOf("", "x", ".md", "x.md ", "x.txt", "a/b.md", "..\\out.md", "D:/x.md", "###.md")) {
            assertFalse(validReportName(bad))
            assertTrue(runCatching { ReportTarget(root, bad) }.isFailure)
        }
        val target = ReportTarget(root, "项目 2027.md")
        val record = ReportDelivery(target.path.fileName.toString(), "reply", 1, target.identity(), sha256Of(bytes), 1)
        target.requireNew()
        val fileId = target.write(bytes, record.rootId) { true }
        val verified = record.copy(fileId = fileId)
        assertArrayEquals(bytes, Files.readAllBytes(target.path))
        assertTrue(target.matches(verified) { true })
        assertTrue(runCatching { target.matches(verified) { false } }.isFailure)
        assertThrows(java.nio.file.FileAlreadyExistsException::class.java) { target.requireNew() }
        assertTrue(runCatching { target.write("changed".toByteArray(), record.rootId) { true } }.isFailure)
        assertArrayEquals(bytes, Files.readAllBytes(target.path))
        val stamp = Files.getLastModifiedTime(target.path)
        Files.write(target.path, bytes.copyOf().apply { this[0] = 33 })
        Files.setLastModifiedTime(target.path, stamp)
        assertFalse(target.matches(verified) { true })
        assertTrue(runCatching { target.matches(verified.copy(rootId = "f".repeat(64))) { true } }.isFailure)
    }

    @Test fun cancellationRevocationAndWriteFailureDoNotPublishOrOverwrite() = runBlocking {
        val target = ReportTarget(root, "export.md")
        val id = target.identity()
        assertTrue(runCatching { target.write(bytes, id) { throw CancellationException() } }.exceptionOrNull() is CancellationException)
        assertTrue(runCatching { target.write(bytes, id) { false } }.isFailure)
        assertTrue(runCatching { target.write(ByteArray(SOURCE_BYTES + 1), id) { true } }.isFailure)
        assertFalse(Files.exists(target.path))
        var checks = 0
        assertTrue(runCatching { target.write(bytes, id) { ++checks == 1 } }.isFailure)
        assertArrayEquals(bytes, Files.readAllBytes(target.path))
        val occupied = temp.newFolder("folder.md")
        assertTrue(runCatching { ReportTarget(root, occupied.name).write(bytes, id) { true } }.isFailure)
        assertTrue(occupied.isDirectory)
    }

    @Test fun occupiedLinkCannotRedirectWrites() = runBlocking {
        val original = temp.newFile("original.md").apply { writeText("original") }
        val target = ReportTarget(root, "alias.md")
        // Windows 普通账户可能无法建符号链接，硬链接同样必须被 CREATE_NEW 拒绝。
        Files.createLink(target.path, original.toPath())
        assertTrue(runCatching { target.write(bytes, target.identity()) { true } }.isFailure)
        assertEquals("original", original.readText())
        if (File.separatorChar != '\\') {
            val link = ReportTarget(root, "symbolic.md")
            Files.createSymbolicLink(link.path, original.toPath())
            assertTrue(runCatching { link.write(bytes, target.identity()) { true } }.isFailure)
            assertEquals("original", original.readText())
        }
    }
}
