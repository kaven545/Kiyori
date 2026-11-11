package com.kiyori.feature.files

import com.ai.assistance.operit.data.preferences.FileManagerSettings
import com.kiyori.capability.files.FileManagerCategory
import com.kiyori.feature.files.models.*
import com.kiyori.feature.files.viewmodel.FileManagerCategoryCatalog
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class FileManagerSmallFileFilterTest {
    @Test fun `image and document limits are independent and equal boundary is visible`() {
        val settings = FileManagerSettings(imageMinBytes = 100L * 1024, documentMinBytes = 0)
        val files = listOf(FileItem("small", false, 30L * 1024), FileItem("equal", false, 100L * 1024))
        assertEquals(listOf(files.last()), FileManagerCategory.IMAGE.visibleFiles(files, settings))
        assertEquals(files, FileManagerCategory.DOCUMENT.visibleFiles(files, settings))
        assertEquals(files, FileManagerCategory.VIDEO.visibleFiles(files, settings))
    }
    @Test fun `strict threshold only changes image and document projections`() {
        val files = listOf(FileItem("below.jpg", false, 30719), FileItem("equal.jpg", false, 30720), FileItem("above.jpg", false, 30721))
        for (category in listOf(FileManagerCategory.IMAGE, FileManagerCategory.DOCUMENT)) {
            assertEquals(listOf("equal.jpg", "above.jpg"), category.visibleFiles(files, FileManagerSettings()).map { it.name })
            assertEquals(files, category.visibleFiles(files, FileManagerSettings(imageMinBytes = 0, documentMinBytes = 0)))
        }
        assertEquals(files, FileManagerCategory.VIDEO.visibleFiles(files, FileManagerSettings()))
    }
    @Test fun `toggle updates counts and selection without losing raw index or rescanning`() = runTest {
        var preferences = FileManagerSettings(imageMinBytes = 0, documentMinBytes = 0)
        var scans = 0
        val files = listOf(FileItem("a.jpg", false, 1), FileItem("b.jpg", false, 30720), FileItem("c.pdf", false, 1), FileItem("d.mp4", false, 1))
        val catalog = FileManagerCategoryCatalog("/root", backgroundScope, StandardTestDispatcher(testScheduler), { preferences }) { root, _ ->
            scans++; FileManagerCategoryIndex(root, files)
        }
        catalog.attach(); runCurrent()
        catalog.select(catalog.index.files)
        preferences = preferences.copy(imageMinBytes = 30L * 1024, documentMinBytes = 30L * 1024)
        catalog.updateDisplayPolicy(preferences)
        assertEquals(listOf("b.jpg"), catalog.index.files.map { it.name })
        assertEquals(setOf("b.jpg"), catalog.selected)
        assertEquals(1, catalog.counts[FileManagerCategory.IMAGE])
        assertEquals(0, catalog.counts[FileManagerCategory.DOCUMENT])
        assertEquals(1, catalog.counts[FileManagerCategory.VIDEO])
        assertEquals(files, catalog.allIndex.files)
        preferences = preferences.copy(imageMinBytes = 0, documentMinBytes = 0)
        catalog.ensureLoaded()
        assertEquals(2, catalog.index.files.size)
        assertEquals(1, scans)
    }
}
