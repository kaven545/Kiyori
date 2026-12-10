package com.kiyori.runtime.tools.builtin.standard

import android.app.Application
import com.ai.assistance.operit.core.tools.FileApplyResultData
import com.ai.assistance.operit.core.tools.FileExistsData
import com.ai.assistance.operit.core.tools.FileOperationData
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolParameter
import com.ai.assistance.operit.data.model.ToolResult
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE, application = Application::class)
class FileToolResponsePolicyTest {
    @Test fun newLargeFilesWriteOnceAndReturnMetadataWithoutRepeatingSource() = runBlocking {
        val content = (1..1861).joinToString("\n") { "source-line-$it" }
        var writes = 0
        val tools = object : StandardFileSystemTools(RuntimeEnvironment.getApplication()) {
            override suspend fun fileExists(tool: AITool) = ToolResult(tool.name, true, FileExistsData("/sdcard/game.html", false))
            override suspend fun writeFile(tool: AITool): ToolResult {
                writes++
                assertEquals(content, tool.parameters.first { it.name == "content" }.value)
                assertEquals("true", tool.parameters.first { it.name == "create_only" }.value)
                return ToolResult(tool.name, true, FileOperationData("create", path = "/sdcard/game.html", successful = true, details = "created"))
            }
        }
        val result = tools.createFile(AITool("create_file", listOf(ToolParameter("path", "/sdcard/game.html"), ToolParameter("new", content))))
        assertTrue(result.success)
        assertEquals(1, writes)
        val data = result.result as FileApplyResultData
        assertNull(data.diffContent)
        assertTrue(data.summary.contains("lines=1861"))
        assertTrue(data.summary.contains("sha256="))
        assertTrue(data.summary.contains("webapp_smoke"))
        assertFalse(data.toString().contains("source-line-"))
    }

    @Test fun summaryDiffKeepsHeadAndTailAndCapsLongSingleLines() {
        val diff = (1..120).joinToString("\n") { "line-$it" }
        val bounded = FileToolResponsePolicy.diff(diff, "summary")!!
        assertTrue(bounded.contains("line-1\n"))
        assertTrue(bounded.endsWith("line-120"))
        assertTrue(bounded.lines().size <= 60)
        assertTrue(FileToolResponsePolicy.diff("x".repeat(30000), "summary")!!.length <= 6000)
        assertNull(FileToolResponsePolicy.diff(diff, "none"))
        assertEquals(diff, FileToolResponsePolicy.diff(diff, "full"))
        assertThrows(IllegalArgumentException::class.java) { FileToolResponsePolicy.mode("invalid") }
    }

    @Test fun metadataCountsUtf8BytesAndDoesNotInventAnExtraLineAfterFinalNewline() {
        assertTrue(FileToolResponsePolicy.summary("中\n", "x.txt").contains("lines=1; bytes=4;"))
        assertTrue(FileToolResponsePolicy.summary("", "x.txt").contains("lines=0; bytes=0;"))
    }
}
