package com.kiyori.feature.files.components

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FileListPaneParentPathTest {

    @Test
    fun `resolveFileListParentPath handles root single-segment nested and trailing slash paths`() {
        assertEquals("/", resolveFileListParentPath("/"))
        assertEquals("/", resolveFileListParentPath(""))
        assertEquals("/", resolveFileListParentPath("/foo"))
        assertEquals("/", resolveFileListParentPath("/foo/"))
        assertEquals("/foo", resolveFileListParentPath("/foo/bar"))
        assertEquals("/foo/bar", resolveFileListParentPath("/foo/bar/baz.txt"))
        assertEquals("/storage/emulated", resolveFileListParentPath("/storage/emulated/0/"))
    }

    @Test
    fun `resolveFileListParentPath normalizes repeated slashes and unicode segments`() {
        assertEquals("/", resolveFileListParentPath("///"))
        assertEquals("/foo", resolveFileListParentPath("/foo//bar//"))
        assertEquals("/storage/文档", resolveFileListParentPath("/storage/文档/项目 资料/"))
        assertEquals("/", resolveFileListParentPath("singleSegmentWithoutSlash"))
    }

    @Test
    fun `dead uncalled FileListPane composable stays removed while helper remains reachable`() {
        val file = File(System.getProperty("user.dir"), "src/main/java/com/kiyori/feature/files/components/FileListPane.kt")
        val source = file.readText()
        assertFalse("Uncalled FileListPane composable should stay removed", source.contains("fun FileListPane("))
        assertTrue(source.contains("internal fun resolveFileListParentPath("))
    }

    @Test
    fun `formatFileListTimestamp formats valid epoch with and without seconds and guards non-positive`() {
        assertEquals("", formatFileListTimestamp(0L, showSeconds = false))
        assertEquals("", formatFileListTimestamp(-100L, showSeconds = true))

        val withoutSeconds = formatFileListTimestamp(1_700_000_000_000L, showSeconds = false)
        val withSeconds = formatFileListTimestamp(1_700_000_000_000L, showSeconds = true)
        assertTrue("Expected yyyy-MM-dd HH:mm, got $withoutSeconds", Regex("""\d{4}-\d{2}-\d{2} \d{2}:\d{2}""").matches(withoutSeconds))
        assertTrue("Expected yyyy-MM-dd HH:mm:ss, got $withSeconds", Regex("""\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}""").matches(withSeconds))
        assertTrue(withSeconds.startsWith(withoutSeconds))
    }
}
