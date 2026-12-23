package com.kiyori.runtime.engines.codex

import com.kiyori.capability.engines.RunId
import com.kiyori.platform.accounts.secure.RegistrationCipher
import com.kiyori.platform.engines.LocalEngineLinkStore
import com.kiyori.platform.engines.LocalRunLink
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Covers J03, J04, J07, S06:
 * - Dual-channel TurnStartCorrelator (RPC reply first, notification first, duplicate idempotent,
 *   contradictory ID conflict, late reply after terminal).
 * - Two-phase staged run link candidate commit/promotion/discard and crash recovery via commitTxnId.
 * - Distinct real hostEpoch vs policyRevision vs restoreGeneration.
 */
class TurnStartCorrelatorAndStagedLinkTest {

    private class TestCipher : RegistrationCipher {
        override fun encrypt(aad: ByteArray, plaintext: ByteArray): ByteArray = plaintext
        override fun decrypt(aad: ByteArray, ciphertext: ByteArray): ByteArray = ciphertext
    }

    @Test
    fun `J04 rpc reply first then matching notification is idempotent`() {
        val corr = TurnStartCorrelator("sess-1", RunId("run-1"), "thr-1")
        val first = corr.onRpcStartResponse("turn-42")
        assertTrue(first is TurnCorrelationOutcome.FirstBound)
        assertEquals("turn-42", (first as TurnCorrelationOutcome.FirstBound).turnId)

        val second = corr.onTurnStartedNotification("turn-42")
        assertTrue(second is TurnCorrelationOutcome.IdempotentMatch)
        assertFalse(corr.hasConflict())
        assertEquals("turn-42", corr.currentTurnId())
    }

    @Test
    fun `J04 notification first then conflicting rpc reply halts side effects with Conflict`() {
        val corr = TurnStartCorrelator("sess-1", RunId("run-2"), "thr-1")
        assertTrue(corr.onTurnStartedNotification("turn-A") is TurnCorrelationOutcome.FirstBound)

        val conflict = corr.onRpcStartResponse("turn-B")
        assertTrue(conflict is TurnCorrelationOutcome.Conflict)
        val c = conflict as TurnCorrelationOutcome.Conflict
        assertEquals("turn-A", c.boundTurnId)
        assertEquals("turn-B", c.conflictingTurnId)
        assertTrue(corr.hasConflict())
        // Bound turnId remains the original turn-A.
        assertEquals("turn-A", corr.currentTurnId())
    }

    @Test
    fun `J04 late rpc reply arriving after terminal is ignored and never regresses state`() {
        val corr = TurnStartCorrelator("sess-1", RunId("run-3"), "thr-1")
        corr.markTerminalReached()
        val late = corr.onRpcStartResponse("turn-99")
        assertTrue(late is TurnCorrelationOutcome.IgnoredAfterTerminal)
        assertTrue(corr.isTerminalReached())
        assertNull(corr.currentTurnId())
    }

    @Test
    fun `J03 J07 staged run link preserves real hostEpoch and policyRevision separately and recovers promoted candidate`() {
        val dir = Files.createTempDirectory("kiyori_run_link_j07").toFile()
        try {
            val store = LocalEngineLinkStore(dir, "com.kiyori", TestCipher())
            val gen = store.currentRestoreGeneration()
            val runId = RunId("run-j07")

            // Stage candidate with distinct hostEpoch=91 and policyRevision=8.
            val candidate = LocalRunLink(
                runId = runId.value,
                bindingId = "bind-1",
                restoreGeneration = gen,
                hostEpoch = 91L,
                remoteThreadId = "thr-1",
                remoteTurnId = "turn-T1",
                inputDigest = "digest-1",
                policyRevision = 8L,
                sessionInstanceId = "cs_abc",
            )
            assertTrue(store.stageRunLinkCandidate(candidate, "txn-1"))

            // Orphaned candidate MUST NOT appear as committed without Room commit pointer!
            assertNull(store.readRunLink(runId))

            // Crash between Room commit (storing committedTxnId="txn-1") and candidate promotion ->
            // reading with committedTxnId recovers & promotes atomically!
            val recovered = store.readRunLink(runId, committedTxnId = "txn-1")
            assertNotNull(recovered)
            assertEquals(91L, recovered!!.hostEpoch)
            assertEquals(8L, recovered.policyRevision)
            assertEquals("turn-T1", recovered.remoteTurnId)
            assertEquals(gen, recovered.restoreGeneration)
            assertTrue(recovered.committed)

            // Subsequent conflict candidate txn-2 discarded -> original T1 remains completely intact!
            assertTrue(store.stageRunLinkCandidate(candidate.copy(remoteTurnId = "turn-T2"), "txn-2"))
            store.discardRunLinkCandidate(runId, "txn-2")
            val stillT1 = store.readRunLink(runId)
            assertEquals("turn-T1", stillT1!!.remoteTurnId)
        } finally {
            dir.deleteRecursively()
        }
    }
}
