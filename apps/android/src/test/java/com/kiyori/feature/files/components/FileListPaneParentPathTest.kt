package com.kiyori.feature.files.components

import org.junit.Assert.assertEquals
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
