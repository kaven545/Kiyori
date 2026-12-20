package com.kiyori.feature.documents

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.util.AtomicFile
import com.ai.assistance.operit.core.tools.ChatCallResultData
import com.ai.assistance.operit.core.tools.FileOperationData
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolResult
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.*
import org.junit.*
import org.junit.Assert.*
import org.mockito.MockedConstruction
import org.mockito.Mockito
import org.mockito.kotlin.*

@OptIn(ExperimentalCoroutinesApi::class)
class DocumentWorkspaceTest {
    @Test fun `removing history preserves favorites and persists its independent visibility`() = runTest(dispatcher) {
        val workspace = workspace(); open(workspace)
        workspace.toggleFavorite(workspace.recent.single())
        workspace.removeHistoryRecords(workspace.recent)
        scheduler.runCurrent()
        val restored = workspace(); restored.show(); scheduler.runCurrent()
        assertTrue(restored.recent.single().favorite)
        assertTrue(restored.recent.single().historyRemoved)
        assertTrue(projectDocumentRecords(restored.recent, "", false, DocumentListFilter.ALL, DocumentListSort.RECENT).isEmpty())
        assertEquals(1, projectDocumentRecords(restored.recent, "", true, DocumentListFilter.ALL, DocumentListSort.RECENT).size)
        restored.toggleFavorite(restored.recent.single())
        assertTrue(restored.recent.isEmpty())
    }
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
    private var failDraftDelete = false
    private var aiGate: CompletableDeferred<Unit>? = null
    private var aiFinish = "stop"
    private var aiCalls = 0

    @Test fun `style preview cannot leak through unrelated state writes and commits its original anchor once`() = runTest(dispatcher) {
        val workspace = workspace(); open(workspace)
        val document = workspace.document!!
        workspace.saveReadingPosition(document.id, 0, 20, 3)
        val original = workspace.editorPreferences
        workspace.previewEditorPreferences(original.copy(novel = original.novel.copy(textSize = 32)))
        workspace.saveReadingPosition(document.id, 0, 100, 6)
        workspace.addBookmark(); scheduler.advanceUntilIdle()
        val state = org.json.JSONObject(File(root, "document_workbench/state.json").readText())
        assertEquals(original.novel.textSize, state.getJSONObject("novelStyle").getInt("textSize"))
        assertEquals(3, workspace.document!!.readingCharacter)
        assertNull(workspace.document!!.readingTarget)
        workspace.updateEditorPreferences(workspace.editorPreferences)
        assertEquals(32, workspace.editorPreferences.novel.textSize)
        assertEquals(3, workspace.document!!.readingTarget!!.offset)
        scheduler.advanceUntilIdle()
        assertEquals(32, org.json.JSONObject(File(root, "document_workbench/state.json").readText()).getJSONObject("novelStyle").getInt("textSize"))
    }

    @Test fun `brightness preview cancels without navigation or changing saved settings`() = runTest(dispatcher) {
        val workspace = workspace(); open(workspace)
        workspace.saveReadingPosition(workspace.document!!.id, 0, 10, 2)
        val original = workspace.editorPreferences
        workspace.previewEditorPreferences(original.copy(brightness = .4f))
        assertEquals(.4f, workspace.editorPreferences.brightness, .0001f)
        workspace.cancelEditorPreferencePreview()
        assertEquals(original, workspace.editorPreferences)
        assertNull(workspace.document!!.readingTarget)
        workspace.previewEditorPreferences(original.copy(brightness = .7f))
        workspace.updateEditorPreferences(workspace.editorPreferences)
        assertNull(workspace.document!!.readingTarget)
        assertEquals(.7f, workspace.editorPreferences.brightness, .0001f)
    }

    @Test fun `AI answer keeps the submitted question and source after a reading jump`() = runTest(dispatcher) {
        val workspace = workspace(); open(workspace)
        val document = workspace.document!!
        val source = DocumentAiSource(document.id, document.revision, document.name, "原章节", "当前片段", 0, 0, 8, "解释")
        workspace.askAi("解释", false, "original", source = source); scheduler.runCurrent()
        workspace.navigateToText(0, 4)
        assertEquals("AI replacement", workspace.answer)
        assertEquals(source, workspace.aiSource)
        workspace.askAi("错误来源", false, "original", source = source.copy(documentId = "other")); scheduler.runCurrent()
        assertEquals(1, aiCalls)
        assertEquals(source, workspace.aiSource)
    }

    @Test fun `reading palette and voice options do not navigate but geometry changes preserve anchor`() = runTest(dispatcher) {
        val workspace = workspace(); open(workspace)
        workspace.saveReadingPosition(workspace.document!!.id, 0, 20, 3)
        val style = workspace.editorPreferences.novel
        workspace.updateEditorPreferences(workspace.editorPreferences.copy(novel = style.copy(night = true, narrationSkipSilence = true)))
        assertNull(workspace.document!!.readingTarget)
        workspace.updateEditorPreferences(workspace.editorPreferences.copy(novel = workspace.editorPreferences.novel.copy(right = 40)))
        assertEquals(3, workspace.document!!.readingTarget!!.offset)
    }

    @Test fun `editing a TXT rebuilds its outline from the current revision and clears obsolete character anchor`() = runTest(dispatcher) {
        val workspace = workspace(); open(workspace)
        workspace.saveReadingPosition(workspace.document!!.id, 0, 3, 3)
        workspace.update("第一章 新标题\n正文\n第二章 后文\n结束")
        val document = workspace.document!!
        assertNull(document.readingCharacter)
        workspace.updateReadingSections(document.id, document.revision, documentTextSections(document.text))
        assertEquals(listOf("第一章 新标题", "第二章 后文"), workspace.document!!.content.outline.map { it.title })
    }

    @Test fun `reading style and bookmark use character anchors and persist them alongside legacy pixels`() = runTest(dispatcher) {
        val workspace = workspace(); open(workspace)
        val document = workspace.document!!
        workspace.saveReadingPosition(document.id, 0, 180, 3)
        workspace.addBookmark()
        assertEquals(3, workspace.bookmarks.single().character)
        workspace.setReadingPreferences(size = 22f)
        val target = workspace.document!!.readingTarget!!
        assertEquals(DocumentReadingCoordinate.CHARACTER, target.coordinate)
        assertEquals(3, target.offset)
        workspace.finishReadingNavigation(document.id, target)
        workspace.jumpToBookmark(workspace.bookmarks.single())
        assertEquals(3, workspace.document!!.readingTarget!!.offset)
        scheduler.advanceUntilIdle()
        val state = org.json.JSONObject(File(root, "document_workbench/state.json").readText())
        assertEquals(3, state.getJSONArray("bookmarks").getJSONObject(0).getInt("character"))
        assertEquals(3, state.getJSONArray("recent").getJSONObject(0).getInt("character"))
    }

    @Test fun `toolbox entry requests library while explicit opening the same document requests its reader`() = runTest(dispatcher) {
        val workspace = workspace(); open(workspace)
        val document = workspace.document
        assertTrue(workspace.presentationRequest > 0)
        workspace.showLibrary()
        assertTrue(workspace.presentationRequest < 0)
        assertSame(document, workspace.document)
        workspace.open(document!!.source, document.name, document.environment)
        assertTrue(workspace.presentationRequest > 0)
        assertSame(document, workspace.document)
        assertEquals(1, workspace.openedDocuments.size)
        workspace.showLibrary(); workspace.show()
        assertTrue(workspace.presentationRequest > 0)
    }

    @Test fun `switching retains window snapshot position and undo without rereading the source`() = runTest(dispatcher) {
        val workspace = workspace(); open(workspace)
        workspace.update("edited"); workspace.update("original")
        workspace.saveReadingOffset(workspace.document!!.id, 0, 3)
        val original = workspace.document!!
        workspace.open("/second.txt"); scheduler.runCurrent()
        assertEquals(2, workspace.openedDocuments.size)
        assertTrue(original.snapshot.exists())
        assertTrue(workspace.recentlyClosed.isEmpty())
        // 切回必须复用会话；即使来源此时读取失败，已打开快照仍然可用。
        failRead = true
        workspace.open(original.source, original.name, original.environment); scheduler.runCurrent()
        assertEquals(original.id, workspace.document!!.id)
        assertEquals(3, workspace.document!!.readingOffset)
        assertEquals(2, workspace.openedDocuments.size)
        workspace.undoEdit()
        assertEquals("edited", workspace.document!!.text)
    }

    @Test fun `closing a parked window does not remove the active dirty draft`() = runTest(dispatcher) {
        val workspace = workspace(); open(workspace)
        val first = workspace.document!!
        workspace.open("/second.txt"); scheduler.runCurrent()
        workspace.update("unsaved active content"); scheduler.advanceTimeBy(600); scheduler.runCurrent()
        workspace.closeOpened(first.id); scheduler.runCurrent()
        assertEquals(1, workspace.openedDocuments.size)
        assertEquals("unsaved active content", workspace.document!!.text)
        // 草稿已是版本化 UTF-16 流，必须用同一读取器解码；按文本直接读会把高字节当成正文。
        val draft = File(root, "document_workbench/draft.json").inputStream().use { readDocumentTextDraft(it) }
        assertEquals("unsaved active content", draft.text)
        assertFalse(first.snapshot.exists())
        assertEquals(first.source, workspace.recentlyClosed.single().source)
    }

    @Test fun `failed source load preserves every existing window`() = runTest(dispatcher) {
        val workspace = workspace(); open(workspace)
        workspace.open("/second.txt"); scheduler.runCurrent()
        val current = workspace.document
        val opened = workspace.openedDocuments
        failRead = true; workspace.open("/missing.txt"); scheduler.runCurrent()
        assertSame(current, workspace.document)
        assertEquals(opened, workspace.openedDocuments)
        assertTrue(workspace.recentlyClosed.isEmpty())
        assertTrue(workspace.error.orEmpty().contains("read failed"))
    }

    @Test fun `window limit is explicit and never evicts existing documents`() = runTest(dispatcher) {
        val workspace = workspace()
        repeat(8) { workspace.open("/$it.txt"); scheduler.runCurrent() }
        val before = workspace.document
        workspace.open("/ninth.txt"); scheduler.runCurrent()
        assertSame(before, workspace.document)
        assertEquals(8, workspace.openedDocuments.size)
        assertTrue(workspace.error.orEmpty().contains("8 份文档"))
        workspace.closeOpened("/0.txt"); scheduler.runCurrent()
        workspace.open("/ninth.txt"); scheduler.runCurrent()
        assertEquals("/ninth.txt", workspace.document!!.source)
        assertEquals(8, workspace.openedDocuments.size)
    }

    @Test fun `dirty current stays in opened and cannot be silently replaced`() = runTest(dispatcher) {
        val workspace = workspace(); open(workspace)
        workspace.open("/second.txt"); scheduler.runCurrent()
        workspace.update("private edit")
        val current = workspace.document
        workspace.open("/storage/note.txt", environment = "linux"); scheduler.runCurrent()
        assertSame(current, workspace.document)
        assertEquals(2, workspace.openedDocuments.size)
        workspace.closeOpened(current!!.id); scheduler.runCurrent()
        assertSame(current, workspace.document)
        workspace.clearDocument(true); scheduler.runCurrent()
        assertNull(workspace.document)
        assertEquals(1, workspace.openedDocuments.size)
        assertEquals("/second.txt", workspace.recentlyClosed.single().source)
    }

