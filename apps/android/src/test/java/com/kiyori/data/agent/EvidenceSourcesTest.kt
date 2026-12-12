package com.kiyori.data.agent

import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.FileTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class EvidenceSourcesTest {
    @get:Rule val temp = TemporaryFolder()
    private val allow: FileApproval = { _, _ -> { true } }
    private val root get() = temp.root.canonicalPath

    @Test fun rawVersionAndCodePointLines() = runBlocking {
        val input = "\uFEFF一\r\n\r\n🦊\r二\n"
        temp.newFile("notes.MD").writeText(input)
        val file = readSource(root, "notes.MD", allow)
        assertEquals(sha256Of(input.toByteArray()), file.rawSha)
        assertEquals(4, file.lines.size)
        assertEquals("一\n\n🦊", file.excerpt(1, 3))
        assertThrows(SourceProblem::class.java) { file.excerpt(2, 2) }
        assertThrows(SourceProblem::class.java) { file.excerpt(4, 5) }
        temp.newFile("long.txt").writeText("🦊".repeat(12000) + "\n私")
        val long = readSource(root, "long.txt", allow)
        assertEquals(24000, long.excerpt(1, 1).length)
        assertThrows(SourceProblem::class.java) { long.excerpt(1, 2) }
        Unit
    }

    @Test fun unchangedMetadataCannotProveContent() = runBlocking {
        val path = temp.newFile("a.md").toPath()
        val time = FileTime.fromMillis(1700000000000)
        Files.setLastModifiedTime(Files.write(path, "abc".toByteArray()), time)
        val first = readSource(root, "a.md", allow)
        Files.setLastModifiedTime(Files.write(path, "abd".toByteArray()), time)
        assertNotEquals(first.rawSha, readSource(root, "a.md", allow).rawSha)
    }

    @Test fun escapeAliasDirectoryBinaryOversizeAndRevocationFailClosed() = runBlocking {
        val file = temp.newFile("a.md")
        file.writeText("ok")
        Files.createSymbolicLink(File(root, "b.md").toPath(), file.toPath())
        temp.newFolder("c.md")
        temp.newFile("d.txt").writeBytes(byteArrayOf(-1))
        temp.newFile("e.txt").writeBytes(byteArrayOf(1, 0, 3))
        temp.newFile("f.txt").writeBytes(ByteArray(SOURCE_BYTES + 1))
        for (path in listOf("/a.md", "../a.md", "b.md", "c.md", "d.txt", "e.txt", "f.txt", "file:a.md")) {
            assertTrue(path, runCatching { readSource(root, path, allow) }.isFailure)
        }
        var checks = 0
        val error = runCatching { readSource(root, "a.md") { _, _ -> { ++checks == 1 } } }.exceptionOrNull()
        assertEquals(SourceIssue.ACCESS, (error as SourceProblem).issue)
        val preview = readSource(root, "a.md", allow)
        Files.move(file.toPath(), File(root, "old.md").toPath())
        file.writeText("ok")
        assertTrue(runCatching { preview.validate() }.isFailure)
    }

    @Test fun cancellationAndReplacementWhileReading() {
        val path = temp.newFile("large.md").toPath()
        Files.write(path, ByteArray(SOURCE_BYTES))
        assertThrows(CancellationException::class.java) {
            com.kiyori.runtime.tools.builtin.standard.readAndDigest(path,
                { throw CancellationException() }, SOURCE_BYTES.toLong()) { _, _ -> fail() }
        }
        var copied = 0
        assertThrows(IllegalStateException::class.java) {
            com.kiyori.runtime.tools.builtin.standard.readAndDigest(path, {}, SOURCE_BYTES.toLong()) { _, count ->
                if (copied == 0) {
                    Files.move(path, File(root, "old.md").toPath())
                    Files.write(path, ByteArray(SOURCE_BYTES))
                }
                copied += count
            }
        }
    }
}
