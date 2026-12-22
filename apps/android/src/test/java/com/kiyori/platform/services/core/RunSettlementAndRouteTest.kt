package com.kiyori.platform.services.core

import com.kiyori.capability.accounts.ConnectionId
import com.kiyori.capability.engines.CodexSource
import com.kiyori.capability.engines.EngineRunPhase
import com.kiyori.capability.engines.EngineTerminalStatus
import com.kiyori.capability.engines.FundingRef
import com.kiyori.capability.engines.RunId
import com.kiyori.capability.engines.RuntimeId
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * R11-R15 & N01: RunSettlementCoordinator single-terminal arbitration under concurrent triggers,
 * plus CodexSource resolution.
 */
class RunSettlementAndRouteTest {

    @Test
    fun `RunSettlementCoordinator arbitrates concurrent live, reconcile, and disconnect into exactly ONE settlement`() = runBlocking {
        val coordinator = RunSettlementCoordinator()
        val runId = RunId("run-race-1")
        var executions = 0

        val results = listOf(
            async {
                coordinator.settle(
                    runId = runId,
                    expectedPhase = EngineRunPhase.RUNNING,
                    status = EngineTerminalStatus.COMPLETED,
                    source = SettlementSource.LIVE_NOTIFICATION,
                ) { executions++ }
            },
            async {
                coordinator.settle(
                    runId = runId,
                    expectedPhase = EngineRunPhase.RUNNING,
                    status = EngineTerminalStatus.UNCERTAIN,
                    source = SettlementSource.DISCONNECT,
                ) { executions++ }
            },
            async {
                coordinator.settle(
                    runId = runId,
                    expectedPhase = EngineRunPhase.RUNNING,
                    status = EngineTerminalStatus.INTERRUPTED,
                    source = SettlementSource.STOP_TIMEOUT,
                ) { executions++ }
            },
        ).awaitAll()

        assertEquals("Only ONE terminal settlement may publish", 1, executions)
        assertEquals(1, results.count { it.firstSettlement })
        assertEquals(2, results.count { !it.firstSettlement })
    }

    @Test
    fun `RunSettlementCoordinator allows upgrading UNCERTAIN to definitive COMPLETED via manual reconcile`() = runBlocking {
        val coordinator = RunSettlementCoordinator()
        val runId = RunId("run-upgrade-1")
        val first = coordinator.settle(
            runId = runId,
            expectedPhase = EngineRunPhase.RUNNING,
            status = EngineTerminalStatus.UNCERTAIN,
            source = SettlementSource.DISCONNECT,
        )
        assertTrue(first.firstSettlement)
        assertEquals(EngineTerminalStatus.UNCERTAIN, first.status)

        val upgraded = coordinator.settle(
            runId = runId,
            expectedPhase = EngineRunPhase.UNCERTAIN,
            status = EngineTerminalStatus.COMPLETED,
            source = SettlementSource.MANUAL_RECONCILE,
            finalText = "recovered answer",
        )
        assertTrue(upgraded.firstSettlement)
        assertEquals(EngineTerminalStatus.COMPLETED, upgraded.status)

        // Late disconnect after COMPLETED must NEVER regress it
        val late = coordinator.settle(
            runId = runId,
            expectedPhase = EngineRunPhase.RUNNING,
            status = EngineTerminalStatus.UNCERTAIN,
            source = SettlementSource.DISCONNECT,
        )
        assertFalse(late.firstSettlement)
        assertEquals(EngineTerminalStatus.COMPLETED, late.status)
    }

    @Test
    fun `CodexSource resolves ChatGptPlan and CodexManaged distinctly and rejects non-Codex funding`() {
        val planSource = CodexSource.resolve(FundingRef.ChatGptPlan(ConnectionId("c1"), 3L, "ChatGPT"))
        assertEquals("openai_chatgpt_plan", planSource.provider)
        assertEquals("c1", planSource.partition)
        assertEquals(3L, planSource.epoch)
        assertFalse(planSource.isManagedOfficial)

        val managedSource = CodexSource.resolve(FundingRef.CodexManaged("part-1", 5L, "Codex"))
        assertEquals("openai", managedSource.provider)
        assertEquals("part-1", managedSource.partition)
        assertEquals(5L, managedSource.epoch)
        assertTrue(managedSource.isManagedOfficial)

        try {
            CodexSource.resolve(FundingRef.ExistingConfig("cfg-1", "0", "API"))
            fail("Expected IllegalStateException for non-Codex funding")
        } catch (_: IllegalStateException) {
        }
        try {
            CodexSource.resolve(FundingRef.HostAccount(RuntimeId.LOCAL_DSH_HOST, ConnectionId("d1"), 1L, "DSH"))
            fail("Expected IllegalStateException for DSH funding")
        } catch (_: IllegalStateException) {
        }
    }
}