    @Test fun `closed history and grid preference persist independently from recent records`() = runTest(dispatcher) {
        val workspace = workspace(); open(workspace)
        workspace.updateGridView(true)
        workspace.clearDocument(false); scheduler.runCurrent()
        workspace.clearRecent(); scheduler.runCurrent()
        val restored = workspace(); restored.prepareSettings(); scheduler.runCurrent()
        assertTrue(restored.gridView)
        assertTrue(restored.recent.isEmpty())
        assertEquals("/storage/note.txt", restored.recentlyClosed.single().source)
        restored.clearRecentlyClosed(); scheduler.runCurrent()
        assertTrue(restored.recentlyClosed.isEmpty())
    }

    @Test fun `reopening removes only matching closed identity and source is read again`() = runTest(dispatcher) {
        val workspace = workspace(); open(workspace)
        val first = workspace.document!!
        workspace.clearDocument(false); scheduler.runCurrent()
        assertFalse(first.snapshot.exists())
        failRead = true
        workspace.open(first.source, first.name, first.environment); scheduler.runCurrent()
        assertNull(workspace.document)
        assertEquals(1, workspace.recentlyClosed.size)
        failRead = false
        workspace.open(first.source, first.name, first.environment); scheduler.runCurrent()
        assertTrue(workspace.document!!.snapshot.exists())
        assertTrue(workspace.recentlyClosed.isEmpty())
    }

    @Test fun `private new documents occupy windows but discarded drafts are not reopenable history`() = runTest(dispatcher) {
        val workspace = workspace(); workspace.newDocument("one.txt"); scheduler.runCurrent()
        val first = workspace.document!!
        workspace.newDocument("two.txt"); scheduler.runCurrent()
        assertEquals(2, workspace.openedDocuments.size)
        workspace.open(first.source, first.name); scheduler.runCurrent()
        assertEquals(first.id, workspace.document!!.id)
        workspace.clearDocument(true); scheduler.runCurrent()
        assertEquals(1, workspace.openedDocuments.size)
        assertTrue(workspace.recentlyClosed.isEmpty())
    }

    @Test fun `favorite retention does not reorder the recent timeline`() = runTest(dispatcher) {
        val workspace = workspace(); open(workspace)
        workspace.toggleFavorite(workspace.recent.single()); scheduler.runCurrent()
        workspace.open("/newest.txt"); scheduler.runCurrent()
        assertEquals("/newest.txt", workspace.recent.first().source)
        assertTrue(workspace.recent.last().favorite)
    }

    @Test fun `close all requires explicit discard and closes every snapshot without removing favorites`() = runTest(dispatcher) {
        val workspace = workspace(); open(workspace)
        workspace.open("/second.txt"); scheduler.runCurrent()
        val snapshots = workspace.openedDocuments.map { it.snapshot }
        workspace.setRecordsFavorite(workspace.recent, true)
        workspace.update("unsaved")
        workspace.clearDocument(discard = false, closeAll = true); scheduler.runCurrent()
        assertEquals(2, workspace.openedDocuments.size)
        assertTrue(snapshots.all { it.exists() })
        workspace.clearDocument(discard = true, closeAll = true)
        workspace.newDocument("blocked.txt")
        assertTrue(workspace.busy)
        scheduler.runCurrent()
        assertTrue(workspace.openedDocuments.isEmpty())
        assertTrue(snapshots.none { it.exists() })
        assertEquals(2, workspace.recentlyClosed.size)
        assertTrue(workspace.recent.all { it.favorite })
        assertFalse(File(root, "document_workbench/draft.json").exists())
    }

    @Test fun `partial close all keeps current dirty session when recovery cleanup fails`() = runTest(dispatcher) {
        val workspace = workspace(); open(workspace)
        val parked = workspace.document!!
        workspace.open("/second.txt"); scheduler.runCurrent()
        workspace.update("recoverable")
        workspace.hide(); scheduler.runCurrent(); workspace.show(); scheduler.runCurrent()
        val active = workspace.document
        failDraftDelete = true
        workspace.clearDocument(discard = true, closeAll = true); scheduler.runCurrent()
        assertSame(active, workspace.document)
        assertTrue(active!!.snapshot.exists())
        assertEquals(listOf(active), workspace.openedDocuments)
        assertEquals(parked.source, workspace.recentlyClosed.single().source)
        assertNotNull(workspace.error)
        assertFalse(workspace.busy)
    }

    @Test fun `bulk favorites and closed record removal preserve source environment identity`() = runTest(dispatcher) {
        val workspace = workspace(); open(workspace)
        workspace.clearDocument(discard = false); scheduler.runCurrent()
        workspace.open("/storage/note.txt"); scheduler.runCurrent()
        val local = workspace.recent.single { it.environment == null }
        workspace.setRecordsFavorite(listOf(local), true); scheduler.runCurrent()
        assertTrue(workspace.recent.single { it.environment == null }.favorite)
        assertFalse(workspace.recent.single { it.environment == "linux" }.favorite)
        workspace.clearDocument(discard = false, closeAll = true); scheduler.runCurrent()
        workspace.removeRecentlyClosed(local); scheduler.runCurrent()
        assertEquals("linux", workspace.recentlyClosed.single().environment)
        assertEquals(2, workspace.recent.size)
        val restored = workspace(); restored.prepareSettings(); scheduler.runCurrent()
        assertEquals(workspace.recent, restored.recent)
        assertEquals(workspace.recentlyClosed, restored.recentlyClosed)
    }

    @Before fun setup() {
        Dispatchers.setMain(dispatcher)
        root = java.nio.file.Files.createTempDirectory("document-session-").toFile()
        whenever(context.noBackupFilesDir).thenReturn(root)
        whenever(context.cacheDir).thenReturn(File(root, "cache").apply { mkdirs() })
        whenever(context.applicationContext).thenReturn(context)
        // Android AtomicFile 的协议由平台实现；这里用真实私有临时文件验证会话保存/恢复次序。
        atomic = Mockito.mockConstruction(AtomicFile::class.java) { mock, construction ->
            val file = construction.arguments()[0] as File
            whenever(mock.baseFile).thenReturn(file)
            whenever(mock.openRead()).thenAnswer { file.inputStream() }
            whenever(mock.startWrite()).thenAnswer { if (failDraft && file.name == "draft.json") throw java.io.IOException("disk full"); FileOutputStream(file) }
            doAnswer { (it.arguments[0] as FileOutputStream).close(); null }.whenever(mock).finishWrite(any())
            doAnswer { (it.arguments[0] as FileOutputStream).close(); null }.whenever(mock).failWrite(any())
            doAnswer { if (!failDraftDelete || file.name != "draft.json") file.delete(); null }.whenever(mock).delete()
        }
    }

    @After fun cleanup() { scope.cancel(); scheduler.runCurrent(); atomic.close(); Dispatchers.resetMain(); root.deleteRecursively() }

    private fun workspace(kind: DocumentKind = DocumentKind.TEXT, section: Int = 0,
        nativeSource: Boolean = false,
        ioDispatcher: CoroutineDispatcher = dispatcher,
        officeFactory: suspend () -> DocumentOfficeEngine = { error("unexpected office initialization") }) = DocumentWorkspace(context, ioDispatcher, loadOverride = { source, name, environment, _ ->
        readGate?.await()
        if (failRead) throw java.io.IOException("read failed")
        WorkspaceDocument(source, name ?: "note.txt", source, environment, kind,
            File(root, "snapshot-${source.hashCode()}").apply {
                if (nativeSource) writeOfficeFixture(this, DocumentOfficeFormat.forKind(kind)) else writeText("original")
            }, DocumentContent(listOf(DocumentSection("正文", "original")), "original"), section = section)
    }, executeTool = { tool ->
        calls += tool; saveGate?.await()
        if (failSave) throw java.io.IOException("result lost")
        ToolResult(tool.name, true, FileOperationData("create", "android", "/copy", true, "done"))
    }, scope = scope, callModel = { tool ->
        aiCalls++
        aiGate?.await()
        ToolResult(tool.name, true, ChatCallResultData("AI replacement", emptyList(), aiFinish))
    }, officeFactory = officeFactory)

    private fun office(openGate: CompletableDeferred<Unit>? = null, closeGate: CompletableDeferred<Unit>? = null,
        failClose: Boolean = false): DocumentOfficeEngine {
        val engine = mock<DocumentOfficeEngine>()
        val state = MutableStateFlow(DocumentOfficeEngineState())
        whenever(engine.state).thenReturn(state)
        whenever(engine.open(any())).thenAnswer { call ->
            val source = call.arguments[0] as DocumentOfficeSource
            state.value = DocumentOfficeEngineState(DocumentOfficeEngineStatus.LOADING, 1, source)
            scope.launch {
                openGate?.await()
                if (state.value.status == DocumentOfficeEngineStatus.LOADING) state.value = state.value.copy(status = DocumentOfficeEngineStatus.READY)
            }
        }
        whenever(engine.close()).thenAnswer {
            state.value = state.value.copy(status = DocumentOfficeEngineStatus.CLOSING)
            scope.launch { closeGate?.await(); state.value = DocumentOfficeEngineState(
                if (failClose) DocumentOfficeEngineStatus.FAILED else DocumentOfficeEngineStatus.CLOSED, 2) }
        }
        return engine
    }

    @Test fun `office document survives hide and closes before its source snapshot is deleted`() = runTest(dispatcher) {
        val gate = CompletableDeferred<Unit>()
        val engine = office(closeGate = gate)
        var factories = 0
        val workspace = workspace(DocumentKind.DOCX, officeFactory = { factories++; engine })
        open(workspace)
        val original = requireNotNull(workspace.document)
        val snapshot = original.snapshot
        verify(engine).open(argThat { identity == "/storage/note.txt" && path == snapshot.absolutePath && kind == DocumentKind.DOCX })
        workspace.hide(); workspace.show(); scheduler.runCurrent()
        assertEquals(1, factories)
        verify(engine, never()).close()
        workspace.clearDocument(false); scheduler.runCurrent()
        assertTrue(workspace.busy)
        assertTrue(snapshot.exists())
        workspace.newDocument("next.txt"); scheduler.runCurrent()
        assertSame(original, workspace.document)
        gate.complete(Unit); scheduler.runCurrent()
        assertFalse(workspace.busy)
        assertNull(workspace.document)
        assertFalse(snapshot.exists())
        assertEquals(DocumentOfficeEngineStatus.CLOSED, engine.state.value.status)
    }

    @Test fun `cancelling office open waits for native close before admitting another document`() = runTest(dispatcher) {
        val opened = CompletableDeferred<Unit>()
        val closed = CompletableDeferred<Unit>()
        val engine = office(opened, closed)
        val workspace = workspace(DocumentKind.XLSX, officeFactory = { engine })
        open(workspace)
        assertTrue(workspace.canCancelRead)
        workspace.cancelLoading(); scheduler.runCurrent()
        assertTrue(workspace.busy)
        assertFalse(workspace.canCancelRead)
        val before = workspace.document
        workspace.open("/new.xlsx"); scheduler.runCurrent()
        assertSame(before, workspace.document)
        closed.complete(Unit); opened.complete(Unit); scheduler.runCurrent()
        assertFalse(workspace.busy)
        assertEquals(DocumentOfficeEngineStatus.CLOSED, engine.state.value.status)
    }

    @Test fun `missing office runtime leaves an explicit error and never substitutes editable text`() = runTest(dispatcher) {
        val workspace = workspace(DocumentKind.PPTX, officeFactory = { error("runtime missing") })
        open(workspace)
        assertFalse(workspace.busy)
        assertFalse(requireNotNull(workspace.document).editable)
        assertTrue(workspace.error.orEmpty().contains("runtime missing"))
        assertNull(workspace.officeEngine)
        val failure = workspace.officeOpenError
        assertTrue(failure.orEmpty().contains("runtime missing"))
        workspace.dismissError()
        assertNull(workspace.error)
        assertEquals(failure, workspace.officeOpenError)
        workspace.update("replacement"); workspace.saveCopy("copy.pptx")
        assertTrue(calls.isEmpty())
    }

