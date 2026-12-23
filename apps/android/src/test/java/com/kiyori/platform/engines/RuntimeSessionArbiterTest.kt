package com.kiyori.platform.engines

import com.kiyori.capability.engines.InstanceKey
import com.kiyori.capability.engines.RuntimeId
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * B09-04, B09-05, B09-18:
 * - Concurrent turn + login + quota refresh NEVER exceed maxCapacity = 1
 * - Control actions (stop / approval / steer) run on the held lease without deadlocking on the capacity queue
 * - Late/duplicate lease release cannot release a newer owner's lease
 * - Stop timeout contamination blocks subsequent acquires until explicit verified teardown
 */
class RuntimeSessionArbiterTest {

    private val codexInstance = InstanceKey(RuntimeId.COMPANION_CODEX, "com.kiyori.codexruntime", 1L)

    @Test
    fun `B09-04 B09-05 enforces maxCapacity=1 across turns, login, and probes while control channel never deadlocks`(): Unit = runBlocking {
        val arbiter = RuntimeSessionArbiter(maxCapacity = 1)
        val turnEntered = CompletableDeferred<Unit>()
        val allowTurnFinish = CompletableDeferred<Unit>()
        val executionOrder = mutableListOf<String>()

        val turnJob = async {
            val acquired = arbiter.acquire(codexInstance, "chat_1", SessionRequestPriority.FOREGROUND_TURN)
            val lease = (acquired as LeaseAcquireOutcome.Acquired).lease
            try {
                executionOrder += "turn_start"
                turnEntered.complete(Unit)
                // B09-05: Control action (stop/approval) executes while lease is held without waiting!
                val controlResult = arbiter.runOnControlChannel(lease) { "STOP_ACK" }
                assertTrue(controlResult.isSuccess)
                assertEquals("STOP_ACK", controlResult.getOrNull())
                allowTurnFinish.await()
            } finally {
                executionOrder += "turn_end"
                arbiter.release(lease)
                // Duplicate late release must be ignored
                assertFalse(arbiter.release(lease))
            }
        }

        turnEntered.await()

        // Launch low-priority probe and higher-priority recovery while turn holds the sole slot
        val probeJob = async {
            val res = arbiter.acquire(codexInstance, "quota_probe", SessionRequestPriority.LOW_PRIORITY_PROBE)
            val lease = (res as LeaseAcquireOutcome.Acquired).lease
            try {
                executionOrder += "probe"
            } finally {
                arbiter.release(lease)
            }
        }
        val recoverJob = async {
            val res = arbiter.acquire(codexInstance, "recover_chat", SessionRequestPriority.RECOVER_UNCERTAIN)
            val lease = (res as LeaseAcquireOutcome.Acquired).lease
            try {
                executionOrder += "recover"
            } finally {
                arbiter.release(lease)
            }
        }

        delay(40L)
        assertEquals(1, arbiter.activeLeaseCount(codexInstance))
        allowTurnFinish.complete(Unit)
        awaitAll(turnJob, probeJob, recoverJob)

        assertEquals(1, arbiter.peakObservedActive(codexInstance))
        assertEquals(0, arbiter.activeLeaseCount(codexInstance))
        assertEquals("turn_start", executionOrder[0])
        assertEquals("turn_end", executionOrder[1])
        assertEquals("recover", executionOrder[2])
        assertEquals("probe", executionOrder[3])
    }

    @Test
    fun `B09-18 contaminated session rejects new acquires until explicit verified teardown`(): Unit = runBlocking {
        val arbiter = RuntimeSessionArbiter(maxCapacity = 1)
        val lease = (arbiter.acquire(codexInstance, "chat_stuck", SessionRequestPriority.FOREGROUND_TURN) as LeaseAcquireOutcome.Acquired).lease
        arbiter.markContaminated(codexInstance, "STOP_TIMEOUT_CHILD_ALIVE")
        arbiter.release(lease)

        val blocked = arbiter.acquire(codexInstance, "chat_new", SessionRequestPriority.FOREGROUND_TURN)
        assertTrue(blocked is LeaseAcquireOutcome.Rejected)
        assertEquals("SESSION_CONTAMINATED", (blocked as LeaseAcquireOutcome.Rejected).code)

        arbiter.clearContaminationAfterVerifiedTeardown(codexInstance)
        val ok = arbiter.acquire(codexInstance, "chat_new", SessionRequestPriority.FOREGROUND_TURN)
        assertTrue(ok is LeaseAcquireOutcome.Acquired)
        arbiter.release((ok as LeaseAcquireOutcome.Acquired).lease)
    }
}
