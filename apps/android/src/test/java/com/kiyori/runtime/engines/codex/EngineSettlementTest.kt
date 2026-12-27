package com.kiyori.runtime.engines.codex

import com.kiyori.capability.engines.AdmittedRun
import com.kiyori.capability.engines.CloseReason
import com.kiyori.capability.engines.RunId
import com.kiyori.capability.engines.RunSettlement
import com.kiyori.capability.engines.TurnPlan
import com.kiyori.engine.ipc.IAgentRuntime
import com.kiyori.engine.ipc.RuntimeChannel
import com.kiyori.engine.ipc.RuntimeHello
import com.kiyori.integration.ai.engines.settleConversationRun
import com.kiyori.platform.engines.RuntimeConnector
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.verifyNoMoreInteractions
import org.mockito.kotlin.whenever

class EngineSettlementTest {
    private val runId = RunId("run")

    @Test fun cleanupAndSettlementFailuresAreIndependentAndDiagnosticsDoNotIncludePayloads() = runBlocking {
        val events = mutableListOf<String>()
        settleConversationRun(
            runId,
            cleanup = { events += "cleanup ${it.value}"; throw CancellationException("path") },
            settle = { events += "settle ${it.value}"; error("payload") },
            warn = { events += it; error("unavailable") },
        )
        assertEquals(
            listOf("cleanup run", "Staged write cleanup failed", "settle run", "Tool call settlement failed"),
            events,
        )
    }

    @Test fun partialStartSettlesOnceEvenWithAnUnrelatedToolHandlerAndPreservesBinderIdentity() = runBlocking {
        for (reason in CloseReason.entries) {
            val events = mutableListOf<String>()
            val binder = mock<IAgentRuntime>()
            val plan = mock<TurnPlan>()
            val session = session(binder, plan, events, RunSettlement { id ->
                events += "settle ${id.value}"
                error("host failed")
            })
            // A missing stream fails before any RPC but after the session takes ownership of this run.
            val start = runCatching {
                session.start(AdmittedRun(runId, "chat", 1L, "prompt", plan)) {}
            }
            assertTrue(start.exceptionOrNull() is IllegalArgumentException)
            session.close(reason)
            session.close(CloseReason.CHAT_DELETED)
            assertEquals(listOf("lease session", "settle run", "release"), events)
            if (reason == CloseReason.USER_STOP || reason == CloseReason.AUTH_REVOKED) {
                verify(binder).stop("session", 47L)
            } else {
                verify(binder).close("session", 47L)
            }
            verifyNoMoreInteractions(binder)
        }
    }

    @Test fun unopenedSessionClosesWithoutSynthesizingARun() = runBlocking {
        val events = mutableListOf<String>()
        val session = session(mock(), mock(), events, RunSettlement { events += "unexpected" })
        session.close(CloseReason.ACCOUNT_CHANGED)
        assertEquals(listOf("lease session", "release"), events)
    }

    private fun session(
        binder: IAgentRuntime,
        plan: TurnPlan,
        events: MutableList<String>,
        settlement: RunSettlement,
    ): LiveCodexSession {
        val hello = mock<RuntimeHello>()
        whenever(hello.hostEpoch).thenReturn(47L)
        return LiveCodexSession(
            sessionId = "session",
            bound = RuntimeConnector.BoundRuntimeHandle("sample", hello, binder, mock()),
            channel = RuntimeChannel("session", 47L, true, null, null, null, null, null),
            plan = plan,
            codexSource = mock(),
            quotaLease = mock(),
            resumeRef = null,
            clientVersion = "0.1.0",
            toolHandler = CodexToolHandler { _, _, _, _ -> error("unexpected tool call") },
            settlement = settlement,
            onSessionLeaseClosed = { events += "lease $it" },
            onReleaseGate = { events += "release" },
        )
    }
}
