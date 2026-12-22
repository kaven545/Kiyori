package com.kiyori.platform.engines

import com.kiyori.capability.engines.RuntimeInstallState
import com.kiyori.engine.ipc.CodexIssue
import com.kiyori.engine.ipc.RuntimeHello
import org.junit.Assert.*
import org.junit.Test

class RuntimeDiagnosticsTest {
    private val valid = RuntimeHello(
        1, 0, "codex-app-server", "0.1.0", "0.178.0",
        "7ff933f0b2690465848c50d69e18ee2a3064a62491793be3c38dd19f9c2d1224",
        13L, true, "READY", listOf("text"),
    )

    @Test fun exactHandshakeSupportsPriorMinorAndRejectsIncompatiblePeers() {
        assertNull(handshakeIssue(valid))
        assertNull(handshakeIssue(valid.copy(contractMinor = 1)))
        assertEquals(CodexIssue.CLI_VERSION_MISMATCH, handshakeIssue(valid.copy(cliVersion = "0.1")))
        assertEquals(CodexIssue.SCHEMA_MISMATCH, handshakeIssue(valid.copy(protocolSchemaDigest = "unknown")))
        assertEquals(CodexIssue.RUNTIME_ID_MISMATCH, handshakeIssue(valid.copy(runtimeId = "unknown")))
        assertEquals(CodexIssue.INCOMPATIBLE_CONTRACT_MAJOR, handshakeIssue(valid.copy(contractMajor = 2)))
        assertEquals(RuntimeInstallState.INCOMPATIBLE_VERSION, failedProbe(CodexIssue.CLI_VERSION_MISMATCH))
        assertEquals(RuntimeInstallState.FAULTED, failedProbe(CodexIssue.BIND_TIMEOUT))
    }

    @Test fun displayAndCopyUseTheSameSafeStageAndCode() {
        val result = CompanionRuntimeProbeResult("host", RuntimeInstallState.FAULTED)
        listOf("PACKAGE_DISABLED", "BIND_PERMISSION_DENIED", "BIND_TIMEOUT", "HELLO_REJECTED", "BINARY_EXIT_159")
            .forEachIndexed { index, code ->
                val probe = result.copy(diagnosticCode = code)
                assertEquals(index + 1, probe.issue?.stage)
                assertEquals(code, probe.issue?.code)
                assertEquals(code, probe.safeReport(37, "arm64-v8a").lines().last())
            }
        assertEquals("PROBE_FAILED", result.copy(diagnosticCode = "private").issue?.code)
        assertNull(result.copy(state = RuntimeInstallState.READY).issue)
    }

    @Test fun onlyKnownBinaryCodesCanReachTheReport() {
        val failure = CompanionRuntimeProbeResult("host", RuntimeInstallState.FAULTED,
            companionVersion = "secret", cliVersion = "not a version", diagnosticCode = "BINARY_EXIT_159")
        val report = failure.safeReport(37, "arm64-v8a")
        assertTrue(report.contains("BINARY_EXIT_159"))
        assertFalse(report.contains("secret"))
        assertFalse(report.contains("not a version"))
        for (bad in listOf("BINARY_EXIT_1234", "secret", "BIND_TIMEOUT", "READY", "BINARY_EXIT_1\\nsecret")) {
            assertEquals("BINARY_START_FAILED", CodexIssue.binaryFailure(bad))
            assertFalse(failure.copy(diagnosticCode = bad).safeReport(37, "arm64-v8a").contains("secret"))
        }
    }
}
