package com.ai.assistance.operit.ui.features.documents

import android.content.Context
import android.util.AtomicFile
import com.ai.assistance.operit.core.tools.FileOperationData
import com.ai.assistance.operit.core.tools.ChatCallResultData
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolResult
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.*
import org.junit.Assert.*
import org.mockito.MockedConstruction
import org.mockito.Mockito
import org.mockito.kotlin.*
import java.io.File
import java.io.FileOutputStream

@OptIn(ExperimentalCoroutinesApi::class)
class DocumentWorkspaceTest {
    private val scheduler = TestCoroutineScheduler()
    private val dispatcher = StandardTestDispatcher(scheduler)
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val context: Context = mock()
    private lateinit var root: File
    private lateinit var atomic: MockedConstruction<AtomicFile>
    private val calls = mutableListOf<AITool>()
    private var saveGate: CompletableDeferred<Unit>? = null
    private var readGate: CompletableDeferred<Unit>? = null
    private var failSave = false
    private var failRead = false
    private var failDraft = false
    private var aiGate: CompletableDeferred<Unit>? = null
    private var aiFinish = "stop"
    private var aiCalls = 0

    @Before fun setup() {
        Dispatchers.setMain(dispatcher)
        root = java.nio.file.Files.createTempDirectory("document-session-").toFile()
        whenever(context.noBackupFilesDir).thenReturn(root)
        // Android AtomicFile 的协议由平台实现；这里用真实私有临时文件验证会话保存/恢复次序。
        atomic = Mockito.mockConstruction(AtomicFile::class.java) { mock, construction ->
            val file = construction.arguments()[0] as File
            whenever(mock.baseFile).thenReturn(file)
            whenever(mock.openRead()).thenAnswer { file.inputStream() }
            whenever(mock.startWrite()).thenAnswer { if (failDraft && file.name == "draft.json") throw java.io.IOException("disk full"); FileOutputStream(file) }
            doAnswer { (it.arguments[0] as FileOutputStream).close(); null }.whenever(mock).finishWrite(any())
            doAnswer { (it.arguments[0] as FileOutputStream).close(); null }.whenever(mock).failWrite(any())
            doAnswer { file.delete(); null }.whenever(mock).delete()
        }
    }

    @After fun cleanup() { scope.cancel(); scheduler.runCurrent(); atomic.close(); Dispatchers.resetMain(); root.deleteRecursively() }

    private fun workspace() = DocumentWorkspace(context, dispatcher, loadOverride = { source, name, environment, _ ->
        readGate?.await()
        if (failRead) throw java.io.IOException("read failed")
        WorkspaceDocument(source, name ?: "note.txt", source, environment, DocumentKind.TEXT,
            File(root, "snapshot-${source.hashCode()}").apply { writeText("original") }, DocumentContent(listOf(DocumentSection("正文", "original")), "original"))
    }, executeTool = { tool ->
        calls += tool; saveGate?.await()
        if (failSave) throw java.io.IOException("result lost")
        ToolResult(tool.name, true, FileOperationData("create", "android", "/copy", true, "done"))
    }, scope = scope, callModel = { tool ->
        aiCalls++
        aiGate?.await()
        ToolResult(tool.name, true, ChatCallResultData("AI replacement", emptyList(), aiFinish))
    })

    private fun open(workspace: DocumentWorkspace) { workspace.open("/storage/note.txt", environment = "linux"); scheduler.runCurrent() }

    @Test fun `discard completes before a new document can own the recovery file`() = runTest(dispatcher) {
        val workspace = workspace(); open(workspace); workspace.update("old draft")
        workspace.clearDocument(discard = true, hideAfter = true)
        assertTrue(workspace.busy)
        assertTrue(workspace.visible)
        workspace.newDocument("new.txt")
        assertNull(workspace.document)
        scheduler.runCurrent()
        assertFalse(workspace.busy)
        assertFalse(workspace.visible)
        workspace.newDocument("new.txt"); scheduler.runCurrent()
        workspace.update("new draft"); workspace.hide(); scheduler.runCurrent()
        val restored = workspace(); restored.show(); scheduler.runCurrent()
        restored.restoreDraft(); scheduler.runCurrent()
        assertEquals("new draft", restored.document!!.text)
    }

