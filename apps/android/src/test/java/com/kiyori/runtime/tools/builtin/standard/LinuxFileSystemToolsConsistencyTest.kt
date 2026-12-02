package com.kiyori.runtime.tools.builtin.standard

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import com.ai.assistance.operit.core.tools.FileContentData
import com.ai.assistance.operit.core.tools.FileInfoData
import com.ai.assistance.operit.core.tools.FilePartContentData
import com.ai.assistance.operit.core.tools.GrepResultData
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolParameter
import com.ai.assistance.operit.data.model.ToolResult
import com.ai.assistance.operit.terminal.provider.filesystem.FileSystemProvider
import com.ai.assistance.operit.terminal.provider.filesystem.LocalFileSystemProvider
import com.kiyori.runtime.tools.builtin.debugger.DebuggerFileSystemTools
import com.kiyori.runtime.tools.builtin.standard.search.CodeContextSearch
import com.kiyori.runtime.tools.builtin.standard.search.CodeSearchMatch
import com.kiyori.runtime.tools.builtin.standard.search.CodeSearchTools
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.mockito.Mockito
import org.mockito.stubbing.Answer
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE, application = Application::class)
class LinuxFileSystemToolsConsistencyTest {
    // Windows 的 Android 路径夹具需要位于工作目录所在卷，才能使用以 / 开始的卷内绝对路径。
    @get:Rule val temp = TemporaryFolder(File(System.getProperty("user.dir"), "build").apply { mkdirs() })

    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val info = FileSystemProvider.FileInfo("sample.txt", false, 15, "rw-r--r--", "2026-12-02")

    /** Both providers are controlled locally; B represents SSH without creating a real connection. */
    private inner class Providers(local: Boolean = false) {
        val callsA = mutableListOf<String>()
        val callsB = mutableListOf<String>()
        var onCall: (String) -> Unit = {}
        var directory = false
        var failure: Exception? = null
        private val answerA = Answer<Any?> { invocation ->
            val method = invocation.method.name
            callsA += method
            failure?.let { throw it }
            onCall(method)
            when (method) {
                "exists", "isFile" -> true
                "isDirectory" -> directory
                "getFileSize" -> 15L
                "getLineCount" -> 100
                "readFile", "readFileWithLimit", "readFileLines" -> "from provider A"
                "readFileBytes", "readFileSample" -> "from provider A".toByteArray()
                "getFileInfo" -> info
                "listDirectory" -> listOf(info)
                "findFiles" -> listOf("/sample.txt")
                "writeFile", "writeFileBytes", "delete", "move", "copy", "createDirectory" ->
                    FileSystemProvider.OperationResult(true)
                else -> error("Unexpected provider A call: $method")
            }
        }
        val a: FileSystemProvider = if (local) {
            Mockito.mock(LocalFileSystemProvider::class.java, answerA)
        } else {
            Mockito.mock(FileSystemProvider::class.java, answerA)
        }
        val b: FileSystemProvider = Mockito.mock(FileSystemProvider::class.java, Answer { invocation ->
            callsB += invocation.method.name
            error("Provider B must not be used by an operation started on A")
        })
        var active = a
        var lookups = 0
        var lookupFailure: Exception? = null
        val linux = linuxWithContext(context)
        fun linuxWithContext(context: Context) = object : LinuxFileSystemTools(context) {
            override fun getLinuxFileSystem(): FileSystemProvider {
                lookups++
                lookupFailure?.let { throw it }
                return active
            }
        }
        fun standard(context: Context = this@LinuxFileSystemToolsConsistencyTest.context) =
            object : StandardFileSystemTools(context) {
                override fun getLinuxFileSystem(): FileSystemProvider {
                    lookups++
                    lookupFailure?.let { throw it }
                    return active
                }
            }
        fun assertPinned() {
            assertEquals(1, lookups)
            assertTrue(callsA.isNotEmpty())
            assertTrue("Unexpected B calls: $callsB", callsB.isEmpty())
        }
    }

