package com.kiyori.feature.files

import android.content.Context
import androidx.lifecycle.ViewModelStore
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.tools.DirectoryListingData
import com.ai.assistance.operit.core.tools.FileContentData
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolResult
import com.kiyori.capability.files.FileManagerCategory
import com.kiyori.feature.files.models.*
import com.kiyori.feature.files.viewmodel.FileManagerViewModel
import com.kiyori.runtime.tools.builtin.standard.StandardFileSystemTools
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.*
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.mockito.MockedConstruction
import org.mockito.Mockito
import org.mockito.kotlin.*
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class FileManagerArchivePaneTest {
    @get:Rule val temporary = TemporaryFolder()
    private val scheduler = TestCoroutineScheduler()
    private val dispatcher = StandardTestDispatcher(scheduler)
    private val store = ViewModelStore()
    private val context: Context = mock()
    private val calls = mutableListOf<AITool>()
    private lateinit var bridge: MockedConstruction<StandardFileSystemTools>
    private val root get() = temporary.root.toPath()
    private val rootPath get() = root.toString().replace('\\', '/')

    @Before fun setup() {
        Dispatchers.setMain(dispatcher)
        whenever(context.getString(R.string.file_manager_home)).thenReturn("Home")
        whenever(context.noBackupFilesDir).thenReturn(temporary.newFolder("no-backup"))
        whenever(context.cacheDir).thenReturn(temporary.newFolder("cache"))
        // 只适配测试机路径；归档读取、指纹、提取和目录投影仍执行真实实现。
        bridge = Mockito.mockConstruction(StandardFileSystemTools::class.java) { mock, _ ->
            whenever(mock.resolveManagedContentPath(any(), any())).thenAnswer {
                val path = it.getArgument<String>(0)
                // Linux 视图在宿主盘符前加了 /。只转换本夹具根目录，保留真实归档逻辑。
                if (java.io.File.separatorChar == '\\' && path.startsWith("/$rootPath/")) path.drop(1) else path
            }
        }
    }
    @After fun cleanup() { store.clear(); scheduler.runCurrent(); bridge.close(); Dispatchers.resetMain() }

    private fun zip(name: String = "sample.zip", vararg entries: Pair<String, String>): Path = root.resolve(name).also { path ->
        ZipOutputStream(Files.newOutputStream(path)).use { zip -> entries.forEach { (name, text) ->
            zip.putNextEntry(ZipEntry(name)); zip.write(text.toByteArray()); zip.closeEntry()
        } }
    }
    private fun model(): FileManagerViewModel = FileManagerViewModel(context, rootPath, dispatcher,
        categoryScanner = { _, _ -> FileManagerCategoryIndex(rootPath, listOf(FileItem("sample.zip", false))) },
        executeDirectoryTool = { tool ->
            calls += tool
            when (tool.name) {
                "list_files" -> ToolResult(tool.name, true, DirectoryListingData(rootPath, listOf(
                    DirectoryListingData.FileEntry("sample.zip", false, 20, "rw", ""),
                    DirectoryListingData.FileEntry("other.zip", false, 20, "rw", ""),
                )))
                "read_file_full" -> {
                    val path = tool.parameters.first { it.name == "path" }.value
                    ToolResult(tool.name, true, FileContentData(path, Files.readString(Path.of(path)), 10))
                }
                else -> error("Unexpected file tool: ${tool.name}")
            }
        }).also { store.put("manager", it); scheduler.runCurrent() }
    private fun enter(model: FileManagerViewModel, name: String = "sample.zip") {
        model.openEntry(model.files.first { it.name == name }); scheduler.runCurrent()
        assertNull(model.error)
    }

    @Test fun `archive replaces only clicked pane and existing history restores directory and archive`() = runTest(dispatcher) {
        zip(entries = arrayOf("docs/readme.txt" to "hello", "root.txt" to "root"))
        val model = model(); val other = model.rightPaneState
        enter(model)
        assertSame(other, model.rightPaneState)
        assertEquals("archive", model.currentEnvironment)
        assertEquals(listOf("..", "docs", "root.txt"), model.files.map { it.name })
        assertEquals(1, model.activePaneState.folderCount); assertEquals(1, model.activePaneState.fileCount)
        model.openEntry(model.files.first { it.name == "docs" }); scheduler.runCurrent()
        assertEquals("docs", model.activePaneState.archive!!.directory)
        assertEquals(listOf("..", "readme.txt"), model.files.map { it.name })
        assertTrue(model.navigateBackDirectory()); scheduler.runCurrent()
        assertEquals("", model.activePaneState.archive!!.directory)
        assertTrue(model.navigateForward()); scheduler.runCurrent()
        assertEquals("docs", model.activePaneState.archive!!.directory)
        model.navigateBackDirectory(); scheduler.runCurrent()
        model.navigateBackDirectory(); scheduler.runCurrent()
        assertFalse(model.isBrowsingArchive); assertEquals(rootPath, model.currentPath)
        assertTrue(model.navigateForward()); scheduler.runCurrent()
        assertTrue(model.isBrowsingArchive); assertSame(other, model.rightPaneState)
        assertTrue(calls.all { it.name == "list_files" })
    }

    @Test fun `both panes browse independently and swap and mirror preserve archive locations`() = runTest(dispatcher) {
        zip(entries = arrayOf("left.txt" to "left")); zip("other.zip", "right.txt" to "right")
        val model = model(); enter(model)
        model.activatePane(FileManagerPane.RIGHT); enter(model, "other.zip")
        assertEquals("left.txt", model.leftPaneState.files.last().name)
        assertEquals("right.txt", model.rightPaneState.files.last().name)
        model.swapPanes(); scheduler.runCurrent()
        assertEquals(FileManagerPane.LEFT, model.activePane)
        assertEquals("right.txt", model.files.last().name)
        assertEquals("left.txt", model.rightPaneState.files.last().name)
        model.mirrorActivePaneToOther(); scheduler.runCurrent()
        assertEquals(model.leftPaneState.archive, model.rightPaneState.archive)
        assertEquals(listOf("..", "right.txt"), model.rightPaneState.files.map { it.name })
    }

    @Test fun `archive uses existing filtering sorting and rejects every direct write path`() = runTest(dispatcher) {
        zip(entries = arrayOf("b.txt" to "bb", "a.txt" to "a", "folder/x" to "x"))
        val model = model(); enter(model)
        val count = calls.size
        model.selectSortMode(FileManagerSortMode.SIZE)
        assertEquals(listOf("..", "folder", "b.txt", "a.txt"), model.files.map { it.name })
        model.toggleSortDirection()
        assertEquals(listOf("..", "folder", "a.txt", "b.txt"), model.files.map { it.name })
        model.setDirectoryFilter("b")
        assertEquals(listOf("..", "b.txt"), model.files.map { it.name })
        assertFalse(model.canCreateHere); assertFalse(model.canPasteHere)
        model.beginCreateEntry(); assertFalse(model.showNewEntryDialog)
        model.createNewFile("illegal.txt"); model.createNewFolder("illegal")
        model.setClipboard(listOf(model.files.last()), false); assertTrue(model.clipboardFiles.isEmpty())
        model.contextMenuFile = model.files.last(); model.contextMenuPane = model.activePane
        model.beginRenameContextItem(); assertNull(model.renameState.request)
        model.beginContextAction(FileManagerActionKind.DELETE); assertNull(model.actionState)
        model.beginContextTransfer(true); assertNull(model.transferDraft)
        model.requestPaste(); model.pasteFiles(); model.searchFiles("b")
        scheduler.runCurrent()
        assertEquals(count, calls.size); assertFalse(Files.exists(root.resolve("illegal.txt")))
        assertTrue(Files.exists(root.resolve("sample.zip")))
    }

    @Test fun `leaving before archive read completes cannot replace real directory`() = runTest(dispatcher) {
        zip(entries = arrayOf("inside.txt" to "inside"))
        val model = model()
        model.openEntry(model.files.first { it.name == "sample.zip" })
        model.navigateToPath("/another", null)
        scheduler.runCurrent()
        assertNull(model.activePaneState.archive); assertEquals("/another", model.currentPath)
        assertTrue(model.files.none { it.name == "inside.txt" })
    }

    @Test fun `nested archive returns through original pane history and retains outer output folder`() = runTest(dispatcher) {
        val inner = zip("inner.zip", "nested.txt" to "hello")
        ZipOutputStream(Files.newOutputStream(root.resolve("sample.zip"))).use { zip ->
            zip.putNextEntry(ZipEntry("folder/inner.zip")); zip.write(Files.readAllBytes(inner)); zip.closeEntry()
        }
        val model = model(); enter(model)
        model.openEntry(model.files.first { it.name == "folder" }); scheduler.runCurrent()
        model.openEntry(model.files.first { it.name == "inner.zip" }); scheduler.runCurrent()
        assertEquals(2, model.activePaneState.archive!!.depth)
        assertTrue(model.currentPath.endsWith("sample.zip!/folder/inner.zip!/"))
        assertEquals(rootPath, model.activePaneState.archive!!.outputLocation.path)
        model.openEntry(model.files.first { it.name == "nested.txt" }); scheduler.runCurrent()
        assertTrue(model.pendingOpen!!.archivePreview)
        assertEquals("hello", Files.readString(Path.of(model.pendingOpen!!.path)))
        model.finishOpen(model.pendingOpen!!.id)
        val nestedPath = model.currentPath
        val beforePathNavigation = calls.size
        model.navigateToPath("$rootPath/sample.zip!/folder"); scheduler.runCurrent()
        assertEquals(1, model.activePaneState.archive!!.depth)
        assertEquals("folder", model.activePaneState.archive!!.directory)
        assertEquals(beforePathNavigation, calls.size)
        model.navigateBackDirectory(); scheduler.runCurrent()
        assertEquals(nestedPath, model.currentPath)
        assertTrue(model.navigateUp()); scheduler.runCurrent()
        assertEquals("folder", model.activePaneState.archive!!.directory)
        assertEquals(1, model.activePaneState.archive!!.depth)
    }

    @Test fun `refresh reflects changed archive and missing virtual directory fails visibly`() = runTest(dispatcher) {
        zip(entries = arrayOf("old.txt" to "old"))
        val model = model(); enter(model)
        zip(entries = arrayOf("changed.txt" to "changed content"))
        model.refreshPane(); scheduler.runCurrent()
        assertEquals(listOf("..", "changed.txt"), model.files.map { it.name })
        model.navigateToPath(model.currentPath + "missing")
        scheduler.runCurrent()
        assertNotNull(model.error); assertTrue(model.files.isEmpty())
        model.navigateUp(); scheduler.runCurrent()
        assertNull(model.error); assertEquals("changed.txt", model.files.last().name)
    }

    @Test fun `archive from category enters original dual pane location`() = runTest(dispatcher) {
        zip(entries = arrayOf("inside.txt" to "inside"))
        val model = model(); val other = model.rightPaneState
        model.categoryCatalog.enter(FileManagerCategory.ARCHIVE); model.categoryCatalog.attach(); scheduler.runCurrent()
        model.openIndexedFile(model.categoryCatalog.index.files.single()); scheduler.runCurrent()
        assertTrue(model.categoryCatalog.showingLocation); assertTrue(model.isBrowsingArchive)
        assertSame(other, model.rightPaneState); assertEquals("inside.txt", model.files.last().name)
        assertFalse(model.navigateBack(returnToCategory = true))
        model.swapPanes(); scheduler.runCurrent()
        assertFalse(model.navigateBack(returnToCategory = true))
    }

    @Test fun `detaching backing environment closes archive and removes its navigation references`() = runTest(dispatcher) {
        zip(entries = arrayOf("inside.txt" to "inside"))
        val model = model()
        model.navigateToPath(rootPath, "linux"); scheduler.runCurrent()
        enter(model)
        assertEquals("linux", model.activePaneState.archive!!.outputLocation.environment)
        model.detachStorageEnvironment("linux"); scheduler.runCurrent()
        assertFalse(model.isBrowsingArchive); assertNull(model.currentEnvironment)
        assertTrue(model.activePaneState.backStack.none { it.archive?.outputLocation?.environment == "linux" || it.environment == "linux" })
        assertTrue(model.tabs.none { it.archive != null || it.environment == "linux" })
    }

    @Test fun `slow archive previews cannot overwrite a newer request from either pane`() = runTest(dispatcher) {
        zip(entries = arrayOf("left.txt" to "left")); zip("other.zip", "right.txt" to "right")
        val model = model(); enter(model)
        model.activatePane(FileManagerPane.RIGHT); enter(model, "other.zip")
        model.activatePane(FileManagerPane.LEFT); model.openEntry(model.files.last())
        model.activatePane(FileManagerPane.RIGHT); model.openEntry(model.files.last())
        scheduler.runCurrent()
        assertEquals("right.txt", model.pendingOpen!!.name)
        model.finishOpen(model.pendingOpen!!.id)
        model.activatePane(FileManagerPane.LEFT); model.openEntry(model.files.last())
        model.openSourceFile("$rootPath/newer.txt", "newer.txt", null, FileManagerOpenKind.TEXT)
        scheduler.runCurrent()
        assertEquals("newer.txt", model.pendingOpen!!.name)
        assertFalse(model.pendingOpen!!.archivePreview)
    }

    @Test fun `encrypted entry password recovers inside same pane without replacing other pane`() = runTest(dispatcher) {
        val note = root.resolve("note.txt"); Files.writeString(note, "encrypted content")
        val params = net.lingala.zip4j.model.ZipParameters().apply {
            isEncryptFiles = true; encryptionMethod = net.lingala.zip4j.model.enums.EncryptionMethod.AES
        }
        net.lingala.zip4j.ZipFile(root.resolve("sample.zip").toFile(), "fixture-password".toCharArray()).use { it.addFile(note.toFile(), params) }
        val model = model(); val other = model.rightPaneState; enter(model)
        model.openEntry(model.files.last()); scheduler.runCurrent()
        assertTrue(model.archiveSession.state!!.needsPassword)
        assertNotNull(model.error); assertTrue(model.isBrowsingArchive); assertSame(other, model.rightPaneState)
        model.archiveSession.password("wrong-fixture"); model.archiveSession.load(); scheduler.runCurrent()
        model.openEntry(model.files.last()); scheduler.runCurrent()
        assertTrue(model.archiveSession.state!!.needsPassword); assertNull(model.pendingOpen)
        model.archiveSession.password("fixture-password"); model.archiveSession.load(); scheduler.runCurrent()
        model.openEntry(model.files.last()); scheduler.runCurrent()
        assertEquals("note.txt", model.pendingOpen!!.name)
        assertEquals("encrypted content", Files.readString(Path.of(model.pendingOpen!!.path)))
        assertNull(model.error); assertSame(other, model.rightPaneState)
    }

    @Test fun `archive read-only pane maintains independent selection across sort and filter without breaking browsing`() = runTest(dispatcher) {
        zip(entries = arrayOf("b.txt" to "bb", "a.txt" to "a", "folder/inside.txt" to "hi"))
        val model = model()
        model.activatePane(FileManagerPane.RIGHT)
        model.toggleSelection(model.files.first { it.name == "sample.zip" })
        assertEquals(listOf("sample.zip"), model.selectionForPane(FileManagerPane.RIGHT).map { it.name })

        model.activatePane(FileManagerPane.LEFT)
        enter(model)
        assertTrue(model.isBrowsingArchive)
        assertEquals(listOf("sample.zip"), model.selectionForPane(FileManagerPane.RIGHT).map { it.name })

        // Select inside read-only archive and verify persistence across sort & filter.
        model.toggleSelection(model.files.first { it.name == "b.txt" })
        model.selectSortMode(FileManagerSortMode.SIZE)
        assertEquals(listOf("b.txt"), model.selectionForPane(FileManagerPane.LEFT).map { it.name })
        model.setDirectoryFilter("b")
        assertEquals(listOf("b.txt"), model.selectionForPane(FileManagerPane.LEFT).map { it.name })
        model.setDirectoryFilter("")

        // Back clears selection first, then archive folder browsing still works cleanly.
        assertTrue(model.navigateBack())
        assertTrue(model.selectionForPane(FileManagerPane.LEFT).isEmpty())
        assertTrue(model.isBrowsingArchive)
        model.openEntry(model.files.first { it.name == "folder" }); scheduler.runCurrent()
        assertEquals(listOf("..", "inside.txt"), model.files.map { it.name })
    }
}
