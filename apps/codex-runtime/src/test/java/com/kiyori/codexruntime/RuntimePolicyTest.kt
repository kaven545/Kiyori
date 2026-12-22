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
}
