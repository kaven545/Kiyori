package com.ai.assistance.operit.core.tools.defaultTool.standard

import android.content.Context
import com.ai.assistance.operit.core.tools.FileContentData
import com.ai.assistance.operit.core.tools.FileExistsData
import com.ai.assistance.operit.core.tools.StringResultData
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolParameter
import com.ai.assistance.operit.data.model.ToolResult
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

    @Test fun overwriteExistingAndEmptyContentNeverRequireDelete() = runBlocking {
        val files = Files()
        assertTrue(files.applyFile(tool("overwrite", "updated")).last().success)
        assertEquals("updated", files.content)
        assertTrue(files.applyFile(tool("overwrite", "")).last().success)
        assertEquals("", files.content)
        assertEquals(2, files.writes)
    }

    @Test fun createConflictAndQueryFailureDoNotWrite() = runBlocking {
        val files = Files()
        assertFalse(files.applyFile(tool("create", "new")).last().success)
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