    private fun tool(name: String, vararg extra: Pair<String, String>) = AITool(name, listOf(
        ToolParameter("path", "/sample.txt"),
        ToolParameter("source", "/sample.txt"),
        ToolParameter("destination", "/target.txt"),
        ToolParameter("content", "new content"),
        ToolParameter("base64Content", "YQ=="),
        ToolParameter("pattern", "*.txt")
    ) + extra.map { ToolParameter(it.first, it.second) })

    @Test fun readFilePartPinsProviderAcrossAllFourReads() = runBlocking {
        val providers = Providers()
        providers.onCall = { if (it == "exists") providers.active = providers.b }
        val result = providers.linux.readFilePart(tool("read_file_part"))
        assertTrue(result.success)
        assertTrue((result.result as FilePartContentData).content.contains("from provider A"))
        assertEquals(listOf("exists", "isFile", "getLineCount", "readFileLines"), providers.callsA)
        providers.assertPinned()
    }

    @Test fun readFileKeepsProviderWhenDelegatingToFullRead() = runBlocking {
        val providers = Providers()
        providers.onCall = { if (it == "exists") providers.active = providers.b }
        val result = providers.linux.readFile(tool("read_file"))
        assertTrue(result.success)
        assertTrue((result.result as FileContentData).content.contains("from provider A"))
        assertEquals(listOf("exists", "isFile", "getFileSize", "exists", "isFile", "readFile", "getFileSize"), providers.callsA)
        providers.assertPinned()
    }

    @Test fun fileInfoUsesOnlyCapturedProvider() = runBlocking {
        val providers = Providers()
        // fileInfo directly uses getFileInfo; it has no exists preflight to switch inside.
        providers.onCall = { providers.active = providers.b }
        val result = providers.linux.fileInfo(tool("file_info"))
        assertTrue(result.success)
        assertEquals(15L, (result.result as FileInfoData).size)
        assertEquals(listOf("getFileInfo"), providers.callsA)
        providers.assertPinned()
    }

    @Test fun writeFileUsesOnlyCapturedProvider() = runBlocking {
        val providers = Providers()
        // writeFile is a single provider call; do not add an existence check just for this test.
        providers.onCall = { providers.active = providers.b }
        assertTrue(providers.linux.writeFile(tool("write_file")).success)
        assertEquals(listOf("writeFile"), providers.callsA)
        providers.assertPinned()
    }

    @Test fun contextSearchPinsLocalProviderAcrossSuspendedModelAllRoundsAndSnippetReads() = runBlocking {
        val providers = Providers(local = true)
        val files = temp.newFolder("files")
        val ubuntu = File(files, "usr/var/lib/proot-distro/installed-rootfs/ubuntu").apply { mkdirs() }
        val hostFile = File(ubuntu, "root/sample.txt").apply { requireNotNull(parentFile).mkdirs(); writeText("needle") }
        val searchContext = object : ContextWrapper(context) {
            override fun getFilesDir(): File = files
        }
        val tools = providers.standard(searchContext)
        val awaitingModel = CompletableDeferred<Unit>()
        val resumeModel = CompletableDeferred<Unit>()
        var rounds = 0
        var modelCalls = 0
        val search = CodeSearchTools(tools::resolveLinuxCodeSearchTarget, CodeContextSearch(
            context = searchContext,
            readFilePart = { error("Linux snippets must use the pinned session reader") },
            runModel = {
                if (++modelCalls == 1) {
                    awaitingModel.complete(Unit)
                    resumeModel.await()
                }
                if (modelCalls == 4) """{"selected":[0,1,2]}""" else """{"read":[0],"queries":["needle"]}"""
            },
            scan = { target, _, pattern ->
                assertEquals(hostFile.absolutePath, target.searchPath)
                assertEquals("*", pattern)
                listOf(CodeSearchMatch("/root/sample.txt", GrepResultData.LineMatch(++rounds, "needle", "initial")))
            }
        ))
        val running = async {
            search.grepContext(AITool("grep_context", listOf(
                ToolParameter("path", "/root/sample.txt"), ToolParameter("intent", "needle")
            )), "linux")
        }
        withTimeout(15_000) { awaitingModel.await() }
        providers.active = providers.b
        resumeModel.complete(Unit)
        val result = running.await()

        assertTrue(result.error, result.success)
        assertEquals(3, rounds)
        assertEquals(4, modelCalls)
        val data = result.result as GrepResultData
        assertEquals("linux", data.env)
        assertEquals("/root/sample.txt", data.matches.single().filePath)
        assertEquals(3, data.totalMatches)
        assertTrue(data.matches.single().lineMatches.all { it.matchContext.orEmpty().contains("from provider A") })
        assertEquals(3, providers.callsA.count { it == "readFileLines" })
        providers.assertPinned()
    }

