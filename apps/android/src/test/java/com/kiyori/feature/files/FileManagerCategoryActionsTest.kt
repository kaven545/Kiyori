package com.kiyori.feature.files

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModelStore
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.tools.*
import com.ai.assistance.operit.core.tools.DirectoryListingData
import com.ai.assistance.operit.core.tools.FileContentData
import com.ai.assistance.operit.core.tools.FileInspectionData
import com.ai.assistance.operit.core.tools.FileOperationData
import com.ai.assistance.operit.data.model.*
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolResult
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.models.*
import com.kiyori.capability.files.FileManagerCategory
import com.kiyori.data.model.*
import com.kiyori.feature.files.models.*
import com.kiyori.feature.files.models.FileItem
import com.kiyori.feature.files.models.FileManagerActionKind
import com.kiyori.feature.files.models.FileManagerCategoryIndex
import com.kiyori.feature.files.models.FileManagerConflictAction
import com.kiyori.feature.files.models.FileManagerConflictDecision
import com.kiyori.feature.files.models.FileManagerLocation
import com.kiyori.feature.files.models.FileManagerOpenKind
import com.kiyori.feature.files.models.FileManagerShortcutScope
import com.kiyori.feature.files.models.FileManagerTransferOutcome
import com.kiyori.feature.files.models.accepts
import com.kiyori.feature.files.models.fileManagerBatchRenameError
import com.kiyori.feature.files.models.fileManagerBatchRenameName
import com.kiyori.feature.files.models.from
import com.kiyori.feature.files.viewmodel.FileManagerViewModel
import com.kiyori.runtime.tools.*
import com.kiyori.runtime.tools.builtin.standard.FileCopyErrorCode
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.*
import org.junit.Assert.*
import org.mockito.MockedStatic
import org.mockito.Mockito
import org.mockito.kotlin.*

@OptIn(ExperimentalCoroutinesApi::class)
class FileManagerCategoryActionsTest {
    private val dispatcher = StandardTestDispatcher()
    private val context: Context = mock()
    private val store = ViewModelStore()
    private lateinit var log: MockedStatic<Log>
    private val requests = mutableListOf<AITool>()
    private val images = listOf("A/same.jpg", "B/same.jpg").map {
        FileItem(it, false, 4, 12, "/storage/test/$it", displayName = "same.jpg")
    }
    private var writes = 0
    private var conflictSecond = false
    private var unknownFirst = false
    @Before fun setup() {
        Dispatchers.setMain(dispatcher); log = Mockito.mockStatic(Log::class.java)
        whenever(context.getString(R.string.file_manager_home)).thenReturn("Home")
    }
    @After fun cleanup() { store.clear(); dispatcher.scheduler.runCurrent(); Dispatchers.resetMain(); log.close() }
    private fun model(entries: List<FileItem> = images): FileManagerViewModel = FileManagerViewModel(context, "/storage/test", dispatcher,
        categoryScanner = { root, _ -> FileManagerCategoryIndex(root, entries) }) { tool ->
        requests += tool
        val path = tool.parameters.firstOrNull { it.name == "path" || it.name == "source" }?.value.orEmpty()
        when (tool.name) {
            "list_files" -> ToolResult(tool.name, true, DirectoryListingData(path,
                listOf(DirectoryListingData.FileEntry("same.jpg", false, 4, "rw", "2026-09-16"))))
            "file_info" -> ToolResult(tool.name, true, FileInspectionData(path, false, 4, 1, 0, 12, true, true, "fingerprint-$path"))
            "read_file_full" -> ToolResult(tool.name, true, FileContentData(path, "example", 7))
            else -> {
                writes++
                if (unknownFirst && writes == 1) throw java.io.IOException("result lost")
                val conflict = conflictSecond && writes == 2
                ToolResult(tool.name, !conflict, FileOperationData("copy", path = path, successful = !conflict,
                    details = if (conflict) "exists" else "done", errorCode = if (conflict) FileCopyErrorCode.CONFLICT else null), if (conflict) "exists" else null)
            }
        }
    }.also {
        store.put("manager", it)
        // 操作契约使用微小夹具；显式关闭新的展示过滤，阈值行为由独立套件验证。
        it.categoryCatalog.updateDisplayPolicy(com.ai.assistance.operit.data.preferences.FileManagerSettings(imageMinBytes = 0, documentMinBytes = 0))
        it.categoryCatalog.refresh(); dispatcher.scheduler.runCurrent(); requests.clear()
    }
    private fun AITool.parameter(name: String) = parameters.single { it.name == name }.value

