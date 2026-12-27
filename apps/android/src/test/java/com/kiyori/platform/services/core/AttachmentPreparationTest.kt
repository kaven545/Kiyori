package com.kiyori.platform.services.core

import android.content.Context
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.tools.DirectoryListingData
import com.ai.assistance.operit.core.tools.FileContentData
import com.ai.assistance.operit.core.tools.FileExistsData
import com.ai.assistance.operit.core.tools.StringResultData
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.AttachmentInfo
import com.ai.assistance.operit.data.model.ToolParameter
import com.ai.assistance.operit.data.model.ToolResult
import com.kiyori.runtime.tools.AIToolHandler
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

class AttachmentPreparationTest {
    private val path = "/work/notes"
    private val metadata = FileExistsData(path, exists = true, size = 3, env = "linux")
    private val file = FileContentData(path, "new", 3, "linux")
    private val directory = DirectoryListingData(path, emptyList(), "linux")

    private suspend fun prepare(
        info: FileExistsData = metadata,
        read: (AITool) -> ToolResult,
    ) = prepareWorkspaceMention("/work/", "notes", "linux") { tool ->
        assertTrue(ToolParameter("path", path) in tool.parameters)
        assertTrue(ToolParameter("environment", "linux") in tool.parameters)
        if (tool.name == "file_exists") ToolResult(tool.name, true, info) else read(tool)
    }

    @Test
    fun emptyDirectoryAndEmptyFileNeedSuccessfulReads() = runBlocking {
        val info = metadata.copy(isDirectory = true)
        val empty = prepare(info) { tool ->
            assertEquals("list_files", tool.name)
            ToolResult(tool.name, true, directory)
        } as WorkspaceMention.Ready
        assertTrue(empty.content.endsWith("Directory entries:\n(empty)\n"))
        val blank = prepare { ToolResult(it.name, true, file.copy(content = "", size = 0)) }
        assertTrue((blank as WorkspaceMention.Ready).content.endsWith("File content:\n"))
        assertSame(WorkspaceMention.Rejected, prepare(info) { ToolResult(it.name, false, directory) })
        assertSame(WorkspaceMention.Rejected, prepare(info) { ToolResult(it.name, true, file) })
        assertSame(WorkspaceMention.Rejected, prepare(info) { throw IOException() })
    }

    @Test
    fun typedFailureAndMismatchedOriginsAreNotEvidenceOfARead() = runBlocking {
        assertSame(WorkspaceMention.Rejected, prepareWorkspaceMention("/work", "notes", "linux") {
            ToolResult(it.name, false, metadata)
        })
        val unexpectedRead: (AITool) -> ToolResult = { throw AssertionError("unexpected read") }
        assertSame(WorkspaceMention.Missing, prepare(metadata.copy(exists = false), unexpectedRead))
        assertSame(WorkspaceMention.Rejected, prepare(metadata.copy(path = "/other"), unexpectedRead))
        assertSame(WorkspaceMention.Rejected, prepare(metadata.copy(env = "android"), unexpectedRead))
        assertSame(WorkspaceMention.Rejected, prepare { ToolResult(it.name, false, file) })
        assertSame(WorkspaceMention.Rejected, prepare { ToolResult(it.name, true, StringResultData("")) })
        assertSame(WorkspaceMention.Rejected, prepare { ToolResult(it.name, true, file.copy(env = "android")) })
        assertSame(WorkspaceMention.Rejected, prepare { ToolResult(it.name, true, file.copy(path = "/other")) })
        assertSame(WorkspaceMention.Rejected, prepare { ToolResult("other", true, file) })
    }

