package com.kiyori.feature.files

import com.ai.assistance.operit.data.preferences.FileManagerHiddenEntry
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.models.*
import com.kiyori.feature.files.models.*
import com.kiyori.feature.files.models.FileItem
import com.kiyori.feature.files.models.FileManagerFilter
import com.kiyori.feature.files.models.FileManagerPaneState
import com.kiyori.feature.files.models.fileManagerAllSelected
import com.kiyori.feature.files.models.mergeFileManagerSelection
import com.kiyori.feature.files.models.projectFileManagerDirectory
import kotlinx.coroutines.CancellationException
import org.junit.Assert.*
import org.junit.Test

class FileManagerDirectoryProjectionTest {
    @Test fun `system media hiding is independent and keeps documents directories and recycled files`() {
        val state = FileManagerPaneState("/root", null, entries = listOf(
            FileItem("photo.jpg", false, noMedia = true),
            FileItem("audio.mp3", false, noMedia = true),
            FileItem("video.mp4", false, noMedia = true),
            FileItem("notes.txt", false, noMedia = true),
            FileItem("folder", true, noMedia = true),
            FileItem("visible.jpg", false),
            FileItem(".dot.txt", false),
            FileItem("recycled.jpg", false, noMedia = true, recycledOriginalPath = "/old/recycled.jpg"),
        ))
        val hidden = projectFileManagerDirectory(state, false, true, emptySet(), showSystemHidden = false)
        assertEquals(setOf("..", "folder", "notes.txt", "visible.jpg", "recycled.jpg"), hidden.files.map { it.name }.toSet())
        val shown = projectFileManagerDirectory(state, false, true, emptySet(), showSystemHidden = true)
        assertEquals(7, shown.totalCount)
        assertFalse(shown.files.any { it.name == ".dot.txt" })
    }

    @Test fun `local timestamp hint never changes serialized directory tool contract`() {
        val entry = com.ai.assistance.operit.core.tools.DirectoryListingData.FileEntry("file", false, 1, "rw", "Sep 18 00:00", 1234L)
        val json = kotlinx.serialization.json.Json.encodeToString(
            com.ai.assistance.operit.core.tools.DirectoryListingData.FileEntry.serializer(), entry)
        assertFalse(json.contains("Epoch"))
        val decoded = kotlinx.serialization.json.Json.decodeFromString(
            com.ai.assistance.operit.core.tools.DirectoryListingData.FileEntry.serializer(), json)
        assertNull(decoded.lastModifiedEpochMillis)
        assertEquals(entry.lastModified, decoded.lastModified)
    }

    @Test fun `large directory keeps natural order metadata and indexed identities`() {
        val files = (20_000 downTo 1).map { FileItem("file$it.txt", false, it.toLong()) }
        val state = FileManagerPaneState("/root", null, entries = files + FileItem("folder", true))
        val result = projectFileManagerDirectory(state, true, false, emptySet())
        assertEquals(20_002, result.files.size)
        assertEquals(listOf("..", "folder", "file1.txt", "file2.txt"), result.files.take(4).map { it.name })
        assertEquals(1, result.folderCount)
        assertEquals(20_000, result.fileCount)
        assertEquals(20_001, result.totalCount)
        assertSame(files.first(), result.byName["file20000.txt"])
    }

    @Test fun `hidden ancestor rules are environment isolated and counts exclude hidden entries`() {
        val files = listOf(FileItem("private", true), FileItem("private2", true), FileItem(".dot", false))
        val state = FileManagerPaneState("/root", null, entries = files, filter = FileManagerFilter(name = "2"))
        val hidden = setOf(FileManagerHiddenEntry("/root/private", "android"), FileManagerHiddenEntry("/root/private2", "linux"))
        val result = projectFileManagerDirectory(state, false, false, hidden)
        assertEquals(listOf("..", "private2"), result.files.map { it.name })
        assertEquals(1, result.totalCount)
        val nested = projectFileManagerDirectory(state.copy(path = "/root/private/sub"), true, false, hidden)
        assertEquals(listOf(".."), nested.files.map { it.name })
    }

    @Test fun `overlapping large selection merges once and ignores parent navigation`() {
        val files = (1..20_000).map { FileItem("item$it", false) }
        val merged = mergeFileManagerSelection(files.take(15_000), listOf(FileItem("..", true)) + files.drop(5_000))
        assertEquals(files, merged)
        assertTrue(fileManagerAllSelected(listOf(FileItem("..", true)) + files, merged))
        assertFalse(fileManagerAllSelected(files, merged.dropLast(1)))
        assertFalse(fileManagerAllSelected(listOf(FileItem("..", true)), merged))
    }

    @Test fun `projection observes cancellation during sort and filter`() {
        val state = FileManagerPaneState("/root", null, entries = (10_000 downTo 1).map { FileItem("$it", false) })
        var checks = 0
        assertThrows(CancellationException::class.java) {
            projectFileManagerDirectory(state, true, false, emptySet()) {
                if (++checks == 3) throw CancellationException("superseded")
            }
        }
        assertEquals(3, checks)
    }
}