    @Test fun `category compression sends indexed source paths and chosen output`() = runTest(dispatcher) {
        val model = model()
        model.beginCategoryAction(images, FileManagerActionKind.ZIP); runCurrent()
        model.updateArchiveAction(destination = FileManagerLocation("/chosen", null))
        model.confirmContextAction(); runCurrent()
        val request = requests.single { it.name == "zip_files" }
        assertEquals("[\"/storage/test/A/same.jpg\",\"/storage/test/B/same.jpg\"]", request.parameter("sources"))
        assertEquals("/chosen/归档.zip", request.parameter("destination"))
        assertTrue(model.actionState!!.completed)
    }

    @Test fun `category batch extraction retains each indexed archive parent in source paths`() = runTest(dispatcher) {
        val archives = listOf("A/one.zip", "B/two.7z").map { FileItem(it, false, 4, 12,
            "/storage/test/$it", displayName = it.substringAfterLast('/')) }
        val model = model(archives)
        model.categoryCatalog.enter(FileManagerCategory.ARCHIVE)
        model.beginCategoryAction(archives, FileManagerActionKind.EXTRACT); runCurrent()
        model.updateArchiveAction(destination = FileManagerLocation("/chosen", null))
        model.confirmContextAction(); runCurrent()
        val archiveRequests = requests.filter { it.name == "zip_files" }
        assertEquals(listOf("/storage/test/A/one.zip", "/storage/test/B/two.7z"), archiveRequests.map { it.parameter("source") })
        assertEquals(listOf("/chosen/one", "/chosen/two"), archiveRequests.map { it.parameter("destination") })
    }

    @Test fun `history save as copies original sources without changing current pane`() = runTest(dispatcher) {
        val model = model()
        val currentPath = model.currentPath
        model.prepareSourceTransfer(listOf(FileManagerLocation("/outside/a.txt", null)), "/storage/test/saved", false)
        assertFalse(model.pendingCopy!!.moveRequested)
        assertEquals(currentPath, model.currentPath)
        model.confirmPaste(); runCurrent()
        val copy = requests.single { it.name == "copy_file" }
        assertEquals("/outside/a.txt", copy.parameter("source"))
        assertEquals("/storage/test/saved/a.txt", copy.parameter("destination"))
        assertEquals("no_replace", copy.parameter("copy_mode"))
        assertTrue(requests.none { it.name == "delete_file" || it.name == "move_file" })
    }

    @Test fun `history actions keep source environment and reject partial unsupported batch`() = runTest(dispatcher) {
        val model = model()
        val source = FileManagerLocation("/home/user/report.txt", "linux")
        model.shareSourceFiles(listOf(source))
        assertEquals("linux", model.pendingShare!!.environment)
        assertEquals(source.path, model.pendingShare!!.path)
        model.beginSourceAction(listOf(source), FileManagerActionKind.RENAME)
        assertEquals(FileManagerLocation("/home/user", "linux"), model.renameState.request!!.location)
        model.dismissRename()
        model.prepareSourceTransfer(listOf(source, FileManagerLocation("content://provider/doc", null)), "/storage/test", false)
        assertNull(model.pendingCopy)
        assertEquals(0, writes)
    }

