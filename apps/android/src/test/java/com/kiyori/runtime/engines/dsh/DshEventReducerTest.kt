package com.kiyori.runtime.engines.dsh

import com.kiyori.capability.engines.EngineEvent
import com.kiyori.capability.engines.EngineTerminalStatus
import com.kiyori.capability.engines.RunId
import com.kiyori.platform.engines.dsh.DshRawEvent
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DshEventReducerTest {
    @Test
    fun `reduces streaming text, deduplicates reconnect seq, handles approvals, and matches active turn end`() {
        val reducer = DshEventReducer(
            runId = RunId("run_dsh_1"),
            hostEpoch = 3L,
            expectedSessionId = "sess_1",
            policyRevision = 1L,
            confirmedModelId = "deepseek-chat",
        )

        val startEvents = reducer.reduce(
            DshRawEvent(1L, "turn/start", "sess_1", JSONObject().put("turnId", "turn_2")),
        )
        val started = startEvents.single() as EngineEvent.Started
        assertEquals("sess_1", started.threadId)
        assertEquals("turn_2", started.remoteTurnId)

        // Foreign session event must be dropped.
        assertTrue(
            reducer.reduce(DshRawEvent(2L, "text/delta", "sess_other", JSONObject().put("delta", "leak"))).isEmpty(),
        )

        val d1 = reducer.reduce(DshRawEvent(2L, "text/delta", "sess_1", JSONObject().put("delta", "你好")))
        assertEquals("你好", (d1.single() as EngineEvent.TextDelta).delta)
        // Replayed seq <= lastProcessedSeq must be deduplicated cleanly.
        assertTrue(reducer.reduce(DshRawEvent(2L, "text/delta", "sess_1", JSONObject().put("delta", "你好"))).isEmpty())

        // Approval request & clear by eventId.
        val reqEvents = reducer.reduce(
            DshRawEvent(3L, "approval/request", "sess_1", JSONObject().put("eventId", "ev_42").put("summary", "Allow read")),
        )
        val req = (reqEvents.single() as EngineEvent.ApprovalRequested).request
        assertEquals("ev_42", req.rpcId)
        assertTrue(reducer.hasPendingApproval("ev_42"))

        val clrEvents = reducer.reduce(
            DshRawEvent(4L, "approval/resolved", "sess_1", JSONObject().put("eventId", "ev_42")),
        )
        assertEquals("ev_42", (clrEvents.single() as EngineEvent.ApprovalCleared).rpcId)
        assertFalse(reducer.hasPendingApproval("ev_42"))

        // Stale turn/end belonging to an older turnId must be ignored.
        assertTrue(
            reducer.reduce(DshRawEvent(5L, "turn/end", "sess_1", JSONObject().put("turnId", "turn_1").put("status", "cancelled"))).isEmpty(),
        )
        assertFalse(reducer.isTerminal())

        // Matching turn/end with cancelled transitions to INTERRUPTED.
        val endEvents = reducer.reduce(
            DshRawEvent(6L, "turn/end", "sess_1", JSONObject().put("turnId", "turn_2").put("status", "cancelled")),
        )
        assertEquals(EngineTerminalStatus.INTERRUPTED, (endEvents.single() as EngineEvent.Terminal).status)
        assertTrue(reducer.isTerminal())
    }
}
