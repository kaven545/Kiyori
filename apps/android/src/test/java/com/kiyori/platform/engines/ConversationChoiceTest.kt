package com.kiyori.platform.engines

import com.kiyori.platform.accounts.secure.RegistrationCipher
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ConversationChoiceTest {
    @Test fun componentChecksSurviveNavigationButNeverPackageReplacementOrRejection() {
        val ready = CompanionRuntimeProbeResult("pkg", com.kiyori.capability.engines.RuntimeInstallState.READY, installedAt = 123)
        val installed = ready.copy(state = com.kiyori.capability.engines.RuntimeInstallState.VERIFYING)
        assertEquals(ready, reconcileComponentProbe(ready, installed))
        val replaced = installed.copy(installedAt = 456)
        assertEquals(replaced, reconcileComponentProbe(ready, replaced))
        val rejected = installed.copy(state = com.kiyori.capability.engines.RuntimeInstallState.FAULTED)
        assertEquals(rejected, reconcileComponentProbe(ready, rejected))
    }

    @Test fun explicitWorkspacePathMustBeAbsoluteAndConfined() {
        for (path in listOf("", "/workspace", "/root/project", "/sdcard/Download/a b")) {
            assertTrue(path, com.kiyori.app.ai.shell.validWorkspacePreference(path))
        }
        for (path in listOf("relative", "/", "/dev/null", "/a/../b", "/sys", "/proc/1")) {
            assertFalse(path, com.kiyori.app.ai.shell.validWorkspacePreference(path))
        }
    }

    @Test fun composerUsesModelFirstAndKeepsEffort() {
        val codex = com.kiyori.capability.engines.EngineId.CODEX
        assertEquals("gpt-test · high", com.kiyori.ui.engines.composerModelLabel(codex, "Codex", "gpt-test", "high"))
        assertEquals("gpt-test", com.kiyori.ui.engines.composerModelLabel(codex, "Codex", "gpt-test", null))
        assertEquals("Codex", com.kiyori.ui.engines.composerModelLabel(codex, "Codex", null, null))
    }

    @get:Rule val root = TemporaryFolder()
    private val cipher = object : RegistrationCipher {
        override fun encrypt(aad: ByteArray, plaintext: ByteArray) = aad + plaintext
        override fun decrypt(aad: ByteArray, ciphertext: ByteArray): ByteArray {
            check(ciphertext.take(aad.size) == aad.toList())
            return ciphertext.copyOfRange(aad.size, ciphertext.size)
        }
    }

    @Test fun settingsAreBoundToChatRevisionAndRestoreGeneration() {
        val store = LocalEngineLinkStore(root.root, "test", cipher)
        val native = DefaultEnginePreference(configId = "cfg", modelIndex = 2, modelId = "local")
        val codex = DefaultEnginePreference("codex", "chatgpt_plan", "reg", modelId = "test", grantEpoch = 7)
        val selected = store.select("a/b", 0, native)
        store.select("b", 0, codex)
        assertEquals(selected, store.choice("a/b"))
        assertEquals(codex.copy(revision = 1), store.choice("b"))
        assertNull(store.readDefaultPreference().modelId)
        assertThrows(IllegalStateException::class.java) { store.select("b", 0, native) }
        assertEquals(2L, store.select("b", 1, native).revision)
        store.rotateRestoreGeneration()
        assertNull(store.choice("b"))
        assertNull(store.choice("a/b"))
    }

    @Test fun migratesV1CodexDefaultToKiyoriAndPreservesEmptyToolsAndBackup() {
        val store = LocalEngineLinkStore(root.root, "test", cipher)
        val v1Codex = DefaultEnginePreference(
            engineId = "codex",
            fundingKind = "chatgpt_plan",
            registrationId = "reg_1",
            modelId = "gpt-5.2-codex",
            tools = emptySet(),
            imageSourceMode = "codex_official",
            schemaVersion = 1,
        )
        store.saveDefaultPreference(v1Codex)

        val migratedRoot = store.readDefaultPreference()
        assertEquals(DefaultEnginePreference.CURRENT_SCHEMA_VERSION, migratedRoot.schemaVersion)
        // Normal new chats always default back to Kiyori after migration.
        assertEquals("kiyori", migratedRoot.engineId)
        // Explicit empty tools set is preserved and NEVER repopulated.
        assertTrue(migratedRoot.tools.isEmpty())
        assertTrue(migratedRoot.toolsExplicitlyConfigured)
        // Legacy codex_official stays decodable without inventing another provider.
        assertEquals("codex_official", migratedRoot.imageSourceMode)
        // Backup file exists for recovery.
        assertTrue(java.io.File(root.root, "default_pref.v1.bak.enc").isFile)
        // Codex preset preserved separately.
        val codexPreset = store.readEnginePreset("codex:default")
        assertNotNull(codexPreset)
        assertEquals("codex", codexPreset?.engineId)
        assertEquals("gpt-5.2-codex", codexPreset?.modelId)
        assertTrue(codexPreset?.tools?.isEmpty() == true)
    }
}
