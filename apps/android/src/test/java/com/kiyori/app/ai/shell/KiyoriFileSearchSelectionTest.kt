package com.kiyori.app.ai.shell

import com.kiyori.feature.files.models.FileItem
import com.kiyori.feature.files.models.FileManagerFilter
import org.junit.Assert.*
import org.junit.Test

class KiyoriFileSearchSelectionTest {
    private val files = listOf(FileItem("a.jpg", false), FileItem("b.txt", false))

    @Test fun `pending result and stale mixed selection cannot become partial actions`() {
        assertNull(fileHomeSearchSelection(null, setOf("a.jpg")))
        assertNull(fileHomeSearchSelection(files, setOf("a.jpg", "deleted.txt")))
        assertNull(fileHomeSearchSelection(files.take(1), setOf("a.jpg", "b.txt")))
    }

    @Test fun `sorting keeps selection while refreshed result objects replace old metadata`() {
        val refreshed = files.reversed().map { it.copy(size = 123) }
        assertEquals(refreshed, fileHomeSearchSelection(refreshed, setOf("a.jpg", "b.txt")))
        assertEquals(emptyList<FileItem>(), fileHomeSearchSelection(files, emptySet()))
    }

    @Test fun `same basename from different directories remains independently selected`() {
        val duplicates = listOf("A/same.jpg", "B/same.jpg").map { FileItem(it, false, displayName = "same.jpg") }
        assertEquals(listOf(duplicates[1]), fileHomeSearchSelection(duplicates, setOf("B/same.jpg")))
        assertNull(fileHomeSearchSelection(duplicates.take(1), setOf("A/same.jpg", "B/same.jpg")))
    }

    @Test fun rankNamesBeforePathOnlyMatches() {
        val names = listOf("TEST", "Test.pdf", "my-test.pdf", "other.pdf")
        assertEquals(listOf(0, 1, 2, 3), names.map { searchMatchRank(it, "test") })
    }

    @Test fun `format summary reflects extension scope rather than unrelated size filters`() {
        assertEquals("全部格式", fileHomeSearchFormatLabel(FileManagerFilter()))
        assertEquals("全部格式", fileHomeSearchFormatLabel(FileManagerFilter(minimum = 100)))
        assertEquals("JPG、PNG", fileHomeSearchFormatLabel(FileManagerFilter(formats = setOf("png", "jpg"))))
        assertEquals("无扩展名", fileHomeSearchFormatLabel(FileManagerFilter(noExtension = true)))
        assertEquals("TAR.GZ、无扩展名", fileHomeSearchFormatLabel(FileManagerFilter(formats = setOf("tar.gz"), noExtension = true)))
    }
}
