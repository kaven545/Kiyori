package com.ai.assistance.operit.ui.features.documents

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.TimeoutCancellationException
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class DocumentOfficeNativeBackendTest {
    @Test fun `selection snapshots reject rollback mutation and another view but reset on reopen`() = runTest {
        val port = Port(); val backend = DocumentOfficeNativeBackend(port)
        backend.open(source()) {}
        assertEquals(0L, backend.interaction().revision)
        port.interactionValues[0] = "2".toByteArray()
        assertEquals(2L, backend.interaction().revision)
        port.interactionValues[0] = "1".toByteArray()
        rejected { runBlocking { backend.interaction() } }
        port.interactionValues[0] = "2".toByteArray(); port.interactionValues[2] = "1,2,0,40".toByteArray()
        rejected { runBlocking { backend.interaction() } }
        port.interactionValues[0] = "3".toByteArray(); port.interactionValues[1] = "2".toByteArray()
        rejected { runBlocking { backend.interaction() } }
        backend.close(); backend.open(source()) {}
        port.interactionValues[0] = "0".toByteArray()
        assertEquals(0L, backend.interaction().revision)
    }

    @Test fun `selection validates document coordinates and native invalidation before submitting`() = runTest {
        val port = Port(); val backend = DocumentOfficeNativeBackend(port)
        assertTrue(backend.open(source()) {}.canSelectText)
        backend.selectText(DocumentOfficeSelectionEdge.RESET, 100, 200)
        assertEquals(listOf(Triple(2, 100, 200)), port.selections)
        rejected { runBlocking { backend.selectText(DocumentOfficeSelectionEdge.END, -1, 200) } }
        port.revision++
        rejected { runBlocking { backend.selectText(DocumentOfficeSelectionEdge.END, 100, 200) } }
        assertEquals(1, port.selections.size)
    }

    @Test fun `text uses explicit UTF8 commit and waits for its Paste completion`() = runTest {
        val port = Port()
        val backend = DocumentOfficeNativeBackend(port)
        val descriptor = backend.open(source()) {}
        assertTrue(descriptor.canCommitText)
        assertFalse(descriptor.commands.contains(".uno:InsertText"))
        assertFalse(descriptor.commands.contains(".uno:Paste"))
        assertTrue(backend.commitText("中文😀\n确认输入").changed)
        assertEquals(listOf("中文😀\n确认输入"), port.committedText)
        assertTrue(port.submittedCommands.single().startsWith(".uno:Paste?KiyoriInvocation:string="))
        backend.close()
    }

    @Test fun `text without completion times out once and invalid text never crosses JNI`() = runTest {
        val port = Port()
        val backend = DocumentOfficeNativeBackend(port)
        backend.open(source()) {}
        try { backend.commitText("\uD800"); fail("Expected invalid Unicode") } catch (_: IllegalArgumentException) { }
        assertTrue(port.committedText.isEmpty())
        port.acknowledge = false
        try { backend.commitText("文字"); fail("Expected unknown result") } catch (_: TimeoutCancellationException) { }
        assertEquals(listOf("文字"), port.committedText)
        assertEquals(1, port.submittedCommands.size)
        backend.close()
    }
    // 真实 Writer 的 getParts 返回物理页框数，因此两页文档的 parts 必须是 2 而不是 1。
    private fun writer() = longArrayOf(0, 2, 0, 12000, 37000, 2, 0, 0, 12000, 18000, 0, 19000, 12000, 18000)
    private fun source() = DocumentOfficeSource("/private/中文😀.docx", DocumentKind.DOCX, "source", 0)
    private fun tile() = DocumentOfficeTileRequest(4, 3, 0, 5, 7, 100, 200, 4, 8)
    private fun rejected(block: () -> Unit) {
        try { block(); fail("Expected rejection") } catch (_: IllegalArgumentException) {
        } catch (_: IllegalStateException) { }
    }

    @Test fun `geometry preserves real Writer pages and Calc unknown page count`() {
        val writer = decodeDocumentOfficeGeometry(writer())
        assertEquals(DocumentOfficeType.WRITER, writer.descriptor.type)
        assertEquals(2, writer.descriptor.pageCount)
        assertEquals(2, writer.descriptor.partCount)
        assertEquals(19000, writer.pages[1].top)
        // 页框贴住画布下边界仍是合法布局，不能被包含校验误判。
        assertEquals(37000, writer.pages[1].top + writer.pages[1].height)
        assertTrue(writer.descriptor.commands.isEmpty())
        val calc = decodeDocumentOfficeGeometry(longArrayOf(1, 3, 2, 50000, 60000, -1))
        assertNull(calc.descriptor.pageCount)
        assertEquals(2, calc.currentPart)
        assertEquals(3, decodeDocumentOfficeGeometry(longArrayOf(2, 3, 0, 50000, 60000, 3)).descriptor.pageCount)
    }

    @Test fun `malformed type part dimensions page count and rectangles are rejected without integer truncation`() {
        val invalid = mutableListOf(LongArray(5), LongArray(7), LongArray(6 + 8193 * 4))
        // 8/11 两项分别验证页框宽、高溢出画布被拒绝：x+width 恰好等于 Int.MAX_VALUE 不再算合法。
        for ((index, value) in listOf(0 to 99L, 1 to 0L, 1 to 3L, 2 to 2L, 3 to 0L, 4 to Long.MAX_VALUE,
            5 to -1L, 5 to 3L, 6 to -1L, 8 to 0L, 8 to Int.MAX_VALUE.toLong(), 9 to Long.MAX_VALUE,
            11 to 20000L)) {
            invalid += writer().also { it[index] = value }
        }
        invalid += longArrayOf(1, 3, 0, 100, 100, 3)
        invalid += longArrayOf(2, 3, 0, 100, 100, 2)
        invalid.forEach { rejected { decodeDocumentOfficeGeometry(it) } }
    }

    @Test fun `UTF8 paths roundtrip non BMP and never replace malformed surrogates or accept traversal`() {
        val path = "/private/中文😀 #%.docx"
        assertEquals(path, documentOfficeUtf8Path(path).toString(Charsets.UTF_8))
        for (invalid in listOf("relative", "/private/\uD800.docx", "/private/\uDC00.docx", "/a/../b", "/a/./b",
            "/a//b", "/a/", "/a\u0000b", "/" + "中".repeat(2000))) rejected { documentOfficeUtf8Path(invalid) }
    }

    @Test fun `open publishes load invalidation and transfers exact source type and UTF8`() = runBlocking {
        val port = Port(); val backend = DocumentOfficeNativeBackend(port); var invalidations = 0
        val descriptor = backend.open(source()) { invalidations++ }
        assertEquals(DocumentOfficeType.WRITER, descriptor.type)
        assertEquals(source().path, port.lastPath)
        assertEquals(0, port.lastType)
        assertEquals(1, invalidations)
        rejected { runBlocking { backend.open(source()) {} } }
        backend.close()
    }

    @Test fun `failed native open retains closure responsibility and does not become ready`() = runBlocking {
        val port = Port(); val backend = DocumentOfficeNativeBackend(port)
        port.failOpen = true
        rejected { runBlocking { backend.open(source()) {} } }
        rejected { runBlocking { backend.describe() } }
        rejected { runBlocking { backend.open(source()) {} } }
        backend.close()
        assertEquals(1, port.closes)
        port.failOpen = false
        backend.open(source()) {}
        backend.close()
        assertEquals(2, port.closes)
    }

    @Test fun `malformed open result is not accepted and must be closed`() = runBlocking {
        val port = Port(); val backend = DocumentOfficeNativeBackend(port)
        port.geometry = longArrayOf(2, 3, 0, 12000, 37000, 3)
        rejected { runBlocking { backend.open(source()) {} } }
        backend.close()
        assertEquals(1, port.closes)
    }

    @Test fun `idle invalidations are delivered once per observed revision and never after close`() = runBlocking {
        val port = Port(); val backend = DocumentOfficeNativeBackend(port); var invalidations = 0
        backend.open(source()) { invalidations++ }
        port.revision += 4
        backend.pollInvalidations(); backend.pollInvalidations()
        assertEquals(2, invalidations)
        backend.close()
        port.revision++
        rejected { runBlocking { backend.pollInvalidations() } }
        assertEquals(2, invalidations)
    }

    @Test fun `RGBA BGRA and exact tile coordinates are retained`() = runBlocking {
        val port = Port(); val backend = DocumentOfficeNativeBackend(port)
        backend.open(source()) {}
        assertEquals(DocumentOfficePixelFormat.RGBA8888, backend.renderTile(tile()).pixelFormat)
        port.mode = 1
        val tile = backend.renderTile(tile())
        assertEquals(DocumentOfficePixelFormat.BGRA8888, tile.pixelFormat)
        assertEquals(128, tile.pixels.size)
        assertEquals(listOf(0, 5, 7, 100, 200, 4, 8), port.lastPaint)
        backend.close()
    }

    @Test fun `tile invalidation is published before returning bytes to engine`() = runBlocking {
        val port = Port(); val backend = DocumentOfficeNativeBackend(port); var invalidations = 0
        backend.open(source()) { invalidations++ }
        port.duringPaint = { port.revision++ }
        backend.renderTile(tile())
        assertEquals(2, invalidations)
        backend.close()
    }

    @Test fun `unknown pixel modes malformed buffers and impossible tile revisions fail`() = runBlocking {
        val port = Port(); val backend = DocumentOfficeNativeBackend(port)
        backend.open(source()) {}
        port.mode = 2
        rejected { runBlocking { backend.renderTile(tile()) } }
        port.mode = 0; port.bytesDelta = -1
        rejected { runBlocking { backend.renderTile(tile()) } }
        port.bytesDelta = 0; port.tileRevision = 100
        rejected { runBlocking { backend.renderTile(tile()) } }
        port.tileRevision = -1
        rejected { runBlocking { backend.renderTile(tile()) } }
        backend.close()
    }

    @Test fun `negative or backward native revisions are rejected`() = runBlocking {
        val port = Port(); port.revision = -1
        rejected { DocumentOfficeNativeBackend(port) }
        port.revision = 1
        val backend = DocumentOfficeNativeBackend(port)
        backend.open(source()) {}
        port.revision = 0
        rejected { runBlocking { backend.pollInvalidations() } }
        port.revision = 5
        backend.close()
    }

    @Test fun `save preserves native failure and readback validates format without inventing output`() = runBlocking {
        val port = Port(); val backend = DocumentOfficeNativeBackend(port)
        backend.open(source()) {}
        val request = DocumentOfficeWriteRequest(4, "/private/out.docx", DocumentOfficeFormat.DOCX)
        assertNull(backend.save(request).output)
        assertEquals("docx", port.lastFormat)
        assertEquals("/private/out.docx", port.lastPath)
        port.saveResult = false
        assertEquals(DocumentOfficeSaveStatus.FAILED, backend.save(request).status)
        assertEquals(2, backend.inspectSavedDocument("/sealed.docx", DocumentOfficeFormat.DOCX).pageCount)
        rejected { runBlocking { backend.save(request.copy(format = DocumentOfficeFormat.XLSX)) } }
        port.geometry = longArrayOf(2, 3, 0, 12000, 37000, 3)
        rejected { runBlocking { backend.inspectSavedDocument("/sealed.docx", DocumentOfficeFormat.DOCX) } }
        backend.close()
    }

    @Test fun `failed close keeps native resources acquired and disables further use until close succeeds`() = runBlocking {
        val port = Port(); val backend = DocumentOfficeNativeBackend(port)
        backend.open(source()) {}
        port.failClose = true
        rejected { runBlocking { backend.close() } }
        rejected { runBlocking { backend.describe() } }
        rejected { runBlocking { backend.open(source()) {} } }
        port.failClose = false
        backend.close(); backend.close()
        assertEquals(2, port.closes)
    }

    @Test fun `unsupported commands and other threads cannot touch native document`() = runBlocking {
        val port = Port(); val backend = DocumentOfficeNativeBackend(port)
        backend.open(source()) {}
        rejected { runBlocking { backend.execute(DocumentOfficeCommand(4, ".uno:Save")) } }
        val executor = Executors.newSingleThreadExecutor()
        try {
            assertTrue(executor.submit<Boolean> {
                try { runBlocking { backend.describe() }; false } catch (_: IllegalStateException) { true }
            }.get(5, TimeUnit.SECONDS))
        } finally { executor.shutdownNow() }
        assertEquals(0, port.descriptions)
        backend.close()
    }

    @Test fun `geometry queries expose current canvas and deliver invalidation from the query`() = runBlocking {
        val port = Port(); val backend = DocumentOfficeNativeBackend(port); var invalidations = 0
        backend.open(source()) { invalidations++ }
        port.geometry = writer().also { it[3] = 15000 }
        port.duringDescribe = { port.revision++ }
        val view = backend.geometry()
        assertEquals(15000, view.widthTwips)
        assertEquals(37000, view.heightTwips)
        assertEquals(2, view.pages.size)
        assertEquals(2, invalidations)
        backend.close()
        rejected { runBlocking { backend.geometry() } }
    }

    @Test fun `Writer rejects page switch while Calc preserves the selected part`() = runBlocking {
        val writerPort = Port(); val writerBackend = DocumentOfficeNativeBackend(writerPort)
        writerBackend.open(source()) {}
        rejected { runBlocking { writerBackend.setPart(1) } }
        writerBackend.close()
        val calcPort = Port().also { it.geometry = longArrayOf(1, 3, 1, 50000, 60000, -1) }
        val calcBackend = DocumentOfficeNativeBackend(calcPort)
        calcBackend.open(source().copy(path = "/private/book.xlsx", kind = DocumentKind.XLSX)) {}
        calcPort.selectedPart = 2
        val geometry = calcBackend.setPart(2)
        assertEquals(2, geometry.currentPart)
        assertEquals(2, calcPort.lastPart)
        calcBackend.close()
    }

    @Test fun `part names preserve unicode and reject invalid UTF8 or a mismatched count`() = runBlocking {
        val port = Port().also { it.geometry = longArrayOf(1, 3, 0, 50000, 60000, -1) }
        val backend = DocumentOfficeNativeBackend(port)
        backend.open(source().copy(path = "/private/book.xlsx", kind = DocumentKind.XLSX)) {}
        assertEquals(listOf("工作表😀0", "工作表😀1", "工作表😀2"), backend.geometry().partNames)
        port.names = arrayOf(byteArrayOf())
        rejected { runBlocking { backend.geometry() } }
        port.names = arrayOf(byteArrayOf(0xc0.toByte(), 0x80.toByte()), byteArrayOf(), byteArrayOf())
        assertThrows(java.nio.charset.MalformedInputException::class.java) { runBlocking { backend.geometry() } }
        backend.close()
    }

    @Test fun `native commands correlate full invocation and ignore delayed same-name result`() = runTest {
        val port = Port(); val backend = DocumentOfficeNativeBackend(port)
        val descriptor = backend.open(source()) {}
        assertFalse(descriptor.commands.contains(".uno:InsertText"))
        assertTrue(descriptor.canCommitText)
        assertFalse(descriptor.commands.contains(".uno:Save"))
        assertTrue(backend.execute(DocumentOfficeCommand(1, ".uno:Bold")).changed)
        val earlier = port.submittedCommands.single()
        port.commandResults = arrayOf(JSONObject().put("commandName", earlier).put("success", false).toString().toByteArray())
        assertTrue(backend.execute(DocumentOfficeCommand(1, ".uno:Bold")).changed)
        assertNotEquals(earlier, port.submittedCommands.last())
        assertEquals(2, port.submittedCommands.size)
        backend.close()
    }

    @Test fun `missing command result times out as unknown without resubmission`() = runTest {
        val port = Port().also { it.acknowledge = false }; val backend = DocumentOfficeNativeBackend(port)
        backend.open(source()) {}
        var timeout = false
        try { backend.execute(DocumentOfficeCommand(1, ".uno:Bold")) }
        catch (_: TimeoutCancellationException) { timeout = true }
        assertTrue(timeout)
        assertEquals(1, port.submittedCommands.size)
        backend.close()
    }

    @Test fun `duplicate current completion cannot quietly acknowledge an inconsistent stream`() = runTest {
        val port = Port().also { it.acknowledgeTwice = true }; val backend = DocumentOfficeNativeBackend(port)
        backend.open(source()) {}
        var rejected = false
        try { backend.execute(DocumentOfficeCommand(1, ".uno:Bold")) }
        catch (_: IllegalStateException) { rejected = true }
        assertTrue(rejected)
        assertEquals(1, port.submittedCommands.size)
        backend.close()
    }

    @Test fun `Calc geometry publishes used range with current part and never dispatches a command`() = runTest {
        val port = Port().also { it.geometry = longArrayOf(1, 3, 0, 50000, 60000, -1) }
        val backend = DocumentOfficeNativeBackend(port)
        backend.open(DocumentOfficeSource("/private/sheet.xlsx", DocumentKind.XLSX, "sheet", 0)) {}
        val first = requireNotNull(backend.geometry().sheet)
        assertEquals(0, first.part); assertEquals(DocumentCellAddress(2, 4), first.lastUsed)
        assertEquals(3600.0, first.usedWidth, 0.0)
        backend.setPart(2)
        assertEquals(2, requireNotNull(backend.geometry().sheet).part)
        assertTrue(port.submittedCommands.isEmpty())
        backend.close()
    }

    private inner class Port : DocumentOfficeNativePort {
        var interactionValues = arrayOf("0", "1", "", "", "", "", "true").map { it.toByteArray() }.toTypedArray()
        val selections = mutableListOf<Triple<Int, Int, Int>>()
        override fun sheetGeometryNative(): Array<ByteArray> = arrayOf(selectedPart.toString(), "2", "4",
            """{"commandName":".uno:SheetGeometryData","columns":{"sizes":"1200:16383 ","hidden":"0:16383 ","filtered":"0:16383 "},"rows":{"sizes":"300:1048575 ","hidden":"0:1048575 ","filtered":"0:1048575 "}}""").map { it.toByteArray() }.toTypedArray()
        override fun interactionNative() = interactionValues
        override fun selectTextNative(type: Int, x: Int, y: Int) { selections += Triple(type, x, y) }
        var revision = 0L
        var geometry = writer()
        var lastPath = ""
        var lastType = -1
        var lastFormat = ""
        var lastPaint = emptyList<Int>()
        var descriptions = 0
        var closes = 0
        var failOpen = false
        var failClose = false
        var saveResult = true
        var mode = 0L
        var bytesDelta = 0
        var tileRevision: Long? = null
        var duringPaint: (() -> Unit)? = null
        var duringDescribe: (() -> Unit)? = null
        var selectedPart = 0
        var names: Array<ByteArray>? = null
        val submittedCommands = mutableListOf<String>()
        val committedText = mutableListOf<String>()
        var commandResults: Array<ByteArray> = emptyArray()
        var acknowledge = true
        var acknowledgeTwice = false
        var lastPart = -1
        override fun revisionNative() = revision
        override fun openNative(path: ByteArray, type: Int): LongArray {
            lastPath = path.toString(Charsets.UTF_8); lastType = type; revision++
            if (failOpen) error("native load failed after obtaining handle")
            return geometry.copyOf()
        }
        override fun describeNative(): LongArray { descriptions++; duringDescribe?.invoke(); return geometry.copyOf().also { if (it.size > 2) it[2] = selectedPart.toLong() } }
        override fun setPartNative(part: Int): LongArray { lastPart = part; selectedPart = part; return describeNative() }
        override fun partNamesNative(): Array<ByteArray> = names ?: Array(geometry[1].toInt()) { "工作表😀$it".toByteArray(Charsets.UTF_8) }
        override fun postCommandNative(command: ByteArray, arguments: ByteArray) {
            val uri = command.toString(Charsets.UTF_8)
            submittedCommands += uri
            if (acknowledge) {
                val result = JSONObject().put("commandName", uri).put("success", true).toString().toByteArray(Charsets.UTF_8)
                commandResults += result
                if (acknowledgeTwice) commandResults += result
            }
        }
        override fun commitTextNative(command: ByteArray, text: ByteArray) {
            committedText += text.toString(Charsets.UTF_8)
            postCommandNative(command, "{}".toByteArray())
        }
        override fun takeCommandResultsNative(): Array<ByteArray> = commandResults.also { commandResults = emptyArray() }
        override fun inspectNative(path: ByteArray, type: Int): LongArray {
            lastPath = path.toString(Charsets.UTF_8); lastType = type; return geometry.copyOf()
        }
        override fun saveNative(path: ByteArray, format: ByteArray): Boolean {
            lastPath = path.toString(Charsets.UTF_8); lastFormat = format.toString(Charsets.US_ASCII); return saveResult
        }
        override fun paintNative(part: Int, left: Int, top: Int, width: Int, height: Int, pixelWidth: Int, pixelHeight: Int,
            metadata: LongArray): ByteArray {
            lastPaint = listOf(part, left, top, width, height, pixelWidth, pixelHeight)
            metadata[0] = mode; metadata[1] = tileRevision ?: revision
            duringPaint?.invoke()
            return ByteArray(pixelWidth * pixelHeight * 4 + bytesDelta)
        }
        override fun closeNative() { closes++; if (failClose) error("native destroy failed") }
    }
}
