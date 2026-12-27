package com.kiyori.feature.chat.details

import android.content.Context
import com.ai.assistance.operit.core.tools.BinaryFileContentData
import com.ai.assistance.operit.core.tools.DirectoryListingData
import com.ai.assistance.operit.core.tools.FileContentData
import com.ai.assistance.operit.core.tools.FileExistsData
import com.ai.assistance.operit.core.tools.StringResultData
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolResult
import com.ai.assistance.operit.ui.features.chat.webview.workspace.BackupManifest
import com.ai.assistance.operit.ui.features.chat.webview.workspace.WorkspaceBackupManager
import com.kiyori.data.engines.WorkspaceGrantStore
import com.kiyori.feature.chat.webview.workspace.WorkspacePreviewRefreshBus
import com.kiyori.runtime.tools.AIToolHandler
import java.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

class WorkspaceSnapshotProofTest {
    private class Fixture(
        val original: ByteArray? = "old".toByteArray(),
        legacy: Boolean = false,
        val env: String? = "linux",
    ) {
        private val root = "/workspace/fixture"
        private val file = "note.txt"
        private val target = "$root/$file"
        private val dir = "$root/.backup/chats/chat"
        private val state = "$dir/current_state.json"
        private val hash = original?.let { WorkspaceGrantStore.sha256Hex(it) }
        private val objectPath = if (legacy) "$root/.backup/objects/$hash" else "$root/.backup/objects/${hash?.take(2)}/$hash"
        private val baseline = BackupManifest(1L, if (hash == null) emptyMap() else mapOf(file to hash))
        var archive = original
        var disk: ByteArray? = "new".toByteArray()
        var current = BackupManifest(2L, mapOf(file to WorkspaceGrantStore.sha256Hex(checkNotNull(disk))))
        var readBack: () -> ByteArray? = { disk }
        var ignoreDelete = false
        val events = mutableListOf<String>()
        private val tools = mock<AIToolHandler>()
        private val manager = WorkspaceBackupManager(mock<Context>(), lazyOf(tools))

        init {
            whenever(tools.executeTool(any())).thenAnswer { execute(it.getArgument(0)) }
        }

        private fun execute(tool: AITool): ToolResult {
            val params = tool.parameters.associate { it.name to it.value }
            assertEquals(env, params["environment"])
            val path = params.getValue("path")
            val label = env ?: "android"
            val data = when (tool.name) {
                "file_exists" -> FileExistsData(path, when (path) {
                    dir, state -> true
                    objectPath -> archive != null
                    target -> disk != null
                    else -> false
                }, isDirectory = path == dir, env = label)
                "list_files" -> DirectoryListingData(dir, listOf(
                    DirectoryListingData.FileEntry("1.json", false, 1L, "", "")
                ), label)
                "read_file_full" -> {
                    val text = Json.encodeToString(if (path == state) current else baseline)
                    FileContentData(path, text, text.length.toLong(), label)
                }
                "read_file_binary" -> {
                    val bytes = when (path) {
                        objectPath -> archive
                        target -> {
                            if (original != null && "write" !in events) {
                                events += "read-before"
                                disk
                            } else {
                                events += "read-target"
                                readBack()
                            }
                        }
                        else -> error("Unexpected read")
                    } ?: return ToolResult(tool.name, false, StringResultData(""))
                    BinaryFileContentData(path, Base64.getEncoder().encodeToString(bytes), bytes.size.toLong(), label)
                }
                "make_directory" -> {
                    events += "mkdir"
                    StringResultData("")
                }
                "write_file_binary" -> {
                    assertEquals(target, path)
                    events += "write"
                    disk = Base64.getDecoder().decode(params.getValue("base64Content"))
                    StringResultData("")
                }
                "delete_file" -> {
                    assertEquals(target, path)
                    events += "delete"
                    if (!ignoreDelete) disk = null
                    StringResultData("")
                }
                "write_file" -> {
                    assertEquals(state, path)
                    events += "manifest"
                    current = Json.decodeFromString(params.getValue("content"))
                    StringResultData("")
                }
                else -> error("Unexpected tool: ${tool.name}")
            }
            return ToolResult(tool.name, true, data)
        }

        suspend fun preview() = manager.readSessionBaselineText(root, env, "chat", file)

        suspend fun restore(): Boolean = coroutineScope {
            val observer = launch(Dispatchers.Unconfined, CoroutineStart.UNDISPATCHED) {
                WorkspacePreviewRefreshBus.events.collect { event ->
                    if (event.workspacePath == root && event.workspaceEnv == env && event.source == "revert_file") {
                        assertEquals(listOf(target), event.affectedPaths)
                        events += "refresh"
                    }
                }
            }
            try {
                manager.revertFileToSessionBaseline(root, env, "chat", file)
            } finally {
                observer.cancelAndJoin()
            }
        }
    }

