package com.kiyori.runtime.engines.codex

import com.kiyori.capability.engines.BindingId
import com.kiyori.capability.engines.EngineCompactionOrigin
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CodexCompactionReceiptTest {
    private val coordinator = CodexCompactionCoordinator()
    private val binding = BindingId("binding")
    private var marks = 0

    private suspend fun request(
        execute: suspend (String, (CompactionPhase, String?) -> Unit) -> CompactionTransportOutcome,
    ) = coordinator.requestManualCompaction("chat", binding, null, execute) { origin, _ ->
        assertEquals(EngineCompactionOrigin.MANUAL, origin)
        marks++
    }

    private fun item(
        id: String? = "cmp",
        status: String? = "completed",
        thread: String? = "thread",
        turn: String? = null,
        method: String = "item/completed",
    ) = CodexInboundMessage.Notification(
        method,
        JSONObject().put("threadId", thread).put("turnId", turn).put(
            "item",
            JSONObject().put("type", "contextCompaction").put("id", id).put("status", status),
        ),
    )

    private val legacy = CodexInboundMessage.Notification("thread/compacted", JSONObject().put("threadId", "thread"))

    @Test
    fun restoredMissingOrUnidentifiedEventsAndEmptyAckCannotConfirm() = runBlocking {
        val receipt = CodexManualCompactionReceipt("thread", timeoutMillis = 1000)
        receipt.onNotification(item("old"))
        receipt.onNotification(legacy)
        val result = request { _, _ ->
            receipt.submit(onAccepted = {
                receipt.onNotification(legacy)
                receipt.onNotification(item("old"))
                receipt.onNotification(item(thread = null))
                receipt.onNotification(item(thread = "other"))
                receipt.onNotification(item(id = null))
                receipt.onNotification(item(id = " "))
                receipt.onNotification(item(status = "inProgress"))
                receipt.onNotification(item(status = "unknown"))
                receipt.onDisconnected()
            }) { JSONObject() }
        }
        assertEquals(CompactionPhase.UNVERIFIED, result.phase)
        val noEvent = request { _, _ ->
            CodexManualCompactionReceipt("thread", timeoutMillis = 0).submit { JSONObject() }
        }
        assertEquals(CompactionPhase.UNVERIFIED, noEvent.phase)
        assertTrue(noEvent.detail.orEmpty().contains("COMPACTION_TIMEOUT"))
        assertEquals(0, marks)
    }

    @Test
    fun unboundCompletionCannotConfirmAnEmptyReplyOrStealTheNextStart() = runBlocking {
        val receipt = CodexManualCompactionReceipt("thread", timeoutMillis = 1000)
        val result = request { _, _ ->
            receipt.submit(onAccepted = {
                receipt.onNotification(item("delayed"))
                receipt.onDisconnected()
            }) {
                receipt.onNotification(item("delayed"))
                JSONObject()
            }
        }
        assertEquals(CompactionPhase.UNVERIFIED, result.phase)
        assertEquals(0, marks)

        val next = CodexManualCompactionReceipt("thread", timeoutMillis = 1000)
        val outcome = next.submit(onAccepted = {
            next.onNotification(item("delayed"))
            next.onNotification(item("actual", method = "item/started", status = null))
            next.onNotification(item("actual"))
        }) { JSONObject() }
        assertEquals("actual", (outcome as CompactionTransportOutcome.Completed).itemId)
    }

    @Test
    fun matchingEarlyV2WaitsForAcceptanceAndConfirmsOnlyOnce() = runBlocking {
        val receipt = CodexManualCompactionReceipt("thread", timeoutMillis = 1000)
        receipt.onNotification(item("old"))
        var submissions = 0
        val result = request { operation, phase ->
            phase(CompactionPhase.REQUESTING, null)
            receipt.submit {
                submissions++
                receipt.onNotification(item("other", status = "failed"))
                receipt.onNotification(item(turn = "stale", status = "failed"))
                receipt.onNotification(item(turn = "current"))
                receipt.onNotification(item(turn = "current", status = "failed"))
                assertEquals(operation, coordinator.currentRecord("chat")?.operationId)
                assertEquals(CompactionPhase.REQUESTING, coordinator.currentRecord("chat")?.phase)
                assertEquals(0, marks)
                JSONObject().put("itemId", "cmp").put("turnId", "current")
            }
        }
        receipt.onNotification(item())
        receipt.onDisconnected()
        assertEquals(CompactionPhase.COMPLETED, result.phase)
        assertEquals(result, coordinator.currentRecord("chat"))
        assertEquals(1, marks)
        assertEquals(1, submissions)
    }

    @Test
    fun startedItemCorrelatesNormalV2AfterEmptyAck() = runBlocking {
        val receipt = CodexManualCompactionReceipt("thread", timeoutMillis = 1000)
        val result = request { _, phase ->
            receipt.submit(onAccepted = {
                phase(CompactionPhase.COMPACTING, null)
                receipt.onNotification(item("unrelated", status = "failed"))
                receipt.onNotification(item(status = null))
                receipt.onNotification(legacy)
                receipt.onNotification(item())
            }) {
                receipt.onNotification(item(method = "item/started", status = null))
                JSONObject()
            }
        }
        assertEquals(CompactionPhase.COMPLETED, result.phase)
        assertEquals(1, marks)
    }

    @Test
    fun earlyV2IsDiscardedWhenRequestRejectedTimesOutOrDisconnects() = runBlocking {
        val rejected = request { _, _ ->
            val receipt = CodexManualCompactionReceipt("thread")
            receipt.submit {
                receipt.onNotification(item())
                throw CodexRpcException(-32602, "rejected")
            }
        }
        assertEquals(CompactionPhase.REJECTED, rejected.phase)
        val timedOut = request { _, _ ->
            val receipt = CodexManualCompactionReceipt("thread")
            receipt.submit {
                receipt.onNotification(item())
                withTimeout(0L) { JSONObject() }
            }
        }
        assertEquals(CompactionPhase.UNVERIFIED, timedOut.phase)
        val disconnected = request { _, _ ->
            val receipt = CodexManualCompactionReceipt("thread", timeoutMillis = 1000)
            receipt.submit {
                receipt.onNotification(item())
                receipt.onDisconnected()
                JSONObject()
            }
        }
        assertEquals(CompactionPhase.UNVERIFIED, disconnected.phase)
        val interrupted = request { _, _ ->
            CodexManualCompactionReceipt("thread").submit { error("CODEX_RPC_EOF") }
        }
        assertEquals(CompactionPhase.UNVERIFIED, interrupted.phase)
        assertEquals(0, marks)
    }

    @Test
    fun explicitFailureWinsOverDuplicateCompletionAndOnlyMatchingTurnCanFail() = runBlocking {
        val failure = request { _, _ ->
            val receipt = CodexManualCompactionReceipt("thread", timeoutMillis = 1000)
            receipt.submit {
                receipt.onNotification(item(status = "failed"))
                receipt.onNotification(item())
                JSONObject()
            }
        }
        assertEquals(CompactionPhase.FAILED, failure.phase)
        val receipt = CodexManualCompactionReceipt("thread", timeoutMillis = 1000)
        val turnFailure = request { _, _ ->
            receipt.submit(onAccepted = {
                receipt.onNotification(
                    CodexInboundMessage.Notification(
                        "turn/completed",
                        JSONObject("""{"threadId":"thread","turn":{"id":"turn","status":"failed"}}"""),
                    ),
                )
            }) { JSONObject().put("turnId", "turn") }
        }
        assertEquals(CompactionPhase.FAILED, turnFailure.phase)
        assertEquals(0, marks)
    }

    @Test
    fun distinctEarlyItemsWithoutCorrelationCannotBeResolvedByArrivalOrder() = runBlocking {
        val receipt = CodexManualCompactionReceipt("thread", timeoutMillis = 1000)
        val result = request { _, _ ->
            receipt.submit {
                receipt.onNotification(item(id = "one"))
                receipt.onNotification(item(id = "two"))
                JSONObject()
            }
        }
        assertEquals(CompactionPhase.UNVERIFIED, result.phase)
        assertEquals(0, marks)
    }

    @Test
    fun turnFailureBeforeItemAssociationSurvivesTheAckBoundary() = runBlocking {
        val receipt = CodexManualCompactionReceipt("thread", timeoutMillis = 1000)
        val result = request { _, _ ->
            receipt.submit(onAccepted = {
                receipt.onNotification(item(turn = "turn"))
            }) {
                receipt.onNotification(
                    CodexInboundMessage.Notification(
                        "turn/completed",
                        JSONObject("""{"threadId":"thread","turn":{"id":"turn","status":"failed"}}"""),
                    ),
                )
                JSONObject().put("itemId", "cmp")
            }
        }
        assertEquals(CompactionPhase.FAILED, result.phase)
        assertEquals(0, marks)
    }

    @Test
    fun terminalPhaseInjectionMissingItemAndLateUpdatesCannotMarkUsage() = runBlocking {
        lateinit var late: (CompactionPhase, String?) -> Unit
        val result = request { _, phase ->
            late = phase
            phase(CompactionPhase.COMPLETED, "fake")
            assertEquals(CompactionPhase.PREPARING, coordinator.currentRecord("chat")?.phase)
            CompactionTransportOutcome.Completed(null, "legacy")
        }
        assertEquals(CompactionPhase.UNVERIFIED, result.phase)
        late(CompactionPhase.COMPACTING, null)
        assertEquals(result, coordinator.currentRecord("chat"))
        val newer = request { operation, _ ->
            late(CompactionPhase.REQUESTING, null)
            assertEquals(operation, coordinator.currentRecord("chat")?.operationId)
            CompactionTransportOutcome.Unverified("TIMEOUT", "timeout")
        }
        assertEquals(newer, coordinator.currentRecord("chat"))
        assertEquals(0, marks)
    }

    @Test
    fun replacedOperationCannotOverwriteOrConfirmAndBindingCannotResubmit() = runBlocking {
        var submissions = 0
        val old = request { _, phase ->
            submissions++
            val duplicate = request { _, _ ->
                submissions++
                CompactionTransportOutcome.Completed("dup", null)
            }
            assertEquals(CompactionPhase.REJECTED, duplicate.phase)
            coordinator.recordObservedAutoCompaction("chat", "new", EngineCompactionOrigin.AUTO, null, null)
            phase(CompactionPhase.COMPACTING, null)
            CompactionTransportOutcome.Completed("old", null)
        }
        assertEquals(CompactionPhase.UNVERIFIED, old.phase)
        assertEquals("new", coordinator.currentRecord("chat")?.bindingId)
        assertEquals(1, submissions)
        assertEquals(0, marks)
    }

    @Test
    fun callerCancellationIsPropagatedWithoutMarkingUsage() = runBlocking {
        val failure = runCatching {
            request { _, _ ->
                CodexManualCompactionReceipt("thread").submit { throw CancellationException("interrupted") }
            }
        }.exceptionOrNull()
        assertTrue(failure is CancellationException)
        assertEquals(CompactionPhase.UNVERIFIED, coordinator.currentRecord("chat")?.phase)
        assertEquals(0, marks)
    }
}