    @Test fun `native close failure during cancellation is visible and preserves the snapshot`() = runTest(dispatcher) {
        val gate = CompletableDeferred<Unit>()
        val engine = office(openGate = gate, failClose = true)
        val workspace = workspace(DocumentKind.DOCX, officeFactory = { engine })
        open(workspace)
        val snapshot = requireNotNull(workspace.document).snapshot
        workspace.cancelLoading(); scheduler.runCurrent()
        assertFalse(workspace.busy)
        assertTrue(workspace.error.orEmpty().contains("未能关闭"))
        assertTrue(snapshot.exists())
        gate.complete(Unit); scheduler.runCurrent()
        assertEquals(DocumentOfficeEngineStatus.FAILED, engine.state.value.status)
    }

    @Test fun `source location preserves the current session and environment but rejects stale identity`() = runTest(dispatcher) {
        val workspace = workspace(); open(workspace)
        val original = workspace.document!!
        var opened: Pair<String, String?>? = null
        workspace.openSourceLocation("old") { path, env -> opened = path to env }
        assertNull(opened); assertTrue(workspace.visible)
        workspace.openSourceLocation(original.id) { path, env -> opened = path to env }
        assertEquals("/storage" to "linux", opened)
        assertFalse(workspace.visible)
        assertEquals(original.id, workspace.document!!.id)
        assertEquals(original.text, workspace.document!!.text)
    }

    @Test fun `source navigation waits for text draft persistence and keeps the edited content`() = runTest(dispatcher) {
        val workspace = workspace(); open(workspace); workspace.update("edited draft")
        var opened = false
        workspace.openSourceLocation(workspace.document!!.id) { _, _ -> opened = true }
        assertFalse(opened); assertTrue(workspace.visible)
        scheduler.runCurrent()
        assertTrue(opened); assertFalse(workspace.visible)
        assertEquals("edited draft", workspace.document!!.text)
    }

    @Test fun `failed draft persistence and external uri cannot navigate through private snapshot paths`() = runTest(dispatcher) {
        val edited = workspace(); open(edited); edited.update("edited draft"); failDraft = true
        var opened = false
        edited.openSourceLocation(edited.document!!.id) { _, _ -> opened = true }
        scheduler.runCurrent()
        assertFalse(opened); assertTrue(edited.visible)
        assertEquals("edited draft", edited.document!!.text)
        val external = workspace()
        external.open("content://provider/document/1", "external.txt"); scheduler.runCurrent()
        external.openSourceLocation(external.document!!.id) { _, _ -> opened = true }
        assertFalse(opened); assertTrue(external.visible)
        assertTrue(external.error.orEmpty().contains("原文件目录"))
    }

    @Test fun `unexported native edits keep the source location action in the current session`() = runTest(dispatcher) {
        val backend = ExportBackend(DocumentOfficeFormat.DOCX)
        val engine = DocumentOfficeEngine(backend, scope, dispatcher, DocumentOfficeFiles(File(root, "office")))
        val workspace = workspace(DocumentKind.DOCX, nativeSource = true, officeFactory = { engine })
        open(workspace); workspace.prepareDocumentInk(); scheduler.runCurrent()
        assertTrue(workspace.executeOfficeCommand(".uno:Bold")); scheduler.runCurrent()
        val original = workspace.document!!
        var opened = false
        workspace.openSourceLocation(original.id) { _, _ -> opened = true }
        assertFalse(opened); assertTrue(workspace.visible)
        assertEquals(original.id, workspace.document!!.id)
        assertEquals(1L, engine.state.value.contentRevision)
        assertTrue(workspace.error.orEmpty().contains("导出"))
    }

    private fun open(workspace: DocumentWorkspace) { workspace.open("/storage/note.txt", environment = "linux"); scheduler.runCurrent() }

    private class ExportBackend(private val format: DocumentOfficeFormat) : DocumentOfficeEngineBackend {
        var saves = 0
        var savedText: String? = null
        val committedTexts = mutableListOf<String>()
        var commitGate: CompletableDeferred<Unit>? = null
        var failClose = false
        private val descriptor get() = DocumentOfficeDescriptor(format.type, 1, if (format == DocumentOfficeFormat.XLSX) null else 1,
            setOf(".uno:Bold", ".uno:BrowseView", ".uno:PrintLayout") + DocumentOfficeInsertFields, canCommitText = format == DocumentOfficeFormat.DOCX)
        val layoutCommands = mutableListOf<DocumentOfficeCommand>()
        var layoutGate: CompletableDeferred<Unit>? = null
        var failLayout = false
        var fieldGate: CompletableDeferred<Unit>? = null
        val fieldCommands = mutableListOf<DocumentOfficeCommand>()
        override suspend fun open(source: DocumentOfficeSource, onTilesInvalidated: () -> Unit) = descriptor
        override suspend fun describe() = descriptor
        override suspend fun geometry() = DocumentOfficeGeometry(descriptor, 0, 12000, 18000, emptyList())
        override suspend fun setPart(part: Int) = geometry()
        override suspend fun pollInvalidations() = Unit
        override suspend fun interaction() = DocumentOfficeInteraction()
        override suspend fun selectText(edge: DocumentOfficeSelectionEdge, x: Int, y: Int) = Unit
        override suspend fun execute(command: DocumentOfficeCommand): DocumentOfficeCommandResult {
            if (command.name in DocumentOfficeInsertFields) {
                fieldCommands += command
                fieldGate?.await()
                return DocumentOfficeCommandResult(true)
            }
            if (command.name !in DocumentOfficeLayoutCommands) return DocumentOfficeCommandResult(true)
            layoutCommands += command
            layoutGate?.await()
            if (failLayout) error("layout result unavailable")
            return DocumentOfficeCommandResult(false, viewChanged = true)
        }
        override suspend fun commitText(text: String): DocumentOfficeCommandResult {
            commitGate?.await()
            committedTexts += text
            return DocumentOfficeCommandResult(true)
        }
        override suspend fun renderTile(request: DocumentOfficeTileRequest): DocumentOfficeTile = error("not used")
        override suspend fun save(request: DocumentOfficeWriteRequest): DocumentOfficeSaveResult {
            saves++; writeOfficeFixture(File(request.targetPath), format, savedText?.let {
                mapOf("word/document.xml" to "<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"><w:body><w:p><w:r><w:t>$it</w:t></w:r></w:p></w:body></w:document>".toByteArray())
            }.orEmpty())
            return DocumentOfficeSaveResult(DocumentOfficeSaveStatus.SUCCESS)
        }
        override suspend fun inspectSavedDocument(path: String, format: DocumentOfficeFormat) = descriptor
        override suspend fun close() { if (failClose) error("close failed") }
    }

    private fun writeWordReadingFixture(file: File) {
        val namespace = "http://schemas.openxmlformats.org/wordprocessingml/2006/main"
        writeOfficeFixture(file, DocumentOfficeFormat.DOCX, mapOf(
            "word/document.xml" to """<w:document xmlns:w="$namespace"><w:body>
                <w:p><w:pPr><w:pStyle w:val="Heading1"/></w:pPr><w:r><w:t>正文标题</w:t></w:r></w:p>
                <w:p><w:r><w:t>正文内容</w:t><w:footnoteReference w:id="4"/></w:r></w:p>
                </w:body></w:document>""".toByteArray(),
            "word/_rels/document.xml.rels" to """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="f" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/footnotes" Target="footnotes.xml"/></Relationships>""".toByteArray(),
            "word/footnotes.xml" to """<w:footnotes xmlns:w="$namespace"><w:footnote w:id="4"><w:p><w:r><w:t>这是一段需要定位和恢复的脚注正文</w:t></w:r></w:p></w:footnote></w:footnotes>""".toByteArray(),
        ))
    }

    @Test fun `Word reading navigation progress and bookmarks use the revision index rather than source placeholders`() = runTest(dispatcher) {
        val backend = ExportBackend(DocumentOfficeFormat.DOCX)
        val engine = DocumentOfficeEngine(backend, scope, dispatcher, DocumentOfficeFiles(File(root, "office")))
        val workspace = workspace(DocumentKind.DOCX, nativeSource = true, officeFactory = { engine })
        open(workspace); workspace.prepareDocumentInk(); scheduler.runCurrent()
        writeWordReadingFixture(workspace.document!!.snapshot)
        workspace.prepareOfficeIndex(); scheduler.runCurrent()
        val index = requireNotNull(workspace.officeIndex)
        val hit = requireNotNull(index.search("恢复").single().readingLocation)
        assertTrue(hit.section > 0)
        assertEquals(1, workspace.document!!.content.sections.size)
        workspace.navigateToText(hit.section, hit.character)
        val current = workspace.document!!
        val target = requireNotNull(current.readingTarget)
        assertEquals(hit.section, target.section); assertEquals(hit.character, target.offset)
        workspace.finishReadingNavigation(current.id, target, 50)
        workspace.saveReadingPosition(current.id, hit.section, 60, hit.character + 1)
        workspace.addBookmark(); scheduler.advanceUntilIdle()
        val bookmark = workspace.bookmarks.single()
        assertTrue(bookmark.title.startsWith("脚注"))
        assertEquals(hit.section, workspace.recent.single().section)
        assertEquals(hit.character + 1, bookmark.character)
        workspace.selectSection(0)
        workspace.finishReadingNavigation(current.id, requireNotNull(workspace.document!!.readingTarget))
        workspace.jumpToBookmark(bookmark)
        assertEquals(hit.section, workspace.document!!.readingTarget!!.section)
        assertTrue(workspace.executeOfficeCommand(".uno:Bold")); scheduler.runCurrent()
        assertNull(workspace.officeIndex); assertNull(workspace.document!!.readingTarget)
        workspace.navigateToText(hit.section, hit.character)
        assertNull(workspace.document!!.readingTarget)
        backend.savedText = "新正文"
        workspace.prepareOfficeIndex(); scheduler.runCurrent()
        assertEquals(0, workspace.document!!.section)
        assertTrue(workspace.document!!.readingCharacter!! <= "新正文".length)
    }

    @Test fun `real Word source loading defers saved note coordinate validation until the index is ready`() = runTest(dispatcher) {
        val sourceFile = File(root, "source.docx").also(::writeWordReadingFixture)
        val source = "content://test/document/source"
        val uri: Uri = mock()
        whenever(uri.scheme).thenReturn("content")
        val resolver: ContentResolver = mock()
        whenever(context.contentResolver).thenReturn(resolver)
        whenever(resolver.openInputStream(uri)).thenAnswer { sourceFile.inputStream() }
        Mockito.mockStatic(Uri::class.java).use { parser ->
            parser.`when`<Uri> { Uri.parse(source) }.thenReturn(uri)
            fun freshWorkspace(): DocumentWorkspace {
                val engine = DocumentOfficeEngine(ExportBackend(DocumentOfficeFormat.DOCX), scope, dispatcher,
                    DocumentOfficeFiles(File(root, "office-${java.util.UUID.randomUUID()}")))
                return DocumentWorkspace(context, dispatcher, executeTool = { error("unexpected external tool") },
                    scope = scope, callModel = { error("unexpected model") }, officeFactory = { engine })
            }
            val first = freshWorkspace()
            first.open(source, "source.docx"); scheduler.runCurrent()
            assertNotNull(first.document)
            first.prepareDocumentInk(); scheduler.runCurrent()
            first.prepareOfficeIndex(); scheduler.runCurrent()
            val location = requireNotNull(first.officeIndex!!.search("恢复").single().readingLocation)
            first.saveReadingPosition(first.document!!.id, location.section, 75, location.character)
            scheduler.advanceUntilIdle()
            val restored = freshWorkspace()
            restored.open(source, "source.docx"); scheduler.runCurrent()
            assertTrue(restored.document!!.content.sections.isEmpty())
            assertEquals(location.section, restored.document!!.section)
            assertEquals(location.character, restored.document!!.readingCharacter)
            restored.prepareDocumentInk(); scheduler.runCurrent()
            restored.prepareOfficeIndex(); scheduler.runCurrent()
            assertEquals(location.section, restored.document!!.readingTarget!!.section)
            assertEquals(location.character, restored.document!!.readingTarget!!.offset)
        }
    }

