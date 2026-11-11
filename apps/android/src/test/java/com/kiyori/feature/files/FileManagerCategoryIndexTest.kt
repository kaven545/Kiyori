package com.kiyori.feature.files

import com.ai.assistance.operit.data.preferences.*
import com.ai.assistance.operit.data.preferences.FileManagerHiddenEntry
import com.ai.assistance.operit.data.preferences.FileManagerSettings
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.models.*
import com.kiyori.data.preferences.*
import com.kiyori.feature.files.models.*
import com.kiyori.feature.files.models.FileItem
import com.kiyori.feature.files.models.FileManagerCategoryIndex
import com.kiyori.feature.files.models.FileManagerFilterDraft
import com.kiyori.feature.files.models.FileManagerSortMode
import com.kiyori.feature.files.models.fileManagerCategoryProjection
import com.kiyori.feature.files.models.fileManagerIndexedNameValid
import com.kiyori.feature.files.models.scanFileManagerCategories
import com.kiyori.feature.files.viewmodel.FileManagerCategoryCatalog
import java.nio.file.Files
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.*
import org.junit.Assert.*

@OptIn(ExperimentalCoroutinesApi::class)
class FileManagerCategoryIndexTest {
    @Test fun `nomedia propagates to descendants without hiding documents or directory entries`() = runTest {
        val root = temporary.newFolder("nomedia").toPath()
        fun file(path: String) { val target = root.resolve(path); Files.createDirectories(target.parent); Files.write(target, byteArrayOf(1)) }
        listOf("private/.nomedia", "private/a.JPG", "private/sub/b.mp4", "private/sub/c.mp3", "private/sub/d.txt",
            ".dot/a.jpg", "public/a.jpg", "private-old/b.jpg").forEach(::file)
        val settings = FileManagerSettings(showHiddenFiles = false, showSystemHiddenFiles = false)
        val hidden = scanFileManagerCategories(root, settings)
        assertEquals(setOf("private/sub/d.txt", "public/a.jpg", "private-old/b.jpg"), hidden.files.map { it.name }.toSet())
        assertTrue(hidden.directories.any { it.name == "private/sub" })
        assertTrue(fileManagerDirectoryHasNoMedia(root.resolve("private/sub").toFile()))
        val system = scanFileManagerCategories(root, settings.copy(showSystemHiddenFiles = true))
        assertTrue(system.files.any { it.name == "private/a.JPG" })
        assertFalse(system.files.any { it.name == ".dot/a.jpg" })
        val dots = scanFileManagerCategories(root, settings.copy(showHiddenFiles = true))
        assertTrue(dots.files.any { it.name == "private/.nomedia" })
        assertTrue(dots.files.any { it.name == ".dot/a.jpg" })
        assertFalse(dots.files.any { it.name == "private/a.JPG" })
    }
    @get:Rule val temporary = org.junit.rules.TemporaryFolder()
    private fun image(path: String, size: Long = 1, time: Long = 1) =
        FileItem(path, false, size, time, "/storage/test/$path", displayName = path.substringAfterLast('/'))
    private fun project(files: List<FileItem>, directory: String? = "", query: String = "",
        sort: FileManagerSortMode = FileManagerSortMode.NAME, descending: Boolean = false) =
        fileManagerCategoryProjection(FileManagerCategoryIndex("/storage/test", files), directory, query, sort, descending)

