package com.kiyori.runtime.tools.system

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TerminalSharedWorkspaceGitTrustTest {
    private val expectedEntries = listOf(
        "/sdcard/Download/Kiyori/workspace",
        "/sdcard/Download/Kiyori/workspace/*",
        "/storage/emulated/0/Download/Kiyori/workspace",
        "/storage/emulated/0/Download/Kiyori/workspace/*",
    )

    @Test
    fun trustedEntriesCoverOnlyBothWorkspaceMountsAndTheirSubtrees() {
        assertEquals(expectedEntries, kiyoriSharedWorkspaceGitTrustEntries())
        for (entry in kiyoriSharedWorkspaceGitTrustEntries()) {
            assertTrue(entry, KIYORI_SHARED_WORKSPACE_GIT_TRUST_ROOTS.any { root -> entry == root || entry == "$root/*" })
            assertFalse("Global or broader wildcard must never be trusted: $entry", entry == "*" || entry.endsWith("/Download/*"))
        }
    }

    @Test
    fun setupIsSilentBestEffortAndAddsOnlyMissingExactEntries() {
        val setup = buildKiyoriSharedWorkspaceGitTrustSetup()
        for (entry in expectedEntries) {
            assertTrue("Missing quoted entry $entry in $setup", setup.contains("'$entry'"))
        }
        assertTrue(setup.contains("command -v git >/dev/null 2>&1"))
        assertTrue(setup.contains("git config --global --get-all safe.directory 2>/dev/null | grep -Fxq -- \"\$__kiyori_safe_dir\" || git config --global --add safe.directory \"\$__kiyori_safe_dir\""))
        assertTrue("Setup output must be suppressed and its failure neutralized", setup.endsWith("done; fi ) >/dev/null 2>&1 || :;"))
        assertTrue("Setup must run in a subshell so it cannot leak variables into the session", setup.startsWith("( if command -v git"))
        // 只允许 grep 的字面查重和 workspace 子树的 `/*` 后缀；不得出现信任一切的 safe.directory=*。
        assertFalse(setup.contains("safe.directory=*"))
        assertFalse(setup.contains("add safe.directory '*'"))
        assertFalse(setup.contains("add safe.directory \"*\""))
        assertFalse(setup.contains("Download/*"))
    }

    @Test
    fun localSessionInitializationPrependsSetupWithoutChangingBaseCommandOrFailureStatus() {
        val baseCommand = "mkdir -p -- '/workspace/chat' && cd -- '/workspace/chat'"
        val local = withKiyoriSharedWorkspaceGitTrust(baseCommand, applySharedWorkspaceGitTrust = true)
        val setup = buildKiyoriSharedWorkspaceGitTrustSetup()

        assertEquals("$setup $baseCommand", local)
        assertTrue("Base initialization runs last so its exit status is preserved", local.endsWith("|| :; $baseCommand"))
        assertFalse("Setup must not short-circuit the base command", local.contains("|| :; &&"))

        // SSH 会话不写本地共享存储的信任配置。
        assertEquals(baseCommand, withKiyoriSharedWorkspaceGitTrust(baseCommand, applySharedWorkspaceGitTrust = false))
    }
}