    @Test fun `page fields require original layout while confirmed fields advance the current body revision`() = runTest(dispatcher) {
        val backend = ExportBackend(DocumentOfficeFormat.DOCX)
        val engine = DocumentOfficeEngine(backend, scope, dispatcher, DocumentOfficeFiles(File(root, "office")))
        val workspace = workspace(DocumentKind.DOCX, nativeSource = true, officeFactory = { engine })
        open(workspace); workspace.prepareDocumentInk(); scheduler.runCurrent()
        workspace.updateOfficeCanvasViewport(workspace.document!!.id, engine.state.value.generation, 1080, 2160, 3f, 1f)
        assertTrue(workspace.requestOfficeMobileLayout(true)); scheduler.advanceUntilIdle()
        assertFalse(workspace.executeOfficeCommand(".uno:InsertPageNumberField"))
        assertFalse(workspace.executeOfficeCommand(".uno:InsertPageCountField"))
        assertEquals(0L, engine.state.value.contentRevision)
        assertTrue(workspace.requestOfficeMobileLayout(false)); scheduler.advanceUntilIdle()
        workspace.prepareOfficeIndex(); scheduler.runCurrent()
        assertNotNull(workspace.officeIndex)
        backend.fieldGate = CompletableDeferred()
        var confirmed = false
        assertTrue(workspace.executeOfficeCommand(".uno:InsertPageNumberField") { confirmed = it == null })
        assertFalse(confirmed)
        scheduler.runCurrent()
        assertFalse(confirmed)
        assertFalse(workspace.executeOfficeCommand(".uno:InsertFootnote"))
        assertFalse(workspace.executeOfficeCommand(".uno:InsertTimeField"))
        assertEquals(1, backend.fieldCommands.size)
        backend.fieldGate!!.complete(Unit); scheduler.runCurrent()
        assertTrue(confirmed)
        assertEquals(1L, engine.state.value.contentRevision)
        assertNull(workspace.officeIndex)
    }

    @Test fun `mobile layout publishes only confirmed native state and merges viewport changes`() = runTest(dispatcher) {
        val backend = ExportBackend(DocumentOfficeFormat.DOCX)
        val engine = DocumentOfficeEngine(backend, scope, dispatcher, DocumentOfficeFiles(File(root, "office")))
        val workspace = workspace(DocumentKind.DOCX, nativeSource = true, officeFactory = { engine })
        open(workspace); workspace.prepareDocumentInk(); scheduler.runCurrent()
        val identity = workspace.document!!.id
        val generation = engine.state.value.generation
        workspace.prepareOfficeIndex(); scheduler.runCurrent()
        val originalIndex = workspace.officeIndex
        assertNotNull(originalIndex)
        workspace.updateOfficeCanvasViewport(identity, generation, 1080, 2160, 3f, 1f)
        backend.layoutGate = CompletableDeferred()
        assertTrue(workspace.requestOfficeMobileLayout(true))
        assertTrue(workspace.operationInProgress)
        assertFalse(workspace.officeFlowLayout)
        scheduler.advanceTimeBy(90); scheduler.runCurrent()
        assertEquals(1, backend.layoutCommands.size)
        workspace.updateOfficeCanvasViewport(identity, generation, 900, 1800, 3f, 1f)
        workspace.updateOfficeCanvasViewport(identity, generation, 960, 1440, 3f, 1f)
        backend.layoutGate!!.complete(Unit)
        scheduler.advanceUntilIdle()
        assertTrue(workspace.officeFlowLayout)
        assertEquals(DocumentOfficeMobileViewport(4800, 7200), workspace.officeMobileViewport)
        assertEquals(2, backend.layoutCommands.size)
        assertEquals(0L, engine.state.value.contentRevision)
        assertSame(originalIndex, workspace.officeIndex)
        workspace.updateInkPreferences(workspace.inkPreferences.copy(enabled = true))
        assertFalse(workspace.inkPreferences.enabled)
        var outputRequested = false
        workspace.preparePageImage(0) { outputRequested = true }
        assertFalse(outputRequested)
        assertTrue(workspace.error.orEmpty().contains("原始版式"))
        assertFalse(workspace.officeLayoutBusy)
        assertTrue(workspace.requestOfficeMobileLayout(false))
        workspace.updateOfficeCanvasViewport(identity, generation, 1080, 2160, 3f, 1f)
        scheduler.advanceUntilIdle()
        assertFalse(workspace.officeFlowLayout)
        assertEquals(".uno:PrintLayout", backend.layoutCommands.last().name)
        assertEquals(3, backend.layoutCommands.size)
    }

    @Test fun `mobile layout ignores height-only IME resize while still reflowing on width changes`() = runTest(dispatcher) {
        val backend = ExportBackend(DocumentOfficeFormat.DOCX)
        val engine = DocumentOfficeEngine(backend, scope, dispatcher, DocumentOfficeFiles(File(root, "office")))
        val workspace = workspace(DocumentKind.DOCX, nativeSource = true, officeFactory = { engine })
        open(workspace); workspace.prepareDocumentInk(); scheduler.runCurrent()
        val identity = workspace.document!!.id
        val generation = engine.state.value.generation
        workspace.updateOfficeCanvasViewport(identity, generation, 1080, 2160, 3f, 1f)
        assertTrue(workspace.requestOfficeMobileLayout(true)); scheduler.advanceUntilIdle()
        assertEquals(1, backend.layoutCommands.size)
        // 仅软键盘弹起/收起改变高度、宽度不变时，绝不重复触发 BrowseView 导致整篇重排闪烁。
        workspace.updateOfficeCanvasViewport(identity, generation, 1080, 1200, 3f, 1f)
        scheduler.advanceUntilIdle()
        assertEquals(1, backend.layoutCommands.size)
        // 横竖屏/分屏导致宽度真正变化时，按新宽度触发重排。
        workspace.updateOfficeCanvasViewport(identity, generation, 1440, 1200, 3f, 1f)
        scheduler.advanceUntilIdle()
        assertEquals(2, backend.layoutCommands.size)
        assertEquals(DocumentOfficeMobileViewport(7200, 6000), workspace.officeMobileViewport)
    }

    @Test fun `annotation history cannot restore old page coordinates into flow or edited content`() = runTest(dispatcher) {
        val backend = ExportBackend(DocumentOfficeFormat.DOCX)
        val engine = DocumentOfficeEngine(backend, scope, dispatcher, DocumentOfficeFiles(File(root, "office")))
        val workspace = workspace(DocumentKind.DOCX, nativeSource = true, officeFactory = { engine })
        open(workspace); workspace.prepareDocumentInk(); scheduler.runCurrent()
        workspace.updateInkPreferences(workspace.inkPreferences.copy(enabled = true))
        val stroke = DocumentInkStroke(0, -16777216, .004f, false, listOf(DocumentInkPoint(.2f, .4f)))
        workspace.addInkStroke(stroke)
        workspace.clearInk(); scheduler.runCurrent()
        workspace.updateOfficeCanvasViewport(workspace.document!!.id, engine.state.value.generation, 1080, 2160, 3f, 1f)
        assertTrue(workspace.requestOfficeMobileLayout(true)); scheduler.advanceUntilIdle()
        workspace.undoInk()
        assertTrue(workspace.inkState.strokes.isEmpty())
        assertTrue(workspace.requestOfficeMobileLayout(false)); scheduler.advanceUntilIdle()
        workspace.undoInk(); scheduler.runCurrent()
        assertEquals(listOf(stroke), workspace.inkState.strokes)
        assertFalse(workspace.requestOfficeMobileLayout(true))
        workspace.clearInk(); scheduler.runCurrent()
        assertTrue(workspace.executeOfficeCommand(".uno:Bold")); scheduler.runCurrent()
        workspace.undoInk()
        assertTrue(workspace.inkState.strokes.isEmpty())
    }

    @Test fun `stale measurements and unknown layout completion never publish or replay a mode`() = runTest(dispatcher) {
        val backend = ExportBackend(DocumentOfficeFormat.DOCX)
        val engine = DocumentOfficeEngine(backend, scope, dispatcher, DocumentOfficeFiles(File(root, "office")))
        val workspace = workspace(DocumentKind.DOCX, nativeSource = true, officeFactory = { engine })
        open(workspace); workspace.prepareDocumentInk(); scheduler.runCurrent()
        val identity = workspace.document!!.id
        val generation = engine.state.value.generation
        workspace.updateOfficeCanvasViewport("old", generation, 1080, 2160, 3f, 1f)
        workspace.updateOfficeCanvasViewport(identity, generation - 1, 1080, 2160, 3f, 1f)
        assertFalse(workspace.requestOfficeMobileLayout(true))
        workspace.updateOfficeCanvasViewport(identity, generation, 1080, 2160, 3f, 1f)
        backend.failLayout = true
        assertTrue(workspace.requestOfficeMobileLayout(true))
        scheduler.advanceUntilIdle()
        assertFalse(workspace.officeFlowLayout)
        assertFalse(workspace.officeLayoutBusy)
        assertEquals(1, backend.layoutCommands.size)
        assertTrue(workspace.error.orEmpty().contains("layout"))
        scheduler.advanceTimeBy(1000); scheduler.runCurrent()
        assertEquals(1, backend.layoutCommands.size)
    }

    private fun targetUri(): Uri = mock<Uri>().also {
        whenever(it.scheme).thenReturn("content"); whenever(it.authority).thenReturn("provider")
        whenever(it.toString()).thenReturn("content://provider/document/copy")
    }

    @Test fun `annotation restore gates editing and retained paper annotations block document reflow`() = runTest(dispatcher) {
        val backend = ExportBackend(DocumentOfficeFormat.DOCX)
        val engine = DocumentOfficeEngine(backend, scope, dispatcher, DocumentOfficeFiles(File(root, "office")))
        val workspace = workspace(DocumentKind.DOCX, nativeSource = true, officeFactory = { engine })
        open(workspace)
        assertFalse(workspace.executeOfficeCommand(".uno:Bold"))
        assertEquals(0L, engine.state.value.contentRevision)
        scheduler.runCurrent()
        assertTrue(workspace.inkState.ready)
        workspace.updateInkPreferences(workspace.inkPreferences.copy(enabled = true))
        workspace.addInkStroke(DocumentInkStroke(0, -16777216, .004f, false, listOf(DocumentInkPoint(.2f, .4f))))
        scheduler.runCurrent()
        assertFalse(workspace.commitOfficeText("should not reflow"))
        assertEquals(0L, engine.state.value.contentRevision)
        workspace.clearInk(); scheduler.runCurrent()
        assertTrue(workspace.executeOfficeCommand(".uno:Bold"))
        scheduler.runCurrent()
        assertEquals(1L, engine.state.value.contentRevision)
    }