    @Test fun grepCodeCapturesProviderOnceAndRejectsSshOnNextInvocation() = runBlocking {
        val providers = Providers(local = true)
        val files = temp.newFolder("code-files")
        File(files, "usr/var/lib/proot-distro/installed-rootfs/ubuntu/root").mkdirs()
        val tools = providers.linuxWithContext(object : ContextWrapper(context) { override fun getFilesDir() = files })
        val request = AITool("grep_code", listOf(
            ToolParameter("path", "/root"), ToolParameter("pattern", "needle"),
            ToolParameter("environment", "linux"), ToolParameter("max_results", "0")
        ))
        val result = tools.grepCode(request)
        assertTrue(result.error, result.success)
        assertEquals(1, providers.lookups)
        providers.active = providers.b
        val rejected = tools.grepCode(request)
        assertFalse(rejected.success)
        assertTrue(rejected.error.orEmpty().contains("Native code search is unavailable for the active SSH file system."))
        assertEquals(2, providers.lookups)
        assertTrue(providers.callsB.isEmpty())
    }

    @Test fun crossEnvironmentCopyPinsProviderAcrossRecursiveChildren() = runBlocking {
        val providers = Providers()
        providers.directory = true
        providers.onCall = {
            if (it == "exists") providers.active = providers.b
            if (it == "listDirectory") providers.directory = false
        }
        val destination = File(temp.root, "copy")
        val result = providers.standard().copyFile(AITool("copy_file", listOf(
            ToolParameter("source", "/folder"), ToolParameter("destination", destination.absolutePath),
            ToolParameter("source_environment", "linux"), ToolParameter("dest_environment", "android")
        )))
        assertTrue(result.error, result.success)
        assertEquals("from provider A", File(destination, "sample.txt").readText())
        assertTrue("listDirectory" in providers.callsA)
        assertTrue("readFileBytes" in providers.callsA)
        providers.assertPinned()
    }

    @Test fun crossEnvironmentUploadUsesCapturedProviderForDirectoryAndBytes() = runBlocking {
        val providers = Providers()
        providers.onCall = { providers.active = providers.b }
        val source = temp.newFolder("upload")
        File(source, "one.txt").writeText("one")
        val result = providers.standard().copyFile(AITool("copy_file", listOf(
            ToolParameter("source", source.absolutePath), ToolParameter("destination", "/upload"),
            ToolParameter("source_environment", "android"), ToolParameter("dest_environment", "linux")
        )))
        assertTrue(result.error, result.success)
        assertEquals(listOf("createDirectory", "writeFileBytes"), providers.callsA)
        providers.assertPinned()
    }

    private fun assertCancelled(operation: suspend (LinuxFileSystemTools, AITool) -> ToolResult) = runBlocking {
        val providers = Providers()
        val cancelled = CancellationException("provider cancelled")
        providers.failure = cancelled
        assertSame(cancelled, runCatching { operation(providers.linux, tool("fixture")) }.exceptionOrNull())
        providers.assertPinned()
    }

