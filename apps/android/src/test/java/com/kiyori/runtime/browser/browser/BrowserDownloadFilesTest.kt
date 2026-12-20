package com.kiyori.runtime.browser.browser

import java.io.IOException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BrowserDownloadFilesTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun unicodeNamesRespectBothLimitsAndKeepDistinctSuffixes() {
        // 统一由 BrowserDownloadNameBounds 预留 ".part.2147483647"（16 字节），上限 239 UTF-8 字节。
        val full = "文".repeat(78) + ".zip"
        assertEquals(full, normalizeBrowserDownloadFileName(full))
        val named = resolveAvailableBrowserDownloadFileName(full) { it == full }
        assertTrue(named.endsWith(" (1).zip"))
        assertTrue(named.toByteArray().size <= 239)
        listOf("🐱".repeat(190) + ".mp4", "a." + "x".repeat(300), "文".repeat(180)).forEach { name ->
            val normalized = normalizeBrowserDownloadFileName(name)
            assertTrue(normalized.length <= 180 && normalized.toByteArray().size <= 239)
            assertTrue(Charsets.UTF_8.newEncoder().canEncode(normalized))
        }
        val max255 = "文".repeat(83) + ".zip"
        assertEquals(max255, BrowserDownloadFiles.candidate(max255, 0))
    }

    @Test
    fun destinationReservationsIncludeLegacyPartsAndPackageDirectoriesInBothOrders() {
        listOf("movie.part", "movie.part.0", "movie.files").forEach { path ->
            assertTrue(browserDownloadPathsConflict("movie", path))
            assertTrue(browserDownloadPathsConflict(path, "movie"))
        }
        assertFalse(browserDownloadPathsConflict("movie", "movie.part.mp4"))
        folder.newFolder("movie.m3u8.files")
        folder.newFile("movie (1).m3u8.part.7")
        assertEquals("movie (2).m3u8", resolveUniqueBrowserDownloadFile(folder.root, "movie.m3u8").name)
    }

    @Test
    fun lateConflictNeverOverwritesTheWinnerOrConsumesParts() {
        val a = folder.newFile("a").apply { writeText("abc") }
        val b = folder.newFile("b").apply { writeText("def") }
        val output = folder.root.resolve("result")
        assertThrows(FileAlreadyExistsException::class.java) {
            BrowserDownloadFiles.publish(listOf(a, b), output) { staged, target ->
                assertEquals("abcdef", staged.toFile().readText())
                assertTrue(target.toFile().createNewFile())
                target.toFile().writeText("winner")
                throw FileAlreadyExistsException(target.toString())
            }
        }
        assertEquals("winner", output.readText())
        assertEquals("abc", a.readText())
        assertEquals("def", b.readText())
        assertEquals(setOf("a", "b", "result"), folder.root.list().orEmpty().toSet())
    }

    @Test
    fun missingPartAndCommitFailureLeaveNoVisibleOutput() {
        val a = folder.newFile("a").apply { writeText("keep") }
        val missing = folder.root.resolve("missing")
        val output = folder.root.resolve("result")
        assertThrows(IOException::class.java) {
            BrowserDownloadFiles.publish(listOf(a, missing), output) { _, _ -> error("unexpected commit") }
        }
        assertThrows(IOException::class.java) {
            BrowserDownloadFiles.publish(listOf(a), output) { _, _ -> throw IOException("failed") }
        }
        assertEquals("keep", a.readText())
        assertFalse(output.exists())
    }

    @Test
    fun processedOutputIsStagedBesideItsDestination() {
        val input = folder.newFile("input").apply { writeText("data") }
        val output = folder.newFolder("public").resolve("published")
        BrowserDownloadFiles.publish(listOf(input), output) { staged, target ->
            assertEquals(target.parent, staged.parent)
            Files.move(staged, target)
        }
        assertEquals("data", output.readText())
        assertEquals("data", input.readText())
    }
}
