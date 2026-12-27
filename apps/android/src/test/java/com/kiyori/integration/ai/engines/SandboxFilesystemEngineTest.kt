package com.kiyori.integration.ai.engines

import com.kiyori.engine.ipc.SandboxBucketRoot
import com.kiyori.engine.ipc.SandboxBucketSpec
import com.kiyori.engine.ipc.SandboxDirEntry
import com.kiyori.engine.ipc.SandboxDirListing
import com.kiyori.engine.ipc.SandboxFilesystemContract
import com.kiyori.engine.ipc.SandboxFilesystemEngine
import com.kiyori.engine.ipc.SandboxStorageContract
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SandboxFilesystemEngineTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun hierarchicalBrowsingAndMutationsRespectVirtualRootAndActiveProtection() {
        val activeDir = tempFolder.newFolder("active_work")
        val idleDir = tempFolder.newFolder("idle_work")
        val secretDir = tempFolder.newFolder("codex_home_secret")
        File(activeDir, "running.txt").writeText("busy")
        File(idleDir, "note.md").writeText("# hello")
        File(secretDir, "auth.json").writeText("{\"token\":\"secret\"}")

        val specs = listOf(
            SandboxBucketSpec(
                bucketId = SandboxStorageContract.BUCKET_CODEX_WORK,
                label = "沙箱工作目录",
                description = "work",
                listUserFiles = true,
                defaultRetentionMs = SandboxStorageContract.DEFAULT_WORKSPACE_RETENTION_MS,
                roots = listOf(
                    SandboxBucketRoot(rootDir = activeDir, prefix = "managed/active", inUse = true),
                    SandboxBucketRoot(rootDir = idleDir, prefix = "managed/idle", inUse = false),
                ),
            ),
        )

        // Root lists bucket directories only (credentials unreachable)
        val rootListing = SandboxFilesystemEngine.listDir(specs, "/")
        assertTrue(rootListing.accepted)
        assertEquals(listOf("sandbox_work"), rootListing.entries.map { it.name })

        // Virtual prefix navigation
        val bucketListing = SandboxFilesystemEngine.listDir(specs, "/sandbox_work")
        assertEquals(listOf("managed"), bucketListing.entries.map { it.name })

        val managedListing = SandboxFilesystemEngine.listDir(specs, "/sandbox_work/managed")
        assertEquals(listOf("active", "idle"), managedListing.entries.map { it.name })

        // Traversal attempt rejected
        assertNull(SandboxFilesystemContract.normalizeVirtualPath("/sandbox_work/../../codex_home_secret/auth.json"))
        val badList = SandboxFilesystemEngine.listDir(specs, "/sandbox_work/../codex_home_secret")
        assertFalse(badList.accepted)

        // Active session directory is read-only protected
        val activeDelete = SandboxFilesystemEngine.delete(specs, "/sandbox_work/managed/active/running.txt", recursive = false)
        assertFalse(activeDelete.accepted)
        assertEquals("SESSION_IN_USE", activeDelete.errorCode)

        // Top-level virtual container cannot be deleted
        val rootDelete = SandboxFilesystemEngine.delete(specs, "/sandbox_work", recursive = true)
        assertFalse(rootDelete.accepted)
        assertEquals("READ_ONLY_CONTAINER", rootDelete.errorCode)

        // Idle partition supports full mkdir, rename, and delete
        val mkdirRes = SandboxFilesystemEngine.mkdir(specs, "/sandbox_work/managed/idle/docs")
        assertTrue(mkdirRes.accepted)
        assertTrue(File(idleDir, "docs").isDirectory)

        val renameRes = SandboxFilesystemEngine.rename(
            specs,
            "/sandbox_work/managed/idle/note.md",
            "/sandbox_work/managed/idle/docs/renamed.md",
        )
        assertTrue(renameRes.accepted)
        assertTrue(File(idleDir, "docs/renamed.md").isFile)

        val statRenamed = SandboxFilesystemEngine.statPath(specs, "/sandbox_work/managed/idle/docs/renamed.md")
        assertTrue(statRenamed.accepted && statRenamed.exists && !statRenamed.isDirectory && statRenamed.writable)

        val delRes = SandboxFilesystemEngine.delete(specs, "/sandbox_work/managed/idle/docs", recursive = true)
        assertTrue(delRes.accepted)
        assertFalse(File(idleDir, "docs").exists())
    }

    @Test
    fun jsonRoundTripsPreserveEntriesAndErrors() {
        val dir = SandboxFilesystemEngine.listDir(emptyList(), "/")
        val decoded = SandboxFilesystemContract.decodeDirListing(SandboxFilesystemContract.encodeDirListing(dir))
        assertEquals(dir, decoded)
    }

    private fun entry(name: String) = SandboxDirEntry(
        name = name, isDirectory = false, sizeBytes = 12L, lastModifiedMs = 34L, inUse = true, writable = false,
    )

    private fun checkedReply(input: SandboxDirListing): SandboxDirListing {
        val json = SandboxFilesystemContract.encodeDirListing(input)
        val bytes = (4 + 4 + (json.length + 1) * 2 + 3) and -4
        assertTrue(bytes <= 128 * 1024)
        return requireNotNull(SandboxFilesystemContract.decodeDirListing(json))
    }

    @Test
    fun exactParcelBoundaryIncludesPathQuotesSurrogatesAndArraySeparators() {
        val base = SandboxDirListing(
            accepted = true,
            path = "/目录/引号\"与📁",
            entries = listOf(entry("前\"后"), entry("换\n行"), entry("文📄件")),
            truncated = true,
        )
        val fixed = SandboxFilesystemContract.encodeDirListing(base).length
        val padding = "a".repeat((128 * 1024 - 8) / 2 - 1 - fixed)
        fun padded(extra: String) = base.copy(
            entries = base.entries.dropLast(1) + entry(base.entries.last().name + padding + extra),
        )
        val full = padded("")
        assertEquals(full, checkedReply(full))
        val refused = checkedReply(padded("a"))
        assertFalse(refused.accepted)
        assertTrue(refused.entries.isEmpty())
        assertTrue(refused.truncated)
        assertEquals(base.path, refused.path)
        assertEquals("SANDBOX_FILE_TOO_LARGE", refused.errorCode)
    }

    @Test
    fun jsonEscapingAloneCanExhaustTheBudgetWithoutChangingTheEntryCount() {
        fun listing(character: String) = SandboxDirListing(
            accepted = true, path = "/目录",
            entries = List(180) { entry(it.toString() + character.repeat(220)) },
        )
        val plain = listing("首")
        assertEquals(plain, checkedReply(plain))
        val escaped = listing("\"")
        assertEquals(plain.entries.size, escaped.entries.size)
        val refused = checkedReply(escaped)
        assertEquals(SandboxDirListing(false, "/目录", errorCode = "SANDBOX_FILE_TOO_LARGE"), refused)
    }

    @Test
    fun longDirectoryAndOversizedSingleNameNeverReturnAPartialSuccess() {
        val count = SandboxFilesystemContract.MAX_DIR_ENTRIES
        assertEquals(2000, count)
        for (entries in listOf(
            List(count) { entry(it.toString() + "x".repeat(200)) },
            List(count + 1) { entry(it.toString()) },
            listOf(entry("small"), entry("x".repeat(128 * 1024))),
        )) {
            val refused = checkedReply(SandboxDirListing(true, "/", entries))
            assertFalse(refused.accepted)
            assertTrue(refused.entries.isEmpty())
            assertFalse(refused.truncated)
            assertEquals("SANDBOX_FILE_TOO_LARGE", refused.errorCode)
        }
    }

    @Test
    fun rejectedRepliesRemainBoundedAndPreserveEpochOrPathFailure() {
        for (code in listOf("HOST_EPOCH_MISMATCH", "INVALID_PATH", "NOT_FOUND", "NOT_A_DIRECTORY")) {
            val error = SandboxDirListing(false, "/目录", errorCode = code)
            assertEquals(error, checkedReply(error))
            assertEquals(error.copy(path = "/"), checkedReply(error.copy(path = "\"".repeat(40_000))))
        }
        val oversized = checkedReply(SandboxDirListing(false, "/", errorCode = "\n".repeat(40_000)))
        assertFalse(oversized.accepted)
        assertEquals("SANDBOX_FILE_TOO_LARGE", oversized.errorCode)
    }
}
