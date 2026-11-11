package com.kiyori.feature.files

import com.ai.assistance.operit.data.preferences.FileManagerSettings
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.models.*
import com.kiyori.capability.files.FileManagerCategory
import com.kiyori.feature.files.models.*
import com.kiyori.feature.files.models.FileItem
import com.kiyori.feature.files.models.FileManagerCategoryIndex
import com.kiyori.feature.files.models.FileManagerFilter
import com.kiyori.feature.files.models.FileManagerFilterDraft
import com.kiyori.feature.files.models.FileManagerScrollPosition
import com.kiyori.feature.files.models.FileManagerShortcutScope
import com.kiyori.feature.files.models.FileManagerSortMode
import com.kiyori.feature.files.models.fileManagerCategoryProjection
import com.kiyori.feature.files.models.fileManagerShortcutCount
import com.kiyori.feature.files.models.fileManagerShortcutRoots
import com.kiyori.feature.files.models.from
import com.kiyori.feature.files.models.scanFileManagerCategories
import com.kiyori.feature.files.viewmodel.FileManagerCategoryCatalog
import java.nio.file.Files
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class FileManagerShortcutScopeTest {
    @get:Rule val temporary = TemporaryFolder()
    private fun file(name: String) = FileItem(name, false, 10, 100, displayName = name.substringAfterLast('/'))

    @Test fun `roots reject sibling prefix traversal and relative paths and merge overlapping roots`() {
        val root = temporary.newFolder("internal").toPath()
        assertEquals(setOf("Download", "Pictures"), fileManagerShortcutRoots(root.toString(),
            listOf(root.resolve("Download/app").toString(), root.resolve("Pictures").toString(),
                root.resolve("Download").toString(), root.resolve("Download").toString())).toSet())
        listOf(root.resolve("../outside").toString(), root.toString() + "-other/files", "Download").forEach { invalid ->
            assertThrows(IllegalArgumentException::class.java) { fileManagerShortcutRoots(root.toString(), listOf(invalid)) }
        }
        assertThrows(IllegalArgumentException::class.java) { FileManagerShortcutScope("a", "A", emptyList()) }
        assertThrows(IllegalArgumentException::class.java) { FileManagerShortcutScope("a", "A", listOf("../secret")) }
    }

    @Test fun `shortcut includes mixed formats but never similarly named sibling or other roots`() = runTest {
        val files = listOf(file("App/a.jpg"), file("App/b.mp4"), file("App/sub/source.kt"), file("App2/secret.jpg"), file("Else/a.jpg"))
        val catalog = FileManagerCategoryCatalog("/storage/test", backgroundScope, StandardTestDispatcher(testScheduler), { FileManagerSettings(imageMinBytes = 0, documentMinBytes = 0) }) { root, _ ->
            FileManagerCategoryIndex(root, files)
        }
        catalog.attach(); runCurrent()
        catalog.enterShortcut(FileManagerShortcutScope("apps/android", "应用", listOf("App")))
        assertEquals(files.take(3), catalog.index.files)
        catalog.select(catalog.matchingFiles())
        assertEquals(files.take(3), catalog.selectedFiles())
        catalog.enter(FileManagerCategory.IMAGE)
        assertEquals(listOf(files[0], files[3], files[4]), catalog.index.files)
        assertFalse(catalog.selectionMode)
    }

    @Test fun `shortcut sessions isolate filters selection scroll and cannot navigate above root`() = runTest {
        val catalog = FileManagerCategoryCatalog("/storage/test", backgroundScope, StandardTestDispatcher(testScheduler), { FileManagerSettings(imageMinBytes = 0, documentMinBytes = 0) })
        val first = FileManagerShortcutScope("a", "A", listOf("Download/A"))
        catalog.enterShortcut(first)
        catalog.applyFilter(FileManagerFilterDraft(noExtension = true))
        catalog.query = "notes"; catalog.toggle("Download/A/notes")
        catalog.saveScroll("list", FileManagerScrollPosition(8, 20))
        catalog.enterShortcut(FileManagerShortcutScope("b", "B", listOf("Download/B")))
        assertFalse(catalog.hasFilter); assertFalse(catalog.selectionMode); assertEquals("", catalog.query)
        assertEquals(FileManagerScrollPosition(), catalog.scrollPosition("list"))
        catalog.enterShortcut(first)
        assertTrue(catalog.hasFilter); assertEquals("notes", catalog.query)
        assertEquals(setOf("Download/A/notes"), catalog.selected)
        assertEquals(FileManagerScrollPosition(8, 20), catalog.scrollPosition("list"))
        catalog.exitSelection(); catalog.query = ""; catalog.applyFilter(FileManagerFilterDraft())
        assertFalse(catalog.navigateBack(true))
        assertEquals("Download/A", catalog.directory)
        assertThrows(IllegalArgumentException::class.java) { catalog.directory = "Download" }
    }

    @Test fun `changing roots invalidates selection and refresh removes deleted folders without leaving base`() = runTest {
        var files = listOf(file("App/child/a.txt"))
        val catalog = FileManagerCategoryCatalog("/storage/test", backgroundScope, StandardTestDispatcher(testScheduler), { FileManagerSettings(imageMinBytes = 0, documentMinBytes = 0) }) { root, _ ->
            FileManagerCategoryIndex(root, files)
        }
        catalog.attach(); runCurrent()
        catalog.enterShortcut(FileManagerShortcutScope("apps/android", "App", listOf("App")))
        catalog.directory = "App/child"; catalog.select(files)
        files = emptyList(); catalog.refresh(); runCurrent()
        assertEquals("App", catalog.directory); assertTrue(catalog.selected.isEmpty())
        catalog.enterShortcut(FileManagerShortcutScope("apps/android", "App", listOf("New")))
        assertFalse(catalog.selectionMode); assertEquals("New", catalog.directory)
    }

    @Test fun `scan includes empty folders but excludes hidden and trash from folder projection`() = runTest {
        val root = temporary.newFolder("folders").toPath()
        listOf("App/empty", "App/child", "App/.private", "App/.kiyori-recycle-bin").forEach { Files.createDirectories(root.resolve(it)) }
        Files.write(root.resolve("App/child/main.kt"), byteArrayOf(1))
        val index = scanFileManagerCategories(root, FileManagerSettings(showHiddenFiles = false))
        val projection = fileManagerCategoryProjection(index, "App", "", FileManagerSortMode.NAME, false)
        assertEquals(listOf("App/child", "App/empty"), projection.folders.map { it.path })
        assertEquals(listOf(1, 0), projection.folders.map { it.count })
        assertTrue(fileManagerCategoryProjection(index, "App", "", FileManagerSortMode.NAME, false,
            FileManagerFilter(formats = setOf("jpg"))).folders.isEmpty())
        assertEquals(listOf("App/child"), fileManagerCategoryProjection(index, "App", "main", FileManagerSortMode.NAME, false).folders.map { it.path })
    }

    @Test fun `multiple roots retain an empty selected directory without including its sibling`() = runTest {
        val directories = listOf("Download/Empty", "Pictures/App", "Download/Other").map { name ->
            FileItem(name, true, displayName = name.substringAfterLast('/'))
        }
        val catalog = FileManagerCategoryCatalog("/storage/test", backgroundScope, StandardTestDispatcher(testScheduler), { FileManagerSettings(imageMinBytes = 0, documentMinBytes = 0) }) { root, _ ->
            FileManagerCategoryIndex(root, directories = directories)
        }
        catalog.attach(); runCurrent()
        catalog.enterShortcut(FileManagerShortcutScope("apps/android", "App", listOf("Download/Empty", "Pictures/App")))
        val projection = fileManagerCategoryProjection(catalog.index, "Download", "", FileManagerSortMode.NAME, false)
        assertEquals(listOf("Download/Empty"), projection.folders.map { it.path })
        assertEquals(0, projection.folders.single().count)
    }

    @Test fun `shortcut counts include descendant mixed files once and exclude similarly named sibling`() {
        val root = temporary.newFolder("counts").toPath()
        val index = FileManagerCategoryIndex(root.toString(), listOf(file("Download/a.jpg"), file("Download/sub/b.mp4"),
            file("Download/sub/source.kt"), file("Downloads/not-in-scope.txt"), file("Pictures/c.png"), file("root.txt")))
        assertEquals(3, fileManagerShortcutCount(index, listOf(root.resolve("Download").toString())))
        assertEquals(4, fileManagerShortcutCount(index, listOf(root.resolve("Download").toString(),
            root.resolve("Download/sub").toString(), root.resolve("Pictures").toString(), root.resolve("Pictures").toString())))
        assertEquals(0, fileManagerShortcutCount(index, listOf(root.resolve("empty").toString())))
        assertEquals(6, fileManagerShortcutCount(index, listOf(root.toString(), root.resolve("Download").toString())))
        assertEquals(0, fileManagerShortcutCount(index.copy(files = emptyList()), listOf(root.toString())))
    }
}