    @Test fun bothLayoutsVerifyBytesBeforePublishingExactlyOnce() = runTest {
        val text = "\uFEFF原文\r\n"
        for (legacy in listOf(false, true)) {
            val fixture = Fixture(text.toByteArray(), legacy, if (legacy) null else "repo:fixture")
            assertEquals(text, fixture.preview())
            assertTrue(fixture.restore())
            assertArrayEquals(text.toByteArray(), fixture.disk)
            assertEquals(WorkspaceGrantStore.sha256Hex(text.toByteArray()), fixture.current.files["note.txt"])
            assertEquals(listOf("read-before", "write", "read-target", "manifest", "refresh"), fixture.events)
        }
    }

    @Test fun missingOrSameLengthDamagedObjectsNeverTouchTheTarget() = runTest {
        for (legacy in listOf(false, true)) {
            for (bad in listOf(null, "bad".toByteArray())) {
                val fixture = Fixture(legacy = legacy).apply { archive = bad }
                assertTrue(runCatching { fixture.preview() }.exceptionOrNull() is IllegalStateException)
                assertTrue(runCatching { fixture.restore() }.exceptionOrNull() is IllegalStateException)
                assertTrue(fixture.events.isEmpty())
                assertArrayEquals("new".toByteArray(), fixture.disk)
                assertArrayEquals(bad, fixture.archive)
            }
        }
    }

    @Test fun validNonTextArchivesRestoreVerbatimWithoutReplacementCharacters() = runTest {
        for (legacy in listOf(false, true)) {
            for (bytes in listOf(byteArrayOf(0xC3.toByte(), 0x28), byteArrayOf(65, 0, 66))) {
                val fixture = Fixture(bytes, legacy)
                assertNull(fixture.preview())
                assertTrue(fixture.restore())
                assertArrayEquals(bytes, fixture.disk)
            }
        }
    }

    @Test fun externalWritesAndDeletionsAreNotReplacedBySessionSnapshots() = runTest {
        for (externallyChanged in listOf("ext".toByteArray(), null)) {
            val fixture = Fixture().apply { disk = externallyChanged }
            val before = fixture.current
            assertTrue(runCatching { fixture.restore() }.exceptionOrNull() is IllegalStateException)
            assertArrayEquals(externallyChanged, fixture.disk)
            assertEquals(before, fixture.current)
            assertTrue(fixture.events.all { it == "read-before" })
        }
        val recreated = Fixture().apply { current = BackupManifest(2L, emptyMap()) }
        assertTrue(runCatching { recreated.restore() }.exceptionOrNull() is IllegalStateException)
        assertArrayEquals("new".toByteArray(), recreated.disk)
        assertEquals(listOf("mkdir"), recreated.events)
        val removed = Fixture().apply { current = BackupManifest(2L, emptyMap()); disk = null }
        assertTrue(removed.restore())
        assertArrayEquals(removed.original, removed.disk)
        assertEquals(listOf("mkdir", "write", "read-target", "manifest", "refresh"), removed.events)
    }

    @Test fun failedOrDifferentReadBackIsUnconfirmedAndNeverRetried() = runTest {
        for (actual in listOf(null, "new".toByteArray(), "bad".toByteArray())) {
            val fixture = Fixture().apply { readBack = { actual } }
            val previous = fixture.current
            val error = runCatching { fixture.restore() }.exceptionOrNull()
            assertTrue(error is IllegalStateException && error.message.orEmpty().contains("无法确认"))
            assertEquals(listOf("read-before", "write", "read-target"), fixture.events)
            assertEquals(previous, fixture.current)
            assertArrayEquals(fixture.original, fixture.archive)
        }
    }

    @Test fun cancellationAfterWriteDoesNotPublishSuccess() = runTest {
        val fixture = Fixture().apply { readBack = { throw CancellationException("cancel") } }
        assertTrue(runCatching { fixture.restore() }.exceptionOrNull() is CancellationException)
        assertEquals(listOf("read-before", "write", "read-target"), fixture.events)
    }

    @Test fun changedManifestDuringReadBackCannotBeOverwritten() = runTest {
        val newer = BackupManifest(3L, mapOf("note.txt" to "d".repeat(64)))
        val fixture = Fixture().apply {
            readBack = {
                current = newer
                disk
            }
        }
        assertTrue(runCatching { fixture.restore() }.exceptionOrNull() is IllegalStateException)
        assertEquals(newer, fixture.current)
        assertEquals(listOf("read-before", "write", "read-target"), fixture.events)
    }

    @Test fun onlyTrackedUnchangedAdditionsAreRemovedAndAbsenceMustBeConfirmed() = runTest {
        val unknown = Fixture(null).apply { current = BackupManifest(2L, emptyMap()) }
        assertFalse(unknown.restore())
        assertTrue(unknown.events.isEmpty())
        val changed = Fixture(null).apply { disk = "bad".toByteArray() }
        assertTrue(runCatching { changed.restore() }.exceptionOrNull() is IllegalStateException)
        assertEquals(listOf("read-target"), changed.events)
        val retained = Fixture(null).apply { ignoreDelete = true }
        assertTrue(runCatching { retained.restore() }.exceptionOrNull() is IllegalStateException)
        assertEquals(listOf("read-target", "delete"), retained.events)
        val removed = Fixture(null)
        assertTrue(removed.restore())
        assertTrue(removed.current.files.isEmpty())
        assertEquals(listOf("read-target", "delete", "manifest", "refresh"), removed.events)
    }
}