    @Test fun `moving Linux history file refreshes the original Linux directory`() = runTest(dispatcher) {
        val model = model()
        model.navigateToPath("/home/user", "linux"); runCurrent(); requests.clear()
        model.prepareSourceTransfer(listOf(FileManagerLocation("/home/user/report.txt", "linux")), "/storage/test/saved", true)
        model.confirmPaste(); runCurrent()
        val move = requests.single { it.name == "move_file" }
        assertEquals("linux", move.parameter("source_environment"))
        assertEquals("android", move.parameter("dest_environment"))
        assertTrue(requests.any { it.name == "list_files" && it.parameter("path") == "/home/user" && it.parameter("environment") == "linux" })
    }

    @Test fun `history delete only inspects until original confirmation and keeps fingerprint`() = runTest(dispatcher) {
        val model = model()
        model.beginSourceAction(listOf(FileManagerLocation("/outside/report.txt", null)), FileManagerActionKind.DELETE)
        runCurrent()
        assertEquals(0, writes)
        assertEquals("/outside/report.txt", requests.single { it.name == "file_info" }.parameter("path"))
        model.confirmContextAction(); runCurrent()
        val delete = requests.single { it.name == "delete_file" }
        assertEquals("/outside/report.txt", delete.parameter("path"))
        assertEquals("recycle", delete.parameter("delete_mode"))
        assertEquals("fingerprint-/outside/report.txt", delete.parameter("fingerprint"))
    }

    @Test fun `shortcut mixed transfer keeps root scope and rejects a batch containing outside file`() = runTest(dispatcher) {
        val document = FileItem("A/notes.txt", false, 4, 12, "/storage/test/A/notes.txt", displayName = "notes.txt")
        val model = model(images + document)
        model.categoryCatalog.enterShortcut(FileManagerShortcutScope("apps/android", "App", listOf("A")))
        model.prepareCategoryTransfer(listOf(images[0], document), "/storage/test/target", false)
        assertEquals(setOf("A/same.jpg", "A/notes.txt"), model.pendingCopy!!.files.map { it.name }.toSet())
        model.dismissPaste()
        model.prepareCategoryTransfer(listOf(images[0], images[1]), "/storage/test/target", false)
        assertNull(model.pendingCopy)
        assertNotNull(model.openError)
        assertEquals(0, writes)
    }

    @Test fun `single indexed rename stays in original parent and uses no replace`() = runTest(dispatcher) {
        val model = model(); model.navigateToPath("/workspace", "linux"); runCurrent()
        model.categoryCatalog.select(images)
        model.beginRenameIndexedFiles(listOf(images[1]))
        assertEquals("/storage/test/B", model.renameState.request!!.location.path)
        assertEquals("same.jpg", model.renameState.newName)
        model.updateRenameName("new.jpg"); model.confirmRename(); model.confirmRename(); runCurrent()
        val rename = requests.single { it.name == "move_file" }
        assertEquals("/storage/test/B/same.jpg", rename.parameter("source"))
        assertEquals("/storage/test/B/new.jpg", rename.parameter("destination"))
        assertEquals("rename_no_replace", rename.parameter("move_mode"))
        assertNull(model.renameState.request)
        assertFalse(model.categoryCatalog.selectionMode)
    }

    @Test fun `indexed batch rename preserves parents of same named images`() = runTest(dispatcher) {
        val model = model(); model.beginRenameIndexedFiles(images); runCurrent()
        assertEquals(0, writes)
        model.updateActionName("{name}-{n}{ext}"); model.confirmContextAction(); runCurrent()
        val moves = requests.filter { it.name == "move_file" }
        assertEquals(listOf("/storage/test/A/same.jpg", "/storage/test/B/same.jpg"), moves.map { it.parameter("source") })
        assertEquals(listOf("/storage/test/A/same-1.jpg", "/storage/test/B/same-2.jpg"), moves.map { it.parameter("destination") })
        assertTrue(moves.all { it.parameter("move_mode") == "rename_no_replace" })
    }