    @Test fun listFilesPropagatesCancellation() = assertCancelled { files, tool -> files.listFiles(tool) }
    @Test fun readFilePartPropagatesCancellation() = assertCancelled { files, tool -> files.readFilePart(tool) }
    @Test fun readFilePropagatesCancellation() = assertCancelled { files, tool -> files.readFile(tool) }
    @Test fun readFileFullPropagatesCancellation() = assertCancelled { files, tool -> files.readFileFull(tool) }
    @Test fun readFileBinaryPropagatesCancellation() = assertCancelled { files, tool -> files.readFileBinary(tool) }
    @Test fun writeFilePropagatesCancellation() = assertCancelled { files, tool -> files.writeFile(tool) }
    @Test fun writeFileBinaryPropagatesCancellation() = assertCancelled { files, tool -> files.writeFileBinary(tool) }
    @Test fun deleteFilePropagatesCancellation() = assertCancelled { files, tool -> files.deleteFile(tool) }
    @Test fun moveFilePropagatesCancellation() = assertCancelled { files, tool -> files.moveFile(tool) }
    @Test fun copyFilePropagatesCancellation() = assertCancelled { files, tool -> files.copyFile(tool) }
    @Test fun makeDirectoryPropagatesCancellation() = assertCancelled { files, tool -> files.makeDirectory(tool) }
    @Test fun findFilesPropagatesCancellation() = assertCancelled { files, tool -> files.findFiles(tool) }
    @Test fun fileInfoPropagatesCancellation() = assertCancelled { files, tool -> files.fileInfo(tool) }
    @Test fun fileExistsPropagatesCancellation() = assertCancelled { files, tool -> files.fileExists(tool) }

    @Test fun crossEnvironmentCopyPropagatesCancellationFromNestedProviderRead() = runBlocking {
        val providers = Providers()
        providers.directory = true
        val cancelled = CancellationException("nested read cancelled")
        providers.onCall = {
            if (it == "listDirectory") providers.directory = false
            if (it == "readFileBytes") throw cancelled
        }
        val tools = providers.standard()
        val request = AITool("copy_file", listOf(
            ToolParameter("source", "/folder"), ToolParameter("destination", temp.newFolder("cancel-copy").absolutePath),
            ToolParameter("source_environment", "linux"), ToolParameter("dest_environment", "android")
        ))
        assertSame(cancelled, runCatching { tools.copyFile(request) }.exceptionOrNull())
        providers.assertPinned()
    }

    @Test fun standardAndDebuggerPartialReadsPropagateCancellationFromSpecialReader() = runBlocking {
        val file = temp.newFile("special.pdf")
        val path = if (File.separatorChar == '\\') file.absolutePath.substring(2).replace('\\', '/') else file.absolutePath
        assertEquals(file.canonicalFile, File(path).canonicalFile)
        val cancelled = CancellationException("special read cancelled")
        val standard = object : StandardFileSystemTools(context) {
            override suspend fun handleSpecialFileRead(tool: AITool, path: String, fileExt: String): ToolResult = throw cancelled
        }
        val debugger = object : DebuggerFileSystemTools(context) {
            override suspend fun handleSpecialFileRead(tool: AITool, path: String, fileExt: String): ToolResult = throw cancelled
        }
        val request = AITool("read_file_part", listOf(ToolParameter("path", path)))
        for (tools in listOf(standard, debugger)) {
            val failure = runCatching { tools.readFilePart(request) }.exceptionOrNull()
            assertTrue(failure is CancellationException)
            // withContext 的协程栈恢复可复制异常；原取消必须仍在因果链，不能被工具失败替代。
            assertTrue(generateSequence(failure) { it.cause }.any { it === cancelled })
        }
    }

    @Test fun partialReadPreservesLookupFailureAndCancellationContracts() = runBlocking {
        val providers = Providers()
        providers.lookupFailure = IOException("provider unavailable")
        val result = providers.linux.readFilePart(tool("read_file_part"))
        assertFalse(result.success)
        assertEquals("Error reading file part: provider unavailable", result.error)
        val cancelled = CancellationException("cancel lookup")
        providers.lookupFailure = cancelled
        assertSame(cancelled, runCatching { providers.linux.readFilePart(tool("read_file_part")) }.exceptionOrNull())
        assertEquals(2, providers.lookups)
        assertTrue(providers.callsA.isEmpty())
        assertTrue(providers.callsB.isEmpty())
    }

    @Test fun ordinaryProviderErrorsStillReturnOriginalFailureMessages() = runBlocking {
        val providers = Providers()
        for (failure in listOf(IOException("disk error"), SecurityException("denied"), IllegalArgumentException("invalid"))) {
            providers.failure = failure
            val result = providers.linux.readFilePart(tool("read_file_part"))
            assertFalse(result.success)
            assertEquals("Error reading file part: ${failure.message}", result.error)
        }
        assertTrue(providers.callsB.isEmpty())
    }
}
