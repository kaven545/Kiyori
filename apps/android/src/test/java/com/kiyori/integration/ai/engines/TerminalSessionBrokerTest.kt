package com.kiyori.integration.ai.engines

import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * B06-01 .. B06-04:
 * - Two chats sharing the same short prefix get completely isolated terminal handles
 * - Create failure returns CREATE_FAILED without firing commands at candidate shortName
 * - Physical cwd drift outside approved root is rejected
 * - Read-only / low-trust task without proven sandbox cannot run arbitrary shell commands
 * - Missing `rg` reports `ripgrepAvailable = false` with safe fallback guidance (no auto apt)
 */
class TerminalSessionBrokerTest {
    @Test(timeout = 5000) fun sameTerminalSerializesButNamedShellsCanOverlap() = runBlocking {
        val gate = TerminalCommandGate()
        val release = CompletableDeferred<Unit>()
        val first = async(start = CoroutineStart.UNDISPATCHED) { gate.run("c", "b", "") { release.await() } }
        val queued = async(start = CoroutineStart.UNDISPATCHED) { gate.run("c", "b", "") { "second" } }
        val cancelled = async(start = CoroutineStart.UNDISPATCHED) { gate.run("c", "b", "") { error("cancelled") } }
        cancelled.cancel()
        assertEquals("independent", gate.run("c", "b", "second") { "independent" })
        assertFalse(queued.isCompleted)
        release.complete(Unit)
        first.await()
        assertEquals("second", queued.await())
        assertTrue(gate.run("c", "b", "") { true })
    }

    @Test fun missingSearchInputIsNotMissingRipgrep() {
        assertFalse(reportsMissingRipgrep("rg: missing.txt: No such file or directory (os error 2)"))
        assertFalse(reportsMissingRipgrep("bash: nope: command not found"))
        assertTrue(reportsMissingRipgrep("bash: line 1: rg: command not found"))
        assertTrue(reportsMissingRipgrep("sh: rg: not found"))
    }


    @Test
    fun `B06-01 B06-02 B06-03 B06-04 isolates shared-prefix chats, blocks unisolated shell, detects cwd drift and missing rg`() = runBlocking {
        val seq = AtomicInteger(0)
        var failCreate = false
        val cwdByHandle = mutableMapOf<String, String>()
        val backend = object : TerminalBackendPort {
            override suspend fun createSession(shortName: String, workingDirectory: String): Result<String> {
                if (failCreate) return Result.failure(IllegalStateException("PTY_BUSY"))
                val id = "hdl_${seq.incrementAndGet()}"
                cwdByHandle[id] = workingDirectory
                return Result.success(id)
            }

            override suspend fun queryPhysicalCwd(backendHandleId: String): Result<String> =
                cwdByHandle[backendHandleId]?.let { Result.success(it) }
                    ?: Result.failure(IllegalStateException("NO_SUCH_SESSION"))

            override suspend fun probeRipgrepVersion(environmentKey: String): String? = null
            override suspend fun closeSession(backendHandleId: String): Boolean {
                cwdByHandle.remove(backendHandleId)
                return true
            }
        }

        val broker = TerminalSessionBroker(backend)
        val key1 = TerminalSessionPartitionKey("chat_prefix_AAA111", "b1", "ubuntu:local", "w_1", 1L, "subj", 1L)
        val key2 = TerminalSessionPartitionKey("chat_prefix_AAA222", "b2", "ubuntu:local", "w_1", 1L, "subj", 1L)

        // B06-01: Distinct handles even with identical chat prefix!
        val r1 = broker.acquireSession(key1, "/workspace/demo", isReadOnlyOrLowTrust = false) as TerminalSessionOutcome.Ready
        val r2 = broker.acquireSession(key2, "/workspace/demo", isReadOnlyOrLowTrust = false) as TerminalSessionOutcome.Ready
        val named = broker.acquireSession(key1.copy(sessionName = "side"), "/workspace/demo", false) as TerminalSessionOutcome.Ready
        assertNotEquals(r1.handle.backendHandleId, named.handle.backendHandleId)
        assertNotEquals(r1.handle.backendHandleId, r2.handle.backendHandleId)
        assertNotEquals(r1.handle.opaqueShortName, r2.handle.opaqueShortName)

        // B06-02: Physical cwd drift outside approved root rejects reuse!
        cwdByHandle[r1.handle.backendHandleId] = "/etc"
        val drifted = broker.acquireSession(key1, "/workspace/demo", isReadOnlyOrLowTrust = false)
        assertTrue(drifted is TerminalSessionOutcome.Failed)
        assertEquals(TerminalBrokerErrorCode.CWD_DRIFT_OUT_OF_ROOT, (drifted as TerminalSessionOutcome.Failed).code)

        // B06-02: Create failure fails cleanly instead of reusing candidate shortName
        failCreate = true
        val failedCreate = broker.acquireSession(key1, "/workspace/demo", isReadOnlyOrLowTrust = false)
        assertTrue(failedCreate is TerminalSessionOutcome.Failed)
        assertEquals(TerminalBrokerErrorCode.CREATE_FAILED, (failedCreate as TerminalSessionOutcome.Failed).code)
        failCreate = false

        // B06-03: Read-only task blocked from arbitrary unisolated shell execution
        val roDenied = broker.acquireSession(key1, "/workspace/demo", isReadOnlyOrLowTrust = true, hasProvenFilesystemSandbox = false)
        assertTrue(roDenied is TerminalSessionOutcome.Failed)
        assertEquals(TerminalBrokerErrorCode.UNISOLATED_SHELL_FORBIDDEN, (roDenied as TerminalSessionOutcome.Failed).code)

        // B06-04: Missing rg reports unavailable with guidance (never auto-installs)
        val rgProbe = broker.probeRipgrep("ubuntu:local")
        assertFalse(rgProbe.ripgrepAvailable)
        assertTrue(broker.missingRipgrepGuidance().contains("rg"))
    }
}
