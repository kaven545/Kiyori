package com.kiyori.runtime.tools.builtin.standard

import android.app.Application
import com.ai.assistance.operit.core.tools.FileContentData
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolParameter
import com.ai.assistance.operit.data.model.ToolResult
import java.io.File
import java.nio.charset.CharacterCodingException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.attribute.BasicFileAttributes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE, application = Application::class)
class TextOriginGuardTest {
    // Windows 夹具和工作目录同卷，工具仍按 Android 规则接收以 / 开始的路径。
    @get:Rule val temp = TemporaryFolder(File(System.getProperty("user.dir"), "build").apply { mkdirs() })

    private fun path(file: File) = ToolParameter(
        "path", if (File.separatorChar == '\\') file.absolutePath.substring(2).replace('\\', '/') else file.absolutePath,
    )

    private class LocalTools : StandardFileSystemTools(RuntimeEnvironment.getApplication()) {
        var writes = 0
        var extractions = 0

        override suspend fun writeFile(tool: AITool): ToolResult {
            writes++
            return super.writeFile(tool)
        }

        override suspend fun handleSpecialFileRead(tool: AITool, path: String, fileExt: String): ToolResult {
            extractions++
            return ToolResult(tool.name, true, FileContentData(path, "target", 6))
        }
    }

    private fun edit(file: File) = AITool("edit_file", listOf(
        path(file), ToolParameter("old", "target"), ToolParameter("new", "edited"), ToolParameter("diffMode", "none"),
    ))

    @Test fun originPreservesBomValidReplacementAndMultibyteAcrossBlocks() = runBlocking {
        val original = "\uFEFF" + "a".repeat(8188) + "🙂中\uFFFD\r\ntarget\nlast"
        val file = temp.newFile("text.txt").apply { writeText(original) }
        val tools = LocalTools()
        val result = tools.editFile(edit(file))
        assertTrue(result.error, result.success)
        assertEquals(1, tools.writes)
        assertArrayEquals(original.replace("target", "edited").toByteArray(), file.readBytes())
    }

    @Test fun originRejectsBadBytesAndNulBeyondSampleBeforeWriting() = runBlocking {
        val prefix = ("target" + "a".repeat(9000)).toByteArray()
        val file = temp.newFile("broken.txt")
        val tools = LocalTools()
        for (suffix in listOf(byteArrayOf(0xc3.toByte(), 0x28), byteArrayOf(0xe2.toByte()), byteArrayOf(0))) {
            val original = prefix + suffix
            file.writeBytes(original)
            val display = tools.readFileFull(AITool("read_file_full", listOf(path(file))))
            assertTrue(display.error, display.success)
            assertFalse(tools.editFile(edit(file)).success)
            // 即使有人直接把宽松读取的结果作为 expected_content，暂存也应拒绝。
            val text = (display.result as FileContentData).content
            val expectedFailure = if ('\u0000' in text) IllegalArgumentException::class.java else IllegalStateException::class.java
            assertThrows(expectedFailure) {
                writeLocalTextStaged(file, "edited", expectedContent = text)
            }
            assertArrayEquals(original, file.readBytes())
        }
        assertEquals(0, tools.writes)
        assertEquals(listOf(file.name), temp.root.list()!!.toList())
    }

    @Test fun originNeverUsesExtractedTextAsOverwriteSource() = runBlocking {
        val file = temp.newFile("document.PDF").apply { writeText("target") }
        val tools = LocalTools()
        assertTrue(tools.readFileFull(AITool("read_file_full", listOf(path(file)))).success)
        assertEquals(1, tools.extractions)
        val request = AITool("apply_file", listOf(
            path(file), ToolParameter("type", "overwrite"), ToolParameter("new", "edited"),
        ))
        assertFalse(tools.applyFile(request).last().success)
        assertEquals(1, tools.extractions)
        assertEquals(0, tools.writes)
        assertEquals("target", file.readText())
    }

    @Test fun originAcceptsLargeTextButRejectsExtraBytesAndInvalidExpectedUnicode() {
        val source = "x".repeat(1024 * 1024) + "中文"
        val file = temp.newFile("large.txt").apply { writeText(source) }
        assertEquals(source, readLocalPatchOriginal(file))
        for (prefix in listOf("", source.dropLast(1))) {
            assertThrows(IllegalStateException::class.java) {
                writeLocalTextStaged(file, "", expectedContent = prefix)
            }
        }
        assertThrows(CharacterCodingException::class.java) {
            writeLocalTextStaged(file, "", expectedContent = "\uD800")
        }
        assertEquals(source, file.readText())
        writeLocalTextStaged(file, "", expectedContent = source)
        assertEquals(0L, file.length())
        writeLocalTextStaged(file, "restored", expectedContent = "")
        assertEquals("restored", file.readText())
    }

    private fun staging() = temp.root.listFiles()!!.firstOrNull { it.name.startsWith(".kiyori-write-") }

    @Test fun concurrentSameSizeAndTimeEditSurvivesStaging() {
        val file = temp.newFile("original.txt").apply { writeText("old") }
        val path = file.toPath()
        val before = Files.readAttributes(path, BasicFileAttributes::class.java)
        var modified = false
        var commits = 0
        assertThrows(IllegalStateException::class.java) {
            writeLocalTextStaged(file, "replacement", expectedContent = "old", checkActive = {
                if (!modified && staging() != null) {
                    file.writeText("new")
                    Files.setLastModifiedTime(path, before.lastModifiedTime())
                    val after = Files.readAttributes(path, BasicFileAttributes::class.java)
                    assertEquals(before.fileKey(), after.fileKey())
                    assertEquals(before.size(), after.size())
                    assertEquals(before.lastModifiedTime(), after.lastModifiedTime())
                    modified = true
                }
            }, commit = { _, _ -> commits++ })
        }
        assertTrue(modified)
        assertEquals(0, commits)
        assertEquals("new", file.readText())
        assertNull(staging())
    }

    @Test fun concurrentCancellationPropagatesAndUnchangedOriginCommitsOnce() {
        val file = temp.newFile("original.txt").apply { writeText("old") }
        val cancelled = CancellationException("stop")
        assertSame(cancelled, assertThrows(CancellationException::class.java) {
            readLocalPatchOriginal(file) { throw cancelled }
        })
        var commits = 0
        assertSame(cancelled, assertThrows(CancellationException::class.java) {
            writeLocalTextStaged(file, "replacement", expectedContent = "old", checkActive = {
                if ((staging()?.length() ?: 0L) > 0L) throw cancelled
            }, commit = { _, _ -> commits++ })
        })
        assertEquals(0, commits)
        assertEquals("old", file.readText())
        assertNull(staging())
        writeLocalTextStaged(file, "replacement", expectedContent = "old", commit = { source, target ->
            commits++
            Files.move(source, target, REPLACE_EXISTING)
        })
        assertEquals(1, commits)
        assertEquals("replacement", file.readText())
        assertNull(staging())
    }
}