    @Test
    fun aDisappearingFileDoesNotReplaceTheLastConfirmedAttachment() = runBlocking {
        val context = mock<Context>()
        whenever(context.getString(R.string.attachment_cannot_attach, "notes")).thenReturn("failed")
        val tools = mock<AIToolHandler>()
        val delegate = AttachmentDelegate(context, tools) { id, root, env ->
            id == "A" && root == "/work" && env == "linux"
        }
        delegate.setActiveDraftChat("A")
        val old = AttachmentInfo("workspace_mention:notes", "notes", "text/plain", 3, "old")
        delegate.addAttachments(listOf(old))
        var readable = false
        whenever(tools.executeTool(any())).thenAnswer {
            val name = it.getArgument<AITool>(0).name
            when {
                name == "file_exists" -> ToolResult(name, true, metadata)
                readable -> ToolResult(name, true, file)
                else -> ToolResult(name, false, StringResultData(""), "missing")
            }
        }
        delegate.attachWorkspaceMention("/work", "notes", "linux")
        assertEquals(listOf(old), delegate.attachments.value)
        readable = true
        delegate.attachWorkspaceMention("/work", "notes", "linux")
        assertTrue(delegate.attachments.value.single().content.endsWith("new"))
    }

    @Test
    fun switchingAwayAndBackOrRebindingInvalidatesAnInFlightRead() = runBlocking {
        val tools = mock<AIToolHandler>()
        var bound = true
        val delegate = AttachmentDelegate(mock(), tools) { _, _, _ -> bound }
        delegate.setActiveDraftChat("A")
        var change: () -> Unit = {
            delegate.setActiveDraftChat("B")
            delegate.setActiveDraftChat("A")
        }
        var reads = 0
        whenever(tools.executeTool(any())).thenAnswer {
            val name = it.getArgument<AITool>(0).name
            if (name == "file_exists") ToolResult(name, true, metadata) else {
                reads++
                change()
                ToolResult(name, true, file)
            }
        }
        delegate.attachWorkspaceMention("/work", "notes", "linux")
        change = { delegate.removeWorkspaceMentionAttachment("notes") }
        delegate.attachWorkspaceMention("/work", "notes", "linux")
        change = { bound = false }
        delegate.attachWorkspaceMention("/work", "notes", "linux")
        assertEquals(3, reads)
        assertTrue(delegate.getAttachmentsForChat("A").isEmpty())
        assertTrue(delegate.getAttachmentsForChat("B").isEmpty())
    }

    @Test
    fun onlyFilesOverOneMiBAreExplicitlyOmitted() = runBlocking {
        val limit = 1024L * 1024L
        for (size in listOf(limit - 1, limit)) {
            val result = prepare(metadata.copy(size = size)) {
                assertEquals("read_file_full", it.name)
                assertTrue(ToolParameter("text_only", "true") in it.parameters)
                ToolResult(it.name, true, file.copy(size = size))
            } as WorkspaceMention.Ready
            assertTrue(result.content.endsWith("new"))
        }
        val tooLarge = prepare(metadata.copy(size = limit + 1)) {
            throw AssertionError("oversized read")
        } as WorkspaceMention.Ready
        assertTrue(tooLarge.content.contains("File content omitted: 1048577"))
        val grew = prepare { ToolResult(it.name, true, file.copy(size = limit + 1)) }
        assertEquals(tooLarge.content, (grew as WorkspaceMention.Ready).content)
    }

    @Test
    fun truncatingAt32000NeverSplitsASurrogatePair() = runBlocking {
        val suffix = "\n\n[Content truncated: 32001 characters total, limit 32000]"
        val prefix = "x".repeat(32000 - suffix.length - 1)
        val text = prefix + "\uD83D\uDE00" + "y".repeat(suffix.length)
        val ready = prepare { ToolResult(it.name, true, file.copy(content = text)) } as WorkspaceMention.Ready
        val body = ready.content.substringAfter("File content:\n")
        assertEquals(prefix + suffix, body)
    }

    @Test
    fun cancellationIsNotARejectedOrEmptyFile() {
        assertThrows(CancellationException::class.java) {
            runBlocking { prepare { throw CancellationException() } }
        }
    }
}
