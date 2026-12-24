package com.kiyori.antigravityruntime

import com.kiyori.engine.ipc.SandboxStorageContract
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class AntigravitySandboxStorageTest {
    @get:Rule val temp = TemporaryFolder()

    @Test
    fun inspectExcludesCredentialsProtectsActiveSessionAndGcRespectsRetention() {
        val noBackup = temp.newFolder("no_backup")
        val cache = temp.newFolder("cache")
        val now = 1_750_000_000_000L

        // Protected credentials & identity files (MUST NEVER appear or be deleted)
        val identity = File(noBackup, "antigravity_identity.json").apply { writeText("""{"secret":true}""") }
        val oauth = File(noBackup, "official/.gemini/oauth_creds.json").apply {
            parentFile?.mkdirs()
            writeText("""{"refresh_token":"sensitive"}""")
        }

        // Active session workspace (protected from deletion)
        val activeWs = File(noBackup, "sessions/active01/empty-workspace").apply { mkdirs() }
        val activeFile = File(activeWs, "working.md").apply {
            writeText("in progress")
            setLastModified(now - 10L * 24 * 60 * 60 * 1000L)
        }

        // Old inactive session workspace (older than 7d -> auto GC eligible)
        val oldWs = File(noBackup, "sessions/old02/empty-workspace").apply { mkdirs() }
        val oldFile = File(oldWs, "report.html").apply {
            writeText("<html>old report</html>")
            setLastModified(now - 8L * 24 * 60 * 60 * 1000L)
        }

        // Recent brain artifact (2d old -> kept by auto GC, visible for rescue)
        val brainDir = File(noBackup, "official/.gemini/antigravity-cli/brain/sess_1").apply { mkdirs() }
        val recentBrain = File(brainDir, "chart.png").apply {
            writeBytes(ByteArray(128) { 1 })
            setLastModified(now - 2L * 24 * 60 * 60 * 1000L)
        }

        // Old temp file (30h old -> auto GC eligible)
        val oldTmp = File(cache, "tmp/stale.tmp").apply {
            parentFile?.mkdirs()
            writeText("stale temp")
            setLastModified(now - 30L * 60 * 60 * 1000L)
        }

        val storage = AntigravitySandboxStorage(noBackup, cache) { now }
        val snapshot = storage.inspect(activeWorkspace = activeWs, hasActiveTurn = false)

        // Credentials never appear
        assertFalse(snapshot.files.any { it.displayName.contains("identity") || it.displayName.contains("oauth") })
        assertTrue(snapshot.files.any { it.relativePath == "old02/report.html" && !it.inUse })
        assertTrue(snapshot.files.any { it.relativePath == "active01/working.md" && it.inUse })
        assertTrue(snapshot.files.any { it.bucketId == SandboxStorageContract.BUCKET_AGY_BRAIN && it.relativePath == "sess_1/chart.png" })

        // Path traversal out of bucket is strictly rejected
        assertNull(storage.openReadOnlyFd(activeWs, false, SandboxStorageContract.BUCKET_AGY_SESSIONS, "../antigravity_identity.json"))
        assertFalse(storage.deleteFile(activeWs, false, SandboxStorageContract.BUCKET_AGY_SESSIONS, "active01/working.md").accepted)
        assertTrue(activeFile.exists())

        // Automatic GC deletes >7d inactive workspace & >24h temp, preserving active, recent brain, and credentials
        val gc = storage.runAutomaticGc(activeWorkspace = activeWs, hasActiveTurn = false)
        assertTrue(gc.accepted)
        assertEquals(2, gc.deletedFiles)
        assertFalse(oldFile.exists())
        assertFalse(oldTmp.exists())
        assertTrue(activeFile.exists())
        assertTrue(recentBrain.exists())
        assertTrue(identity.exists())
        assertTrue(oauth.exists())
    }
}
