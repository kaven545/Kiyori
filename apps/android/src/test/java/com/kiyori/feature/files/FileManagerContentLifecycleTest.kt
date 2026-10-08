package com.kiyori.feature.files

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModelStore
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.tools.*
import com.ai.assistance.operit.core.tools.DirectoryListingData
import com.ai.assistance.operit.core.tools.FileContentData
import com.ai.assistance.operit.core.tools.FileOperationData
import com.ai.assistance.operit.core.tools.StringResultData
import com.ai.assistance.operit.data.model.*
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolResult
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.models.*
import com.kiyori.data.model.*
import com.kiyori.feature.files.models.*
import com.kiyori.feature.files.models.FileItem
import com.kiyori.feature.files.models.FileManagerOpenKind
import com.kiyori.feature.files.models.fileManagerOpenKind
import com.kiyori.feature.files.viewmodel.FileManagerViewModel
import com.kiyori.runtime.tools.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.*
import org.junit.Assert.*
import org.mockito.MockedStatic
import org.mockito.Mockito
import org.mockito.kotlin.*

@OptIn(ExperimentalCoroutinesApi::class)
class FileManagerContentLifecycleTest {
    private val scheduler = TestCoroutineScheduler()
    private val dispatcher = StandardTestDispatcher(scheduler)
    private val store = ViewModelStore()
    private val context: Context = mock()
    private lateinit var log: MockedStatic<Log>
    private val calls = mutableListOf<AITool>()
    private var readGate: CompletableDeferred<Unit>? = null
    private var saveGate: CompletableDeferred<Unit>? = null
    private var failSave = false
    private var failRead = false
    @Before fun setup() {
        Dispatchers.setMain(dispatcher)
        log = Mockito.mockStatic(Log::class.java)
        whenever(context.getString(R.string.file_manager_home)).thenReturn("Home")
    }
    @After fun cleanup() { store.clear(); scheduler.runCurrent(); Dispatchers.resetMain(); log.close() }
    private fun model() = FileManagerViewModel(context, "/storage/test", dispatcher) { tool ->
        calls += tool
        when (tool.name) {
            "list_files" -> ToolResult(tool.name, true, DirectoryListingData("/storage/test", listOf(
                DirectoryListingData.FileEntry("note.txt", false, 10, "rw-r--r--", "2026-09-10"),
                DirectoryListingData.FileEntry("movie.mp4", false, 10, "rw-r--r--", "2026-09-10"),
            )))
            "read_file_full" -> {
                readGate?.await()
                if (failRead) ToolResult(tool.name, false, StringResultData(""), "read error")
                else ToolResult(tool.name, true, FileContentData("/storage/test/note.txt", "original", 8))
            }
            "create_file" -> {
                saveGate?.await()
                if (failSave) throw java.io.IOException("lost result")
                ToolResult(tool.name, true, FileOperationData("create", "android", "/copy", true, "done"))
            }
            else -> error(tool.name)
        }
    }.also { store.put("manager", it); scheduler.runCurrent() }
    private fun openText(model: FileManagerViewModel) { model.openEntry(model.files.first { it.name == "note.txt" }); scheduler.runCurrent() }

    @Test fun `normal media open creates one immutable request without selecting`() = runTest(dispatcher) {
        val model = model()
        val file = model.files.first { it.name == "movie.mp4" }
        model.openEntry(file)
        val request = model.pendingOpen!!
        model.openEntry(file)
        assertSame(request, model.pendingOpen)
        assertEquals(FileManagerOpenKind.MEDIA, request.kind)
        assertTrue(model.selectedFiles.isEmpty())
        model.navigateToPath("/other")
        assertEquals("/storage/test/movie.mp4", request.path)
        model.finishOpen(request.id)
        assertNull(model.pendingOpen)
    }
    @Test fun `text delegates immutable source to document workspace without a second read`() = runTest(dispatcher) {
        val model = model(); openText(model)
        val request = model.pendingOpen!!
        assertEquals(FileManagerOpenKind.TEXT, request.kind)
        assertEquals("/storage/test/note.txt", request.path)
        assertFalse(calls.any { it.name == "read_file_full" || it.name == "create_file" })
        model.finishOpen(request.id + 1)
        assertSame(request, model.pendingOpen)
        model.finishOpen(request.id)
        assertNull(model.pendingOpen)
    }
    @Test fun `content routing handles uppercase media TypeScript CSV and extensionless text`() {
        fun kind(name: String) = fileManagerOpenKind(FileItem(name, false))
        assertEquals(FileManagerOpenKind.MEDIA, kind("MOVIE.MKV"))
        listOf("app.ts", "data.csv", "README", ".gitignore").forEach { assertEquals(FileManagerOpenKind.TEXT, kind(it)) }
        assertEquals(FileManagerOpenKind.CHOOSE, kind("file.zip"))
    }
    @Test fun `virtual locations reject content opening without dispatching a local file`() = runTest(dispatcher) {
        val model = model()
        model.navigateToPath("/", "network:test"); scheduler.runCurrent()
        openText(model)
        assertNull(model.pendingOpen)
        assertNotNull(model.openError)
        assertFalse(calls.any { it.name == "read_file_full" })
    }
    @Test fun `linux document delegation retains guest environment and source`() = runTest(dispatcher) {
        val model = model()
        model.navigateToPath("/workspace", "linux"); scheduler.runCurrent(); openText(model)
        assertEquals("linux", model.pendingOpen!!.environment)
        assertEquals("/workspace/note.txt", model.pendingOpen!!.path)
        model.finishOpen(model.pendingOpen!!.id)
        model.openEntry(model.files.first { it.name == "movie.mp4" })
        assertEquals("linux", model.pendingOpen!!.environment)
        assertEquals("/workspace/movie.mp4", model.pendingOpen!!.path)
    }
}
