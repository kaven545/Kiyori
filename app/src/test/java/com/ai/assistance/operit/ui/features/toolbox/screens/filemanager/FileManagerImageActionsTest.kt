package com.ai.assistance.operit.ui.features.toolbox.screens.filemanager

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModelStore
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.tools.*
import com.ai.assistance.operit.core.tools.defaultTool.standard.FileCopyErrorCode
import com.ai.assistance.operit.data.model.*
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.models.*
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.viewmodel.FileManagerViewModel
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.*
import org.junit.Assert.*
import org.mockito.MockedStatic
import org.mockito.Mockito
import org.mockito.kotlin.*

@OptIn(ExperimentalCoroutinesApi::class)
class FileManagerImageActionsTest {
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
    private fun model(): FileManagerViewModel = FileManagerViewModel(context, "/storage/test", dispatcher,
        imageScanner = { root, _ -> FileManagerImageIndex(root, images) }) { tool ->
        requests += tool
        val path = tool.parameters.firstOrNull { it.name == "path" || it.name == "source" }?.value.orEmpty()
        when (tool.name) {
            "list_files" -> ToolResult(tool.name, true, DirectoryListingData(path,
                listOf(DirectoryListingData.FileEntry("same.jpg", false, 4, "rw", "2026-09-16"))))
            "file_info" -> ToolResult(tool.name, true, FileInspectionData(path, false, 4, 1, 0, 12, true, true, "fingerprint-$path"))
            else -> {
                writes++
                if (unknownFirst && writes == 1) throw java.io.IOException("result lost")
                val conflict = conflictSecond && writes == 2
                ToolResult(tool.name, !conflict, FileOperationData("copy", path = path, successful = !conflict,
                    details = if (conflict) "exists" else "done", errorCode = if (conflict) FileCopyErrorCode.CONFLICT else null), if (conflict) "exists" else null)
            }
        }
    }.also { store.put("manager", it); it.imageCatalog.refresh(); dispatcher.scheduler.runCurrent(); requests.clear() }
    private fun AITool.parameter(name: String) = parameters.single { it.name == name }.value

    @Test fun `copy across directories preserves both identities and flattens only destination basenames`() = runTest(dispatcher) {
        val model = model(); model.prepareImageTransfer(images, "/storage/test/target", false)
        assertEquals(0, writes); model.confirmPaste(); runCurrent()
        val copies = requests.filter { it.name == "copy_file" }
        assertEquals(listOf("/storage/test/A/same.jpg", "/storage/test/B/same.jpg"), copies.map { it.parameter("source") })
        assertEquals(listOf("/storage/test/target/same.jpg", "/storage/test/target/same.jpg"), copies.map { it.parameter("destination") })
        assertEquals(listOf("A/same.jpg", "B/same.jpg"), model.transferState.results.map { it.name })
    }
    @Test fun `same basename conflict keeps both using original basename not relative source path`() = runTest(dispatcher) {
        conflictSecond = true
        val model = model(); model.prepareImageTransfer(images, "/storage/test/target", false); model.confirmPaste(); runCurrent()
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
        val model = model(); model.prepareImageTransfer(images, "/storage/test/target", true); model.confirmPaste(); runCurrent()
        assertEquals(1, writes)
        assertEquals(listOf(FileManagerTransferOutcome.UNKNOWN, FileManagerTransferOutcome.NOT_STARTED), model.transferState.results.map { it.outcome })
    }
    @Test fun `delete inspects and submits both distinct paths only after explicit confirmation`() = runTest(dispatcher) {
        val model = model(); model.beginImageAction(images, FileManagerActionKind.DELETE); runCurrent()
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
        model.prepareImageTransfer(listOf(FileItem("../outside.jpg", false)), "/storage/test/target", false)
        assertNull(model.pendingCopy)
        model.beginImageAction(listOf(FileItem("missing.jpg", false)), FileManagerActionKind.DELETE)
        assertNull(model.actionState); assertEquals(0, writes)
    }
    @Test fun `opening indexed image uses Android source independent of current Linux pane`() = runTest(dispatcher) {
        val model = model(); model.navigateToPath("/workspace", "linux"); runCurrent(); model.openIndexedImage(images[1])
        assertEquals("/storage/test/B/same.jpg", model.pendingOpen!!.path)
        assertNull(model.pendingOpen!!.environment)
        assertEquals("same.jpg", model.pendingOpen!!.name)
    }
    @Test fun `locating image loads Android parent and selects actual directory entry`() = runTest(dispatcher) {
        val model = model(); model.navigateToPath("/workspace", "linux"); runCurrent()
        model.locateIndexedImage("B/same.jpg"); runCurrent()
        assertEquals("/storage/test/B", model.currentPath)
        assertNull(model.currentEnvironment)
        assertEquals("same.jpg", model.selectedFiles.single().name)
        assertTrue(model.imageCatalog.showingLocation)
    }
}
