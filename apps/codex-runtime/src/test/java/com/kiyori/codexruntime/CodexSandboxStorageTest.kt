package com.kiyori.codexruntime

import com.kiyori.engine.ipc.SandboxStorageContract
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class CodexSandboxStorageTest {
    @get:Rule val temp = TemporaryFolder()

    @Test
    fun inspectAndCleanupProtectCodexHomeCredentialsAndActivePartition() {
        val noBackup = temp.newFolder("no_backup")
        val cache = temp.newFolder("cache")
        val now = 1_750_000_000_000L

        val activePartition = File(noBackup, "codex_managed/part_active").apply { mkdirs() }
        val activeCred = File(activePartition, "codex_home/auth.json").apply {
            parentFile?.mkdirs()
            writeText("""{"token":"secret"}""")
        }
        val activeWorkFile = File(activePartition, "work/scratch.txt").apply {
            parentFile?.mkdirs()
            writeText("busy")
            setLastModified(now - 9L * 24 * 60 * 60 * 1000L)
        }

        val idlePartition = File(noBackup, "codex_managed/part_idle").apply { mkdirs() }
        val idleCred = File(idlePartition, "codex_home/auth.json").apply {
            parentFile?.mkdirs()
            writeText("""{"token":"secret2"}""")
        }
        val idleWorkFile = File(idlePartition, "work/generated.md").apply {
            parentFile?.mkdirs()
            writeText("# Hello")
            setLastModified(now - 10L * 24 * 60 * 60 * 1000L)
        }
        val idleTmpFile = File(idlePartition, "tmp/old.log").apply {
            parentFile?.mkdirs()
            writeText("log")
            setLastModified(now - 26L * 60 * 60 * 1000L)
        }

        val storage = CodexSandboxStorage(noBackup, cache) { now }
        val snapshot = storage.inspect(activePartitionRoot = activePartition)

        assertFalse(snapshot.files.any { it.displayName == "auth.json" })
        assertTrue(snapshot.files.any { it.relativePath == "managed/part_idle/generated.md" && !it.inUse })
        assertTrue(snapshot.files.any { it.relativePath == "managed/part_active/scratch.txt" && it.inUse })

        // Cannot delete active partition file
        val delActive = storage.deleteFile(activePartition, SandboxStorageContract.BUCKET_CODEX_WORK, "managed/part_active/scratch.txt")
        assertFalse(delActive.accepted)
        assertEquals("SESSION_IN_USE", delActive.errorCode)

        // Full cleanup of all buckets removes idle work & tmp, never touches credentials or active work
        val cleaned = storage.cleanup(
            activePartitionRoot = activePartition,
            bucketIds = emptySet(),
            olderThanMs = 0L,
        )
        assertTrue(cleaned.accepted)
        assertEquals(2, cleaned.deletedFiles)
        assertFalse(idleWorkFile.exists())
        assertFalse(idleTmpFile.exists())
        assertTrue(activeWorkFile.exists())
        assertTrue(activeCred.exists())
        assertTrue(idleCred.exists())
    }
}