    @Test fun `unknown indexed rename does not resubmit or continue batch`() = runTest(dispatcher) {
        unknownFirst = true
        val model = model(); model.beginRenameIndexedFiles(images); runCurrent()
        model.confirmContextAction(); runCurrent(); model.confirmContextAction(); runCurrent()
        assertEquals(1, writes)
        assertTrue(model.actionState!!.unknown)
        assertEquals(FileManagerTransferOutcome.NOT_STARTED, model.actionState!!.results.last().outcome)
    }

    @Test fun `indexed rename rejects unindexed source and traversal target`() = runTest(dispatcher) {
        val model = model(); model.beginRenameIndexedFiles(listOf(FileItem("../other.jpg", false)))
        assertNull(model.renameState.request)
        model.beginRenameIndexedFiles(listOf(images[0])); model.updateRenameName("../other.jpg")
        model.confirmRename(); runCurrent()
        assertNotNull(model.renameState.error); assertEquals(0, writes)
    }

    @Test fun `batch rename permits equal target basenames only in different parents`() {
        assertNull(fileManagerBatchRenameError(images, "new{ext}"))
        assertNotNull(fileManagerBatchRenameError(listOf(images[0], images[0].copy(name = "A/other.jpg")), "new{ext}"))
        assertNotNull(fileManagerBatchRenameError(images, "{name}{ext}"))
        assertEquals("same-1.jpg", fileManagerBatchRenameName(images[0], 0, "{name}-{n}{ext}"))
    }

    @Test fun `copy across directories preserves both identities and flattens only destination basenames`() = runTest(dispatcher) {
        val model = model(); model.prepareCategoryTransfer(images, "/storage/test/target", false)
        assertEquals(0, writes); model.confirmPaste(); runCurrent()
        val copies = requests.filter { it.name == "copy_file" }
        assertEquals(listOf("/storage/test/A/same.jpg", "/storage/test/B/same.jpg"), copies.map { it.parameter("source") })
        assertEquals(listOf("/storage/test/target/same.jpg", "/storage/test/target/same.jpg"), copies.map { it.parameter("destination") })
        assertEquals(listOf("A/same.jpg", "B/same.jpg"), model.transferState.results.map { it.name })
    }
    @Test fun `same basename conflict keeps both using original basename not relative source path`() = runTest(dispatcher) {
        conflictSecond = true
        val model = model(); model.prepareCategoryTransfer(images, "/storage/test/target", false); model.confirmPaste(); runCurrent()
        val conflict = requireNotNull(model.copyConflict)
        assertEquals("B/same.jpg", conflict.sourceName)
        model.resolveTransferConflict(conflict.id, FileManagerConflictDecision(FileManagerConflictAction.KEEP_BOTH)); runCurrent()
        val last = requests.last { it.name == "copy_file" }
        assertEquals("/storage/test/B/same.jpg", last.parameter("source"))
        assertEquals("/storage/test/target/same (副本).jpg", last.parameter("destination"))
        assertEquals(2, model.transferState.results.size)
    }
    @Test fun `unknown indexed move stops next file and retains distinct not started result`() = runTest(dispatcher) {
        unknownFirst = true
        val model = model(); model.prepareCategoryTransfer(images, "/storage/test/target", true); model.confirmPaste(); runCurrent()
        assertEquals(1, writes)
        assertEquals(listOf(FileManagerTransferOutcome.UNKNOWN, FileManagerTransferOutcome.NOT_STARTED), model.transferState.results.map { it.outcome })
    }
    @Test fun `delete inspects and submits both distinct paths only after explicit confirmation`() = runTest(dispatcher) {
        val model = model(); model.beginCategoryAction(images, FileManagerActionKind.DELETE); runCurrent()
        assertEquals(0, writes)
        assertEquals(2, model.actionState!!.inspections.size)
        model.confirmContextAction(); runCurrent()
        val deletes = requests.filter { it.name == "delete_file" }
        assertEquals(listOf("/storage/test/A/same.jpg", "/storage/test/B/same.jpg"), deletes.map { it.parameter("path") })
        assertTrue(deletes.all { it.parameter("delete_mode") == "recycle" && it.parameter("recursive") == "false" })
        assertEquals(listOf("A/same.jpg", "B/same.jpg"), model.actionState!!.results.map { it.name })
    }
    @Test fun `unindexed and traversal entries cannot become operation sources`() = runTest(dispatcher) {
        val model = model()
        model.prepareCategoryTransfer(listOf(FileItem("../outside.jpg", false)), "/storage/test/target", false)
        assertNull(model.pendingCopy)
        model.beginCategoryAction(listOf(FileItem("missing.jpg", false)), FileManagerActionKind.DELETE)
        assertNull(model.actionState); assertEquals(0, writes)
    }
    @Test fun `opening indexed image uses Android source independent of current Linux pane`() = runTest(dispatcher) {
        val model = model(); model.navigateToPath("/workspace", "linux"); runCurrent(); model.openIndexedFile(images[1])
        assertEquals("/storage/test/B/same.jpg", model.pendingOpen!!.path)
        assertNull(model.pendingOpen!!.environment)
        assertEquals("same.jpg", model.pendingOpen!!.name)
    }
    @Test fun `locating image loads Android parent and selects actual directory entry`() = runTest(dispatcher) {
        val model = model(); model.navigateToPath("/workspace", "linux"); runCurrent()
        model.locateIndexedFile("B/same.jpg"); runCurrent()
        assertEquals("/storage/test/B", model.currentPath)
        assertNull(model.currentEnvironment)
        assertEquals("same.jpg", model.selectedFiles.single().name)
        assertTrue(model.categoryCatalog.showingLocation)
    }