    @Test fun `office reading index follows edited sealed revision and reuses its verified snapshot`() = runTest(dispatcher) {
        val backend = ExportBackend(DocumentOfficeFormat.DOCX).apply { savedText = "edited current body" }
        val engine = DocumentOfficeEngine(backend, scope, dispatcher, DocumentOfficeFiles(File(root, "office")))
        val workspace = workspace(DocumentKind.DOCX, nativeSource = true, officeFactory = { engine })
        open(workspace)
        workspace.prepareDocumentInk(); scheduler.runCurrent()
        assertTrue(workspace.executeOfficeCommand(".uno:Bold"))
        // 请求紧随编辑准入，必须等待队列而不能读取原始输入。
        workspace.prepareOfficeIndex(); scheduler.runCurrent()
        assertTrue(workspace.officeIndex!!.sections.joinToString { it.text }.contains("edited current body"))
        assertEquals(1, backend.saves)
        workspace.prepareOfficeIndex(); scheduler.runCurrent()
        assertEquals(1, backend.saves)
        backend.savedText = "second body"
        assertTrue(workspace.executeOfficeCommand(".uno:Bold")); scheduler.runCurrent()
        assertNull(workspace.officeIndex)
        workspace.prepareOfficeIndex(); scheduler.runCurrent()
        assertTrue(workspace.officeIndex!!.sections.joinToString { it.text }.contains("second body"))
        assertEquals(2, backend.saves)
        assertFalse(workspace.busy)
    }

    @Test fun `office sharing freezes current content without marking an external delivery`() = runTest(dispatcher) {
        val backend = ExportBackend(DocumentOfficeFormat.DOCX).apply { savedText = "current shared body" }
        val engine = DocumentOfficeEngine(backend, scope, dispatcher, DocumentOfficeFiles(File(root, "office")))
        val workspace = workspace(DocumentKind.DOCX, nativeSource = true, officeFactory = { engine })
        open(workspace); workspace.prepareDocumentInk(); scheduler.runCurrent()
        workspace.executeOfficeCommand(".uno:Bold")
        var shared: File? = null
        workspace.prepareOfficeShare { shared = it }; scheduler.runCurrent()
        val file = requireNotNull(shared)
        assertTrue(file.toPath().startsWith(File(root, "cache/document-share").toPath()))
        assertTrue(DocumentOfficeTextIndexer.build(file, DocumentKind.DOCX).sections.joinToString { it.text }.contains("current shared body"))
        assertNull(engine.state.value.lastDeliveredRevision)
        workspace.prepareOfficeShare { assertEquals(file, it) }; scheduler.runCurrent()
        assertEquals(1, backend.saves)
        assertTrue(workspace.needsRecovery)
    }

    @Test fun `retained page output chooser cancellation preserves file and explicit deletion is bounded`() = runTest(dispatcher) {
        val workspace = workspace(); open(workspace)
        val directory = File(root, "document_workbench/annotation-exports").apply { mkdirs() }
        val file = File(directory, "12345678-1234-1234-1234-123456789abc.png").apply { writeText("retained bytes") }
        workspace.refreshPageOutputs(); scheduler.runCurrent()
        assertEquals(file.name, workspace.pageOutputs.single().name)
        var name: String? = null
        workspace.prepareRetainedPageOutput(file.name) { name = it }; scheduler.runCurrent()
        assertTrue(name!!.endsWith(".png"))
        workspace.deliverInkPdf(null)
        assertTrue(file.exists())
        workspace.discardPageOutput("../snapshot.png"); scheduler.runCurrent()
        assertTrue(file.exists())
        workspace.discardPageOutput(file.name); scheduler.runCurrent()
        assertFalse(file.exists())
        assertTrue(workspace.pageOutputs.isEmpty())
    }

    @Test fun `recognized voice text is reviewed by the owner and committed only after explicit confirmation`() = runTest(dispatcher) {
        val backend = ExportBackend(DocumentOfficeFormat.DOCX)
        val engine = DocumentOfficeEngine(backend, scope, dispatcher, DocumentOfficeFiles(File(root, "office")))
        val workspace = workspace(DocumentKind.DOCX, nativeSource = true, officeFactory = { engine })
        open(workspace); workspace.prepareDocumentInk(); scheduler.runCurrent()
        val token = requireNotNull(workspace.beginOfficeTextImport("语音输入"))
        workspace.finishOfficeTextImport(token, "中文识别结果")
        assertEquals("中文识别结果", workspace.officeTextDraft!!.text)
        assertTrue(backend.committedTexts.isEmpty())
        assertTrue(workspace.needsRecovery)
        workspace.hide(); assertTrue(workspace.visible)
        val identity = workspace.document!!.id
        workspace.open("/another.docx"); scheduler.runCurrent()
        assertEquals(identity, workspace.document!!.id)
        workspace.updateOfficeTextDraft("人工审阅后的文字")
        backend.commitGate = CompletableDeferred()
        workspace.insertOfficeTextDraft(workspace.officeTextDraft!!.text)
        assertTrue(workspace.officeTextDraftSubmitting)
        workspace.insertOfficeTextDraft(workspace.officeTextDraft!!.text)
        scheduler.runCurrent()
        assertTrue(backend.committedTexts.isEmpty())
        backend.commitGate!!.complete(Unit)
        scheduler.runCurrent()
        assertEquals(listOf("人工审阅后的文字"), backend.committedTexts)
        assertNull(workspace.officeTextDraft)
        assertFalse(workspace.officeTextDraftSubmitting)
        workspace.finishOfficeTextImport(token, "重复结果")
        assertNull(workspace.officeTextDraft)
    }

    @Test fun `changed native revision retains recognized draft instead of inserting into different content`() = runTest(dispatcher) {
        val backend = ExportBackend(DocumentOfficeFormat.DOCX)
        val engine = DocumentOfficeEngine(backend, scope, dispatcher, DocumentOfficeFiles(File(root, "office")))
        val workspace = workspace(DocumentKind.DOCX, nativeSource = true, officeFactory = { engine })
        open(workspace); workspace.prepareDocumentInk(); scheduler.runCurrent()
        val token = requireNotNull(workspace.beginOfficeTextImport("语音记事（转文字）"))
        engine.execute(DocumentOfficeCommand(engine.state.value.generation, ".uno:Bold"))
        workspace.finishOfficeTextImport(token, "应保留供复制的结果")
        workspace.insertOfficeTextDraft(workspace.officeTextDraft!!.text); scheduler.runCurrent()
        assertTrue(backend.committedTexts.isEmpty())
        assertEquals("应保留供复制的结果", workspace.officeTextDraft!!.text)
        assertFalse(workspace.officeTextDraftSubmitting)
        workspace.discardOfficeTextDraft()
        assertNotNull(workspace.beginOfficeTextImport("语音输入"))
    }

    @Test fun `scan read failure releases input ticket and private staging without editing document`() = runTest(dispatcher) {
        val backend = ExportBackend(DocumentOfficeFormat.DOCX)
        val engine = DocumentOfficeEngine(backend, scope, dispatcher, DocumentOfficeFiles(File(root, "office")))
        val workspace = workspace(DocumentKind.DOCX, nativeSource = true,
            ioDispatcher = StandardTestDispatcher(scheduler, "scan-io"), officeFactory = { engine })
        open(workspace); workspace.prepareDocumentInk(); scheduler.runCurrent()
        val resolver: ContentResolver = mock()
        whenever(context.contentResolver).thenReturn(resolver)
        whenever(resolver.openInputStream(any())).thenThrow(java.io.FileNotFoundException("provider read failed"))
        val token = requireNotNull(workspace.beginOfficeTextImport("扫描文本"))
        workspace.scanOfficeText(token, targetUri())
        assertTrue(workspace.officeTextImportBusy)
        scheduler.runCurrent()
        assertFalse(workspace.officeTextImportBusy)
        assertFalse(workspace.busy)
        assertNull(workspace.officeTextDraft)
        assertEquals(0L, engine.state.value.contentRevision)
        assertTrue(File(root, "document_workbench/office-inputs").listFiles().orEmpty().isEmpty())
        assertTrue(workspace.error.orEmpty().contains("provider read failed"))
        val retry = requireNotNull(workspace.beginOfficeTextImport("扫描文本"))
        workspace.scanOfficeText(retry, targetUri()); scheduler.runCurrent()
        verify(resolver, times(2)).openInputStream(any())
        assertFalse(workspace.busy)
    }

    @Test fun `long recognized result remains copyable while oversized and invalid edits cannot reach native`() = runTest(dispatcher) {
        val backend = ExportBackend(DocumentOfficeFormat.DOCX)
        val engine = DocumentOfficeEngine(backend, scope, dispatcher, DocumentOfficeFiles(File(root, "office")))
        val workspace = workspace(DocumentKind.DOCX, nativeSource = true, officeFactory = { engine })
        open(workspace); workspace.prepareDocumentInk(); scheduler.runCurrent()
        val token = requireNotNull(workspace.beginOfficeTextImport("扫描文本"))
        val recognized = "文字".repeat(9000)
        workspace.finishOfficeTextImport(token, recognized)
        assertEquals(recognized, workspace.officeTextDraft!!.text)
        workspace.insertOfficeTextDraft(recognized); scheduler.runCurrent()
        assertTrue(backend.committedTexts.isEmpty())
        workspace.updateOfficeTextDraft("bad\u0000input")
        assertEquals(recognized, workspace.officeTextDraft!!.text)
        workspace.updateOfficeTextDraft("\uD83D")
        assertEquals(recognized, workspace.officeTextDraft!!.text)
        workspace.updateOfficeTextDraft("a".repeat(65537))
        assertEquals(recognized, workspace.officeTextDraft!!.text)
        workspace.updateOfficeTextDraft("已精简")
        workspace.insertOfficeTextDraft(workspace.officeTextDraft!!.text); scheduler.runCurrent()
        assertEquals(listOf("已精简"), backend.committedTexts)
        assertNull(workspace.officeTextDraft)
    }

    @Test fun `immediate scan cancellation releases admission before IO starts`() = runTest(dispatcher) {
        val backend = ExportBackend(DocumentOfficeFormat.DOCX)
        val engine = DocumentOfficeEngine(backend, scope, dispatcher, DocumentOfficeFiles(File(root, "office")))
        val workspace = workspace(DocumentKind.DOCX, nativeSource = true,
            ioDispatcher = StandardTestDispatcher(scheduler, "scan-io"), officeFactory = { engine })
        open(workspace); workspace.prepareDocumentInk(); scheduler.runCurrent()
        val resolver: ContentResolver = mock()
        whenever(context.contentResolver).thenReturn(resolver)
        val token = requireNotNull(workspace.beginOfficeTextImport("扫描文本"))
        workspace.scanOfficeText(token, targetUri())
        workspace.cancelOfficeTextScan()
        scheduler.runCurrent()
        assertFalse(workspace.busy)
        assertFalse(workspace.officeTextImportBusy)
        assertNull(workspace.officeTextDraft)
        assertTrue(backend.committedTexts.isEmpty())
        verify(resolver, never()).openInputStream(any())
        assertNotNull(workspace.beginOfficeTextImport("扫描文本"))
    }

