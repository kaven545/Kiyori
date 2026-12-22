package com.kiyori.codexruntime

import org.junit.Assert.*
import org.junit.Test

class RuntimePolicyTest {
    private class Child(private val status: Int, output: String, private var running: Boolean = false) : Process() {
        private val result = output.byteInputStream()
        override fun isAlive() = running
        override fun getInputStream() = result
        override fun getOutputStream() = java.io.ByteArrayOutputStream()
        override fun getErrorStream() = "sensitive local path".byteInputStream()
        override fun exitValue() = status
        override fun waitFor() = status
        override fun waitFor(time: Long, unit: java.util.concurrent.TimeUnit) = !running
        override fun destroy() { running = false }
    }

    @Test fun startupDistinguishesFailureAndRetriesWithCleanEnvironment() {
        val dir = java.nio.file.Files.createTempDirectory("probe").toFile()
        val exe = java.io.File(System.getProperty("java.home"), "bin/java" +
            if (System.getProperty("os.name").startsWith("Windows")) ".exe" else "")
        try {
            fun run(child: Child) = CodexStartup.check(exe, dir, "0.178.0") {
                assertEquals(setOf("HOME", "TMPDIR", "CODEX_HOME", "LANG"), it.environment().keys)
                assertEquals("--version", it.command().last())
                child
            }
            assertEquals("BINARY_NOT_BUNDLED", CodexStartup.check(null, dir, "0.178.0"))
            val stalled = Child(0, "", true)
            assertEquals("BINARY_TIMEOUT", run(stalled))
            assertFalse(stalled.isAlive)
            assertEquals("BINARY_EXIT_159", run(Child(159, "")))
            assertEquals("BINARY_VERSION_MISMATCH", run(Child(0, "codex-cli wrong")))
            assertEquals("READY", run(Child(0, "codex-cli 0.178.0")))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun scopedTunnelRejectsAlternateHostsCredentialsAndTruncation() {
        val valid = "CONNECT api.openai.com:443 HTTP/1.1\r\nProxy-Authorization: Basic test\r\n\r\n"
        assertTrue(CodexNetwork.accepts(valid, "Basic test"))
        assertFalse(CodexNetwork.accepts(valid, "Basic other"))
        assertFalse(CodexNetwork.accepts(valid.replace("com:", "com.example:"), "Basic test"))
        assertFalse(CodexNetwork.accepts(valid.dropLast(1), "Basic test"))
    }

    @Test fun managedProviderNeverInheritsPlanTokenOrCustomEndpoint() {
        val root = java.io.File("managed")
        val env = RuntimePolicy.buildIsolatedEnvironment(root, RuntimePolicy.MANAGED, "")
        assertFalse("ACCESS_TOKEN" in env)
        assertThrows(IllegalArgumentException::class.java) {
            RuntimePolicy.buildIsolatedEnvironment(root, RuntimePolicy.MANAGED, "invalid")
        }
        val args = RuntimePolicy.buildLaunchArguments("codex", RuntimePolicy.MANAGED)
        assertEquals(listOf("codex", "app-server", "--listen", "stdio://"), args)
        val config = RuntimePolicy.renderConfigToml(SessionPolicyOverride(nativeImages = true, webSearch = "live"))
        assertTrue("image_generation = true" in config)
        assertTrue("image_generation = false" in RuntimePolicy.renderConfigToml(SessionPolicyOverride()))
        assertTrue("standalone_web_search = false" in config)
    }

    @Test fun deviceLoginAndChatTunnelsAreExclusiveToManagedSessions() {
        for (host in listOf("auth.openai.com", "chatgpt.com")) {
            val head = "CONNECT $host:443 HTTP/1.1\r\nProxy-Authorization: Basic test\r\n\r\n"
            assertFalse(CodexNetwork.accepts(head, "Basic test"))
            assertEquals(host, CodexNetwork.target(head, "Basic test", true))
            assertNull(CodexNetwork.target(head.replace(host, "$host.example"), "Basic test", true))
            assertNull(CodexNetwork.target(head.replace("443", "80"), "Basic test", true))
            assertNull(CodexNetwork.target(head, "other", true))
        }
    }

    @Test fun onlyTextAndIsolatedPartitionsAreAllowed() {
        RuntimePolicy.validateOpenRequest("session", "cgpt_01", "chatgpt_plan", "L1")
        for (partition in listOf("..", ".", "../escape", "/outside")) {
            assertThrows(IllegalArgumentException::class.java) {
                RuntimePolicy.validateOpenRequest("session", partition, "chatgpt_plan", "L1")
            }
        }
        assertThrows(IllegalArgumentException::class.java) {
            RuntimePolicy.validateOpenRequest("session", "cgpt_01", "chatgpt_plan", "L2")
        }
    }

    @Test fun dynamicPolicySanitizesAndRendersSafeConfigToml() {
        val toml = RuntimePolicy.renderConfigToml(
            SessionPolicyOverride(
                approvalPolicy = "never",
                sandboxMode = "danger-full-access",
                webSearch = "live",
                codeMode = true,
            ),
        )
        assertTrue("""approval_policy = "never"""" in toml)
        assertTrue("""sandbox_mode = "danger-full-access"""" in toml)
        assertTrue("""web_search = "live"""" in toml)
        assertTrue("code_mode = true" in toml)
        assertTrue("""inherit = "none"""" in toml)

        val fallback = RuntimePolicy.sanitizePolicy(
            SessionPolicyOverride(approvalPolicy = "bogus", sandboxMode = "bogus", webSearch = "bogus"),
        )
        assertEquals("on-request", fallback.approvalPolicy)
        assertEquals("read-only", fallback.sandboxMode)
        assertEquals("disabled", fallback.webSearch)
    }

    @Test fun managedPluginConfigPersistsAcrossRestartsAndRejectsArbitraryTomlInjection() {
        val partitionDir = java.nio.file.Files.createTempDirectory("codex_part").toFile()
        try {
            RuntimePolicy.saveManagedPlugins(
                partitionDir,
                listOf(
                    ManagedPluginPolicyEntry("official.weather", enabled = true),
                    ManagedPluginPolicyEntry("bad]\n[features]\nshell_tool=true", enabled = true),
                    ManagedPluginPolicyEntry("../escape", enabled = true),
                    ManagedPluginPolicyEntry("sample.notes", enabled = false),
                ),
            )
            val loaded = RuntimePolicy.loadManagedPlugins(partitionDir)
            assertEquals(listOf("official.weather", "sample.notes"), loaded.map { it.pluginId })

            val toml = RuntimePolicy.renderConfigToml(SessionPolicyOverride(webSearch = "live"), loaded)
            assertTrue("""[plugins."official.weather"]""" in toml)
            assertTrue("enabled = true" in toml)
            assertTrue("""[plugins."sample.notes"]""" in toml)
            assertTrue("enabled = false" in toml)
            assertFalse("shell_tool=true" in toml)
            assertTrue("shell_tool = false" in toml)
            assertTrue("apps = false" in toml)
            assertTrue("""inherit = "none"""" in toml)
        } finally {
            partitionDir.deleteRecursively()
        }
    }
}
