package com.kiyori.data.backup

import com.ai.assistance.operit.data.backup.isSupportedSnapshotPackageName
import com.ai.assistance.operit.data.backup.isGitHubCredentialSnapshotEntry
import java.io.File
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BackupCompatibilityAndAtomicityTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun `GitHub credentials and temporary files cannot be exported or restored`() {
        for (prefix in listOf("payload/files/datastore/", "payload/datastore/")) {
            for (suffix in listOf("", ".tmp", ".bak")) {
                assertTrue(isGitHubCredentialSnapshotEntry("${prefix}github_auth_preferences.preferences_pb$suffix"))
            }
        }
        assertFalse(isGitHubCredentialSnapshotEntry("payload/files/datastore/user_preferences.preferences_pb"))
        assertFalse(isGitHubCredentialSnapshotEntry("payload/external_files/datastore/github_auth_preferences.preferences_pb"))
        assertFalse(isGitHubCredentialSnapshotEntry("payload/datastore/github_auth_preferences_notes.txt"))
    }

    @Test
    fun `snapshot package whitelist accepts Kiyori and explicit Operit variants`() {
        assertTrue(isSupportedSnapshotPackageName("com.kiyori"))
        assertTrue(isSupportedSnapshotPackageName("com.kiyori.android"))
        assertTrue(isSupportedSnapshotPackageName("com.kiyori.android.clone"))
        assertTrue(isSupportedSnapshotPackageName("com.kiyori.clone"))
        assertFalse(isSupportedSnapshotPackageName("com.kiyori.androidmalicious"))
        assertFalse(isSupportedSnapshotPackageName("com.kiyori.unrelated"))
        assertFalse(isSupportedSnapshotPackageName("com.kiyori.flutter"))
        assertFalse(isSupportedSnapshotPackageName("com.kiyori.flutter.clone"))
        assertTrue(isSupportedSnapshotPackageName("com.ai.assistance.operit"))
        assertTrue(isSupportedSnapshotPackageName("com.ai.assistance.operit.debug"))
        assertFalse(isSupportedSnapshotPackageName("com.ai.assistance.operitmalicious"))
        assertFalse(isSupportedSnapshotPackageName("com.example.operit"))
    }

    @Test
    fun `atomic replacement overwrites an existing database in one move`() {
        val root = temporaryFolder.newFolder()
        val staged = File(root, "app_database.restore.tmp").apply { writeText("restored") }
        val current = File(root, "app_database").apply { writeText("existing") }

        atomicallyReplaceDatabaseFile(staged, current)

        assertEquals("restored", current.readText())
        assertFalse(staged.exists())
    }

    @Test
    fun `replacement failure does not delete current target`() {
        val root = temporaryFolder.newFolder()
        val staged = File(root, "app_database.restore.tmp").apply { writeText("restored") }
        val current = File(root, "app_database").apply {
            mkdirs()
            File(this, "sentinel").writeText("existing")
        }

        assertThrows(IOException::class.java) {
            atomicallyReplaceDatabaseFile(staged, current)
        }

        assertEquals("existing", File(current, "sentinel").readText())
    }
}