    @Test fun `native modifications block replacement close hide and stale handoff even after private save`() = runTest(dispatcher) {
        val backend = ExportBackend(DocumentOfficeFormat.DOCX)
        val engine = DocumentOfficeEngine(backend, scope, dispatcher, DocumentOfficeFiles(File(root, "office")))
        val workspace = workspace(DocumentKind.DOCX, nativeSource = true, officeFactory = { engine })
        open(workspace)
        val current = requireNotNull(workspace.document)
        engine.execute(DocumentOfficeCommand(engine.state.value.generation, ".uno:Bold"))
        assertTrue(workspace.needsRecovery)
        workspace.clearDocument(false); scheduler.runCurrent(); assertSame(current, workspace.document)
        workspace.open("/another.docx"); scheduler.runCurrent(); assertSame(current, workspace.document)
        workspace.newDocument("new.txt"); scheduler.runCurrent(); assertSame(current, workspace.document)
        workspace.hide(); scheduler.runCurrent(); assertTrue(workspace.visible)
        assertFalse(File(root, "document_workbench/draft.json").exists())
        val output = requireNotNull(engine.save(DocumentOfficeSaveRequest(engine.state.value.generation, DocumentOfficeFormat.DOCX)).output)
        assertTrue(workspace.needsRecovery)
        var handoff: DocumentOfficeHandoff? = null
        workspace.prepareOfficeHandoff { handoff = it }; scheduler.runCurrent(); assertNull(handoff)
        engine.deliverExport(output.token, "content://provider/copy") { }
        assertFalse(workspace.needsRecovery)
        workspace.open("/another.docx"); scheduler.runCurrent()
        assertSame(current, workspace.document)
        assertTrue(workspace.error.orEmpty().contains("明确关闭"))
        assertEquals(1, workspace.openedDocuments.size)
        workspace.prepareOfficeHandoff { handoff = it }; scheduler.runCurrent(); assertNull(handoff)
        assertTrue(workspace.error.orEmpty().contains("原始快照"))
        workspace.clearDocument(false); scheduler.runCurrent(); assertNull(workspace.document)
    }

    @Test fun `failed native close retains workspace document and its source snapshot`() = runTest(dispatcher) {
        val backend = ExportBackend(DocumentOfficeFormat.DOCX)
        val engine = DocumentOfficeEngine(backend, scope, dispatcher, DocumentOfficeFiles(File(root, "office")))
        val workspace = workspace(DocumentKind.DOCX, nativeSource = true, officeFactory = { engine })
        open(workspace)
        val current = requireNotNull(workspace.document)
        engine.execute(DocumentOfficeCommand(engine.state.value.generation, ".uno:Bold"))
        backend.failClose = true
        workspace.clearDocument(true); scheduler.runCurrent()
        assertSame(current, workspace.document)
        assertTrue(current.snapshot.isFile)
        assertTrue(workspace.needsRecovery)
        assertTrue(workspace.error.orEmpty().contains("记录已保留"))
    }

    @Test fun `office export saves once before picker and delivers verified bytes without rewriting source`() = runTest(dispatcher) {
        val backend = ExportBackend(DocumentOfficeFormat.DOCX)
        val engine = DocumentOfficeEngine(backend, scope, dispatcher, DocumentOfficeFiles(File(root, "exports")))
        val workspace = workspace(DocumentKind.DOCX, nativeSource = true, officeFactory = { engine })
        open(workspace)
        val original = requireNotNull(workspace.document).snapshot.readBytes()
        var ticket: DocumentOfficeExportTicket? = null
        workspace.prepareOfficeExport { ticket = it }; scheduler.runCurrent()
        val ready = requireNotNull(ticket)
        assertEquals(1, backend.saves)
        assertTrue(ready.suggestedName.endsWith(".docx"))
        assertTrue(ready.mimeType.endsWith("wordprocessingml.document"))
        assertEquals(0L, ready.contentRevision)
        val uri = targetUri()
        val resolver = mock<ContentResolver>()
        whenever(context.contentResolver).thenReturn(resolver)
        val target = java.io.ByteArrayOutputStream()
        whenever(resolver.openOutputStream(uri, "wt")).thenReturn(target)
        whenever(resolver.openInputStream(uri)).thenAnswer { target.toByteArray().inputStream() }
        workspace.exportOfficeCopy(uri, ready.token); scheduler.runCurrent()
        assertFalse(workspace.busy)
        assertTrue(workspace.message.orEmpty().contains("回读核验"))
        assertEquals(1, workspace.writeGeneration)
        assertEquals(1, backend.saves)
        assertArrayEquals(original, requireNotNull(workspace.document).snapshot.readBytes())
        val output = engine.verifiedExport(ready.token)
        assertArrayEquals(File(output.path).readBytes(), target.toByteArray())
        workspace.exportOfficeCopy(uri, ready.token); scheduler.runCurrent()
        verify(resolver, times(1)).openOutputStream(uri, "wt")
        assertTrue(calls.isEmpty())
    }

    @Test fun `office picker cancellation and stale content revision never open an external stream`() = runTest(dispatcher) {
        val backend = ExportBackend(DocumentOfficeFormat.DOCX)
        val engine = DocumentOfficeEngine(backend, scope, dispatcher, DocumentOfficeFiles(File(root, "exports")))
        val workspace = workspace(DocumentKind.DOCX, nativeSource = true, officeFactory = { engine })
        open(workspace)
        workspace.prepareOfficeExport { }; scheduler.runCurrent()
        val cancelled = requireNotNull(workspace.pendingOfficeExport)
        workspace.cancelOfficeExport(cancelled.token)
        assertNull(workspace.pendingOfficeExport)
        assertEquals(0, workspace.writeGeneration)
        assertTrue(File(engine.verifiedExport(cancelled.token).path).exists())
        workspace.prepareOfficeExport { }; scheduler.runCurrent()
        val stale = requireNotNull(workspace.pendingOfficeExport)
        engine.execute(DocumentOfficeCommand(stale.generation, ".uno:Bold"))
        val resolver = mock<ContentResolver>()
        whenever(context.contentResolver).thenReturn(resolver)
        workspace.exportOfficeCopy(targetUri(), stale.token); scheduler.runCurrent()
        assertTrue(workspace.error.orEmpty().contains("文档已改变"))
        verifyNoInteractions(resolver)
        assertEquals(0, workspace.writeGeneration)
    }

    @Test fun `office provider failure retains private output and prevents another submission in session`() = runTest(dispatcher) {
        val backend = ExportBackend(DocumentOfficeFormat.XLSX)
        val engine = DocumentOfficeEngine(backend, scope, dispatcher, DocumentOfficeFiles(File(root, "exports")))
        val workspace = workspace(DocumentKind.XLSX, nativeSource = true, officeFactory = { engine })
        open(workspace)
        workspace.prepareOfficeExport { }; scheduler.runCurrent()
        val ticket = requireNotNull(workspace.pendingOfficeExport)
        assertTrue(ticket.mimeType.endsWith("spreadsheetml.sheet"))
        val uri = targetUri()
        val resolver = mock<ContentResolver>()
        whenever(context.contentResolver).thenReturn(resolver)
        whenever(resolver.openOutputStream(uri, "wt")).thenThrow(java.io.FileNotFoundException("provider unavailable"))
        workspace.exportOfficeCopy(uri, ticket.token); scheduler.runCurrent()
        assertTrue(workspace.error.orEmpty().contains("结果未确认"))
        assertFalse(workspace.busy)
        assertTrue(File(engine.verifiedExport(ticket.token).path).exists())
        var reopened = false
        workspace.prepareOfficeExport { reopened = true }; scheduler.runCurrent()
        assertFalse(reopened)
        assertEquals(1, backend.saves)
        verify(resolver, times(1)).openOutputStream(uri, "wt")
    }

    @Test fun `private export management protects pending picker and deletes only explicitly selected output`() = runTest(dispatcher) {
        val backend = ExportBackend(DocumentOfficeFormat.PPTX)
        val engine = DocumentOfficeEngine(backend, scope, dispatcher, DocumentOfficeFiles(File(root, "exports")))
        val workspace = workspace(DocumentKind.PPTX, nativeSource = true, officeFactory = { engine })
        open(workspace)
        workspace.prepareOfficeExport { }; scheduler.runCurrent()
        val ticket = requireNotNull(workspace.pendingOfficeExport)
        assertTrue(ticket.mimeType.endsWith("presentationml.presentation"))
        workspace.refreshOfficeExports(); scheduler.runCurrent()
        assertEquals(1, workspace.officeExportRecords.size)
        val output = engine.verifiedExport(ticket.token)
        workspace.discardOfficeExport(ticket.token); scheduler.runCurrent()
        assertTrue(File(output.path).exists())
        workspace.cancelOfficeExport(ticket.token)
        workspace.discardOfficeExport(ticket.token); scheduler.runCurrent()
        assertFalse(File(output.path).exists())
        assertTrue(workspace.officeExportRecords.isEmpty())
        assertTrue(requireNotNull(workspace.document).snapshot.isFile)
        assertEquals(DocumentOfficeEngineStatus.READY, engine.state.value.status)
        assertEquals(0L, workspace.writeGeneration)
    }

    @Test fun `web navigation preserves the current document and waits for dirty draft`() = runTest(dispatcher) {
        val workspace = workspace(); open(workspace)
        workspace.update("dirty")
        val current = workspace.document
        val opened = mutableListOf<String>()
        workspace.openWebLink("https://example.test/path", opened::add)
        assertTrue(opened.isEmpty())
        assertTrue(workspace.visible)
        scheduler.runCurrent()
        assertEquals(listOf("https://example.test/path"), opened)
        assertSame(current, workspace.document)
        assertFalse(workspace.visible)
        assertTrue(File(root, "document_workbench/draft.json").isFile)
    }

    @Test fun `failed draft and unsafe links never navigate away`() = runTest(dispatcher) {
        val workspace = workspace(); open(workspace); workspace.update("dirty")
        val opened = mutableListOf<String>()
        workspace.openWebLink("javascript:alert(1)", opened::add); scheduler.runCurrent()
        assertTrue(opened.isEmpty()); assertTrue(workspace.visible)
        failDraft = true
        workspace.openWebLink("https://example.test", opened::add); scheduler.runCurrent()
        assertTrue(opened.isEmpty()); assertTrue(workspace.visible)
        assertFalse(workspace.busy)
        assertEquals("dirty", workspace.document!!.text)
    }

    @Test fun `markdown revision refreshes real outline and rejects stale parsed sections`() = runTest(dispatcher) {
        val workspace = workspace(DocumentKind.MARKDOWN); open(workspace)
        val initial = workspace.document!!
        workspace.update("# current\n```\n# code\n```")
        val current = workspace.document!!
        val parsed = documentTextSections(current.text, markdown = true)
        workspace.updateReadingSections(current.id, current.revision, parsed)
        assertEquals(listOf("current"), workspace.document!!.content.outline.map { it.title })
        workspace.updateReadingSections(initial.id, initial.revision, documentTextSections("# stale", true))
        assertEquals(listOf("current"), workspace.document!!.content.outline.map { it.title })
        workspace.update("no headings")
        val latest = workspace.document!!
        workspace.updateReadingSections(latest.id, latest.revision, documentTextSections(latest.text, true))
        assertTrue(workspace.document!!.content.outline.isEmpty())
        assertEquals("no headings", workspace.document!!.text)
    }

    @Test fun `reading navigation is bounded and late completion cannot consume a newer target`() = runTest(dispatcher) {
        val workspace = workspace(); open(workspace)
        val id = workspace.document!!.id
        workspace.navigateToText(0, 3)
        val first = workspace.document!!.readingTarget!!
        workspace.navigateToText(0, 5)
        val second = workspace.document!!.readingTarget!!
        workspace.finishReadingNavigation(id, first)
        assertEquals(second, workspace.document!!.readingTarget)
        workspace.navigateToText(99, 0); workspace.navigateToText(0, 999); workspace.navigateToText(0, -1)
        assertEquals(second, workspace.document!!.readingTarget)
        workspace.finishReadingNavigation("old-document", second)
        assertEquals(second, workspace.document!!.readingTarget)
        workspace.finishReadingNavigation(id, second)
        assertNull(workspace.document!!.readingTarget)
        workspace.navigateToText(0, 1); workspace.selectSection(0)
        assertEquals(DocumentReadingCoordinate.PIXEL, workspace.document!!.readingTarget!!.coordinate)
        assertEquals(0, workspace.document!!.readingTarget!!.offset)
    }

