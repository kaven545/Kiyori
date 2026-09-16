package com.ai.assistance.operit.ui.features.toolbox.screens.filemanager

import com.ai.assistance.operit.data.preferences.*
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.models.*
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.models.FileManagerSortMode
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.viewmodel.FileManagerImageCatalog
import java.nio.file.Files
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.*
import org.junit.Assert.*

@OptIn(ExperimentalCoroutinesApi::class)
class FileManagerImageIndexTest {
    @get:Rule val temporary = org.junit.rules.TemporaryFolder()
    private fun image(path: String, size: Long = 1, time: Long = 1) =
        FileItem(path, false, size, time, "/storage/test/$path", displayName = path.substringAfterLast('/'))
    private fun project(files: List<FileItem>, directory: String? = "", query: String = "",
        sort: FileManagerSortMode = FileManagerSortMode.NAME, descending: Boolean = false) =
        fileManagerImageProjection(FileManagerImageIndex("/storage/test", files), directory, query, sort, descending)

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
        listOf("root.JPG", "DCIM/Camera/a.png", "other/.nomedia", "other/image.WEBP", "other/readme.txt", ".hidden/x.gif",
            ".kiyori-recycle-bin/id/payload.jpg", "private/y.avif").forEach(::file)
        Files.write(temporary.newFolder("linux").toPath().resolve("linux.jpg"), byteArrayOf(1))
        val settings = FileManagerSettings(showHiddenFiles = false, manuallyHiddenFiles = setOf(FileManagerHiddenEntry(root.resolve("private").toString())))
        val index = scanFileManagerImages(root, settings)
        assertEquals(setOf("root.JPG", "DCIM/Camera/a.png", "other/image.WEBP"), index.files.map { it.name }.toSet())
        assertEquals(0, index.unreadableCount)
        assertTrue(scanFileManagerImages(root, settings.copy(showHiddenFiles = true, showManuallyHiddenFiles = true)).files.any { it.name == ".hidden/x.gif" })
    }
    @Test fun `scan does not follow symlink to other root`() = runTest {
        val root = temporary.newFolder("links").toPath()
        val outside = temporary.newFolder("outside").toPath()
        Files.write(outside.resolve("secret.jpg"), byteArrayOf(1))
        try { Files.createSymbolicLink(root.resolve("linux"), outside) }
        catch (error: java.nio.file.FileSystemException) { Assume.assumeNoException("Host cannot create symbolic links", error) }
        assertTrue(scanFileManagerImages(root, FileManagerSettings()).files.isEmpty())
    }
    @Test fun `cancelled older scan cannot replace newer snapshot or selection`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val gate = CompletableDeferred<Unit>()
        var calls = 0
        val catalog = FileManagerImageCatalog("/storage/test", backgroundScope, dispatcher, { FileManagerSettings() }) { root, _ ->
            val call = ++calls
            if (call == 1) withContext(NonCancellable) { gate.await() }
            FileManagerImageIndex(root, listOf(image(if (call == 1) "old.jpg" else "new.jpg")))
        }
        catalog.refresh(); runCurrent(); catalog.refresh(); runCurrent()
        assertEquals("new.jpg", catalog.index.files.single().name)
        catalog.toggle("new.jpg"); gate.complete(Unit); runCurrent()
        assertEquals(setOf("new.jpg"), catalog.selected)
        assertFalse(catalog.loading)
    }
    @Test fun `scan failure is visible and keeps last successful snapshot`() = runTest {
        var fail = false
        val catalog = FileManagerImageCatalog("/storage/test", backgroundScope, StandardTestDispatcher(testScheduler), { FileManagerSettings() }) { root, _ ->
            if (fail) throw java.io.IOException("permission denied")
            FileManagerImageIndex(root, listOf(image("a.jpg")))
        }
        catalog.refresh(); runCurrent(); fail = true; catalog.refresh(); runCurrent()
        assertEquals("permission denied", catalog.error)
        assertEquals("a.jpg", catalog.index.files.single().name)
        assertFalse(catalog.loading)
    }
}
