package com.kiyori.runtime.tools.builtin.standard

import android.app.Application
import com.ai.assistance.operit.core.tools.FilePartContentData
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolParameter
import com.ai.assistance.operit.terminal.provider.filesystem.FileSystemProvider
import java.lang.reflect.Proxy
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE, application = Application::class)
class FileReadLineNumberingTest {
    private class ExposedStandardFileTools : StandardFileSystemTools(RuntimeEnvironment.getApplication()) {
        fun numberFull(content: String): String = addLineNumbers(content)
        fun numberPartString(content: String, startZeroBased: Int, totalLines: Int, stripTrailing: Boolean = true): String =
            addLineNumbers(content, startZeroBased, totalLines, stripTrailing)
        fun numberPartLines(lines: List<String>, startZeroBased: Int, totalLines: Int): String =
            addLineNumbers(lines, startZeroBased, totalLines)
        fun truncateLines(lines: List<String>, maxChars: Int): Pair<List<String>, Boolean> =
            truncateLinesToCharLimit(lines, maxChars)
    }

    @Test
    fun addLineNumbersRemovesSingleTrailingNewlineAndKeepsExactOneBasedLabels() {
        val tools = ExposedStandardFileTools()
        val twelveLinesWithTrailingNewline = (1..12).joinToString("\n") { "L$it" } + "\n"

        val full = tools.numberFull(twelveLinesWithTrailingNewline)
        val fullLines = full.lines()
        assertEquals(12, fullLines.size)
        assertEquals(" 1| L1", fullLines.first())
        assertEquals("12| L12", fullLines.last())
        assertFalse(full.contains("13|"))

        // 模拟 DebuggerFileSystemTools sed -n '5,7p'（带末尾换行）且传入 0-based startLine - 1 = 4
        val sedPart = tools.numberPartString("L5\nL6\nL7\n", startZeroBased = 4, totalLines = 12, stripTrailing = true)
        assertEquals(listOf(" 5| L5", " 6| L6", " 7| L7"), sedPart.lines())

        // 模拟 StandardFileSystemTools / SafFileSystemTools 直接按行列表编号（不丢失单行空行）
        val listPart = tools.numberPartLines(listOf("L5", "L6", "L7"), startZeroBased = 4, totalLines = 12)
        assertEquals(listOf(" 5| L5", " 6| L6", " 7| L7"), listPart.lines())
        assertEquals(" 5| ", tools.numberPartLines(listOf(""), startZeroBased = 4, totalLines = 12))
    }

    @Test
    fun addLineNumbersPreservesGenuineTrailingBlankLineAndHandlesEmptyContent() {
        val tools = ExposedStandardFileTools()

        assertEquals("", tools.numberFull(""))
        assertEquals("1| ", tools.numberFull("\n"))
        assertEquals(listOf("1| L1", "2| L2", "3| "), tools.numberFull("L1\nL2\n\n").lines())
        assertEquals(listOf("1| L1", "2| L2"), tools.numberFull("L1\r\nL2\r\n").lines())

        val (bounded, truncated) = tools.truncateLines(listOf("12345", "67890", "abc"), maxChars = 8)
        assertTrue(truncated)
        assertEquals(listOf("12345", "67"), bounded)
    }

    @Test
    fun linuxReadFilePartHandlesBothLocalAndSshTrailingNewlineContracts() = runBlocking {
        val linux = LinuxFileSystemTools(RuntimeEnvironment.getApplication())

        fun fakeProvider(rawLinesOutput: String, totalLines: Int): FileSystemProvider =
            Proxy.newProxyInstance(
                FileSystemProvider::class.java.classLoader,
                arrayOf(FileSystemProvider::class.java)
            ) { _, method, _ ->
                when (method.name) {
                    "exists", "isFile" -> true
                    "getLineCount" -> totalLines
                    "readFileLines" -> rawLinesOutput
                    else -> null
                }
            } as FileSystemProvider

        val tool = AITool(
            "read_file_part",
            listOf(
                ToolParameter("path", "/root/line-probe.txt"),
                ToolParameter("start_line", "5"),
                ToolParameter("end_line", "7")
            )
        )

        // SSHFileSystemProvider appends '\n' after each line
        val sshResult = linux.readFilePartWithProvider(tool, fakeProvider("L5\nL6\nL7\n", 12))
        assertTrue(sshResult.error, sshResult.success)
        assertEquals(listOf(" 5| L5", " 6| L6", " 7| L7"), (sshResult.result as FilePartContentData).content.lines())

        // LocalFileSystemProvider joins lines with '\n' without trailing '\n'
        val localResult = linux.readFilePartWithProvider(tool, fakeProvider("L5\nL6\nL7", 12))
        assertTrue(localResult.error, localResult.success)
        assertEquals(listOf(" 5| L5", " 6| L6", " 7| L7"), (localResult.result as FilePartContentData).content.lines())

        // Genuine blank line 7 in LocalFileSystemProvider ("L5\nL6\n") must NOT be stripped
        val localBlankLast = linux.readFilePartWithProvider(tool, fakeProvider("L5\nL6\n", 12))
        assertTrue(localBlankLast.error, localBlankLast.success)
        assertEquals(listOf(" 5| L5", " 6| L6", " 7| "), (localBlankLast.result as FilePartContentData).content.lines())
    }
}