    @Test fun `located image consumes selection and nested directories before returning to images`() = runTest(dispatcher) {
        val model = model()
        model.navigateToPath("/workspace", "linux"); runCurrent()
        model.locateIndexedFile("B/same.jpg"); runCurrent()
        assertTrue(model.navigateBack(returnToCategory = true))
        assertTrue(model.selectedFiles.isEmpty())
        assertEquals("/storage/test/B", model.currentPath)
        model.navigateToPath("/storage/test/B/child", null); runCurrent()
        model.navigateToPath("/storage/test/B/child/deeper", null); runCurrent()
        assertTrue(model.navigateBack(returnToCategory = true)); runCurrent()
        assertEquals("/storage/test/B/child", model.currentPath)
        assertTrue(model.navigateBack(returnToCategory = true)); runCurrent()
        assertEquals("/storage/test/B", model.currentPath)
        assertFalse(model.navigateBack(returnToCategory = true))
        // 不能越过图片入口回到会话之前的 Linux 目录。
        assertNull(model.currentEnvironment)
        assertEquals("/storage/test/B", model.currentPath)
    }

    @Test fun `location filter is dismissed before image entry boundary and ordinary browser still navigates`() = runTest(dispatcher) {
        val model = model(); model.locateIndexedFile("A", directory = true); runCurrent()
        model.setDirectoryFilter("same")
        assertTrue(model.navigateBack(returnToCategory = true))
        assertFalse(model.activePaneState.hasFilter)
        assertFalse(model.navigateBack(returnToCategory = true))
        assertTrue(model.navigateBack()); runCurrent()
        assertEquals("/storage/test", model.currentPath)
    }

    @Test fun `destination and recycle entry boundaries return without leaking previous history`() = runTest(dispatcher) {
        val model = model()
        for ((path, environment) in listOf("/storage/test/target" to null, "/回收站" to "recycle")) {
            model.navigateToPath(path, environment); runCurrent()
            model.showCategoryLocation()
            assertFalse(model.navigateBack(returnToCategory = true))
            assertEquals(path, model.currentPath)
        }
    }