    @Test fun `preferences wait for initial persisted state`() = runTest(dispatcher) {
        val workspace = workspace(); workspace.show()
        workspace.setReadingPreferences(30f, false)
        scheduler.runCurrent()
        assertEquals(18f, workspace.fontSize)
        assertTrue(workspace.softWrap)
        workspace.setReadingPreferences(24f, false); scheduler.runCurrent()
        val restored = workspace(); restored.show(); scheduler.runCurrent()
        assertEquals(24f, restored.fontSize)
        assertFalse(restored.softWrap)
    }

    @Test fun `save freezes source and current revision and prevents duplicate submission`() = runTest(dispatcher) {
        val workspace = workspace(); open(workspace); workspace.update("edited")
        saveGate = CompletableDeferred()
        workspace.saveCopy("copy.txt"); workspace.saveCopy("other.txt"); scheduler.runCurrent()
        assertTrue(workspace.busy)
        workspace.update("newer"); workspace.open("/other/note.txt")
        assertEquals("edited", workspace.document!!.text)
        assertEquals("/storage/note.txt", workspace.document!!.source)
        saveGate!!.complete(Unit); scheduler.runCurrent()
        assertEquals(1, calls.size)
        assertEquals("/storage/copy.txt", calls.single().parameters.first { it.name == "path" }.value)
        assertEquals("linux", calls.single().parameters.first { it.name == "environment" }.value)
        assertEquals("no_replace_text", calls.single().parameters.first { it.name == "create_mode" }.value)
        assertFalse(workspace.document!!.dirty)
        assertEquals(1L, workspace.writeGeneration)
    }

    @Test fun `unknown save retains draft and blocks repeated writes`() = runTest(dispatcher) {
        val workspace = workspace(); open(workspace); workspace.update("draft"); failSave = true
        workspace.saveCopy("copy.txt"); scheduler.runCurrent()
        assertTrue(workspace.document!!.dirty); assertTrue(workspace.document!!.saveUnknown)
        workspace.saveCopy("second.txt"); scheduler.runCurrent()
        assertEquals(1, calls.size)
        assertEquals("draft", workspace.document!!.text)
    }

    @Test fun `original name and traversal do not submit tools`() = runTest(dispatcher) {
        val workspace = workspace(); open(workspace)
        workspace.saveCopy("note.txt"); workspace.saveCopy("../bad.txt"); workspace.saveCopy("a/b"); scheduler.runCurrent()
        assertTrue(calls.isEmpty()); assertNotNull(workspace.error)
    }

    @Test fun `failed read has no editable empty document`() = runTest(dispatcher) {
        val workspace = workspace(); failRead = true; open(workspace)
        workspace.update("fake"); workspace.saveCopy("copy.txt"); scheduler.runCurrent()
        assertNull(workspace.document); assertTrue(calls.isEmpty()); assertNotNull(workspace.error)
    }

    @Test fun `dirty document cannot be silently replaced`() = runTest(dispatcher) {
        val workspace = workspace(); open(workspace); workspace.update("unsaved")
        workspace.open("/other.txt"); scheduler.runCurrent()
        assertEquals("/storage/note.txt", workspace.document!!.source)
        assertEquals("unsaved", workspace.document!!.text)
    }

    @Test fun `retaining close flushes draft and a new session restores actual unsaved content`() = runTest(dispatcher) {
        val workspace = workspace(); open(workspace); workspace.update("草稿")
        workspace.hide(); scheduler.runCurrent()
        assertFalse(workspace.visible)
        val restored = workspace(); restored.show(); scheduler.runCurrent()
        assertTrue(restored.recoveryAvailable)
        restored.restoreDraft(); scheduler.runCurrent()
        assertEquals("草稿", restored.document!!.text)
        assertEquals("original", restored.document!!.savedText)
        assertTrue(restored.document!!.dirty)
    }