    @Test fun `continuous scroll reports chapter without creating a new navigation intent`() = runTest(dispatcher) {
        val workspace = workspace(); open(workspace)
        val id = workspace.document!!.id
        workspace.updateReadingSections(id, 0, listOf(DocumentSection("one", "first"), DocumentSection("two", "second")))
        workspace.saveReadingPosition(id, 1, 300)
        assertEquals(1, workspace.document!!.section)
        assertEquals(300, workspace.document!!.readingOffset)
        assertNull(workspace.document!!.readingTarget)
        workspace.saveReadingPosition("obsolete", 0, 0)
        workspace.saveReadingPosition(id, 9, 0)
        assertEquals(1, workspace.document!!.section)
        workspace.navigateToText(0, 2)
        val target = workspace.document!!.readingTarget!!
        workspace.saveReadingPosition(id, 1, 400)
        assertEquals(target, workspace.document!!.readingTarget)
        assertEquals(0, workspace.document!!.section)
        workspace.finishReadingNavigation(id, target, 20)
        workspace.saveReadingPosition(id, 1, 50)
        assertEquals(1, workspace.recent.single().section)
        assertEquals(50, workspace.recent.single().offset)
    }

    @Test fun `moving pixels without a fresh character sample clears the previous anchor`() = runTest(dispatcher) {
        val workspace = workspace(); open(workspace)
        val id = workspace.document!!.id
        workspace.saveReadingPosition(id, 0, 180, 3)
        workspace.saveReadingPosition(id, 0, 190)
        assertNull(workspace.document!!.readingCharacter)
        workspace.saveReadingPosition(id, 0, 190, 4)
        workspace.saveReadingPosition(id, 0, 190)
        assertEquals(4, workspace.document!!.readingCharacter)
    }

    @Test fun `same chapter bookmark requests pixel navigation and commits actual clamped position`() = runTest(dispatcher) {
        val workspace = workspace(); open(workspace)
        val current = workspace.document!!
        workspace.saveReadingOffset(current.id, 0, 250)
        workspace.addBookmark()
        val bookmark = workspace.bookmarks.single()
        workspace.saveReadingOffset(current.id, 0, 800)
        workspace.jumpToBookmark(bookmark)
        val target = workspace.document!!.readingTarget!!
        assertEquals(DocumentReadingCoordinate.PIXEL, target.coordinate)
        assertEquals(250, target.offset)
        assertEquals(800, workspace.recent.single().offset)
        workspace.saveReadingOffset(current.id, 0, 800)
        assertEquals(250, workspace.document!!.readingOffset)
        workspace.finishReadingNavigation(current.id, target, 180)
        assertEquals(180, workspace.document!!.readingOffset)
        assertEquals(180, workspace.recent.single().offset)
        assertNull(workspace.document!!.readingTarget)
    }

    @Test fun `invalid bookmark and obsolete navigation completion preserve the current request`() = runTest(dispatcher) {
        val workspace = workspace(); open(workspace)
        val current = workspace.document!!
        val bookmark = DocumentBookmark(current.source, current.environment, 0, 20, "Bookmark")
        workspace.jumpToBookmark(bookmark)
        val old = workspace.document!!.readingTarget!!
        workspace.jumpToBookmark(bookmark.copy(offset = 80))
        val latest = workspace.document!!.readingTarget!!
        workspace.finishReadingNavigation(current.id, old, 20)
        assertEquals(latest, workspace.document!!.readingTarget)
        workspace.jumpToBookmark(bookmark.copy(section = 99))
        assertEquals(latest, workspace.document!!.readingTarget)
        assertNotNull(workspace.error)
        workspace.jumpToBookmark(bookmark.copy(offset = -1))
        assertEquals(latest, workspace.document!!.readingTarget)
    }

    @Test fun `PDF extracted text is never a chapter navigation source`() = runTest(dispatcher) {
        val workspace = workspace(DocumentKind.PDF, section = 4); open(workspace)
        val current = workspace.document!!
        workspace.selectSection(0); workspace.navigateToText(0, 0)
        assertEquals(4, workspace.document!!.section)
        assertNull(workspace.document!!.readingTarget)
        workspace.jumpToBookmark(DocumentBookmark(current.source, current.environment, 2, 0, "Page 3"))
        assertEquals(2, workspace.document!!.section)
        assertTrue(workspace.document!!.content.sections.isEmpty())
    }

    @Test fun `interrupted navigation releases progress recording without committing an unmeasured offset`() = runTest(dispatcher) {
        val workspace = workspace(); open(workspace)
        val id = workspace.document!!.id
        workspace.saveReadingOffset(id, 0, 100)
        workspace.navigateToText(0, 2)
        val target = workspace.document!!.readingTarget!!
        workspace.saveReadingOffset(id, 0, 200)
        assertEquals(100, workspace.recent.single().offset)
        workspace.finishReadingNavigation(id, target)
        assertEquals(100, workspace.recent.single().offset)
        workspace.saveReadingOffset(id, 0, 250)
        assertEquals(250, workspace.recent.single().offset)
    }

    @Test fun `editing and undo invalidate a pending reading target`() = runTest(dispatcher) {
        val workspace = workspace(); open(workspace)
        workspace.navigateToText(0, 5)
        val target = workspace.document!!.readingTarget!!
        workspace.update("changed")
        assertNull(workspace.document!!.readingTarget)
        workspace.finishReadingNavigation(workspace.document!!.id, target)
        assertEquals("changed", workspace.document!!.text)
        workspace.navigateToText(0, 0)
        workspace.undoEdit()
        assertEquals("original", workspace.document!!.text)
        assertNull(workspace.document!!.readingTarget)
    }

    @Test fun `template content remains dirty and recoverable`() = runTest(dispatcher) {
        val workspace = workspace(); workspace.newDocument("note.md", "# Note"); scheduler.runCurrent()
        assertTrue(workspace.document!!.dirty)
        workspace.hide(); scheduler.runCurrent()
        val restored = workspace(); restored.show(); scheduler.runCurrent(); restored.restoreDraft(); scheduler.runCurrent()
        assertEquals("# Note", restored.document!!.text)
    }

    @Test fun `office handoff copies the workspace snapshot and carries identity revision`() = runTest(dispatcher) {
        val workspace = workspace(); open(workspace)
        var handoff: DocumentOfficeHandoff? = null
        workspace.prepareOfficeHandoff { handoff = it }
        scheduler.runCurrent()

        val result = requireNotNull(handoff)
        assertEquals("/storage/note.txt", result.source)
        assertEquals("linux", result.environment)
        assertEquals(workspace.document!!.id, result.identity)
        assertEquals(workspace.document!!.revision, result.revision)
        assertEquals("original", File(result.path).readText())
        assertEquals(result.token, result.routeArgs()["document_handoff_token"])
        assertEquals(result.path, result.routeArgs()["document_handoff_path"])
        assertEquals(true, result.routeArgs()["document_handoff_read_only"])
        assertFalse(workspace.busy)
    }

    @Test fun `favorites bookmarks and editor preferences survive reopening`() = runTest(dispatcher) {
        val workspace = workspace(); open(workspace)
        workspace.toggleFavorite(workspace.recent.single()); workspace.addBookmark()
        workspace.updateEditorPreferences(DocumentEditorPreferences(22, false, false, 1.8f, 640))
        scheduler.runCurrent()
        val restored = workspace(); restored.show(); scheduler.runCurrent()
        assertTrue(restored.recent.single().favorite)
        assertEquals(1, restored.bookmarks.size)
        assertEquals(22, restored.editorPreferences.fontSize)
        assertFalse(restored.editorPreferences.lineNumbers)
        restored.clearRecent(); scheduler.runCurrent()
        assertEquals(1, restored.recent.size)
    }

    @Test fun `replace transaction rejects stale results and can undo all changes`() = runTest(dispatcher) {
        val workspace = workspace(); open(workspace)
        workspace.update("cat cat")
        val current = workspace.document!!
        val page = DocumentFindPage.scan(current, current.content.sections, DocumentSearch("cat"))
        workspace.replaceMatches(page, "dog")
        scheduler.runCurrent()
        assertEquals("dog dog", workspace.document!!.text)
        workspace.replaceMatches(page, "wrong")
        scheduler.runCurrent()
        assertEquals("dog dog", workspace.document!!.text)
        workspace.undoEdit(); assertEquals("cat cat", workspace.document!!.text)
    }

    @Test fun `AI selection revision only replaces captured selected content`() = runTest(dispatcher) {
        val workspace = workspace(); open(workspace); workspace.update("before old after")
        workspace.askAi("revise", true, "old", DocumentMatch(7, 10)); scheduler.runCurrent()
        workspace.applyProposal()
        assertEquals("before AI replacement after", workspace.document!!.text)
        workspace.undoEdit(); assertEquals("before old after", workspace.document!!.text)
    }

    @Test fun `stale export ticket rejects provider write before changing save state`() = runTest(dispatcher) {
        val workspace = workspace(); open(workspace)
        val ticket = DocumentExportTicket(workspace.document!!.id, workspace.document!!.revision)
        workspace.update("new revision")
        workspace.exportCopy(mock(), ticket); scheduler.runCurrent()
        assertFalse(workspace.document!!.saveUnknown)
        assertTrue(workspace.error!!.contains("文档已改变"))
        verify(context, never()).contentResolver
    }

    @Test fun `discard completes before a new document can own the recovery file`() = runTest(dispatcher) {
        val workspace = workspace(); open(workspace); workspace.update("old draft")
        val original = requireNotNull(workspace.document)
        workspace.clearDocument(discard = true, hideAfter = true)
        assertTrue(workspace.busy)
        assertTrue(workspace.visible)
        workspace.newDocument("new.txt")
        assertSame(original, workspace.document)
        scheduler.runCurrent()
        assertFalse(workspace.busy)
        assertFalse(workspace.visible)
        assertNull(workspace.document)
        workspace.newDocument("new.txt"); scheduler.runCurrent()
        workspace.update("new draft"); workspace.hide(); scheduler.runCurrent()
        val restored = workspace(); restored.show(); scheduler.runCurrent()
        restored.restoreDraft(); scheduler.runCurrent()
        assertEquals("new draft", restored.document!!.text)
    }

    @Test fun `silent recovery deletion failure retains current document and snapshot`() = runTest(dispatcher) {
        val workspace = workspace(); open(workspace); workspace.update("recoverable draft")
        workspace.hide(); scheduler.runCurrent(); workspace.show(); scheduler.runCurrent()
        val original = requireNotNull(workspace.document)
        failDraftDelete = true
        workspace.clearDocument(discard = true, hideAfter = true); scheduler.runCurrent()
        assertSame(original, workspace.document)
        assertTrue(original.snapshot.isFile)
        assertTrue(workspace.visible)
        assertFalse(workspace.busy)
        assertTrue(requireNotNull(workspace.error).contains("清理未完成"))
        failDraftDelete = false
        workspace.clearDocument(discard = true, hideAfter = true); scheduler.runCurrent()
        assertNull(workspace.document)
        assertFalse(original.snapshot.exists())
        assertFalse(workspace.visible)
    }

    @Test fun `settings initialize without displaying workbench or creating office session`() = runTest(dispatcher) {
        val workspace = workspace()
        workspace.prepareSettings()
        assertFalse(workspace.visible)
        assertFalse(workspace.settingsReady)
        workspace.setReadingPreferences(30f, false)
        scheduler.runCurrent()
        assertTrue(workspace.settingsReady)
        assertFalse(workspace.visible)
        assertNull(workspace.document)
        assertNull(workspace.officeEngine)
        assertEquals(18f, workspace.fontSize)
        assertTrue(calls.isEmpty())
        assertEquals(0, aiCalls)
    }

