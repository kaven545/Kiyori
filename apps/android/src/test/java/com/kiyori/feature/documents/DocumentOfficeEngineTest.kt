package com.kiyori.feature.documents

import java.io.File
import java.nio.file.Files
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DocumentOfficeEngineTest {
    private val scheduler = TestCoroutineScheduler()
    private val dispatcher = StandardTestDispatcher(scheduler)
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val backend = FakeBackend()
    private val root = Files.createTempDirectory("kiyori-office-engine-test-").toFile()
    private val files = DocumentOfficeFiles(File(root, "private"))
    private val engine = DocumentOfficeEngine(backend, scope, dispatcher, files)

    @After fun cleanup() { scope.cancel(); scheduler.runCurrent(); root.deleteRecursively() }

    private fun source(name: String = "first"): DocumentOfficeSource {
        val file = File(root, "$name.docx")
        if (!file.exists()) writeOfficeFixture(file)
        return DocumentOfficeSource(file.absolutePath, DocumentKind.DOCX, name, 0)
    }
    private fun open() { engine.open(source()); scheduler.runCurrent() }
    private fun tile() = DocumentOfficeTileRequest(engine.state.value.generation, engine.state.value.renderRevision, 0, 0, 0, 30, 30, 2, 2)
    private fun command(name: String = ".uno:Bold") = DocumentOfficeCommand(engine.state.value.generation, name)
    private fun save() = DocumentOfficeSaveRequest(engine.state.value.generation, DocumentOfficeFormat.DOCX)

    private suspend fun rejects(block: suspend () -> Unit) {
        try { block(); fail("Expected rejected request") } catch (_: IllegalArgumentException) {
        } catch (_: IllegalStateException) { }
    }

    @Test fun `selection publishes native cursor without changing content revision`() = runTest(dispatcher) {
        backend.descriptor = backend.descriptor.copy(canSelectText = true)
        open()
        val view = requireNotNull(engine.refreshView(engine.state.value.generation))
        val request = DocumentOfficeSelectionRequest(view.generation, view.renderRevision, DocumentOfficeSelectionEdge.RESET, 100, 200)
        assertFalse(requireNotNull(engine.selectText(request)).changed)
        assertEquals(0L, engine.state.value.contentRevision)
        assertEquals(DocumentOfficeInteractionRectangle(100, 200, 0, 240), engine.state.value.interaction?.cursor)
        rejects { engine.selectText(request.copy(generation = view.generation + 1)) }
        rejects { engine.selectText(request.copy(renderRevision = view.renderRevision + 1)) }
        rejects { engine.selectText(request.copy(x = -1)) }
        assertEquals(1, backend.selections.size)
    }

    @Test fun `selection queued behind content edit cannot use stale canvas coordinates`() = runTest(dispatcher) {
        backend.descriptor = backend.descriptor.copy(canSelectText = true, canCommitText = true)
        open()
        val view = requireNotNull(engine.refreshView(engine.state.value.generation))
        val gate = CompletableDeferred<Unit>(); backend.commandGate = gate
        val edit = async { engine.commitText(view.generation, "new") }; scheduler.runCurrent()
        val selecting = async { rejects { engine.selectText(DocumentOfficeSelectionRequest(view.generation,
            view.renderRevision, DocumentOfficeSelectionEdge.END, 100, 200)) } }
        scheduler.runCurrent(); gate.complete(Unit); edit.await(); selecting.await()
        assertTrue(backend.selections.isEmpty())
        assertEquals(DocumentOfficeEngineStatus.READY, engine.state.value.status)
        assertFalse(engine.state.value.editOutcomeUnknown)
    }

    @Test fun `polled selection belongs to current view and is cleared on document replacement`() = runTest(dispatcher) {
        backend.descriptor = backend.descriptor.copy(canSelectText = true)
        open(); val generation = engine.state.value.generation
        engine.refreshView(generation)
        backend.interaction = DocumentOfficeInteraction(2, 0, cursor = DocumentOfficeInteractionRectangle(1, 2, 0, 40))
        engine.pollInvalidations(generation)
        assertEquals(2L, engine.state.value.interaction?.revision)
        engine.open(source("second")); scheduler.runCurrent()
        assertNull(engine.state.value.interaction)
        rejects { engine.selectText(DocumentOfficeSelectionRequest(generation, 0, DocumentOfficeSelectionEdge.RESET, 1, 2)) }
    }

    @Test fun `text and formatting share edit order and save waits for both`() = runTest(dispatcher) {
        backend.descriptor = backend.descriptor.copy(canCommitText = true)
        open()
        val gate = CompletableDeferred<Unit>()
        backend.commandGate = gate
        val text = async { engine.commitText(engine.state.value.generation, "中文😀") }
        scheduler.runCurrent()
        val format = async { engine.execute(command()) }
        val saved = async { engine.save(save()) }
        scheduler.runCurrent()
        assertEquals(listOf("中文😀"), backend.committedText)
        assertTrue(backend.executedCommands.isEmpty())
        assertTrue(backend.writes.isEmpty())
        gate.complete(Unit); scheduler.runCurrent()
        assertTrue(requireNotNull(text.await()).changed)
        assertTrue(requireNotNull(format.await()).changed)
        assertEquals(DocumentOfficeSaveStatus.SUCCESS, saved.await().status)
        assertEquals(2L, engine.state.value.contentRevision)
        assertEquals(2L, engine.state.value.lastSealedRevision)
        val output = requireNotNull(saved.await().output)
        assertEquals(2L, output.contentRevision)
        engine.execute(command())
        assertEquals(3L, engine.state.value.contentRevision)
        assertEquals(2L, engine.verifiedExport(output.token).contentRevision)
        assertTrue(backend.calls.indexOf("text") < backend.calls.indexOf("command"))
        assertTrue(backend.calls.indexOf("command") < backend.calls.indexOf("save"))
        assertEquals(1, backend.maxActive)
    }

    @Test fun `unknown text completion blocks later formatting and save without replay`() = runTest(dispatcher) {
        backend.descriptor = backend.descriptor.copy(canCommitText = true)
        open()
        backend.failCommand = true
        try { engine.commitText(engine.state.value.generation, "文字"); fail("Expected failure") } catch (_: java.io.IOException) { }
        assertEquals(DocumentOfficeEngineStatus.FAILED, engine.state.value.status)
        assertTrue(engine.state.value.editOutcomeUnknown)
        assertEquals(0L, engine.state.value.contentRevision)
        rejects { engine.execute(command()) }
        rejects { engine.save(save()) }
        assertEquals(listOf("文字"), backend.committedText)
        assertTrue(backend.writes.isEmpty())
    }

    @Test fun `invalid unsupported and stale text commits do not acquire edit admission`() = runTest(dispatcher) {
        open()
        rejects { engine.commitText(engine.state.value.generation, "文字") }
        backend.descriptor = backend.descriptor.copy(canCommitText = true)
        engine.open(source("second")); scheduler.runCurrent()
        rejects { engine.commitText(engine.state.value.generation - 1, "文字") }
        rejects { engine.commitText(engine.state.value.generation, "\uD800") }
        assertTrue(backend.committedText.isEmpty())
        assertEquals(DocumentOfficeEngineStatus.READY, engine.state.value.status)
    }

    @Test fun `confirmed layout invalidates geometry without marking body changed`() = runTest(dispatcher) {
        backend.descriptor = backend.descriptor.copy(commands = setOf(".uno:BrowseView"))
        open()
        engine.refreshView(engine.state.value.generation)
        val before = engine.state.value
        backend.commandChanged = false
        backend.commandViewChanged = true
        val result = engine.execute(command(".uno:BrowseView").copy(arguments = DocumentOfficeMobileViewport(5400, 10800).arguments()))
        assertTrue(result!!.viewChanged)
        assertFalse(result.changed)
        assertEquals(before.contentRevision, engine.state.value.contentRevision)
        assertEquals(before.renderRevision + 1, engine.state.value.renderRevision)
        assertNull(engine.state.value.view)
    }

    @Test fun `render invalidation and selection do not advance content revision`() = runTest(dispatcher) {
        open()
        repeat(3) { backend.invalidations.last().invoke() }
        assertEquals(1L, engine.state.value.renderRevision)
        assertEquals(0L, engine.state.value.contentRevision)
        backend.commandChanged = false
        engine.execute(command())
        assertEquals(0L, engine.state.value.contentRevision)
        backend.commandChanged = true
        engine.execute(command())
        assertEquals(1L, engine.state.value.contentRevision)
        engine.open(source("new")); scheduler.runCurrent()
        assertEquals(0L, engine.state.value.contentRevision)
        assertNull(engine.state.value.lastSealedRevision)
        assertFalse(engine.state.value.editOutcomeUnknown)
    }

    @Test fun `delivery uses sealed revision and second attempt never opens destination again`() = runTest(dispatcher) {
        open()
        val output = requireNotNull(engine.save(save()).output)
        engine.execute(command())
        var writes = 0
        val delivered = engine.deliverExport(output.token, "content://provider/copy") { actual ->
            writes++
            assertEquals(0L, actual.contentRevision)
            assertEquals(output, actual)
        }
        assertEquals(output, delivered)
        assertEquals(0L, engine.state.value.lastDeliveredRevision)
        assertTrue(documentOfficeProtection(requireNotNull(engine.state.value.source).identity, engine.state.value, false).changed)
        try { engine.deliverExport(output.token, "content://provider/other") { writes++ }; fail("Expected replay rejection") }
        catch (_: java.nio.file.FileAlreadyExistsException) { }
        assertEquals(1, writes)
        assertEquals(1, backend.writes.size)
    }

    @Test fun `uncertain transfer cannot replay and retains sealed output`() = runTest(dispatcher) {
        open()
        val output = requireNotNull(engine.save(save()).output)
        try { engine.deliverExport(output.token, "content://provider/copy") { throw java.io.IOException("write lost") }; fail("Expected failure") }
        catch (_: java.io.IOException) { }
        assertEquals(output, engine.verifiedExport(output.token))
        assertNull(engine.state.value.lastDeliveredRevision)
        var writes = 0
        try { engine.deliverExport(output.token, "content://provider/copy") { writes++ }; fail("Expected replay rejection") }
        catch (_: java.nio.file.FileAlreadyExistsException) { }
        assertEquals(0, writes)
        assertEquals(1, backend.writes.size)
    }

    @Test fun `pending edit count remains until native returns and close failure retains protection`() = runTest(dispatcher) {
        open()
        val gate = CompletableDeferred<Unit>(); backend.commandGate = gate
        val edit = async { engine.execute(command()) }; scheduler.runCurrent()
        assertEquals(1, engine.state.value.pendingEditCount)
        gate.complete(Unit); edit.await()
        assertEquals(0, engine.state.value.pendingEditCount)
        backend.failClose = true
        engine.close().join()
        assertEquals(DocumentOfficeEngineStatus.FAILED, engine.state.value.status)
        assertEquals(1L, engine.state.value.contentRevision)
        assertTrue(documentOfficeProtection(requireNotNull(engine.state.value.source).identity, engine.state.value, false).requiresConfirmation)
    }

    @Test fun `open increments generation and closes the previous backend before loading`() {
        open()
        val generation = engine.state.value.generation
        engine.open(source("second")); scheduler.runCurrent()
        assertTrue(engine.state.value.generation > generation)
        assertEquals("second", engine.state.value.source?.identity)
        assertEquals(DocumentOfficeEngineStatus.READY, engine.state.value.status)
        assertEquals(listOf("close", "open:first", "close", "open:second"), backend.calls)
    }

    @Test fun `old open finishing late cannot publish into replacement and backend calls never overlap`() {
        val gate = CompletableDeferred<Unit>()
        backend.openGate = gate
        engine.open(source()); scheduler.runCurrent()
        engine.open(source("second")); scheduler.runCurrent()
        assertEquals("second", engine.state.value.source?.identity)
        assertEquals(DocumentOfficeEngineStatus.LOADING, engine.state.value.status)
        assertFalse(backend.calls.contains("open:second"))
        backend.openGate = null; gate.complete(Unit); scheduler.runCurrent()
        assertEquals(DocumentOfficeEngineStatus.READY, engine.state.value.status)
        assertEquals("second", engine.state.value.source?.identity)
        assertEquals(1, backend.maxActive)
    }

    @Test fun `late tile is discarded after document changes`() = runTest(dispatcher) {
        open()
        val gate = CompletableDeferred<Unit>(); backend.tileGate = gate
        val result = async { engine.renderTile(tile()) }; scheduler.runCurrent()
        engine.open(source("second")); scheduler.runCurrent()
        gate.complete(Unit); scheduler.runCurrent()
        assertNull(result.await())
        assertEquals("second", engine.state.value.source?.identity)
    }

    @Test fun `queued tile is checked again before it reaches replacement backend`() = runTest(dispatcher) {
        open()
        val request = tile()
        val gate = CompletableDeferred<Unit>(); backend.tileGate = gate
        val first = async { engine.renderTile(request) }; scheduler.runCurrent()
        val queued = launch { rejects { engine.renderTile(request) } }; scheduler.runCurrent()
        engine.open(source("second")); scheduler.runCurrent()
        gate.complete(Unit); scheduler.runCurrent()
        first.await(); queued.join()
        assertEquals(1, backend.calls.count { it == "tile" })
        assertEquals(1, backend.maxActive)
    }

    @Test fun `stale generation invalid part and oversized tile never reach backend`() = runTest(dispatcher) {
        open()
        rejects { engine.renderTile(tile().copy(generation = 0)) }
        rejects { engine.renderTile(tile().copy(part = 2)) }
        rejects { engine.renderTile(tile().copy(pixelWidth = 2049)) }
        rejects { engine.renderTile(tile().copy(pixelHeight = Int.MAX_VALUE)) }
        rejects { engine.renderTile(tile().copy(leftTwips = -1)) }
        rejects { engine.renderTile(tile().copy(leftTwips = Int.MAX_VALUE)) }
        rejects { engine.renderTile(tile().copy(widthTwips = 0)) }
        assertFalse(backend.calls.contains("tile"))
    }

    @Test fun `tile buffer checks budget before integer multiplication and exact byte length`() = runTest(dispatcher) {
        rejects { DocumentOfficeTile(tile(), ByteArray(15), DocumentOfficePixelFormat.RGBA8888) }
        rejects { DocumentOfficeTile(tile().copy(pixelWidth = 65536, pixelHeight = 65536), ByteArray(0), DocumentOfficePixelFormat.RGBA8888) }
        assertEquals(16, DocumentOfficeTile(tile(), ByteArray(16), DocumentOfficePixelFormat.BGRA8888).pixels.size)
    }

    @Test fun `backend cannot return a tile for a different request`() = runTest(dispatcher) {
        open(); backend.wrongTile = true
        rejects { engine.renderTile(tile()) }
    }

    @Test fun `unsupported and stale commands are rejected but supported command executes`() = runTest(dispatcher) {
        open()
        rejects { engine.execute(command(".uno:Unknown")) }
        rejects { engine.execute(command().copy(generation = 0)) }
        assertTrue(engine.execute(command())!!.changed)
        assertEquals(1, backend.calls.count { it == "command" })
    }

    @Test fun `queued command cannot execute after close`() = runTest(dispatcher) {
        open()
        val request = command()
        val gate = CompletableDeferred<Unit>(); backend.tileGate = gate
        val tile = async { engine.renderTile(tile()) }; scheduler.runCurrent()
        val queued = launch { rejects { engine.execute(request) } }; scheduler.runCurrent()
        engine.close(); scheduler.runCurrent()
        gate.complete(Unit); scheduler.runCurrent()
        tile.await(); queued.join()
        assertFalse(backend.calls.contains("command"))
        assertEquals(DocumentOfficeEngineStatus.CLOSED, engine.state.value.status)
    }

    @Test fun `successful save returns ready and failed save is visible`() = runTest(dispatcher) {
        open()
        assertEquals(DocumentOfficeSaveStatus.SUCCESS, engine.save(save()).status)
        assertEquals(DocumentOfficeEngineStatus.READY, engine.state.value.status)
        backend.saveResult = DocumentOfficeSaveResult(DocumentOfficeSaveStatus.FAILED, "disk full")
        assertEquals(DocumentOfficeSaveStatus.FAILED, engine.save(save()).status)
        assertEquals(DocumentOfficeEngineStatus.FAILED, engine.state.value.status)
        assertEquals("disk full", engine.state.value.error)
    }

    @Test fun `save exception is unknown and cannot be replayed`() = runTest(dispatcher) {
        open(); backend.failSave = true
        assertEquals(DocumentOfficeSaveStatus.UNKNOWN, engine.save(save()).status)
        assertEquals(DocumentOfficeSaveStatus.UNKNOWN, engine.state.value.saveResult?.status)
        rejects { engine.save(save()) }
        assertEquals(1, backend.calls.count { it == "save" })
    }

    @Test fun `duplicate save and editing during save are rejected before backend`() = runTest(dispatcher) {
        open()
        val gate = CompletableDeferred<Unit>(); backend.saveGate = gate
        val saving = async { engine.save(save()) }; scheduler.runCurrent()
        rejects { engine.save(save()) }
        rejects { engine.execute(command()) }
        gate.complete(Unit); scheduler.runCurrent(); saving.await()
        assertEquals(1, backend.calls.count { it == "save" })
        assertFalse(backend.calls.contains("command"))
    }

    @Test fun `cancelled queued save is safe to resubmit because backend was not entered`() = runTest(dispatcher) {
        open()
        val gate = CompletableDeferred<Unit>(); backend.tileGate = gate
        val tiling = async { engine.renderTile(tile()) }; scheduler.runCurrent()
        val saving = launch { engine.save(save()) }; scheduler.runCurrent()
        saving.cancel(); scheduler.runCurrent()
        assertEquals(DocumentOfficeEngineStatus.READY, engine.state.value.status)
        assertNull(engine.state.value.saveResult)
        assertFalse(backend.calls.contains("save"))
        gate.complete(Unit); scheduler.runCurrent(); tiling.await()
    }

    @Test fun `cancelled submitted save retains unknown and blocks retry`() = runTest(dispatcher) {
        open()
        val gate = CompletableDeferred<Unit>(); backend.saveGate = gate
        val saving = launch { engine.save(save()) }; scheduler.runCurrent()
        saving.cancel(); scheduler.runCurrent()
        assertEquals(DocumentOfficeEngineStatus.SAVING, engine.state.value.status)
        gate.complete(Unit); scheduler.runCurrent()
        assertEquals(DocumentOfficeSaveStatus.UNKNOWN, engine.state.value.saveResult?.status)
        rejects { engine.save(save()) }
        assertEquals(1, backend.calls.count { it == "save" })
    }

    @Test fun `late save cannot overwrite a new document state`() = runTest(dispatcher) {
        open()
        val gate = CompletableDeferred<Unit>(); backend.saveGate = gate
        val saving = async { engine.save(save()) }; scheduler.runCurrent()
        engine.open(source("second")); scheduler.runCurrent()
        gate.complete(Unit); scheduler.runCurrent(); saving.await()
        assertEquals("second", engine.state.value.source?.identity)
        assertEquals(DocumentOfficeEngineStatus.READY, engine.state.value.status)
        assertNull(engine.state.value.saveResult)
    }

    @Test fun `close changes generation and old open cannot restore ready`() {
        val gate = CompletableDeferred<Unit>(); backend.openGate = gate
        engine.open(source()); scheduler.runCurrent()
        val generation = engine.state.value.generation
        engine.close(); scheduler.runCurrent()
        gate.complete(Unit); scheduler.runCurrent()
        assertTrue(engine.state.value.generation > generation)
        assertEquals(DocumentOfficeEngineStatus.CLOSED, engine.state.value.status)
        assertNull(engine.state.value.descriptor)
        assertEquals(1, backend.maxActive)
    }

    @Test fun `failed close is not reported closed and replacement open does not swallow it`() {
        open(); backend.failClose = true
        engine.close(); scheduler.runCurrent()
        assertEquals(DocumentOfficeEngineStatus.FAILED, engine.state.value.status)
        engine.open(source("second")); scheduler.runCurrent()
        assertEquals(DocumentOfficeEngineStatus.FAILED, engine.state.value.status)
        assertFalse(backend.calls.contains("open:second"))
    }

    @Test fun `cancel before lifecycle coroutine starts does not leave loading or closing forever`() {
        engine.open(source()).cancel(); scheduler.runCurrent()
        assertEquals(DocumentOfficeEngineStatus.FAILED, engine.state.value.status)
        engine.close().cancel(); scheduler.runCurrent()
        assertEquals(DocumentOfficeEngineStatus.FAILED, engine.state.value.status)
    }

    @Test fun `invalid source paths and incompatible formats never touch backend`() = runTest(dispatcher) {
        rejects { engine.open(source().copy(path = "relative.docx")) }
        rejects { engine.open(source().copy(path = "/private/a\u0000.docx")) }
        open()
        rejects { engine.save(save().copy(format = DocumentOfficeFormat.XLSX)) }
        assertFalse(backend.calls.contains("save"))
        assertEquals(DocumentOfficeEngineStatus.READY, engine.state.value.status)
    }

    @Test fun `all backend calls run on the explicit office thread`() = runBlocking {
        Executors.newSingleThreadExecutor { task -> Thread(task, "TestOfficeThread") }.asCoroutineDispatcher().use { office ->
            val host = DocumentOfficeEngine(backend, this, office, files)
            host.open(source()).join()
            val generation = host.state.value.generation
            host.renderTile(tile().copy(generation = generation))
            host.pollInvalidations(generation)
            host.execute(DocumentOfficeCommand(generation, ".uno:Bold"))
            host.save(DocumentOfficeSaveRequest(generation, DocumentOfficeFormat.DOCX))
            host.close().join()
            assertEquals(1, backend.threads.toSet().size)
            assertNotSame(Thread.currentThread(), backend.threads.first())
            assertTrue(backend.threads.first().name.startsWith("TestOfficeThread"))
            assertEquals(1, backend.maxActive)
        }
    }

    @Test fun `already cancelled caller cannot enter save backend`() = runTest(dispatcher) {
        open()
        val saving = launch {
            currentCoroutineContext().cancel()
            engine.save(save())
        }
        scheduler.runCurrent(); saving.join()
        assertFalse(backend.calls.contains("save"))
        assertEquals(DocumentOfficeEngineStatus.READY, engine.state.value.status)
    }

    @Test fun `invalidation during render discards stale pixels in the same document`() = runTest(dispatcher) {
        open()
        val gate = CompletableDeferred<Unit>(); backend.tileGate = gate
        val request = tile()
        val rendering = async { engine.renderTile(request) }; scheduler.runCurrent()
        backend.invalidations.single().invoke()
        gate.complete(Unit); scheduler.runCurrent()
        assertNull(rendering.await())
        assertEquals(request.generation, engine.state.value.generation)
        assertTrue(engine.state.value.renderRevision > request.renderRevision)
        rejects { engine.renderTile(request) }
    }

    @Test fun `queued old tile cannot render after a content change`() = runTest(dispatcher) {
        open()
        val gate = CompletableDeferred<Unit>(); backend.tileGate = gate
        val request = tile()
        val first = async { engine.renderTile(request) }; scheduler.runCurrent()
        val queued = launch { rejects { engine.renderTile(request) } }; scheduler.runCurrent()
        backend.invalidations.single().invoke()
        gate.complete(Unit); scheduler.runCurrent()
        first.await(); queued.join()
        assertEquals(1, backend.calls.count { it == "tile" })
    }

    @Test fun `late old invalidation cannot change replacement document or closed state`() {
        open()
        val oldCallback = backend.invalidations.single()
        engine.open(source("second")); scheduler.runCurrent()
        val current = engine.state.value
        oldCallback()
        assertEquals(current, engine.state.value)
        val newCallback = backend.invalidations.last()
        engine.close(); scheduler.runCurrent()
        val closed = engine.state.value
        newCallback()
        assertEquals(closed, engine.state.value)
    }

    @Test fun `invalidation during load survives ready publication`() {
        backend.invalidateOnLoad = true
        open()
        assertEquals(DocumentOfficeEngineStatus.READY, engine.state.value.status)
        assertEquals(1L, engine.state.value.renderRevision)
    }

    @Test fun `poll publishes native invalidations and reports the revision the caller must render`() = runTest(dispatcher) {
        open()
        val generation = engine.state.value.generation
        assertEquals(0L, engine.pollInvalidations(generation))
        backend.pollDelivers = 2
        val revision = engine.pollInvalidations(generation)
        assertEquals(1L, revision)
        assertEquals(revision, engine.state.value.renderRevision)
        // 旧修订的瓦片必须在 poll 之后被拒绝，否则视口会把陈旧内容当作当前内容。
        rejects { engine.renderTile(tile().copy(renderRevision = 0)) }
        assertEquals(2, backend.calls.count { it == "poll" })
    }

    @Test fun `invalidation bursts coalesce only until matching geometry is published`() = runTest(dispatcher) {
        open()
        val generation = engine.state.value.generation
        val callback = backend.invalidations.single()
        repeat(100) { callback() }
        assertEquals(1L, engine.state.value.renderRevision)
        assertNotNull(engine.refreshView(generation))
        assertEquals(1L, engine.state.value.view?.renderRevision)
        callback()
        assertNull(engine.state.value.view)
        assertEquals(2L, engine.state.value.renderRevision)
        rejects { engine.renderTile(tile().copy(renderRevision = 1)) }
        assertNotNull(engine.refreshView(generation))
    }

    @Test fun `poll waits for the serial office lane instead of entering during a tile`() = runTest(dispatcher) {
        open()
        val generation = engine.state.value.generation
        val gate = CompletableDeferred<Unit>(); backend.tileGate = gate
        val rendering = async { engine.renderTile(tile()) }; scheduler.runCurrent()
        assertEquals(1, backend.calls.count { it == "tile" })
        val polling = async { engine.pollInvalidations(generation) }; scheduler.runCurrent()
        // 瓦片仍占用串行通道时，poll 不能进入后端。
        assertFalse(backend.calls.contains("poll"))
        backend.tileGate = null; gate.complete(Unit); scheduler.runCurrent()
        assertNotNull(rendering.await()); assertEquals(0L, polling.await())
        assertEquals(1, backend.calls.count { it == "poll" })
        assertEquals(1, backend.maxActive)
    }

    @Test fun `poll from an old generation never reaches the backend or publishes a revision`() = runTest(dispatcher) {
        open()
        val stale = engine.state.value.generation
        engine.open(source("second")); scheduler.runCurrent()
        rejects { engine.pollInvalidations(stale) }
        assertFalse(backend.calls.contains("poll"))
        assertEquals(DocumentOfficeEngineStatus.READY, engine.state.value.status)
    }

    @Test fun `poll serializes behind the save transaction and is rejected after close`() = runTest(dispatcher) {
        open()
        val generation = engine.state.value.generation
        val gate = CompletableDeferred<Unit>(); backend.saveGate = gate
        val saving = async { engine.save(save()) }; scheduler.runCurrent()
        assertEquals(DocumentOfficeEngineStatus.SAVING, engine.state.value.status)
        val polling = async { engine.pollInvalidations(generation) }; scheduler.runCurrent()
        // 保存仍持有串行通道，poll 不能在文件事务中途查询 native。
        assertFalse(backend.calls.contains("poll"))
        backend.saveGate = null; gate.complete(Unit); scheduler.runCurrent()
        assertEquals(DocumentOfficeSaveStatus.SUCCESS, saving.await().status)
        assertEquals(0L, polling.await())
        assertEquals("poll", backend.calls.last())
        engine.close().join(); scheduler.runCurrent()
        rejects { engine.pollInvalidations(generation) }
        assertEquals(1, backend.calls.count { it == "poll" })
    }

    @Test fun `failed poll stops rendering instead of silently keeping stale tiles`() = runTest(dispatcher) {
        open()
        val generation = engine.state.value.generation
        val request = tile()
        backend.failPoll = true
        try { engine.pollInvalidations(generation); fail("Expected poll failure") } catch (_: java.io.IOException) { }
        assertEquals(DocumentOfficeEngineStatus.FAILED, engine.state.value.status)
        assertEquals("办公失效同步失败，已停止渲染", engine.state.value.error)
        rejects { engine.renderTile(request) }
        // 失败后仍由同一 Engine 持有 native 资源，关闭必须真正到达后端。
        engine.close().join(); scheduler.runCurrent()
        assertEquals(DocumentOfficeEngineStatus.CLOSED, engine.state.value.status)
        assertEquals(2, backend.calls.count { it == "close" })
    }

    @Test fun `changed command invalidates tiles before returning and unchanged command does not`() = runTest(dispatcher) {
        open()
        val request = tile()
        engine.execute(command())
        rejects { engine.renderTile(request) }
        val revision = engine.state.value.renderRevision
        backend.commandChanged = false
        engine.execute(command())
        assertEquals(revision, engine.state.value.renderRevision)
    }

    @Test fun `oversized UNO arguments are rejected before backend`() = runTest(dispatcher) {
        open()
        rejects { engine.execute(command().copy(arguments = mapOf("Text" to DocumentOfficeArgument.Text("x".repeat(16385))))) }
        assertFalse(backend.calls.contains("command"))
    }

    @Test fun `eager launch releases state lock before a native worker callback`() = runBlocking {
        // 刻意即时执行 launch，模拟调用调度器不发生线程切换的最坏情况。
        val directScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val callbackWorker = Executors.newSingleThreadExecutor()
        backend.invalidationExecutor = callbackWorker
        val host = DocumentOfficeEngine(backend, directScope, Dispatchers.Unconfined, files)
        try {
            host.open(source()).join()
            assertEquals(DocumentOfficeEngineStatus.READY, host.state.value.status)
            assertEquals(1L, host.state.value.renderRevision)
            host.close().join()
        } finally {
            directScope.cancel()
            callbackWorker.shutdownNow()
        }
    }

    @Test fun `queued UNO arguments are frozen before caller mutates its map`() = runTest(dispatcher) {
        open()
        val gate = CompletableDeferred<Unit>(); backend.tileGate = gate
        val rendering = async { engine.renderTile(tile()) }; scheduler.runCurrent()
        val arguments = mutableMapOf<String, DocumentOfficeArgument>("Enabled" to DocumentOfficeArgument.Flag(true))
        val executing = async { engine.execute(command().copy(arguments = arguments)) }; scheduler.runCurrent()
        arguments["Enabled"] = DocumentOfficeArgument.Flag(false)
        gate.complete(Unit); scheduler.runCurrent()
        rendering.await(); executing.await()
        assertEquals(DocumentOfficeArgument.Flag(true), backend.executedCommands.single().arguments["Enabled"])
    }

    @Test fun `backend receives independent working copy and original survives native changes`() {
        val original = File(source().path)
        val bytes = original.readBytes()
        open()
        val privateFile = File(backend.sources.single().path)
        assertNotEquals(original.canonicalPath, privateFile.canonicalPath)
        privateFile.writeText("native changed its working file")
        assertArrayEquals(bytes, original.readBytes())
        engine.close(); scheduler.runCurrent()
        assertFalse(privateFile.exists())
        assertArrayEquals(bytes, original.readBytes())
    }

    @Test fun `save publishes only independently sealed and verified exports`() = runTest(dispatcher) {
        open()
        val first = engine.save(save()).output!!
        val candidate = File(backend.writes.single().targetPath)
        assertNotEquals(first.path, candidate.path)
        candidate.writeText("later native write")
        assertEquals(first, files.verifiedExport(first.token))
        val second = engine.save(save()).output!!
        assertNotEquals(first.token, second.token)
        assertEquals(first, files.verifiedExport(first.token))
        engine.close(); scheduler.runCurrent()
        assertEquals(second, files.verifiedExport(second.token))
    }

    @Test fun `backend success without actual output is unknown and never replayed`() = runTest(dispatcher) {
        open(); backend.omitOutput = true
        assertEquals(DocumentOfficeSaveStatus.UNKNOWN, engine.save(save()).status)
        assertNull(engine.state.value.saveResult?.output)
        rejects { engine.save(save()) }
        assertEquals(1, backend.writes.size)
        val token = files.storedTokens().single { it.startsWith("export-") }
        assertThrows(Exception::class.java) { files.verifiedExport(token) }
    }

    @Test fun `wrong OOXML output cannot reach native inspection or be delivered`() = runTest(dispatcher) {
        open(); backend.wrongFormat = true
        assertEquals(DocumentOfficeSaveStatus.UNKNOWN, engine.save(save()).status)
        assertFalse(backend.calls.contains("inspect"))
        assertNull(engine.state.value.saveResult?.output)
    }

    @Test fun `readback checks current part count after editing rather than original descriptor`() = runTest(dispatcher) {
        open()
        backend.descriptor = backend.descriptor.copy(partCount = 4, pageCount = 5)
        val result = engine.save(save())
        assertEquals(DocumentOfficeSaveStatus.SUCCESS, result.status)
        assertEquals(4, result.output?.partCount)
        assertEquals(5, result.output?.pageCount)
        assertEquals(4, engine.state.value.descriptor?.partCount)
    }

    @Test fun `changed part count or pages after reopen never produces a completed record`() = runTest(dispatcher) {
        open(); backend.inspected = backend.descriptor.copy(pageCount = 4)
        assertEquals(DocumentOfficeSaveStatus.UNKNOWN, engine.save(save()).status)
        assertNull(engine.state.value.saveResult?.output)
        open(); backend.inspected = backend.descriptor.copy(partCount = 3)
        assertEquals(DocumentOfficeSaveStatus.UNKNOWN, engine.save(save()).status)
        assertNull(engine.state.value.saveResult?.output)
    }

    @Test fun `readback mutation invalidates sealed fingerprint`() = runTest(dispatcher) {
        open(); backend.mutateAfterInspection = true
        assertEquals(DocumentOfficeSaveStatus.UNKNOWN, engine.save(save()).status)
        assertNull(engine.state.value.saveResult?.output)
    }

    @Test fun `failed native close retains working file for real handle lifetime`() {
        open()
        val privateFile = File(backend.sources.single().path)
        backend.failClose = true
        engine.close(); scheduler.runCurrent()
        assertTrue(privateFile.exists())
        backend.failClose = false
        engine.close(); scheduler.runCurrent()
        assertFalse(privateFile.exists())
    }

    @Test fun `cancelled save leaves candidate quarantined without completed output`() = runTest(dispatcher) {
        open()
        val gate = CompletableDeferred<Unit>(); backend.saveGate = gate
        val saving = launch { engine.save(save()) }; scheduler.runCurrent()
        saving.cancel(); gate.complete(Unit); scheduler.runCurrent(); saving.join()
        val candidate = File(backend.writes.single().targetPath)
        assertTrue(candidate.isFile)
        assertEquals(DocumentOfficeSaveStatus.UNKNOWN, engine.state.value.saveResult?.status)
        val token = files.storedTokens().single { it.startsWith("export-") }
        assertThrows(Exception::class.java) { files.verifiedExport(token) }
    }

    @Test fun `input package failure never loads native and removes incomplete working copy`() {
        val input = source()
        File(input.path).writeText("not an Office package")
        engine.open(input); scheduler.runCurrent()
        assertEquals(DocumentOfficeEngineStatus.FAILED, engine.state.value.status)
        assertTrue(backend.sources.isEmpty())
        assertTrue(files.storedTokens().isEmpty())
    }

    @Test fun `replacement during save preparation prevents old native submission`() = runTest(dispatcher) {
        open()
        val gate = CompletableDeferred<Unit>(); backend.describeGate = gate
        val saving = async { engine.save(save()) }; scheduler.runCurrent()
        engine.open(source("second")); scheduler.runCurrent()
        gate.complete(Unit); scheduler.runCurrent()
        assertEquals(DocumentOfficeSaveStatus.FAILED, saving.await().status)
        assertTrue(backend.writes.isEmpty())
        assertEquals("second", engine.state.value.source?.identity)
        assertEquals(DocumentOfficeEngineStatus.READY, engine.state.value.status)
        assertFalse(files.storedTokens().any { it.startsWith("export-") })
    }

    @Test fun `save includes an edit already admitted behind a blocked tile`() = runTest(dispatcher) {
        open()
        val gate = CompletableDeferred<Unit>(); backend.tileGate = gate
        val painting = async { engine.renderTile(tile()) }; scheduler.runCurrent()
        val editing = async { runCatching { engine.execute(command()) } }; scheduler.runCurrent()
        val saving = async { engine.save(save()) }; scheduler.runCurrent()
        gate.complete(Unit); scheduler.runCurrent()
        painting.await()
        assertTrue("Accepted edit must complete before save", editing.await().isSuccess)
        assertEquals(DocumentOfficeSaveStatus.SUCCESS, saving.await().status)
        assertTrue(backend.calls.indexOf("command") in 0 until backend.calls.indexOf("save"))
        assertEquals(1, backend.maxActive)
    }

    @Test fun `invalid replacement package leaves old backend and working file intact`() {
        open()
        val old = File(backend.sources.single().path)
        val closes = backend.calls.count { it == "close" }
        val replacement = source("invalid").also { File(it.path).writeText("invalid package") }
        engine.open(replacement); scheduler.runCurrent()
        assertEquals(DocumentOfficeEngineStatus.FAILED, engine.state.value.status)
        assertEquals(closes, backend.calls.count { it == "close" })
        assertTrue(old.isFile)
        assertEquals(1, files.storedTokens().size)
        engine.close(); scheduler.runCurrent()
        assertFalse(old.exists())
    }

    @Test fun `invalid source metadata is rejected before changing live generation`() {
        open()
        val before = engine.state.value
        assertThrows(IllegalArgumentException::class.java) { engine.open(source().copy(kind = DocumentKind.TEXT)) }
        assertThrows(IllegalArgumentException::class.java) { engine.open(source().copy(identity = "")) }
        assertThrows(IllegalArgumentException::class.java) { engine.open(source().copy(revision = -1)) }
        assertEquals(before, engine.state.value)
    }

    @Test fun `save waits for accepted edits in order and rejects later edits`() = runTest(dispatcher) {
        open()
        val gate = CompletableDeferred<Unit>(); backend.commandGate = gate
        val first = async { engine.execute(command().copy(arguments = mapOf("Bold" to DocumentOfficeArgument.Flag(true)))) }
        scheduler.runCurrent()
        val second = async { engine.execute(command().copy(arguments = mapOf("Bold" to DocumentOfficeArgument.Flag(false)))) }
        scheduler.runCurrent()
        val saving = async { engine.save(save()) }; scheduler.runCurrent()
        rejects { engine.execute(command()) }
        assertEquals(1, backend.executedCommands.size)
        assertTrue(backend.writes.isEmpty())
        gate.complete(Unit); scheduler.runCurrent()
        first.await(); second.await()
        assertEquals(DocumentOfficeSaveStatus.SUCCESS, saving.await().status)
        assertEquals(listOf(true, false), backend.executedCommands.map {
            (it.arguments.getValue("Bold") as DocumentOfficeArgument.Flag).value
        })
        assertEquals(2, backend.commandsAtSave.single())
        assertEquals(1, backend.maxActive)
    }

    @Test fun `cancelled middle edit cannot let successor overtake earlier running edit`() = runTest(dispatcher) {
        open()
        val gate = CompletableDeferred<Unit>(); backend.commandGate = gate
        val first = async { engine.execute(command()) }; scheduler.runCurrent()
        val middle = launch { engine.execute(command()) }; scheduler.runCurrent()
        val last = async { engine.execute(command()) }; scheduler.runCurrent()
        middle.cancel(); scheduler.runCurrent()
        assertEquals(1, backend.executedCommands.size)
        gate.complete(Unit); scheduler.runCurrent()
        first.await(); middle.join(); last.await()
        assertEquals(2, backend.executedCommands.size)
        assertEquals(1, backend.maxActive)
    }

    @Test fun `cancelled queued edit aborts waiting save without discarding known edits`() = runTest(dispatcher) {
        open()
        val gate = CompletableDeferred<Unit>(); backend.commandGate = gate
        val first = async { engine.execute(command()) }; scheduler.runCurrent()
        val middle = launch { engine.execute(command()) }; scheduler.runCurrent()
        val last = async { engine.execute(command()) }; scheduler.runCurrent()
        val saving = async { engine.save(save()) }; scheduler.runCurrent()
        middle.cancel(); scheduler.runCurrent()
        assertTrue(backend.writes.isEmpty())
        gate.complete(Unit); scheduler.runCurrent()
        first.await(); last.await(); middle.join()
        assertEquals(DocumentOfficeSaveStatus.FAILED, saving.await().status)
        assertEquals(DocumentOfficeEngineStatus.READY, engine.state.value.status)
        assertTrue(backend.writes.isEmpty())
        assertEquals(2, backend.executedCommands.size)
        assertEquals(DocumentOfficeSaveStatus.SUCCESS, engine.save(save()).status)
        assertEquals(2, backend.commandsAtSave.single())
    }

    @Test fun `cancel after native edit started still allows save of its known result`() = runTest(dispatcher) {
        open()
        val gate = CompletableDeferred<Unit>(); backend.commandGate = gate
        val editing = launch { engine.execute(command()) }; scheduler.runCurrent()
        val saving = async { engine.save(save()) }; scheduler.runCurrent()
        editing.cancel(); scheduler.runCurrent()
        assertTrue(backend.writes.isEmpty())
        gate.complete(Unit); scheduler.runCurrent(); editing.join()
        assertEquals(DocumentOfficeSaveStatus.SUCCESS, saving.await().status)
        assertEquals(1, backend.commandsAtSave.single())
        assertEquals(1L, engine.state.value.renderRevision)
    }

    @Test fun `unknown edit stops queued edits and save without native replay`() = runTest(dispatcher) {
        open()
        val gate = CompletableDeferred<Unit>(); backend.commandGate = gate; backend.failCommand = true
        val editing = async { runCatching { engine.execute(command()) } }; scheduler.runCurrent()
        val queued = async { runCatching { engine.execute(command()) } }; scheduler.runCurrent()
        val saving = async { engine.save(save()) }; scheduler.runCurrent()
        gate.complete(Unit); scheduler.runCurrent()
        assertTrue(editing.await().isFailure)
        assertTrue(queued.await().isFailure)
        assertEquals(DocumentOfficeSaveStatus.FAILED, saving.await().status)
        assertEquals(DocumentOfficeEngineStatus.FAILED, engine.state.value.status)
        assertTrue(engine.state.value.error!!.contains("编辑结果未知"))
        assertTrue(backend.writes.isEmpty())
        assertEquals(1, backend.executedCommands.size)
        rejects { engine.execute(command()) }
        rejects { engine.save(save()) }
    }

    @Test fun `cancelled waiting save cannot restore ready after an unknown edit`() = runTest(dispatcher) {
        open()
        val gate = CompletableDeferred<Unit>(); backend.commandGate = gate; backend.failCommand = true
        val editing = async { runCatching { engine.execute(command()) } }; scheduler.runCurrent()
        val saving = launch { engine.save(save()) }; scheduler.runCurrent()
        // native 即将抛错时取消保存；异常发布和保存取消的 continuation 都必须保留 FAILED。
        backend.afterCommandFailure = { saving.cancel() }
        gate.complete(Unit); scheduler.runCurrent()
        assertTrue(editing.await().isFailure); saving.join()
        assertEquals(DocumentOfficeEngineStatus.FAILED, engine.state.value.status)
        assertTrue(backend.writes.isEmpty())
    }

    @Test fun `edit admission budget releases cancelled slots`() = runTest(dispatcher) {
        open()
        val gate = CompletableDeferred<Unit>(); backend.commandGate = gate
        val edits = (1..DocumentOfficeEngineLimits.maxPendingEdits).map {
            launch { engine.execute(command()) }.also { scheduler.runCurrent() }
        }
        rejects { engine.execute(command()) }
        edits[1].cancel(); scheduler.runCurrent()
        val replacement = launch { engine.execute(command()) }; scheduler.runCurrent()
        assertTrue(replacement.isActive)
        rejects { engine.execute(command()) }
        gate.complete(Unit); scheduler.runCurrent()
        edits.forEach { it.join() }; replacement.join()
        assertEquals(DocumentOfficeEngineLimits.maxPendingEdits, backend.executedCommands.size)
        assertNotNull(engine.execute(command()))
        assertEquals(DocumentOfficeEngineLimits.maxPendingEdits + 1, backend.executedCommands.size)
    }

    @Test fun `replacement isolates failures of old accepted edit and waiting save`() = runTest(dispatcher) {
        open()
        val gate = CompletableDeferred<Unit>(); backend.commandGate = gate; backend.failCommand = true
        val editing = async { runCatching { engine.execute(command()) } }; scheduler.runCurrent()
        val saving = async { engine.save(save()) }; scheduler.runCurrent()
        engine.open(source("second")); scheduler.runCurrent()
        gate.complete(Unit); scheduler.runCurrent()
        assertTrue(editing.await().isFailure)
        assertEquals(DocumentOfficeSaveStatus.FAILED, saving.await().status)
        assertEquals("second", engine.state.value.source?.identity)
        assertEquals(DocumentOfficeEngineStatus.READY, engine.state.value.status)
        assertNull(engine.state.value.error)
        assertTrue(backend.writes.isEmpty())
    }

    @Test fun `failed close releases only prepared replacement and keeps old file`() {
        open()
        val oldFile = File(backend.sources.single().path)
        val oldTokens = files.storedTokens()
        backend.failClose = true
        engine.open(source("second")); scheduler.runCurrent()
        assertEquals(DocumentOfficeEngineStatus.FAILED, engine.state.value.status)
        assertTrue(oldFile.isFile)
        assertEquals(oldTokens, files.storedTokens())
        assertEquals(1, backend.sources.size)
    }

    @Test fun `cancel during replacement close waits for native and releases untransferred copy`() {
        open()
        val oldFile = File(backend.sources.single().path)
        val gate = CompletableDeferred<Unit>(); backend.closeGate = gate
        val opening = engine.open(source("second")); scheduler.runCurrent()
        assertEquals(2, files.storedTokens().size)
        opening.cancel(); scheduler.runCurrent()
        assertTrue(oldFile.isFile)
        assertEquals(2, files.storedTokens().size)
        gate.complete(Unit); scheduler.runCurrent()
        assertFalse(oldFile.exists())
        assertTrue(files.storedTokens().isEmpty())
        assertEquals(DocumentOfficeEngineStatus.FAILED, engine.state.value.status)
        assertEquals(1, backend.sources.size)
    }

    @Test fun `native load failure retains transferred copy until explicit real close`() {
        open()
        val oldFile = File(backend.sources.single().path)
        backend.failOpen = true
        engine.open(source("second")); scheduler.runCurrent()
        val newFile = File(backend.sources.last().path)
        assertFalse(oldFile.exists())
        assertTrue(newFile.isFile)
        assertEquals(1, files.storedTokens().size)
        assertEquals(DocumentOfficeEngineStatus.FAILED, engine.state.value.status)
        engine.close(); scheduler.runCurrent()
        assertFalse(newFile.exists())
        assertTrue(files.storedTokens().isEmpty())
    }

    @Test fun `save cancellation leaves accepted edits eligible to finish`() = runTest(dispatcher) {
        open()
        val gate = CompletableDeferred<Unit>(); backend.commandGate = gate
        val first = async { engine.execute(command()) }; scheduler.runCurrent()
        val next = async { engine.execute(command()) }; scheduler.runCurrent()
        val saving = launch { engine.save(save()) }; scheduler.runCurrent()
        saving.cancel(); scheduler.runCurrent()
        assertEquals(DocumentOfficeEngineStatus.READY, engine.state.value.status)
        gate.complete(Unit); scheduler.runCurrent()
        first.await(); next.await(); saving.join()
        assertEquals(2, backend.executedCommands.size)
        assertTrue(backend.writes.isEmpty())
        assertEquals(DocumentOfficeSaveStatus.SUCCESS, engine.save(save()).status)
        assertEquals(2, backend.commandsAtSave.single())
    }

    @Test fun `view publishes real canvas with matching generation revision and descriptor`() = runTest(dispatcher) {
        open()
        val view = requireNotNull(engine.refreshView(engine.state.value.generation))
        assertEquals(12000, view.geometry.widthTwips)
        assertEquals(56000, view.geometry.heightTwips)
        assertEquals(view.generation, engine.state.value.generation)
        assertEquals(view.renderRevision, engine.state.value.renderRevision)
        assertEquals(view.geometry.descriptor, engine.state.value.descriptor)
        assertSame(view, engine.state.value.view)
        backend.geometryPages.clear()
        assertEquals(3, view.geometry.pages.size)
        backend.invalidations.last().invoke()
        assertNull(engine.state.value.view)
    }

    private fun openCalc() {
        val file = File(root, "book.xlsx"); writeOfficeFixture(file, DocumentOfficeFormat.XLSX)
        backend.descriptor = DocumentOfficeDescriptor(DocumentOfficeType.CALC, 3, null, emptySet())
        engine.open(DocumentOfficeSource(file.absolutePath, DocumentKind.XLSX, "calc", 0)); scheduler.runCurrent()
    }

    @Test fun `part switch publishes selected geometry and rejects old tiles without native invalidation`() = runTest(dispatcher) {
        openCalc()
        val generation = engine.state.value.generation
        val old = tile()
        val view = requireNotNull(engine.setPart(generation, 1))
        assertEquals(1, view.geometry.currentPart)
        assertTrue(view.renderRevision > old.renderRevision)
        assertSame(view, engine.state.value.view)
        assertEquals(listOf("close", "open:calc", "setPart", "poll", "geometry"), backend.calls)
        rejects { engine.renderTile(old) }
        rejects { engine.setPart(generation, 3) }
        assertEquals(DocumentOfficeEngineStatus.READY, engine.state.value.status)
        assertSame(view, engine.state.value.view)
    }

    @Test fun `Writer part request never enters native or damages current view`() = runTest(dispatcher) {
        open(); val view = engine.refreshView(engine.state.value.generation)
        val calls = backend.calls.toList()
        rejects { engine.setPart(engine.state.value.generation, 1) }
        assertEquals(calls, backend.calls); assertSame(view, engine.state.value.view)
    }

    @Test fun `part geometry invalidation cannot be relabelled as a newer revision`() = runTest(dispatcher) {
        openCalc(); backend.duringGeometry = { backend.invalidations.last().invoke() }
        assertNull(engine.setPart(engine.state.value.generation, 1))
        assertNull(engine.state.value.view)
    }

    @Test fun `late part switch cannot publish into replacement document`() = runTest(dispatcher) {
        openCalc(); val gate = CompletableDeferred<Unit>(); backend.partGate = gate
        val switching = async { engine.setPart(engine.state.value.generation, 1) }; scheduler.runCurrent()
        engine.open(requireNotNull(engine.state.value.source).copy(identity = "second")); scheduler.runCurrent()
        gate.complete(Unit); scheduler.runCurrent()
        assertNull(switching.await())
        assertEquals("second", engine.state.value.source?.identity)
        assertEquals(DocumentOfficeEngineStatus.READY, engine.state.value.status)
        assertNull(engine.state.value.view)
    }

    @Test fun `geometry invalidated during query cannot be labelled with the new revision`() = runTest(dispatcher) {
        open()
        val generation = engine.state.value.generation
        backend.duringGeometry = { backend.invalidations.last().invoke() }
        assertNull(engine.refreshView(generation))
        assertNull(engine.state.value.view)
        backend.duringGeometry = null
        val view = requireNotNull(engine.refreshView(generation))
        assertEquals(1L, view.renderRevision)
    }

    @Test fun `late geometry cannot publish after document replacement`() = runTest(dispatcher) {
        open()
        val generation = engine.state.value.generation
        val gate = CompletableDeferred<Unit>(); backend.geometryGate = gate
        val pending = async { engine.refreshView(generation) }; scheduler.runCurrent()
        engine.open(source("second")); scheduler.runCurrent()
        assertNull(engine.state.value.view)
        gate.complete(Unit); scheduler.runCurrent()
        assertNull(pending.await())
        assertEquals("second", engine.state.value.source?.identity)
        assertNull(engine.state.value.view)
        val calls = backend.calls.toList()
        rejects { engine.refreshView(generation) }
        assertEquals(calls, backend.calls)
    }

    @Test fun `geometry waits for active tile and cancelled queue never touches backend`() = runTest(dispatcher) {
        open()
        val gate = CompletableDeferred<Unit>(); backend.tileGate = gate
        val tile = async { engine.renderTile(tile()) }; scheduler.runCurrent()
        val generation = engine.state.value.generation
        val cancelled = launch { engine.refreshView(generation) }; scheduler.runCurrent()
        cancelled.cancel(); scheduler.runCurrent()
        val next = async { engine.refreshView(generation) }; scheduler.runCurrent()
        assertFalse(backend.calls.contains("geometry"))
        gate.complete(Unit); scheduler.runCurrent()
        tile.await(); assertNotNull(next.await())
        assertEquals(1, backend.calls.count { it == "geometry" })
        assertEquals(1, backend.maxActive)
    }

    @Test fun `geometry query failure clears the previous view and stops rendering`() = runTest(dispatcher) {
        open(); engine.refreshView(engine.state.value.generation)
        backend.failGeometry = true
        rejects { engine.refreshView(engine.state.value.generation) }
        assertNull(engine.state.value.view)
        assertEquals(DocumentOfficeEngineStatus.FAILED, engine.state.value.status)
        rejects { engine.renderTile(tile()) }
        engine.close().join()
        assertEquals(DocumentOfficeEngineStatus.CLOSED, engine.state.value.status)
    }

    @Test fun `save holds geometry queries until its full transaction has returned`() = runTest(dispatcher) {
        open()
        val generation = engine.state.value.generation
        val gate = CompletableDeferred<Unit>(); backend.saveGate = gate
        val saving = async { engine.save(save()) }; scheduler.runCurrent()
        val view = async { engine.refreshView(generation) }; scheduler.runCurrent()
        assertFalse(backend.calls.contains("geometry"))
        gate.complete(Unit); scheduler.runCurrent()
        assertEquals(DocumentOfficeSaveStatus.SUCCESS, saving.await().status)
        assertNotNull(view.await())
        assertTrue(backend.calls.indexOf("geometry") > backend.calls.indexOf("inspect"))
    }

    private class FakeBackend : DocumentOfficeEngineBackend {
        var interaction = DocumentOfficeInteraction()
        val selections = mutableListOf<Triple<DocumentOfficeSelectionEdge, Int, Int>>()
        override suspend fun interaction() = interaction
        override suspend fun selectText(edge: DocumentOfficeSelectionEdge, x: Int, y: Int) {
            selections += Triple(edge, x, y)
            interaction = interaction.copy(revision = interaction.revision + 1, cursor = DocumentOfficeInteractionRectangle(x, y, 0, 240))
        }
        val calls = mutableListOf<String>()
        val threads = mutableListOf<Thread>()
        var openGate: CompletableDeferred<Unit>? = null
        var closeGate: CompletableDeferred<Unit>? = null
        var failOpen = false
        var tileGate: CompletableDeferred<Unit>? = null
        var pollGate: CompletableDeferred<Unit>? = null
        var failPoll = false
        var pollDelivers = 0
        var saveGate: CompletableDeferred<Unit>? = null
        var describeGate: CompletableDeferred<Unit>? = null
        var geometryGate: CompletableDeferred<Unit>? = null
        var partGate: CompletableDeferred<Unit>? = null
        var currentPart = 0
        var duringGeometry: (() -> Unit)? = null
        var failGeometry = false
        val geometryPages = (0..2).map { DocumentOfficePageRectangle(0, it * 19000, 12000, 18000) }.toMutableList()
        var commandGate: CompletableDeferred<Unit>? = null
        var failCommand = false
        var afterCommandFailure: (() -> Unit)? = null
        val commandsAtSave = mutableListOf<Int>()
        var failSave = false
        var failClose = false
        var wrongTile = false
        var invalidateOnLoad = false
        var commandChanged = true
        var commandViewChanged: Boolean? = null
        var invalidationExecutor: ExecutorService? = null
        val invalidations = mutableListOf<() -> Unit>()
        val executedCommands = mutableListOf<DocumentOfficeCommand>()
        val committedText = mutableListOf<String>()
        val sources = mutableListOf<DocumentOfficeSource>()
        val writes = mutableListOf<DocumentOfficeWriteRequest>()
        var descriptor = DocumentOfficeDescriptor(DocumentOfficeType.WRITER, 2, 3, setOf(".uno:Bold"))
        var inspected: DocumentOfficeDescriptor? = null
        var omitOutput = false
        var wrongFormat = false
        var mutateAfterInspection = false
        var saveResult = DocumentOfficeSaveResult(DocumentOfficeSaveStatus.SUCCESS)
        var active = 0
        var maxActive = 0
        private suspend fun <T> call(name: String, block: suspend () -> T): T {
            calls += name; threads += Thread.currentThread()
            active++; maxActive = maxOf(maxActive, active)
            return try { block() } finally { active-- }
        }
        override suspend fun open(source: DocumentOfficeSource, onTilesInvalidated: () -> Unit) = call("open:${source.identity}") {
            sources += source
            invalidations += onTilesInvalidated
            if (invalidateOnLoad) onTilesInvalidated()
            invalidationExecutor?.submit { onTilesInvalidated() }?.get(5, TimeUnit.SECONDS)
            openGate?.await()
            if (failOpen) error("load failed after acquiring handle")
            descriptor
        }
        override suspend fun renderTile(request: DocumentOfficeTileRequest) = call("tile") {
            tileGate?.await()
            DocumentOfficeTile(if (wrongTile) request.copy(leftTwips = 1) else request,
                ByteArray(request.pixelWidth * request.pixelHeight * 4), DocumentOfficePixelFormat.RGBA8888)
        }
        override suspend fun pollInvalidations() = call("poll") {
            pollGate?.await()
            if (failPoll) throw java.io.IOException("invalidation counter went backwards")
            repeat(pollDelivers) { invalidations.last().invoke() }
        }
        override suspend fun execute(command: DocumentOfficeCommand) = call("command") {
            executedCommands += command
            commandGate?.await()
            if (failCommand) {
                afterCommandFailure?.invoke()
                throw java.io.IOException("edit response lost")
            }
            DocumentOfficeCommandResult(commandChanged, viewChanged = commandViewChanged ?: commandChanged)
        }
        override suspend fun commitText(text: String) = call("text") {
            committedText += text
            commandGate?.await()
            if (failCommand) throw java.io.IOException("text completion lost")
            DocumentOfficeCommandResult(true)
        }
        override suspend fun describe() = call("describe") { describeGate?.await(); descriptor }
        override suspend fun geometry() = call("geometry") {
            geometryGate?.await()
            if (failGeometry) error("geometry unavailable")
            duringGeometry?.invoke()
            DocumentOfficeGeometry(descriptor, currentPart, 12000, 56000, geometryPages)
        }
        override suspend fun setPart(part: Int) = call("setPart") {
            partGate?.await()
            require(part in 0 until descriptor.partCount)
            currentPart = part
            DocumentOfficeGeometry(descriptor, part, 12000, 56000, geometryPages)
        }
        override suspend fun save(request: DocumentOfficeWriteRequest) = call("save") {
            writes += request
            commandsAtSave += executedCommands.size
            saveGate?.await()
            if (!omitOutput) writeOfficeFixture(File(request.targetPath), if (wrongFormat) DocumentOfficeFormat.XLSX else request.format)
            if (failSave) throw java.io.IOException("lost response")
            saveResult
        }
        override suspend fun inspectSavedDocument(path: String, format: DocumentOfficeFormat) = call("inspect") {
            validateDocumentOfficePackage(File(path), format)
            if (mutateAfterInspection) File(path).appendText("changed")
            inspected ?: descriptor
        }
        override suspend fun close() = call("close") { closeGate?.await(); if (failClose) error("destroy failed") }
    }
}