    @Test fun `reading view rejects a stale parse revision`() = runTest(dispatcher) {
        val workspace = workspace(); open(workspace); val original = workspace.document!!
        workspace.update("changed")
        workspace.updateReadingSections(original.id, original.revision, listOf(DocumentSection("late", "old")))
        assertEquals("正文", workspace.document!!.content.sections.single().title)
    }

    @Test fun `draft failure prevents external save even when an older recovery exists`() = runTest(dispatcher) {
        val workspace = workspace(); open(workspace); workspace.update("old draft")
        scheduler.advanceTimeBy(600); scheduler.runCurrent(); assertTrue(workspace.recoveryAvailable)
        failDraft = true; workspace.update("new draft"); workspace.saveCopy("copy.txt"); scheduler.runCurrent()
        assertTrue(calls.isEmpty()); assertTrue(workspace.document!!.dirty); assertNotNull(workspace.error)
    }

    @Test fun `failed retain keeps workbench visible`() = runTest(dispatcher) {
        val workspace = workspace(); open(workspace); workspace.update("draft"); failDraft = true
        workspace.hide(); scheduler.runCurrent()
        assertTrue(workspace.visible); assertEquals("draft", workspace.document!!.text)
    }

    @Test fun `AI proposal cannot overwrite a newer human edit`() = runTest(dispatcher) {
        val workspace = workspace(); open(workspace)
        aiGate = CompletableDeferred()
        workspace.askAi("revise", true, "original"); scheduler.runCurrent()
        workspace.update("human change")
        aiGate!!.complete(Unit); scheduler.runCurrent()
        assertNotNull(workspace.proposal)
        workspace.applyProposal()
        assertEquals("human change", workspace.document!!.text); assertNotNull(workspace.error)
    }

    @Test fun `AI change is undoable and cancel never retries`() = runTest(dispatcher) {
        val workspace = workspace(); open(workspace)
        workspace.askAi("revise", true, "original"); scheduler.runCurrent(); workspace.applyProposal()
        assertEquals("AI replacement", workspace.document!!.text)
        workspace.undoEdit(); assertEquals("original", workspace.document!!.text)
        workspace.redoEdit(); assertEquals("AI replacement", workspace.document!!.text)
        aiGate = CompletableDeferred()
        workspace.askAi("explain", false, "AI replacement"); scheduler.runCurrent(); workspace.cancelAi(); scheduler.runCurrent()
        assertFalse(workspace.aiBusy); assertEquals(2, aiCalls)
    }

    @Test fun `truncated AI text is not offered as a complete revision`() = runTest(dispatcher) {
        val workspace = workspace(); open(workspace); aiFinish = "length"
        workspace.askAi("revise", true, "original"); scheduler.runCurrent()
        assertNull(workspace.proposal); assertEquals("original", workspace.document!!.text); assertNotNull(workspace.error)
    }

    @Test fun `cancelled load cannot publish into a later session`() = runTest(dispatcher) {
        val workspace = workspace(); readGate = CompletableDeferred()
        open(workspace); assertTrue(workspace.canCancelRead)
        workspace.cancelLoading(); scheduler.runCurrent()
        assertFalse(workspace.busy); assertNull(workspace.document)
        readGate!!.complete(Unit); readGate = null
        workspace.open("/new.txt"); scheduler.runCurrent()
        assertEquals("/new.txt", workspace.document!!.source)
    }

    @Test fun `valid edit still restores when JSON escaping expands the private draft`() = runTest(dispatcher) {
        val workspace = workspace(); open(workspace)
        val text = "\u0001".repeat(DOCUMENT_EDIT_LIMIT)
        workspace.update(text); workspace.hide(); scheduler.runCurrent()
        val restored = workspace(); restored.show(); scheduler.runCurrent(); restored.restoreDraft(); scheduler.runCurrent()
        assertEquals(text, restored.document!!.text)
    }
}
