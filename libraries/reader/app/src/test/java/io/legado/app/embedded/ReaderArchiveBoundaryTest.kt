package io.legado.app.embedded

import io.legado.app.utils.compress.ZipUtils
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

class ReaderArchiveBoundaryTest {
    @Test fun validNestedBackupAndDotDirectoryExtractWithoutChangingContent() {
        val root = Files.createTempDirectory("reader-zip-").toFile()
        try {
            val files = ZipUtils.unZipToPath(archive("./", "./backup/正文.txt"), root)
            assertEquals(listOf(root.resolve("backup/正文.txt")), files)
            assertEquals("原始内容", files.single().readText())
        } finally { root.deleteRecursively() }
    }

    @Test fun traversalAndSiblingPrefixCannotWriteOutsideBackup() {
        val parent = Files.createTempDirectory("reader-zip-boundary-").toFile()
        val root = parent.resolve("reader").apply { mkdir() }
        try {
            listOf("../reader-other/private.txt", "../host.txt", "/absolute.txt", "a/../../host.txt",
                "..\\host.txt", "D:/host.txt").forEach { name ->
                assertThrows(name, SecurityException::class.java) { ZipUtils.unZipToPath(archive(name), root) }
            }
            assertFalse(parent.resolve("reader-other").exists())
            assertFalse(parent.resolve("host.txt").exists())
        } finally { parent.deleteRecursively() }
    }

    private fun archive(vararg names: String): ByteArrayInputStream {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip -> names.forEach { name ->
            zip.putNextEntry(ZipEntry(name))
            if (!name.endsWith('/')) zip.write("原始内容".toByteArray())
            zip.closeEntry()
        } }
        return ByteArrayInputStream(bytes.toByteArray())
    }
}
