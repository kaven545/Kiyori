package com.kiyori.feature.files

import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.models.*
import com.kiyori.feature.files.models.*
import com.kiyori.feature.files.models.FileItem
import com.kiyori.feature.files.models.FileManagerFilter
import com.kiyori.feature.files.models.FileManagerLocation
import com.kiyori.feature.files.models.FileManagerPaneState
import com.kiyori.feature.files.models.FileManagerSortMode
import com.kiyori.feature.files.models.compareFileManagerNames
import com.kiyori.feature.files.models.fileManagerCanNavigateUp
import com.kiyori.feature.files.models.fileManagerComparator
import com.kiyori.feature.files.models.projectFileManagerDirectory
import com.kiyori.feature.files.utils.formatFileSize
import org.junit.Assert.*
import org.junit.Test

class FileManagerBrowserPolicyTest {
    @Test fun `natural names handle numeric runs leading zeroes and arbitrarily large integers`() {
        val names = listOf("file10", "file002", "file2", "file1", "file999999999999999999999999999999")
        assertEquals(listOf("file1", "file2", "file002", "file10", "file999999999999999999999999999999"),
            names.sortedWith(::compareFileManagerNames))
    }

    @Test fun `comparator is antisymmetric and transitive for mixed names`() {
        val names = listOf("a", "A", "a0", "a00", "a2", "a10", "a02", "a02b", "a2z", "目录10", "目录2", "📄")
        names.forEach { a -> names.forEach { b ->
            assertEquals(Integer.signum(compareFileManagerNames(a, b)), -Integer.signum(compareFileManagerNames(b, a)))
            names.forEach { c -> if (compareFileManagerNames(a, b) <= 0 && compareFileManagerNames(b, c) <= 0) {
                assertTrue(compareFileManagerNames(a, c) <= 0)
            } }
        } }
    }

    @Test fun `directories remain first in either direction and numeric fields never overflow`() {
        val entries = listOf(FileItem("file10", false, Long.MAX_VALUE), FileItem("file2", false, 2), FileItem("folder", true))
        assertEquals(listOf("folder", "file2", "file10"), entries.sortedWith(fileManagerComparator(FileManagerSortMode.SIZE, false)).map { it.name })
        assertEquals(listOf("folder", "file10", "file2"), entries.sortedWith(fileManagerComparator(FileManagerSortMode.SIZE, true)).map { it.name })
    }

    @Test fun `filter excludes backend dot entries and preserves legitimate whitespace`() {
        val entries = listOf(".", "..", ".hidden", "Report.TXT", " report ").map { FileItem(it, false) }
        assertEquals(listOf(" report ", "Report.TXT"), projectFileManagerDirectory(
            FileManagerPaneState("/", null, entries = entries, filter = FileManagerFilter(name = "report")),
            false, false, emptySet()).files.map { it.name })
        assertEquals(listOf("..", " report "), projectFileManagerDirectory(
            FileManagerPaneState("/root", null, entries = entries, filter = FileManagerFilter(name = " report ")),
            true, false, emptySet()).files.map { it.name })
    }

    @Test fun `internal storage keeps stepping up through every ancestor to the filesystem root`() {
        assertTrue(fileManagerCanNavigateUp(FileManagerLocation("/storage/emulated/0", null)))
        assertTrue(fileManagerCanNavigateUp(FileManagerLocation("/storage/emulated", null)))
        assertTrue(fileManagerCanNavigateUp(FileManagerLocation("/storage", null)))
        assertFalse(fileManagerCanNavigateUp(FileManagerLocation("/", null)))
    }

    @Test fun `filesystem roots and the recycle bin never offer an inoperative parent`() {
        assertFalse(fileManagerCanNavigateUp(FileManagerLocation("/", "linux")))
        assertFalse(fileManagerCanNavigateUp(FileManagerLocation("/回收站", "recycle")))
        assertFalse(fileManagerCanNavigateUp(FileManagerLocation("/storage/test/sub", "recycle")))
        assertTrue(fileManagerCanNavigateUp(FileManagerLocation("/storage/test/sub", null)))
    }

    @Test fun `compact sizes retain two decimal places and scale through units`() {
        assertEquals("0 B", formatFileSize(0))
        assertEquals("957 B", formatFileSize(957))
        assertEquals("1.00 KiB", formatFileSize(1024))
        assertEquals("4.47 MiB", formatFileSize(4_687_135))
        assertEquals("1.00 GiB", formatFileSize(1_073_741_824))
        assertEquals("1.00 TiB", formatFileSize(1_099_511_627_776))
        assertEquals("8.00 EiB", formatFileSize(Long.MAX_VALUE))
    }
}
