package com.ai.assistance.operit.ui.features.documents

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.asCoroutineDispatcher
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
import java.util.concurrent.Executors

@OptIn(ExperimentalCoroutinesApi::class)
class DocumentOfficeEngineTest {
    private val scheduler = TestCoroutineScheduler()
    private val dispatcher = StandardTestDispatcher(scheduler)
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val backend = FakeBackend()
    private val engine = DocumentOfficeEngine(backend, scope, dispatcher)

    @After fun cleanup() { scope.cancel(); scheduler.runCurrent() }

    private fun source(name: String = "first") = DocumentOfficeSource("/private/$name.docx", DocumentKind.DOCX, name, 0)
    private fun open() { engine.open(source()); scheduler.runCurrent() }
    private fun tile() = DocumentOfficeTileRequest(engine.state.value.generation, 0, 0, 0, 2, 2, 100)
    private fun command(name: String = ".uno:Bold") = DocumentOfficeCommand(engine.state.value.generation, name)
    private fun save() = DocumentOfficeSaveRequest(engine.state.value.generation, "/private/output.docx", "docx")

    private suspend fun rejects(block: suspend () -> Unit) {
        try { block(); fail("Expected rejected request") } catch (_: IllegalArgumentException) {
        } catch (_: IllegalStateException) { }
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
        rejects { engine.renderTile(tile().copy(width = 2049)) }
        rejects { engine.renderTile(tile().copy(height = Int.MAX_VALUE)) }
        rejects { engine.renderTile(tile().copy(left = -1)) }
        rejects { engine.renderTile(tile().copy(zoomPercent = 401)) }
        assertFalse(backend.calls.contains("tile"))
    }

    @Test fun `tile buffer checks budget before integer multiplication and exact byte length`() = runTest(dispatcher) {
        rejects { DocumentOfficeTile(tile(), ByteArray(15)) }
        rejects { DocumentOfficeTile(tile().copy(width = 65536, height = 65536), ByteArray(0)) }
        assertEquals(16, DocumentOfficeTile(tile(), ByteArray(16)).argb8888.size)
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

    @Test fun `invalid paths and empty formats never touch backend`() = runTest(dispatcher) {
        rejects { engine.open(source().copy(path = "relative.docx")) }
        rejects { engine.open(source().copy(path = "/private/a\u0000.docx")) }
        open()
        rejects { engine.save(save().copy(targetPath = "relative.docx")) }
        rejects { engine.save(save().copy(targetPath = source().path)) }
        rejects { engine.save(save().copy(format = "")) }
        assertFalse(backend.calls.contains("save"))
        assertEquals(DocumentOfficeEngineStatus.READY, engine.state.value.status)
    }

    @Test fun `all backend calls run on the explicit office thread`() = runBlocking {
        Executors.newSingleThreadExecutor { task -> Thread(task, "TestOfficeThread") }.asCoroutineDispatcher().use { office ->
            val host = DocumentOfficeEngine(backend, this, office)
            host.open(source()).join()
            val generation = host.state.value.generation
            host.renderTile(tile().copy(generation = generation))
            host.execute(DocumentOfficeCommand(generation, ".uno:Bold"))
            host.save(DocumentOfficeSaveRequest(generation, "/private/output.docx", "docx"))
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

    private class FakeBackend : DocumentOfficeEngineBackend {
        val calls = mutableListOf<String>()
        val threads = mutableListOf<Thread>()
        var openGate: CompletableDeferred<Unit>? = null
        var tileGate: CompletableDeferred<Unit>? = null
        var saveGate: CompletableDeferred<Unit>? = null
        var failSave = false
        var failClose = false
        var wrongTile = false
        var saveResult = DocumentOfficeSaveResult(DocumentOfficeSaveStatus.SUCCESS)
        var active = 0
        var maxActive = 0
        private suspend fun <T> call(name: String, block: suspend () -> T): T {
            calls += name; threads += Thread.currentThread()
            active++; maxActive = maxOf(maxActive, active)
            return try { block() } finally { active-- }
        }
        override suspend fun open(source: DocumentOfficeSource) = call("open:${source.identity}") {
            openGate?.await()
            DocumentOfficeDescriptor(2, 3, setOf(".uno:Bold"))
        }
        override suspend fun renderTile(request: DocumentOfficeTileRequest) = call("tile") {
            tileGate?.await()
            DocumentOfficeTile(if (wrongTile) request.copy(left = 1) else request, ByteArray(request.width * request.height * 4))
        }
        override suspend fun execute(command: DocumentOfficeCommand) = call("command") { DocumentOfficeCommandResult(true) }
        override suspend fun save(request: DocumentOfficeSaveRequest) = call("save") {
            saveGate?.await()
            if (failSave) throw java.io.IOException("lost response")
            saveResult
        }
        override suspend fun close() = call("close") { if (failClose) error("destroy failed") }
    }
}
