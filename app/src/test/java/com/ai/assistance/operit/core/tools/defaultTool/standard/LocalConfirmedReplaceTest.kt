package com.ai.assistance.operit.core.tools.defaultTool.standard

import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.FileTime
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LocalConfirmedReplaceTest {
    @get:Rule val folder = TemporaryFolder()
    private val root get() = folder.root.toPath()
    private val commit: (Path, Path) -> Unit = { from, to -> Files.move(from, to) }
    private fun file(name: String, text: String = name) = Files.write(root.resolve(name), text.toByteArray())
    private fun content(path: Path) = String(Files.readAllBytes(path))
    private fun fingerprint(path: Path) = inspectManagedTree(path).fingerprint
    private fun replace(from: Path, to: Path, move: Boolean = false, writer: (Path, Path) -> Unit = commit) =
        replaceLocalConfirmed(from, to, fingerprint(from), fingerprint(to), move, writer)

    @Test fun `copy replaces complete target and retains source with no staging`() {
        val from = file("source", "完整的新内容")
        val to = file("target", "old")
        replace(from, to)
        assertEquals("完整的新内容", content(to))
        assertEquals(content(to), content(from))
        assertEquals(2, root.toFile().list()!!.size)
    }

    @Test fun `zero byte replacement is not mistaken for absent data`() {
        val from = file("source", "")
        val to = file("target", "old")
        replace(from, to)
        assertEquals(0L, Files.size(to))
        assertTrue(Files.exists(from))
    }

    @Test fun `move publishes target before source deletion`() {
        val from = file("source", "incoming")
        val to = file("target", "old")
        replace(from, to, true) { a, b ->
            if (a == from) assertEquals("incoming", content(to))
            commit(a, b)
        }
        assertFalse(Files.exists(from))
        assertEquals("incoming", content(to))
        assertEquals(1, root.toFile().list()!!.size)
    }

    @Test fun `directory replacement removes old only content and preserves empty directories`() = withAndroidManagedAttributes {
        val from = Files.createDirectory(root.resolve("source"))
        Files.createDirectory(from.resolve("empty"))
        Files.write(from.resolve("新文件.txt"), "new".toByteArray())
        val to = Files.createDirectory(root.resolve("target"))
        Files.write(to.resolve("old-only"), "old".toByteArray())
        listOf(from.resolve("empty"), from, to).forEach { Files.setLastModifiedTime(it, FileTime.fromMillis(1_000_000)) }
        replace(from, to, true)
        assertFalse(Files.exists(from))
        assertFalse(Files.exists(to.resolve("old-only")))
        assertTrue(Files.isDirectory(to.resolve("empty")))
        assertEquals("new", content(to.resolve("新文件.txt")))
    }

    @Test fun `changed confirmation never mutates either side`() {
        val from = file("source")
        val to = file("target")
        val old = fingerprint(to)
        Files.write(to, "changed target".toByteArray())
        assertThrows(IllegalStateException::class.java) {
            replaceLocalConfirmed(from, to, fingerprint(from), old, false) { _, _ -> fail("must not commit") }
        }
        assertEquals("changed target", content(to))
        assertEquals("source", content(from))
    }

    @Test fun `type mismatch same file and parent child replacements are rejected before writes`() {
        val from = file("source")
        val directory = Files.createDirectory(root.resolve("directory"))
        assertThrows(IllegalArgumentException::class.java) { replace(from, directory) }
        assertThrows(IllegalArgumentException::class.java) { replace(from, from) }
        val child = Files.createDirectory(directory.resolve("child"))
        assertThrows(IllegalArgumentException::class.java) { replace(child, directory) }
        assertThrows(IllegalArgumentException::class.java) { replace(directory, child) }
        assertEquals("source", content(from))
        assertTrue(Files.isDirectory(child))
    }

    @Test fun `hardlink aliases cannot replace or delete the same physical source`() {
        val from = file("source")
        val alias = Files.createLink(root.resolve("alias"), from)
        assertThrows(IllegalArgumentException::class.java) { replace(from, alias, true) }
        assertEquals("source", content(from))
        assertEquals("source", content(alias))
    }

    @Test fun `copy failure keeps the old target and source`() {
        val from = file("source")
        val to = file("target")
        assertThrows(LocalCopyException::class.java) { replace(from, to) { _, _ -> throw IOException("no space") } }
        assertEquals("source", content(from))
        assertEquals("target", content(to))
    }

    @Test fun `publication failure restores old target and preserves source`() {
        val from = file("source")
        val to = file("target")
        assertThrows(LocalCopyException::class.java) {
            replace(from, to) { a, b ->
                if (a.fileName.toString() == "incoming" && b == to) throw IOException("publish failed")
                commit(a, b)
            }
        }
        assertEquals("source", content(from))
        assertEquals("target", content(to))
    }

    @Test fun `competing destination is never overwritten and old target has a recovery path`() {
        val from = file("source")
        val to = file("target")
        val error = assertThrows(LocalCopyException::class.java) {
            replace(from, to) { a, b ->
                if (a.fileName.toString() == "incoming" && b == to) Files.write(to, "competing".toByteArray())
                commit(a, b)
            }
        }
        assertEquals("source", content(from))
        assertEquals("competing", content(to))
        assertEquals("target", content(Path.of(requireNotNull(error.stagingPath)).resolve("previous")))
    }

    @Test fun `source change after publication retains source and reports partial move`() {
        val from = file("source")
        val to = file("target")
        val error = assertThrows(LocalCopyException::class.java) {
            replace(from, to, true) { a, b ->
                commit(a, b)
                if (a.fileName.toString() == "incoming" && b == to) Files.write(from, "changed source".toByteArray())
            }
        }
        assertEquals(FileCopyErrorCode.SOURCE_RETAINED, error.code)
        assertEquals("source", content(to))
        assertEquals("changed source", content(from))
    }

    @Test fun `old target mutation after isolation is restored and never deleted`() {
        val from = file("source")
        val to = file("target")
        assertThrows(LocalCopyException::class.java) {
            replace(from, to) { a, b ->
                commit(a, b)
                if (a == to) Files.write(b, "modified old target".toByteArray())
            }
        }
        assertEquals("source", content(from))
        assertEquals("modified old target", content(to))
    }

    @Test fun `destination mutation after publication retains source and old backup`() {
        val from = file("source")
        val to = file("target")
        val error = assertThrows(LocalCopyException::class.java) {
            replace(from, to, true) { a, b ->
                commit(a, b)
                if (a.fileName.toString() == "incoming" && b == to) Files.write(to, "external mutation".toByteArray())
            }
        }
        assertEquals(FileCopyErrorCode.SOURCE_RETAINED, error.code)
        assertEquals("source", content(from))
        assertEquals("external mutation", content(to))
        assertEquals("target", content(Path.of(requireNotNull(error.stagingPath)).resolve("previous")))
    }
}
