package com.kiyori.runtime.tools.builtin.standard

import java.nio.file.*
import java.util.zip.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LocalArchiveExtractionTest {
    @get:Rule val folder = TemporaryFolder()
    private val root get() = folder.root.toPath()
    private val commit: (Path, Path) -> Unit = { from, to -> Files.move(from, to) }
    private fun extractManagedZip(source: Path, destination: Path, commit: (Path, Path) -> Unit,
        active: () -> Unit = {}, maxBytes: Long = ARCHIVE_MAX_BYTES) =
        extractManagedArchive(source, destination, emptyList(), false, commit, active, maxBytes = maxBytes)
    private fun archive(vararg entries: Pair<String, String>): Path = root.resolve("input.zip").also { path ->
        ZipOutputStream(Files.newOutputStream(path)).use { zip -> entries.forEach { (name, text) ->
            zip.putNextEntry(ZipEntry(name)); zip.write(text.toByteArray()); zip.closeEntry()
        } }
    }
    @Test fun `extracts unicode and empty folders while retaining original`() {
        val source = archive("目录/" to "", "目录/文字.txt" to "你好", "空/" to "")
        val target = root.resolve("out")
        extractManagedZip(source, target, commit)
        assertEquals("你好", Files.readString(target.resolve("目录/文字.txt")))
        assertTrue(Files.isDirectory(target.resolve("空"))); assertTrue(Files.exists(source))
    }
    @Test fun `traversal never publishes output or touches sibling`() {
        val keep = Files.writeString(root.resolve("keep"), "safe")
        val source = archive("../keep" to "overwrite")
        assertThrows(IllegalArgumentException::class.java) { extractManagedZip(source, root.resolve("out"), commit) }
        assertEquals("safe", Files.readString(keep)); assertFalse(Files.exists(root.resolve("out")))
        assertEquals(2, folder.root.list()!!.size)
    }
    @Test fun `size budget cleans partial extraction`() {
        val source = archive("large" to "0123456789")
        assertThrows(IllegalArgumentException::class.java) { extractManagedZip(source, root.resolve("out"), commit, maxBytes = 4) }
        assertEquals(listOf("input.zip"), folder.root.list()!!.toList())
    }
    @Test fun `target race preserves existing content and source`() {
        val source = archive("note" to "abc")
        val target = root.resolve("out")
        assertThrows(FileAlreadyExistsException::class.java) { extractManagedZip(source, target, { _, to -> Files.createDirectory(to); throw FileAlreadyExistsException(to.toString()) }) }
        assertTrue(Files.isDirectory(target)); assertTrue(Files.exists(source)); assertEquals(2, folder.root.list()!!.size)
    }
    @Test fun `truncated central directory is rejected`() {
        val source = archive("note" to "abc")
        val bytes = Files.readAllBytes(source)
        Files.write(source, bytes.copyOf(bytes.size - 22))
        assertThrows(IllegalArgumentException::class.java) { extractManagedZip(source, root.resolve("out"), commit) }
        assertFalse(Files.exists(root.resolve("out")))
    }
    @Test fun `cancellation before publication cleans temporary directory`() {
        val source = archive("note" to "abc")
        var calls = 0
        assertThrows(kotlinx.coroutines.CancellationException::class.java) {
            extractManagedZip(source, root.resolve("out"), commit, { if (++calls > 2) throw kotlinx.coroutines.CancellationException() })
        }
        assertFalse(Files.exists(root.resolve("out"))); assertEquals(1, folder.root.list()!!.size)
    }

    @Test fun `saved AES password is matched after a wrong candidate without prompting`() {
        val source = root.resolve("encrypted.zip")
        val params = net.lingala.zip4j.model.ZipParameters().apply {
            fileNameInZip = "秘密/文本.txt"; isEncryptFiles = true
            encryptionMethod = net.lingala.zip4j.model.enums.EncryptionMethod.AES
        }
        net.lingala.zip4j.io.outputstream.ZipOutputStream(Files.newOutputStream(source), "正确密码".toCharArray()).use {
            it.putNextEntry(params); it.write("secret".toByteArray()); it.closeEntry()
        }
        assertEquals(1, listManagedArchive(source, emptyList()).size)
        assertThrows(ArchivePasswordException::class.java) {
            extractManagedArchive(source, root.resolve("bad"), listOf("wrong"), false, commit)
        }
        assertFalse(Files.exists(root.resolve("bad")))
        extractManagedArchive(source, root.resolve("good"), listOf("wrong", "正确密码"), false, commit)
        assertEquals("secret", Files.readString(root.resolve("good/秘密/文本.txt")))
    }

    @Test fun `current directory conflict preserves all original content`() {
        val source = archive("a" to "new", "b" to "new")
        Files.writeString(root.resolve("b"), "existing")
        assertThrows(IllegalArgumentException::class.java) {
            extractManagedArchive(source, root, emptyList(), true, commit)
        }
        assertFalse(Files.exists(root.resolve("a")))
        assertEquals("existing", Files.readString(root.resolve("b")))
    }

    @Test fun `current directory publication failure rolls back preceding roots`() {
        val source = archive("a" to "A", "b" to "B")
        var calls = 0
        assertThrows(java.io.IOException::class.java) {
            extractManagedArchive(source, root, emptyList(), true, { from, to ->
                if (++calls == 2) throw java.io.IOException("injected")
                commit(from, to)
            })
        }
        assertEquals(listOf("input.zip"), folder.root.list()!!.toList())
    }

    @Test fun `file directory collision never publishes`() {
        val source = archive("a" to "x", "a/b" to "y")
        assertThrows(IllegalArgumentException::class.java) { extractManagedZip(source, root.resolve("out"), commit) }
        assertFalse(Files.exists(root.resolve("out")))
    }

    @Test fun `unsafe paths and excessive nesting are rejected`() {
        listOf("/absolute", "a/../b", "a//b", "C:/a", "a\\b", "a/./b", "x\u0000y", (1..129).joinToString("/") { "x" }).forEach { name ->
            assertThrows(IllegalArgumentException::class.java) { managedArchiveName(name) }
        }
        assertEquals("文件.tar", archiveBaseName("文件.tar.zip"))
        assertEquals("文件", archiveBaseName("文件.tar.gz"))
        assertEquals("目录/文件", managedArchiveName("././目录/文件"))
        assertThrows(IllegalArgumentException::class.java) { managedArchiveName("./../outside") }
    }

    @Test fun `password protected compression round trips unicode and empty directory`() {
        val file = Files.writeString(root.resolve("文字.txt"), "你好")
        val empty = Files.createDirectory(root.resolve("空"))
        val source = root.resolve("out.zip")
        zipManagedEntries(listOf(file, empty), source, commit, password = "p@ss")
        extractManagedArchive(source, root.resolve("restored"), listOf("p@ss"), false, commit)
        assertEquals("你好", Files.readString(root.resolve("restored/文字.txt")))
        assertTrue(Files.isDirectory(root.resolve("restored/空")))
    }
    @Test fun `compression retains relative parents for same named sources in different folders`() {
        val a = Files.createDirectory(root.resolve("A"))
        val b = Files.createDirectory(root.resolve("B"))
        val first = Files.writeString(a.resolve("same.txt"), "first")
        val second = Files.writeString(b.resolve("same.txt"), "second")
        val archive = root.resolve("selected.zip")
        zipManagedEntries(listOf(first, second), archive, commit)
        extractManagedArchive(archive, root.resolve("out"), emptyList(), false, commit)
        assertEquals("first", Files.readString(root.resolve("out/A/same.txt")))
        assertEquals("second", Files.readString(root.resolve("out/B/same.txt")))
    }
    @Test fun `seven zip LZMA2 lists and extracts through bounded decoder`() {
        val input = Files.writeString(root.resolve("input.txt"), "7z 内容")
        val source = root.resolve("sample.7z")
        org.apache.commons.compress.archivers.sevenz.SevenZOutputFile(source.toFile()).use { seven ->
            val entry = seven.createArchiveEntry(input.toFile(), "目录/文字.txt")
            seven.putArchiveEntry(entry); seven.write(Files.readAllBytes(input)); seven.closeArchiveEntry()
        }
        assertEquals("目录/文字.txt", listManagedArchive(source, emptyList()).single().name)
        extractManagedArchive(source, root.resolve("out"), emptyList(), false, commit)
        assertEquals("7z 内容", Files.readString(root.resolve("out/目录/文字.txt")))
    }
    @Test fun `symbolic link entries are rejected before publication`() {
        val source = archive("link" to "../outside")
        val bytes = Files.readAllBytes(source)
        val central = bytes.indices.first { i -> i + 46 < bytes.size && bytes[i] == 0x50.toByte() && bytes[i + 1] == 0x4b.toByte() && bytes[i + 2] == 1.toByte() && bytes[i + 3] == 2.toByte() }
        bytes[central + 40] = 0xff.toByte(); bytes[central + 41] = 0xa1.toByte()
        Files.write(source, bytes)
        assertThrows(IllegalArgumentException::class.java) { extractManagedZip(source, root.resolve("out"), commit) }
        assertFalse(Files.exists(root.resolve("out")))
    }
    @Test fun `rollback failure retains recovery location and never claims success`() {
        val source = archive("a" to "A", "b" to "B")
        var calls = 0
        val error = assertThrows(LocalCopyException::class.java) {
            extractManagedArchive(source, root, emptyList(), true, { from, to ->
                if (++calls >= 2) throw java.io.IOException("publication and rollback failure")
                commit(from, to)
            })
        }
        assertNotNull(error.stagingPath)
        assertTrue(Files.isDirectory(Paths.get(error.stagingPath)))
        assertTrue(Files.exists(source))
        assertTrue(Files.exists(root.resolve("a")) || Files.exists(root.resolve("b")))
    }
    @Test fun `encrypted seven zip headers and content match saved password candidates`() {
        val source = root.resolve("encrypted.7z")
        requireNotNull(javaClass.getResourceAsStream("/archives/encrypted.7z")).use { Files.copy(it, source) }
        assertThrows(ArchivePasswordException::class.java) { listManagedArchive(source, listOf("wrong")) }
        val entries = listManagedArchive(source, listOf("wrong", "fixture-pass"))
        assertEquals("archive_fixture.txt", entries.single().name)
        extractManagedArchive(source, root.resolve("out"), listOf("wrong", "fixture-pass"), false, commit)
        assertTrue(Files.readString(root.resolve("out/archive_fixture.txt")).contains("Unicode 内容"))
    }
}
