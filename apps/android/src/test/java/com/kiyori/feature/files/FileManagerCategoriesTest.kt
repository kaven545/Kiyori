package com.kiyori.feature.files

import com.ai.assistance.operit.data.preferences.*
import com.ai.assistance.operit.data.preferences.FileManagerSettings
import com.ai.assistance.operit.data.preferences.categoryView
import com.ai.assistance.operit.data.preferences.withCategoryView
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.models.*
import com.kiyori.capability.files.FileManagerCategory
import com.kiyori.data.preferences.*
import com.kiyori.feature.files.models.*
import com.kiyori.feature.files.models.FileItem
import com.kiyori.feature.files.models.FileManagerCategoryIndex
import com.kiyori.feature.files.models.FileManagerFileKind
import com.kiyori.feature.files.models.FileManagerFilterDraft
import com.kiyori.feature.files.models.FileManagerScrollPosition
import com.kiyori.feature.files.models.accepts
import com.kiyori.feature.files.models.fileManagerCategoryCanExtract
import com.kiyori.feature.files.models.fileManagerCategoryOpenLabel
import com.kiyori.feature.files.models.fileManagerFileKind
import com.kiyori.feature.files.models.fileManagerShareMime
import com.kiyori.feature.files.models.scanFileManagerCategories
import com.kiyori.feature.files.viewmodel.FileManagerCategoryCatalog
import java.nio.file.Files
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import kotlinx.serialization.json.Json
import org.junit.*
import org.junit.Assert.*

@OptIn(ExperimentalCoroutinesApi::class)
class FileManagerCategoriesTest {
    @get:Rule val temporary = org.junit.rules.TemporaryFolder()
    private fun file(name: String) = FileItem(name, false, fullPath = "/storage/test/$name", displayName = name.substringAfterLast('/'))

    @Test fun `single scan covers all search files while six category counts exclude source code`() = runTest {
        val root = temporary.newFolder().toPath()
        val names = listOf("A/photo.JPG", "B/photo.JPG", "A/movie.MP4", "B/song.FLAC", "A/book.pdf", "A/table.xlsx",
            "A/slides.pptx", "A/readme.markdown", "A/installer.APK", "B/bundle.xapk", "A/backup.tar.gz", "B/code.ts")
        names.forEach { val path = root.resolve(it); Files.createDirectories(path.parent); Files.write(path, byteArrayOf(1)) }
        val index = scanFileManagerCategories(root, FileManagerSettings(imageMinBytes = 0, documentMinBytes = 0))
        assertEquals(names.size, index.files.size)
        assertFalse(index.byCategory.values.flatten().any { it.name == "B/code.ts" })
        assertEquals(listOf(2, 1, 1, 4, 2, 1), FileManagerCategory.entries.map { category -> index.files.count(category::accepts) })
        assertEquals(FileManagerFileKind.CODE, fileManagerFileKind(file("code.ts")))
        assertFalse(FileManagerCategory.entries.any { it.accepts(FileItem("folder.jpg", true)) })
    }

    @Test fun `category switches isolate selection scope filter and scroll while reusing one scan`() = runTest {
        var scans = 0
        val files = listOf(file("A/photo.jpg"), file("B/movie.mp4"), file("B/song.mp3"))
        val catalog = FileManagerCategoryCatalog("/storage/test", backgroundScope, StandardTestDispatcher(testScheduler), { FileManagerSettings(imageMinBytes = 0, documentMinBytes = 0) }) { root, _ ->
            scans++; FileManagerCategoryIndex(root, files)
        }
        catalog.attach(); runCurrent()
        catalog.directory = "A"; catalog.query = "photo"; catalog.applyFilter(FileManagerFilterDraft(formats = "jpg"))
        catalog.select(catalog.matchingFiles()); catalog.saveScroll("position", FileManagerScrollPosition(7, 4))
        catalog.enter(FileManagerCategory.VIDEO); catalog.attach(); runCurrent()
        assertEquals(1, scans); assertEquals("", catalog.directory); assertEquals("", catalog.query)
        assertFalse(catalog.hasFilter); assertFalse(catalog.selectionMode)
        assertEquals(FileManagerScrollPosition(), catalog.scrollPosition("position"))
        assertEquals(listOf("B/movie.mp4"), catalog.index.files.map { it.name })
        catalog.enter(FileManagerCategory.IMAGE)
        assertEquals("A", catalog.directory); assertEquals("photo", catalog.query); assertTrue(catalog.hasFilter)
        assertEquals(setOf("A/photo.jpg"), catalog.selected)
        assertEquals(FileManagerScrollPosition(7, 4), catalog.scrollPosition("position"))
    }

