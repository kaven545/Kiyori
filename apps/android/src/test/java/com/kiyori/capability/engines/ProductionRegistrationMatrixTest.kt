package com.kiyori.capability.engines

import com.kiyori.capability.accounts.ConnectionId
import com.kiyori.integration.ai.engines.BuiltInKiyoriEngineAdapter
import com.kiyori.integration.ai.engines.TrustedEngineRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * B01-01 .. B01-04:
 * - Duplicate EngineId registration quarantines/disables conflicted entry (no last-write-wins)
 * - Unregistered / unknown engine x funding combinations are strictly rejected in production
 * - Empty tool capability evidence yields UNKNOWN (never SUPPORTED)
 * - Role/policy BLOCKED beats model SUPPORTED in capability intersection
 */
class ProductionRegistrationMatrixTest {

    private fun readyCap(engine: EngineId): CapabilitySnapshot {
        val yes = CapabilityEvidence(true, EvidenceSource.LOCAL_RUNTIME_HANDSHAKE, 1000L)
        return CapabilitySnapshot(
            engineId = engine,
            runtimeId = RuntimeId("test:${engine.value}"),
            runtimeState = RuntimeInstallState.READY,
            cliVersion = "0.178.0",
            protocolDigest = "digest",
            maxSecurityLevel = SecurityLevel.L2_SCOPED_PATCHES,
            capabilityRevision = "v1",
            textInput = yes,
            streaming = yes,
            functionTools = yes,
            webSearch = yes,
            structuredOutput = yes,
            attachments = yes,
            interrupt = yes,
            resume = yes,
            workspaceRead = yes,
            patchProposal = yes,
            commandExecution = yes,
            approvals = yes,
            usageReporting = yes,
        )
    }

    @Test
    fun `B01-01 duplicate EngineId registration quarantines engine instead of last-write-wins`() {
        val registry = TrustedEngineRegistry()
        assertTrue(registry.registerSafe(BuiltInKiyoriEngineAdapter()))
        assertFalse(registry.registerSafe(BuiltInKiyoriEngineAdapter()))
        assertTrue(registry.isConflicted(EngineId.KIYORI))
        assertNull("Conflicted engine must be disabled, not overwritten", registry.get(EngineId.KIYORI))
        assertTrue(registry.conflictReports().any { it.contains("kiyori") })
    }

    @Test
    fun `B01-02 production ResolveTurnPlan rejects unknown engines and Antigravity across all funding kinds`() {
        val unknownEngines = listOf(EngineId("unknown-agent"), EngineId("fake-dsh"), EngineId.ANTIGRAVITY)
        val fundings = listOf(
            FundingRef.ExistingConfig("cfg1", "rev1", "Work API"),
            FundingRef.ChatGptPlan(ConnectionId("cg1"), 1L, "Personal"),
            FundingRef.CodexManaged("part1", 1L, "Codex"),
            FundingRef.HostAccount(RuntimeId.LOCAL_DSH_HOST, ConnectionId("dsh1"), 1L, "DSH"),
        )
        for (engine in unknownEngines) {
            for (funding in fundings) {
                val decision = ResolveTurnPlan.evaluate(
                    TurnPlanInput(
                        chatId = "chat-matrix",
                        origin = EntryOrigin.FOREGROUND_COMPOSER,
                        requestedEngine = engine,
                        requestedFunding = funding,
                        requestedModelId = "any-model",
                        requestedEffortId = null,
                        capability = readyCap(engine),
                        existingBinding = null,
                        expectedSelectionStamp = null,
                        registration = null,
                        catalog = null,
                        workspaceGrant = null,
                        allowTestAdapters = false,
                        newBindingIdGenerator = { BindingId("b-never") },
                    ),
                )
                assertTrue(
                    "Production must reject ($engine, ${funding.kindId})",
                    decision is PlanDecision.Blocked && decision.reason == BlockCode.FUNDING_COMBINATION_UNSUPPORTED,
                )
            }
        }
    }

    @Test
    fun `B01-03 empty evidence produces UNKNOWN and never SUPPORTED`() {
        val intersected = EffectiveFeatures.intersectRecords(emptyList(), nowMillis = 2000L)
        assertEquals(CapabilityEvidenceState.UNKNOWN, intersected.state)
        assertFalse(intersected.isActionable)
    }

    @Test
    fun `B01-04 role BLOCKED overrides model SUPPORTED in EffectiveFeatures`() {
        val modelSupported = FeatureEvidenceRecord(
            dimension = FeatureDimension.MODEL,
            value = CapabilityEvidenceValue(CapabilityEvidenceState.SUPPORTED, observedAtMillis = 1000L),
            subjectRef = "model:sample",
        )
        val sessionRoleBlocked = FeatureEvidenceRecord(
            dimension = FeatureDimension.SESSION,
            value = CapabilityEvidenceValue(
                state = CapabilityEvidenceState.BLOCKED,
                reasonCode = "CHARACTER_FORBIDDEN_TOOL",
                observedAtMillis = 1000L,
            ),
            subjectRef = "role:strict",
        )
        val res = EffectiveFeatures.intersectRecords(listOf(modelSupported, sessionRoleBlocked), nowMillis = 1000L)
        assertEquals(CapabilityEvidenceState.BLOCKED, res.state)
        assertEquals("CHARACTER_FORBIDDEN_TOOL", res.reasonCode)
    }
}
