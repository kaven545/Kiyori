package com.kiyori.runtime.browser.browser

import org.junit.Assert.*
import org.junit.Test

class BrowserDownloadNameBoundsTest {
    private fun checkBounds(name: String) {
        assertTrue(name.length <= 180)
        assertTrue("$name.part.2147483647".toByteArray().size <= 255)
        assertEquals(name, name.toByteArray().toString(Charsets.UTF_8))
        assertEquals(name, normalizeBrowserDownloadFileName(name))
    }

    @Test fun unicodeNamesReserveSpaceForTemporarySegmentsAndCompoundExtensions() {
        for (stem in listOf("😀", "文件", "字A😀", "é", "a")) {
            for (n in 1..200) {
                val name = normalizeBrowserDownloadFileName(stem.repeat(n) + ".tar.gz")
                checkBounds(name)
                assertTrue(name.endsWith(".tar.gz"))
            }
        }
        assertEquals("a".repeat(176) + ".apk", normalizeBrowserDownloadFileName("a".repeat(300) + ".apk"))
    }

    @Test fun collisionIndexAndBothSuffixesSurviveTruncation() {
        val visited = mutableSetOf<String>()
        val available = resolveAvailableBrowserDownloadFileName("长😀".repeat(100) + ".tar.xz") {
            checkBounds(it)
            assertTrue(visited.add(it))
            visited.size <= 101
        }
        assertTrue(available.endsWith(" (101).tar.xz"))
    }

    @Test fun giantExtensionAndControlCharactersCannotDefeatBounds() {
        for (input in listOf("a." + "z".repeat(700), "😀." + "中".repeat(200), "." + "a".repeat(500))) {
            checkBounds(normalizeBrowserDownloadFileName(input))
            var calls = 0
            checkBounds(resolveAvailableBrowserDownloadFileName(input) { calls++ < 1 })
        }
        assertEquals("a_b_c_.pdf", normalizeBrowserDownloadFileName("a\u0081b/c?.pdf"))
    }

    @Test fun renameRejectsInvalidOrLossyChangesBeforeSubmission() {
        val rename = BrowserDownloadRenameMode.RENAME
        val suffix = BrowserDownloadRenameMode.SUFFIX
        for (input in listOf("", "..", "../other", "a:b", "a.", "歌".repeat(100))) {
            assertNotNull(input, browserDownloadRenameError("a.zip", rename, input))
        }
        for (input in listOf("..zip", "bad name", "a/", "zip.")) {
            assertNotNull(input, browserDownloadRenameError("a.zip", suffix, input))
        }
        assertNull(browserDownloadRenameError("a.zip", suffix, ".tar.gz"))
        assertEquals("a.tar.gz", buildBrowserDownloadRenameTarget("a.zip", suffix, ".tar.gz"))
        assertEquals("a.b.zip", buildBrowserDownloadRenameTarget("a.b.zip", rename, "a.b"))
        assertEquals("renamed.mp4", buildBrowserDownloadRenameTarget("a.mp4", rename, "renamed"))
        assertEquals("renamed.mkv", buildBrowserDownloadRenameTarget("a.mp4", rename, "renamed.mkv"))
        assertEquals(".hidden.zip", buildBrowserDownloadRenameTarget(".hidden", suffix, "zip"))
    }

    @Test fun malformedExtendedNamesNeverWinWithReplacementCharacters() {
        for (value in listOf("%", "%2", "%XX", "%E4%B8", "%FF", "%C0%AF")) {
            assertNull(decodeDownloadDispositionValue("UTF-8", value))
        }
        assertNull(decodeDownloadDispositionValue("unsupported-charset", "a"))
        assertEquals("中+%+.zip", decodeDownloadDispositionValue("UTF-8", "%E4%B8%AD+%25%2B.zip"))
        assertEquals("café", decodeDownloadDispositionValue("ISO-8859-1", "caf%E9"))
    }
}