    @Test fun `write invalidation during scan triggers exactly one fresh scan`() = runTest {
        var scans = 0
        val gate = CompletableDeferred<Unit>()
        val catalog = FileManagerCategoryCatalog("/storage/test", backgroundScope, StandardTestDispatcher(testScheduler), { FileManagerSettings(imageMinBytes = 0, documentMinBytes = 0) }) { root, _ ->
            if (++scans == 1) gate.await()
            FileManagerCategoryIndex(root, listOf(file(if (scans == 1) "old.jpg" else "new.jpg")))
        }
        catalog.attach(); runCurrent(); catalog.invalidate(); gate.complete(Unit); runCurrent()
        assertEquals(2, scans); assertEquals("new.jpg", catalog.index.files.single().name); assertFalse(catalog.loading)
    }

    @Test fun `permission change clears stale files immediately and reloads all counts`() = runTest {
        var scans = 0
        val catalog = FileManagerCategoryCatalog("/storage/test", backgroundScope, StandardTestDispatcher(testScheduler), { FileManagerSettings(imageMinBytes = 0, documentMinBytes = 0) }) { root, _ ->
            FileManagerCategoryIndex(root, if (++scans == 1) listOf(file("a.jpg"), file("b.mp3")) else emptyList())
        }
        catalog.attach("granted"); runCurrent(); catalog.toggle("a.jpg")
        catalog.attach("revoked")
        assertTrue(catalog.allIndex.files.isEmpty()); assertFalse(catalog.selectionMode)
        runCurrent(); assertEquals(2, scans); assertTrue(catalog.counts.isEmpty())
    }

    @Test fun `legacy image preferences and all category settings round trip independently`() {
        var settings = Json.decodeFromString<FileManagerSettings>("""{"imageGrid":false,"imageFolders":true}""")
        FileManagerCategory.entries.forEach { category ->
            val original = settings.categoryView(category)
            settings = settings.withCategoryView(category, original.copy(descending = false))
        }
        val restored = Json.decodeFromString<FileManagerSettings>(Json.encodeToString(FileManagerSettings.serializer(), settings))
        assertEquals(settings, restored)
        assertFalse(restored.imageGrid); assertTrue(restored.imageFolders)
        assertTrue(restored.categoryView(FileManagerCategory.VIDEO).grid)
        assertFalse(restored.categoryView(FileManagerCategory.AUDIO).grid)
        assertTrue(FileManagerCategory.entries.all { !restored.categoryView(it).descending })
    }

    @Test fun `multi file sharing uses exact common or mixed mime types`() {
        assertEquals("audio/mpeg", fileManagerShareMime(listOf("audio/mpeg", "audio/mpeg")))
        assertEquals("video/*", fileManagerShareMime(listOf("video/mp4", "video/webm")))
        assertEquals("*/*", fileManagerShareMime(listOf("application/pdf", "text/plain")))
        assertEquals("*/*", fileManagerShareMime(listOf("application/pdf", "application/zip")))
    }

    @Test fun `archive display does not claim unsupported built in extraction or package installation`() {
        assertTrue(fileManagerCategoryCanExtract(file("A/test.ZIP")))
        listOf("test.rar", "test.7z", "test.tar.gz").forEach {
            assertFalse(fileManagerCategoryCanExtract(file(it)))
            assertEquals("使用系统应用打开", fileManagerCategoryOpenLabel(file(it)))
        }
        assertEquals("使用系统安装器打开", fileManagerCategoryOpenLabel(file("app.apk")))
        assertEquals("使用系统应用打开", fileManagerCategoryOpenLabel(file("app.xapk")))
    }
}