    @Test fun `failed initialization stays observable after dismiss and retries original state`() = runTest(dispatcher) {
        val state = File(root, "document_workbench/state.json")
        state.parentFile!!.mkdirs(); state.writeText("broken")
        val workspace = workspace()
        workspace.prepareSettings(); scheduler.runCurrent()
        assertFalse(workspace.settingsReady)
        assertNotNull(workspace.settingsError)
        workspace.dismissError()
        assertNotNull(workspace.settingsError)
        workspace.clearRecent(); workspace.removeRecentRecords(emptyList())
        scheduler.runCurrent()
        assertEquals("broken", state.readText())
        state.writeText("{\"fontSize\":22}")
        workspace.retrySettings(); scheduler.runCurrent()
        assertTrue(workspace.settingsReady)
        assertNull(workspace.settingsError)
        assertEquals(22f, workspace.fontSize)
        assertFalse(workspace.visible)
    }

    @Test fun `bulk remove preserves other environments and active document`() = runTest(dispatcher) {
        val workspace = workspace()
        workspace.open("/same", "a.txt", "android"); scheduler.runCurrent()
        workspace.open("/same", "b.txt", "linux"); scheduler.runCurrent()
        val current = workspace.document
        assertEquals(2, workspace.recent.size)
        workspace.toggleFavorite(workspace.recent.first())
        workspace.removeRecentRecords(workspace.recent.filter { it.environment == "android" }); scheduler.runCurrent()
        assertEquals("linux", workspace.recent.single().environment)
        assertTrue(workspace.recent.single().favorite)
        assertSame(current, workspace.document)
        val restored = workspace(); restored.prepareSettings(); scheduler.runCurrent()
        assertEquals(workspace.recent, restored.recent)
    }

    @Test fun `settings and workbench share persisted preferences without reopening a document`() = runTest(dispatcher) {
        val workspace = workspace()
        workspace.prepareSettings(); scheduler.runCurrent()
        workspace.setReadingPreferences(24f, false)
        workspace.updateEditorPreferences(workspace.editorPreferences.copy(fontSize = 20, lineNumbers = false))
        scheduler.runCurrent()
        val restored = workspace()
        restored.prepareSettings(); scheduler.runCurrent()
        assertFalse(restored.visible)
        assertEquals(24f, restored.fontSize)
        assertFalse(restored.softWrap)
        assertEquals(20, restored.editorPreferences.fontSize)
        assertFalse(restored.editorPreferences.lineNumbers)
        restored.show(); scheduler.runCurrent()
        assertTrue(restored.visible)
        assertEquals(24f, restored.fontSize)
        assertNull(restored.document)
    }

    @Test fun `visiting preferences preserves office identity and does not reopen native document`() = runTest(dispatcher) {
        val engine = office()
        var factories = 0
        val workspace = workspace(DocumentKind.DOCX, officeFactory = { factories++; engine })
        open(workspace)
        val current = workspace.document
        workspace.hide(); scheduler.runCurrent()
        repeat(2) { workspace.prepareSettings(); scheduler.runCurrent() }
        assertFalse(workspace.visible)
        assertSame(current, workspace.document)
        assertSame(engine, workspace.officeEngine)
        assertEquals(1, factories)
        verify(engine, never()).close()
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
        workspace.clearDocument(discard = false); scheduler.runCurrent()
        assertNotNull(workspace.document)
        assertNotNull(workspace.error)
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

    @Test fun `newDocument creates valid blank docx and opens native writer session`() = runTest(dispatcher) {
        val backend = ExportBackend(DocumentOfficeFormat.DOCX)
        val engine = DocumentOfficeEngine(backend, scope, dispatcher, DocumentOfficeFiles(File(root, "office")))
        val workspace = workspace(DocumentKind.DOCX, officeFactory = { engine })
        workspace.newDocument("项目方案.docx")
        scheduler.runCurrent()
        val created = requireNotNull(workspace.document)
        assertEquals(DocumentKind.DOCX, created.kind)
        assertEquals("项目方案.docx", created.name)
        assertTrue(created.source.startsWith("draft:"))
        assertTrue(created.snapshot.isFile)
        validateDocumentOfficePackage(created.snapshot, DocumentOfficeFormat.DOCX)
        assertEquals(DocumentOfficeEngineStatus.READY, workspace.officeEngine?.state?.value?.status)
        assertNull(workspace.error)
    }

    @Test fun `preflight failure permits explicit retry and never claims external uncertainty`() = runTest(dispatcher) {
        val workspace = workspace()
        open(workspace)
        workspace.update("pending")
        failDraft = true
        workspace.saveCopy("copy.txt")
        scheduler.runCurrent()
        assertTrue(calls.isEmpty())
        assertFalse(workspace.document!!.saveUnknown)
        assertTrue(workspace.document!!.dirty)
        assertFalse(workspace.busy)
        failDraft = false
        workspace.saveCopy("copy.txt")
        scheduler.runCurrent()
        assertEquals(1, calls.size)
        assertFalse(workspace.document!!.dirty)
        assertFalse(workspace.recoveryAvailable)
    }

    @Test fun `successful save waits for recovery marker removal without debounce`() = runTest(dispatcher) {
        val workspace = workspace()
        open(workspace)
        workspace.update("pending")
        val marker = File(root, "document_workbench/draft.json")
        saveGate = CompletableDeferred()
        workspace.saveCopy("copy.txt")
        scheduler.runCurrent()
        val pending = marker.inputStream().use { readDocumentTextDraft(it) }
        assertTrue(pending.metadata.getBoolean("saveUnknown"))
        assertEquals("pending", pending.text)
        saveGate!!.complete(Unit)
        scheduler.runCurrent()
        assertFalse(marker.exists())
        assertFalse(workspace.recoveryAvailable)
        assertFalse(workspace.document!!.saveUnknown)
    }

    @Test fun `failed cleanup after acknowledged write does not replay or mark it unknown`() = runTest(dispatcher) {
        val workspace = workspace()
        open(workspace)
        workspace.update("changed")
        failDraftDelete = true
        workspace.saveCopy("copy.txt")
        scheduler.runCurrent()
        assertTrue(workspace.recoveryAvailable)
        assertFalse(workspace.document!!.dirty)
        assertFalse(workspace.document!!.saveUnknown)
        assertTrue(workspace.error!!.contains("副本已保存"))
        workspace.hide()
        scheduler.runCurrent()
        assertTrue(workspace.visible)
        failDraftDelete = false
        workspace.hide()
        scheduler.runCurrent()
        assertFalse(workspace.visible)
        assertFalse(workspace.recoveryAvailable)
        assertEquals(1, calls.size)
    }

    @Test fun `unconfirmed external operation remains protected after process recreation`() = runTest(dispatcher) {
        val workspace = workspace()
        open(workspace)
        workspace.update("pending")
        failSave = true
        workspace.saveCopy("copy.txt")
        scheduler.runCurrent()
        val restored = workspace()
        restored.show()
        scheduler.runCurrent()
        restored.restoreDraft()
        scheduler.runCurrent()
        assertEquals("pending", restored.document!!.text)
        assertTrue(restored.document!!.saveUnknown)
        restored.saveCopy("another.txt")
        scheduler.runCurrent()
        assertEquals(1, calls.size)
    }

    @Test fun `failed replacement does not consume undo or announce success`() = runTest(dispatcher) {
        val workspace = workspace(DocumentKind.MARKDOWN)
        open(workspace)
        workspace.update("aa")
        val current = workspace.document!!
        val page = DocumentFindPage.scan(current, emptyList(), DocumentSearch("a"))
        workspace.replaceMatches(page, "中".repeat(200000))
        scheduler.runCurrent()
        assertEquals(current.revision, workspace.document!!.revision)
        assertEquals("aa", workspace.document!!.text)
        assertNull(workspace.message)
        assertTrue(workspace.error!!.contains("1 MiB"))
        assertFalse(workspace.busy)
        workspace.undoEdit()
        assertEquals("original", workspace.document!!.text)
    }

    @Test fun `identical replacement leaves redo intact`() = runTest(dispatcher) {
        val workspace = workspace()
        open(workspace)
        workspace.update("new")
        workspace.undoEdit()
        val current = workspace.document!!
        val page = DocumentFindPage.scan(current, emptyList(), DocumentSearch("original"))
        workspace.replaceMatches(page, "original")
        scheduler.runCurrent()
        assertEquals(current.revision, workspace.document!!.revision)
        assertTrue(workspace.canRedo)
        workspace.redoEdit()
        assertEquals("new", workspace.document!!.text)
    }

    @Test fun `only one outstanding replacement can publish a revision`() = runTest(dispatcher) {
        val workspace = workspace()
        open(workspace)
        val current = workspace.document!!
        val page = DocumentFindPage.scan(current, emptyList(), DocumentSearch("original"))
        workspace.replaceMatches(page, "first")
        workspace.replaceMatches(page, "second")
        scheduler.runCurrent()
        assertEquals("first", workspace.document!!.text)
        assertEquals(current.revision + 1, workspace.document!!.revision)
        workspace.undoEdit()
        assertEquals("original", workspace.document!!.text)
        workspace.redoEdit()
        assertEquals("first", workspace.document!!.text)
    }

    @Test fun `unconfirmed dismissal cannot delete recovery from previous session`() = runTest(dispatcher) {
        val first = workspace()
        open(first)
        first.update("not saved")
        first.hide()
        scheduler.runCurrent()
        val second = workspace()
        second.show()
        scheduler.runCurrent()
        second.clearDocument(discard = false, closeAll = true)
        scheduler.runCurrent()
        assertTrue(second.recoveryAvailable)
        assertTrue(File(root, "document_workbench/draft.json").isFile)
        second.restoreDraft()
        scheduler.runCurrent()
        assertEquals("not saved", second.document!!.text)
    }

    @Test fun `malformed persisted state never enables writes over original bytes`() = runTest(dispatcher) {
        val stored = File(root, "document_workbench/state.json")
        stored.parentFile!!.mkdirs()
        val bytes = "{\"title\":\"x\"}".toByteArray().apply { this[10] = 0xff.toByte() }
        stored.writeBytes(bytes)
        val workspace = workspace()
        workspace.prepareSettings()
        scheduler.runCurrent()
        workspace.clearRecent()
        scheduler.runCurrent()
        assertFalse(workspace.settingsReady)
        assertArrayEquals(bytes, stored.readBytes())
    }

    @Test fun `restore refuses ambiguous unknown marker and creates no snapshot`() = runTest(dispatcher) {
        val marker = File(root, "document_workbench/draft.json")
        marker.parentFile!!.mkdirs()
        val metadata = org.json.JSONObject().put("name", "a.txt").put("kind", "TEXT")
            .put("source", "/a.txt").put("saveUnknown", "false")
        marker.outputStream().use { writeDocumentTextDraft(it, DocumentTextDraft(metadata, "new", "old")) }
        val bytes = marker.readBytes()
        val workspace = workspace()
        workspace.show()
        scheduler.runCurrent()
        workspace.restoreDraft()
        scheduler.runCurrent()
        assertNull(workspace.document)
        assertTrue(workspace.recoveryAvailable)
        assertArrayEquals(bytes, marker.readBytes())
        assertFalse(marker.parentFile!!.listFiles().orEmpty().any { it.name.endsWith(".snapshot") })
    }

    @Test fun `editing rejects partial surrogate without disturbing prior revision`() = runTest(dispatcher) {
        val workspace = workspace()
        open(workspace)
        val before = workspace.document!!
        workspace.update("broken\ud83d")
        assertEquals(before, workspace.document)
        assertFalse(workspace.canUndo)
        assertNotNull(workspace.error)
    }
}
