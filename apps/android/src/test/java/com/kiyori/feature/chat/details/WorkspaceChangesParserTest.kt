package com.kiyori.feature.chat.details

import com.kiyori.capability.engines.FileRead
import com.kiyori.capability.engines.WorkspaceMutationOutcome
import com.kiyori.data.engines.WorkspaceMutationCoordinator
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * FI01-FI04: Lossless Git `-z` porcelain/numstat parsing and verified file round-trip
 * (UTF-8 BOM, CRLF preservation, binary/too-large rejection, baseline conflict detection).
 */
class WorkspaceChangesParserTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `parseGitPorcelainStatusZ handles spaces, tabs, arrows, UTF-8, and renames losslessly`() {
        val raw = buildString {
            append(" M dir with spaces/file -> name.txt\u0000")
            append("R  new\tname/中文.kt\u0000old name/旧文件.kt\u0000")
            append("?? untracked/a  b.md\u0000")
            append(" D deleted/file.json\u0000")
        }.toByteArray(Charsets.UTF_8)

        val entries = parseGitPorcelainStatusZ(raw, workspacePath = "/ws", numstats = emptyMap())
        assertEquals(4, entries.size)
        val byPath = entries.associateBy { it.relativePath }
        assertEquals(ChangedFileKind.MODIFIED, byPath["dir with spaces/file -> name.txt"]?.kind)
        assertEquals(ChangedFileKind.RENAMED, byPath["new\tname/中文.kt"]?.kind)
        assertEquals("old name/旧文件.kt", byPath["new\tname/中文.kt"]?.previousRelativePath)
        assertEquals(true, byPath["new\tname/中文.kt"]?.staged)
        assertEquals(ChangedFileKind.ADDED, byPath["untracked/a  b.md"]?.kind)
        assertEquals(true, byPath["untracked/a  b.md"]?.untracked)
        assertEquals(ChangedFileKind.DELETED, byPath["deleted/file.json"]?.kind)
    }

    @Test
    fun `parseGitNumstatZ handles standard lines, binary files, and NUL-delimited renames`() {
        val raw = buildString {
            append("12\t3\tdir/a -> b.kt\u0000")
            append("-\t-\tassets/logo.png\u0000")
            append("4\t1\t\u0000old/a.txt\u0000new/b.txt\u0000")
        }.toByteArray(Charsets.UTF_8)

        val stats = parseGitNumstatZ(raw)
        assertEquals(12 to 3, stats["dir/a -> b.kt"])
        assertEquals(0 to 0, stats["assets/logo.png"])
        assertEquals(4 to 1, stats["new/b.txt"])
    }

    @Test
    fun `WorkspaceMutationCoordinator preserves UTF-8 BOM and CRLF and blocks stale-baseline overwrites`() = runBlocking {
        val file = File(tempFolder.root, "sample.txt")
        val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
        file.writeBytes(bom + "line1\r\nline2\r\n".toByteArray(Charsets.UTF_8))

        val initial = WorkspaceMutationCoordinator.readLocalFileTyped(file)
        assertTrue(initial is FileRead.Text)
        val textRead = initial as FileRead.Text
        assertTrue(textRead.hasUtf8Bom)
        assertEquals("\r\n", textRead.lineEnding)

        val applied = WorkspaceMutationCoordinator.writeVerifiedManualEdit(
            targetFile = file,
            expectedBaseDigest = textRead.digest,
            newText = "line1\nupdated\n",
            preserveBom = textRead.hasUtf8Bom,
            lineEnding = textRead.lineEnding,
        )
        assertTrue(applied is WorkspaceMutationOutcome.Applied)
        val rawBytes = file.readBytes()
        assertEquals(0xEF.toByte(), rawBytes[0])
        assertEquals(0xBB.toByte(), rawBytes[1])
        assertEquals(0xBF.toByte(), rawBytes[2])
        assertEquals("line1\r\nupdated\r\n", String(rawBytes, 3, rawBytes.size - 3, Charsets.UTF_8))

        val conflict = WorkspaceMutationCoordinator.writeVerifiedManualEdit(
            targetFile = file,
            expectedBaseDigest = textRead.digest,
            newText = "stale overwrite",
            preserveBom = true,
            lineEnding = "\r\n",
        )
        assertTrue(conflict is WorkspaceMutationOutcome.Conflict)
        assertEquals("line1\r\nupdated\r\n", String(file.readBytes(), 3, file.readBytes().size - 3, Charsets.UTF_8))
    }

    @Test
    fun `readLocalFileTyped classifies missing, binary, and oversized files accurately`() = runBlocking {
        val missing = File(tempFolder.root, "nope.txt")
        assertTrue(WorkspaceMutationCoordinator.readLocalFileTyped(missing, expectAbsent = true) is FileRead.ExpectedAbsent)

        val bin = File(tempFolder.root, "img.bin")
        bin.writeBytes(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x00, 0x01))
        assertTrue(WorkspaceMutationCoordinator.readLocalFileTyped(bin) is FileRead.Binary)

        val large = File(tempFolder.root, "big.txt")
        large.writeBytes(ByteArray(1024) { 'a'.code.toByte() })
        assertTrue(WorkspaceMutationCoordinator.readLocalFileTyped(large, maxBytes = 512L) is FileRead.TooLarge)
    }
}