    @Test fun `directory tree retains only ancestors with images and direct root images`() {
        val files = listOf(image("DCIM/Camera/a.jpg"), image("DCIM/Other/b.png"), image("Pictures/c.gif"), image("root.webp"))
        val root = project(files)
        assertEquals(listOf("DCIM", "Pictures"), root.folders.map { it.path })
        assertEquals(listOf(2, 1), root.folders.map { it.count })
        assertEquals(listOf("root.webp"), root.files.map { it.name })
        assertEquals(listOf("DCIM/Camera", "DCIM/Other"), project(files, "DCIM").folders.map { it.path })
        assertEquals(listOf("DCIM/Camera/a.jpg"), project(files, "DCIM/Camera").files.map { it.name })
        assertTrue(project(files, "DC").folders.isEmpty())
        assertTrue(project(files, "missing").files.isEmpty())
    }
    @Test fun `flat sorting retains duplicate basenames and uses deterministic path tie break`() {
        val files = listOf(image("B/a.jpg", 2, 4), image("A/a.jpg", 2, 4), image("c.png", 1, 5))
        assertEquals(listOf("c.png", "A/a.jpg", "B/a.jpg"), project(files, null, sort = FileManagerSortMode.MODIFIED, descending = true).files.map { it.name })
        assertEquals(listOf("c.png", "A/a.jpg", "B/a.jpg"), project(files, null, sort = FileManagerSortMode.SIZE).files.map { it.name })
        assertEquals(listOf("A/a.jpg", "B/a.jpg", "c.png"), project(files, null).files.map { it.name })
        assertEquals(listOf("A/a.jpg"), project(files, null, "a/A.JPG").files.map { it.name })
    }
    @Test fun `indexed identities reject absolute paths traversal and mismatched destination names`() {
        listOf("/a.jpg", "../a.jpg", "A/../a.jpg", "A//a.jpg", "A/./a.jpg", "A\\a.jpg").forEach {
            assertFalse(it, fileManagerIndexedNameValid(image(it)))
        }
        assertFalse(fileManagerIndexedNameValid(image("A/a.jpg").copy(displayName = "b.jpg")))
        assertTrue(fileManagerIndexedNameValid(image("A/a.jpg")))
    }
    @Test fun `scan includes nomedia upper case and root images but excludes trash hidden and outside roots`() = runTest {
        val root = temporary.newFolder("internal").toPath()
        fun file(path: String) { val target = root.resolve(path); Files.createDirectories(target.parent); Files.write(target, byteArrayOf(1, 2)) }
        listOf("root.JPG", "DCIM/Camera/a.png", "other/.nomedia", "other/image.WEBP", "other/readme.txt", "src/main.kt", ".hidden/x.gif",
            ".kiyori-recycle-bin/id/payload.jpg", "private/y.avif").forEach(::file)
        Files.write(temporary.newFolder("linux").toPath().resolve("linux.jpg"), byteArrayOf(1))
        val settings = FileManagerSettings(showHiddenFiles = false, manuallyHiddenFiles = setOf(FileManagerHiddenEntry(root.resolve("private").toString())))
        val index = scanFileManagerCategories(root, settings)
        assertEquals(setOf("root.JPG", "DCIM/Camera/a.png", "other/image.WEBP", "other/readme.txt", "src/main.kt"), index.files.map { it.name }.toSet())
        assertFalse(index.byCategory.values.flatten().any { it.name == "src/main.kt" })
        assertEquals(listOf("src/main.kt"), fileManagerCategoryProjection(index, null, "MAIN.KT",
            FileManagerSortMode.NAME, false).files.map { it.name })
        assertEquals(0, index.unreadableCount)
        assertTrue(scanFileManagerCategories(root, settings.copy(showHiddenFiles = true, showManuallyHiddenFiles = true)).files.any { it.name == ".hidden/x.gif" })
    }
    @Test fun `scan does not follow symlink to other root`() = runTest {
        val root = temporary.newFolder("links").toPath()
        val outside = temporary.newFolder("outside").toPath()
        Files.write(outside.resolve("secret.jpg"), byteArrayOf(1))
        try { Files.createSymbolicLink(root.resolve("linux"), outside) }
        catch (error: java.nio.file.FileSystemException) { Assume.assumeNoException("Host cannot create symbolic links", error) }
        assertTrue(scanFileManagerCategories(root, FileManagerSettings(imageMinBytes = 0, documentMinBytes = 0)).files.isEmpty())
    }
    @Test fun `cancelled older scan cannot replace newer snapshot or selection`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val gate = CompletableDeferred<Unit>()
        var calls = 0
        val catalog = FileManagerCategoryCatalog("/storage/test", backgroundScope, dispatcher, { FileManagerSettings(imageMinBytes = 0, documentMinBytes = 0) }) { root, _ ->
            val call = ++calls
            if (call == 1) withContext(NonCancellable) { gate.await() }
            FileManagerCategoryIndex(root, listOf(image(if (call == 1) "old.jpg" else "new.jpg")))
        }
        catalog.refresh(); runCurrent(); catalog.refresh(); runCurrent()
        assertEquals("new.jpg", catalog.index.files.single().name)
        catalog.toggle("new.jpg"); gate.complete(Unit); runCurrent()
        assertEquals(setOf("new.jpg"), catalog.selected)
        assertFalse(catalog.loading)
    }
    @Test fun `visible catalog reuses one snapshot and only rescans after invalidation`() = runTest {
        var scans = 0
        val catalog = FileManagerCategoryCatalog("/storage/test", backgroundScope, StandardTestDispatcher(testScheduler), { FileManagerSettings(imageMinBytes = 0, documentMinBytes = 0) }) { root, _ ->
            scans++; FileManagerCategoryIndex(root, listOf(image("a.jpg")))
        }
        catalog.attach(); runCurrent()
        assertEquals(1, scans)
        catalog.detach(); catalog.attach(); runCurrent()
        assertEquals(1, scans)
        catalog.detach(); catalog.invalidate(); runCurrent()
        assertEquals(1, scans)
        catalog.attach(); runCurrent()
        assertEquals(2, scans)
        catalog.invalidate(); runCurrent()
        assertEquals(3, scans)
    }
    @Test fun `closing a document overlay keeps the source catalog subscribed`() = runTest {
        var scans = 0
        val catalog = FileManagerCategoryCatalog("/storage/test", backgroundScope, StandardTestDispatcher(testScheduler), { FileManagerSettings(imageMinBytes = 0, documentMinBytes = 0) }) { root, _ ->
            scans++; FileManagerCategoryIndex(root, listOf(image("a.jpg")))
        }
        catalog.attach(); catalog.attach(); runCurrent()
        assertEquals(1, scans)
        catalog.detach(); catalog.invalidate(); runCurrent()
        assertTrue(catalog.active)
        assertEquals(2, scans)
        catalog.detach(); catalog.invalidate(); runCurrent()
        assertFalse(catalog.active)
        assertEquals(2, scans)
    }
    @Test fun `hidden policy change discards the old range and reindexes once`() = runTest {
        var scans = 0
        var hidden = false
        val catalog = FileManagerCategoryCatalog("/storage/test", backgroundScope, StandardTestDispatcher(testScheduler),
            { FileManagerSettings(showHiddenFiles = hidden, imageMinBytes = 0, documentMinBytes = 0) }) { root, preferences ->
            scans++; FileManagerCategoryIndex(root, if (preferences.showHiddenFiles) listOf(image("a.jpg"), image(".h/b.jpg")) else listOf(image("a.jpg")))
        }
        catalog.attach(); runCurrent()
        assertEquals(listOf("a.jpg"), catalog.index.files.map { it.name })
        hidden = true; catalog.attach(); runCurrent()
        assertEquals(2, scans)
        assertEquals(listOf("a.jpg", ".h/b.jpg"), catalog.index.files.map { it.name })
        catalog.attach(); runCurrent()
        assertEquals(2, scans)
    }
    @Test fun `interrupted scan is retried instead of counting as a finished empty snapshot`() = runTest {
        var scans = 0
        val gate = CompletableDeferred<Unit>()
        val catalog = FileManagerCategoryCatalog("/storage/test", backgroundScope, StandardTestDispatcher(testScheduler), { FileManagerSettings(imageMinBytes = 0, documentMinBytes = 0) }) { root, _ ->
            if (++scans == 1) gate.await()
            FileManagerCategoryIndex(root, listOf(image("a.jpg")))
        }
        catalog.attach(); runCurrent()
        assertEquals(1, scans); assertFalse(catalog.loaded)
        catalog.cancel()
        assertFalse(catalog.loading)
        catalog.ensureLoaded(); runCurrent()
        assertEquals(2, scans); assertTrue(catalog.loaded)
        assertEquals("a.jpg", catalog.index.files.single().name)
    }
    @Test fun `selection helpers and filter stay inside the current matching scope`() = runTest {
        val files = listOf(image("A/a.jpg"), image("A/b.png"), image("B/c.jpg"))
        val catalog = FileManagerCategoryCatalog("/storage/test", backgroundScope, StandardTestDispatcher(testScheduler), { FileManagerSettings(imageMinBytes = 0, documentMinBytes = 0) }) { root, _ ->
            FileManagerCategoryIndex(root, files)
        }
        catalog.attach(); runCurrent()
        catalog.addAll(catalog.matchingFiles("A"))
        assertEquals(setOf("A/a.jpg", "A/b.png"), catalog.selected)
        catalog.addAll(catalog.matchingFiles("A"))
        assertEquals(2, catalog.selected.size)
        catalog.invert(catalog.matchingFiles("A"))
        assertTrue(catalog.selected.isEmpty())
        assertFalse(catalog.hasFilter)
        catalog.applyFilter(FileManagerFilterDraft(formats = "jpg"))
        assertTrue(catalog.hasFilter)
        assertEquals(listOf("A/a.jpg", "B/c.jpg"), catalog.matchingFiles().map { it.name })
        catalog.query = "b/"
        assertEquals(listOf("B/c.jpg"), catalog.matchingFiles().map { it.name })
        assertEquals(listOf("B/c.jpg"), fileManagerCategoryProjection(catalog.index, null, catalog.query,
            FileManagerSortMode.NAME, false, catalog.filter).files.map { it.name })
    }
    @Test fun `image back cancels selection then ascends folders then clears root scope`() = runTest {
        val catalog = FileManagerCategoryCatalog("/storage/test", backgroundScope, StandardTestDispatcher(testScheduler), { FileManagerSettings(imageMinBytes = 0, documentMinBytes = 0) })
        catalog.directory = "A/B"
        catalog.query = "photo"
        catalog.applyFilter(FileManagerFilterDraft(formats = "jpg"))
        catalog.toggle("A/B/photo.jpg")
        assertTrue(catalog.navigateBack(folders = true))
        assertTrue(catalog.selected.isEmpty())
        assertEquals("A/B", catalog.directory)
        assertTrue(catalog.navigateBack(folders = true)); assertEquals("A", catalog.directory)
        assertEquals("photo", catalog.query)
        assertTrue(catalog.navigateBack(folders = true)); assertEquals("", catalog.directory)
        assertTrue(catalog.navigateBack(folders = true)); assertEquals("", catalog.query)
        assertTrue(catalog.hasFilter)
        assertTrue(catalog.navigateBack(folders = true)); assertFalse(catalog.hasFilter)
        assertFalse(catalog.navigateBack(folders = true))
    }

    @Test fun `back exits empty or populated selection atomically without navigating`() = runTest {
        val catalog = FileManagerCategoryCatalog("/storage/test", backgroundScope, StandardTestDispatcher(testScheduler), { FileManagerSettings(imageMinBytes = 0, documentMinBytes = 0) })
        for (empty in listOf(false, true)) {
            catalog.directory = "A/B"; catalog.query = "photo"
            catalog.toggle("A/B/photo.jpg")
            if (empty) catalog.clearSelection()
            assertTrue(catalog.selectionMode)
            assertTrue(catalog.navigateBack(folders = true))
            assertFalse(catalog.selectionMode); assertTrue(catalog.selected.isEmpty())
            assertEquals("A/B", catalog.directory); assertEquals("photo", catalog.query)
        }
        catalog.toggle("a.jpg"); catalog.toggle("a.jpg")
        assertTrue(catalog.selectionMode)
        assertTrue(catalog.navigateBack(folders = false))
        assertFalse(catalog.selectionMode); assertEquals("photo", catalog.query)
    }

    @Test fun `all images back ignores a retained folder and delegates root exit`() = runTest {
        val catalog = FileManagerCategoryCatalog("/storage/test", backgroundScope, StandardTestDispatcher(testScheduler), { FileManagerSettings(imageMinBytes = 0, documentMinBytes = 0) })
        catalog.directory = "A/B"
        assertFalse(catalog.navigateBack(folders = false))
        assertEquals("A/B", catalog.directory)
        catalog.query = "photo"
        assertTrue(catalog.navigateBack(folders = false))
        assertFalse(catalog.navigateBack(folders = false))
    }

    @Test fun `scan failure is visible and keeps last successful snapshot`() = runTest {
        var fail = false
        val catalog = FileManagerCategoryCatalog("/storage/test", backgroundScope, StandardTestDispatcher(testScheduler), { FileManagerSettings(imageMinBytes = 0, documentMinBytes = 0) }) { root, _ ->
            if (fail) throw java.io.IOException("permission denied")
            FileManagerCategoryIndex(root, listOf(image("a.jpg")))
        }
        catalog.refresh(); runCurrent(); fail = true; catalog.refresh(); runCurrent()
        assertEquals("permission denied", catalog.error)
        assertEquals("a.jpg", catalog.index.files.single().name)
        assertFalse(catalog.loading)
    }
}