    @Test fun `every category opens and shares its indexed source without using the active directory`() = runTest(dispatcher) {
        val cases = mapOf("A/movie.mp4" to FileManagerOpenKind.MEDIA, "B/song.mp3" to FileManagerOpenKind.MUSIC,
            "C/note.txt" to FileManagerOpenKind.TEXT, "C/book.pdf" to FileManagerOpenKind.DOCUMENT,
            "D/app.apk" to FileManagerOpenKind.CHOOSE)
        val entries = cases.keys.map { FileItem(it, false, fullPath = "/storage/test/$it", displayName = it.substringAfterLast('/')) }
        val model = model(entries)
        entries.forEach { file ->
            model.categoryCatalog.enter(requireNotNull(FileManagerCategory.from(file)))
            model.openIndexedFile(file)
            assertEquals("/storage/test/${file.name}", model.pendingOpen!!.path)
            assertEquals(cases[file.name], model.pendingOpen!!.kind)
            model.finishOpen(model.pendingOpen!!.id)
            model.shareIndexedFiles(listOf(file))
            assertEquals("/storage/test/${file.name}", model.pendingShare!!.path)
            model.finishShare()
        }
    }

    @Test fun `archive extraction confirms and targets the source parent without replacing existing output`() = runTest(dispatcher) {
        val file = FileItem("Downloads/nested/data.zip", false, fullPath = "/storage/test/Downloads/nested/data.zip", displayName = "data.zip")
        val model = model(listOf(file)); model.categoryCatalog.enter(FileManagerCategory.ARCHIVE)
        model.openIndexedFile(file)
        assertNull(model.pendingOpen)
        assertNull(model.actionState)
        assertEquals("/storage/test/Downloads/nested/data.zip", model.archiveSession.state!!.path)
        model.archiveSession.close()
        model.extractIndexedArchive(file); runCurrent()
        assertEquals(FileManagerActionKind.EXTRACT, model.actionState!!.kind)
        assertEquals("/storage/test/Downloads/nested", model.actionState!!.location.path)
        assertEquals(0, writes)
        model.confirmContextAction(); runCurrent()
        val request = requests.single { it.name == "zip_files" }
        assertEquals("/storage/test/Downloads/nested/data.zip", request.parameter("source"))
        assertEquals("/storage/test/Downloads/nested/data", request.parameter("destination"))
        assertEquals("extract_no_replace", request.parameter("zip_mode"))
    }

    @Test fun `category operations reject a file from a different category`() = runTest(dispatcher) {
        val model = model(); model.categoryCatalog.enter(FileManagerCategory.VIDEO)
        model.shareIndexedFiles(images); model.beginCategoryAction(images, FileManagerActionKind.DELETE)
        model.prepareCategoryTransfer(images, "/storage/test/dest", false)
        assertNull(model.pendingShare); assertNull(model.actionState); assertNull(model.pendingCopy)
        assertEquals(0, writes)
    }

    @Test fun `home search explicitly opens and shares across categories without changing category session`() = runTest(dispatcher) {
        val files = listOf("A/a.jpg", "B/readme.txt", "src/main.kt").map {
            FileItem(it, false, fullPath = "/storage/test/$it", displayName = it.substringAfterLast('/'))
        }
        val model = model(files)
        model.categoryCatalog.enter(FileManagerCategory.VIDEO)
        model.openIndexedFile(files[1], acrossCategories = true)
        assertEquals("/storage/test/B/readme.txt", model.pendingOpen!!.path)
        assertEquals(FileManagerCategory.VIDEO, model.categoryCatalog.category)
        model.shareIndexedFiles(files, acrossCategories = true)
        assertEquals("/storage/test/A/a.jpg", model.pendingShare!!.path)
        assertEquals(listOf("/storage/test/B/readme.txt", "/storage/test/src/main.kt"), model.pendingShare!!.additionalPaths)
    }

