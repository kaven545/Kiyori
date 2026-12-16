package com.kiyori.runtime.tools.builtin.standard

import android.content.Context
import com.ai.assistance.operit.core.tools.FileContentData
import com.ai.assistance.operit.core.tools.FileExistsData
import com.ai.assistance.operit.core.tools.StringResultData
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolParameter
import com.ai.assistance.operit.data.model.ToolResult
import com.kiyori.data.agent.SubagentPermissionProfile
import com.kiyori.runtime.extensions.plugins.subagent.WorkspacePathSandboxGuard
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.mockito.kotlin.mock

@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [28], manifest = org.robolectric.annotation.Config.NONE, application = android.app.Application::class)
class ApplyFileOverwriteTest {
    private class Files : StandardFileSystemTools(mock<Context>()) {
        var content = "original"
        var exists = true
        var queryFails = false
        var writes = 0
        var cancelled = false
        override suspend fun fileExists(tool: AITool) = if (queryFails)
            ToolResult(tool.name, false, StringResultData(""), "permission denied") else
            ToolResult(tool.name, true, FileExistsData("/file.txt", exists))
        override suspend fun readFileFull(tool: AITool) =
            ToolResult(tool.name, true, FileContentData("/file.txt", content, content.length.toLong()))
        override suspend fun writeFile(tool: AITool): ToolResult {
            if (cancelled) throw kotlinx.coroutines.CancellationException("stop")
            writes++
            content = tool.parameters.first { it.name == "content" }.value
            return ToolResult(tool.name, true, StringResultData("saved"))
        }
    }

    private fun tool(type: String, content: String) = AITool("apply_file", listOf(
        ToolParameter("path", "/file.txt"), ToolParameter("type", type), ToolParameter("new", content)))

    @Test fun workspaceCreateFileWritesOnceAndOutOfBoundsNeverReachesWriter() = runBlocking {
        val files = Files().apply { exists = false }
        suspend fun attempt(path: String): String? {
            val request = AITool("create_file", listOf(ToolParameter("path", path), ToolParameter("new", "hello")))
            val denial = WorkspacePathSandboxGuard.validateToolPaths(
                SubagentPermissionProfile.WORKSPACE_WRITE, "/sdcard/project", request,
            )
            if (denial == null) assertTrue(files.createFile(request).success)
            return denial
        }
        assertNull(attempt("/storage/emulated/0/project/note.txt"))
        assertEquals("hello", files.content)
        assertTrue(attempt("/sdcard/project/../outside.txt").orEmpty().startsWith("sandbox_violation:"))
        assertEquals(1, files.writes)
    }

    @Test fun overwriteExistingAndEmptyContentNeverRequireDelete() = runBlocking {
        val files = Files()
        assertTrue(files.applyFile(tool("overwrite", "updated")).last().success)
        assertEquals("updated", files.content)
        assertTrue(files.applyFile(tool("overwrite", "")).last().success)
        assertEquals("", files.content)
        assertEquals(2, files.writes)
    }

    @Test fun editUniqueFragmentsPreservesLineEndingsAndRejectsAmbiguity() = runBlocking {
        val files = Files().apply { content = "test\r\n报告的 digest_only=sha256 正常\r\nfoo\r\naaaa\n" }
        suspend fun replace(old: String, new: String) = files.editFile(AITool("edit_file", listOf(
            ToolParameter("path", "/file.txt"), ToolParameter("old", old), ToolParameter("new", new))))
        assertTrue(replace("digest_only", "digest").success)
        assertTrue(replace("正常\nfoo", "已验证\nbar").success)
        assertTrue(replace("t=", "t:").success)
        assertEquals("test\r\n报告的 digest:sha256 已验证\r\nbar\r\naaaa\n", files.content)
        assertTrue(replace("aaa", "bad").error!!.contains("Multiple exact"))
        assertTrue(replace("missing", "bad").error!!.contains("No exact"))
        assertEquals(3, files.writes)
    }

    @get:org.junit.Rule val folder = org.junit.rules.TemporaryFolder()

    @Test fun linuxArchiveRoundTripReportsActualEnvironmentAndDestination() = runBlocking {
        val context = mock<Context>()
        org.mockito.kotlin.whenever(context.filesDir).thenReturn(folder.root)
        val files = StandardFileSystemTools(context)
        fun file(path: String) = java.io.File(com.kiyori.platform.util.PathMapper.mapLinuxPath(context, path))
        fun archive(name: String, source: String, target: String) = AITool(name, listOf(
            ToolParameter("environment", "linux"), ToolParameter("source", source), ToolParameter("destination", target)))
        file("/workspace/test.txt").apply { parentFile!!.mkdirs(); writeText("content") }
        val zipped = files.zipFiles(archive("zip_files", "/workspace/test.txt", "/workspace/archive.zip"))
        assertTrue(zipped.error, zipped.success)
        val zip = zipped.result as com.ai.assistance.operit.core.tools.FileOperationData
        assertEquals("linux", zip.env)
        assertEquals("/workspace/archive.zip", zip.destination)
        val extracted = files.unzipFiles(archive("unzip_files", "/workspace/archive.zip", "/workspace/out"))
        assertTrue(extracted.error, extracted.success)
        val unzip = extracted.result as com.ai.assistance.operit.core.tools.FileOperationData
        assertEquals("linux", unzip.env)
        assertEquals("/workspace/out", unzip.destination)
        assertEquals("content", file("/workspace/out/test.txt").readText())
        assertFalse(files.zipFiles(archive("zip_files", "/workspace/test.txt", "/workspace/test.txt")).success)
        assertEquals("content", file("/workspace/test.txt").readText())
        assertFalse(files.zipFiles(archive("zip_files", "/workspace/out", "/workspace/out/z/self.zip")).success)
        assertFalse(file("/workspace/out/z").exists())
        val dir = archive("zip_files", "/workspace/out", "/workspace/dir.zip")
        assertTrue(files.zipFiles(dir.copy(parameters = dir.parameters + ToolParameter("include_root_directory", "false"))).success)
        java.util.zip.ZipFile(file("/workspace/dir.zip")).use { zipFile ->
            assertNotNull(zipFile.getEntry("test.txt"))
        }
    }

    @Test fun createConflictAndQueryFailureDoNotWrite() = runBlocking {
        val files = Files()
        assertFalse(files.applyFile(tool("create", "new")).last().success)
        assertFalse(files.createFile(AITool("create_file", listOf(ToolParameter("path", "/file.txt")))).success)
        files.queryFails = true
        assertFalse(files.applyFile(tool("create", "new")).last().success)
        assertEquals("original", files.content)
        assertEquals(0, files.writes)
    }

    @Test fun overwriteDoesNotImplicitlyCreateMissingFile() = runBlocking {
        val files = Files().apply { exists = false }
        assertFalse(files.applyFile(tool("overwrite", "new")).last().success)
        assertEquals(0, files.writes)
    }

    @Test fun staleExpectedContentAndCancellationDoNotOverwrite() = runBlocking {
        run {
            val files = Files()
            val base = tool("overwrite", "new")
            assertFalse(files.applyFile(base.copy(parameters = base.parameters + ToolParameter("old", "stale"))).last().success)
            assertEquals(0, files.writes)
            files.cancelled = true
            assertTrue(runCatching { files.applyFile(base).last() }.exceptionOrNull() is kotlinx.coroutines.CancellationException)
            assertEquals("original", files.content)
        }
    }
}