    @Test fun `stale mixed selection aborts instead of silently operating on a partial set`() = runTest(dispatcher) {
        val model = model()
        model.beginCategoryAction(listOf(images.first(), FileItem("missing.jpg", false)), FileManagerActionKind.DELETE, acrossCategories = true)
        assertNull(model.actionState)
        assertNotNull(model.openError)
        assertEquals(0, writes)
    }

    @Test fun `search transfer accepts mixed indexed types only with explicit scope`() = runTest(dispatcher) {
        val code = FileItem("src/main.kt", false, 4, 12, "/storage/test/src/main.kt", displayName = "main.kt")
        val files = listOf(images.first(), code)
        val model = model(files)
        model.prepareCategoryTransfer(files, "/storage/test/target", false)
        assertNull(model.pendingCopy)
        model.prepareCategoryTransfer(files, "/storage/test/target", false, acrossCategories = true)
        assertEquals(0, writes)
        assertEquals(files, model.pendingCopy!!.files)
        model.confirmPaste(); runCurrent()
        val copies = requests.filter { it.name == "copy_file" }
        assertEquals(listOf("/storage/test/A/same.jpg", "/storage/test/src/main.kt"), copies.map { it.parameter("source") })
        assertEquals(listOf("/storage/test/target/same.jpg", "/storage/test/target/main.kt"), copies.map { it.parameter("destination") })
    }

    @Test fun `search batch rename retains mixed type parents and cannot expand default category scope`() = runTest(dispatcher) {
        val text = FileItem("Docs/note.txt", false, 4, 12, "/storage/test/Docs/note.txt", displayName = "note.txt")
        val files = listOf(images.first(), text)
        val model = model(files)
        model.beginRenameIndexedFiles(files)
        assertNull(model.actionState)
        assertNull(model.renameState.request)
        model.beginRenameIndexedFiles(files, acrossCategories = true); runCurrent()
        assertEquals(0, writes)
        model.updateActionName("{name}-{n}{ext}"); model.confirmContextAction(); runCurrent()
        val moves = requests.filter { it.name == "move_file" }
        assertEquals(listOf("/storage/test/A/same-1.jpg", "/storage/test/Docs/note-2.txt"), moves.map { it.parameter("destination") })
        assertTrue(moves.all { it.parameter("move_mode") == "rename_no_replace" })
    }

    @Test fun `search single rename resolves the source parent independent of category`() = runTest(dispatcher) {
        val file = FileItem("src/main.kt", false, fullPath = "/storage/test/src/main.kt", displayName = "main.kt")
        val model = model(listOf(file))
        model.beginRenameIndexedFiles(listOf(file), acrossCategories = true)
        assertEquals("/storage/test/src", model.renameState.request!!.location.path)
        assertEquals("main.kt", model.renameState.newName)
        assertEquals(0, writes)
    }

    @Test fun `search transfer and rename reject entire stale mixed selection`() = runTest(dispatcher) {
        val model = model()
        val stale = listOf(images.first(), FileItem("missing.txt", false))
        model.prepareCategoryTransfer(stale, "/storage/test/target", true, acrossCategories = true)
        model.beginRenameIndexedFiles(stale, acrossCategories = true)
        assertNull(model.pendingCopy)
        assertNull(model.renameState.request)
        assertNull(model.actionState)
        assertEquals(0, writes)
    }

    @Test fun `indexed document delegates source rather than active pane to workbench`() = runTest(dispatcher) {
        val file = FileItem("Docs/readme.txt", false, fullPath = "/storage/test/Docs/readme.txt", displayName = "readme.txt")
        val model = model(listOf(file)); model.categoryCatalog.enter(FileManagerCategory.DOCUMENT)
        model.openIndexedFile(file); runCurrent()
        assertEquals("/storage/test/Docs/readme.txt", model.pendingOpen!!.path)
        assertEquals(FileManagerOpenKind.TEXT, model.pendingOpen!!.kind)
        assertFalse(requests.any { it.name == "read_file_full" || it.name == "create_file" })
    }
}
