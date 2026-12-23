package com.kiyori.capability.engines

import com.kiyori.capability.accounts.AccountModelCatalog
import com.kiyori.capability.accounts.AccountModelEntry
import com.kiyori.capability.accounts.ConnectionId
import com.kiyori.capability.accounts.ConnectionProvider
import com.kiyori.capability.accounts.ConnectionRegistrationSummary
import com.kiyori.capability.accounts.GrantState
import com.kiyori.capability.accounts.HealthState
import com.kiyori.capability.accounts.IdentityState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ResolveTurnPlanTest {
    private fun cap(
        engine: EngineId = EngineId.CODEX,
        state: RuntimeInstallState = RuntimeInstallState.READY,
        attachments: Boolean = false,
    ): CapabilitySnapshot {
        val yes = CapabilityEvidence(true, EvidenceSource.LOCAL_RUNTIME_HANDSHAKE, 1000L)
        val no = CapabilityEvidence(false, EvidenceSource.LOCAL_RUNTIME_HANDSHAKE, 1000L)
        return CapabilitySnapshot(
            engineId = engine,
            runtimeId = if (engine == EngineId.KIYORI) RuntimeId.BUILTIN_KIYORI else RuntimeId.COMPANION_CODEX,
            runtimeState = state,
            cliVersion = "0.178.0",
            protocolDigest = "digest",
            maxSecurityLevel = SecurityLevel.L2_SCOPED_PATCHES,
            capabilityRevision = "v1",
            textInput = yes,
            streaming = yes,
            functionTools = no,
            webSearch = no,
            structuredOutput = no,
            attachments = if (attachments) yes else no,
            interrupt = yes,
            resume = yes,
            workspaceRead = yes,
            patchProposal = yes,
            commandExecution = no,
            approvals = yes,
            usageReporting = yes,
        )
    }

    private fun registration(
        id: String = "cgpt_1",
        epoch: Long = 2L,
        grant: GrantState = GrantState.GRANTED,
        health: HealthState = HealthState.READY,
    ) = ConnectionRegistrationSummary(
        connectionId = ConnectionId(id),
        provider = ConnectionProvider.CHATGPT,
        displayLabel = "User",
        maskedIdentity = "us***@example.com",
        workspaceLabel = "Personal",
        identity = IdentityState.VERIFIED,
        grant = grant,
        grantedScopes = if (grant == GrantState.GRANTED) setOf("chatgpt.tokens.use.direct") else setOf("openid"),
        health = health,
        grantEpoch = epoch,
        lastVerifiedAtMillis = 1000L,
        isActive = true,
    )

    private fun catalog(id: String = "cgpt_1", epoch: Long = 2L, vararg slugs: String) = AccountModelCatalog(
        connectionId = ConnectionId(id),
        grantEpoch = epoch,
        catalogVersion = "v1",
        fetchedAtMillis = 1000L,
        models = slugs.mapIndexed { idx, slug -> AccountModelEntry(slug, slug, idx) },
    )

    @Test
    fun `blocks external and background origins from invoking new engine routes`() {
        for (origin in listOf(EntryOrigin.EXTERNAL_HTTP, EntryOrigin.EXTERNAL_INTENT, EntryOrigin.VOICE, EntryOrigin.SUBAGENT, EntryOrigin.LEGACY_UNSPECIFIED)) {
            val decision = ResolveTurnPlan.evaluate(
                TurnPlanInput(
                    chatId = "c1",
                    origin = origin,
                    requestedEngine = EngineId.CODEX,
                    requestedFunding = FundingRef.ChatGptPlan(ConnectionId("cgpt_1"), 2L, "Personal"),
                    requestedModelId = "gpt-5.2",
                    requestedEffortId = null,
                    capability = cap(),
                    existingBinding = null,
                    expectedSelectionStamp = null,
                    registration = registration(),
                    catalog = catalog("cgpt_1", 2L, "gpt-5.2"),
                    workspaceGrant = null,
                    newBindingIdGenerator = { BindingId("b1") },
                ),
            )
            assertTrue("origin=$origin must be blocked", decision is PlanDecision.Blocked)
            assertEquals(BlockCode.ORIGIN_DENIED, (decision as PlanDecision.Blocked).reason)
        }
    }

    @Test
    fun `blocks identity-only ChatGPT grant and missing catalog model without fallback`() {
        val identityOnly = ResolveTurnPlan.evaluate(
            TurnPlanInput(
                chatId = "c1",
                origin = EntryOrigin.FOREGROUND_COMPOSER,
                requestedEngine = EngineId.KIYORI,
                requestedFunding = FundingRef.ChatGptPlan(ConnectionId("cgpt_1"), 2L, "Personal"),
                requestedModelId = "gpt-5.2",
                requestedEffortId = null,
                capability = cap(EngineId.KIYORI, RuntimeInstallState.BUILTIN, attachments = true),
                existingBinding = null,
                expectedSelectionStamp = null,
                registration = registration(grant = GrantState.IDENTITY_ONLY),
                catalog = catalog("cgpt_1", 2L, "gpt-5.2"),
                workspaceGrant = null,
                newBindingIdGenerator = { BindingId("b1") },
            ),
        )
        assertEquals(BlockCode.GRANT_REQUIRED, (identityOnly as PlanDecision.Blocked).reason)
        assertEquals(NextAction.REAUTHORIZE_PLAN, identityOnly.action)

        val missingModel = ResolveTurnPlan.evaluate(
            TurnPlanInput(
                chatId = "c1",
                origin = EntryOrigin.FOREGROUND_COMPOSER,
                requestedEngine = EngineId.CODEX,
                requestedFunding = FundingRef.ChatGptPlan(ConnectionId("cgpt_1"), 2L, "Personal"),
                requestedModelId = "removed-model",
                requestedEffortId = null,
                capability = cap(),
                existingBinding = null,
                expectedSelectionStamp = null,
                registration = registration(),
                catalog = catalog("cgpt_1", 2L, "gpt-5.2"),
                workspaceGrant = null,
                newBindingIdGenerator = { BindingId("b1") },
            ),
        )
        assertEquals(BlockCode.MODEL_UNAVAILABLE, (missingModel as PlanDecision.Blocked).reason)
        assertTrue(missingModel.allowSingleCatalogRefresh)
    }

    @Test
    fun `requires explicit confirmation on first ChatGPT plan use and switching engine with history`() {
        val firstPlan = ResolveTurnPlan.evaluate(
            TurnPlanInput(
                chatId = "c1",
                origin = EntryOrigin.FOREGROUND_COMPOSER,
                requestedEngine = EngineId.CODEX,
                requestedFunding = FundingRef.ChatGptPlan(ConnectionId("cgpt_1"), 2L, "Personal"),
                requestedModelId = "gpt-5.2",
                requestedEffortId = "medium",
                capability = cap(),
                existingBinding = null,
                expectedSelectionStamp = null,
                registration = registration(),
                catalog = catalog("cgpt_1", 2L, "gpt-5.2"),
                workspaceGrant = null,
                firstTimeChatGptPlanConfirmed = false,
                newBindingIdGenerator = { BindingId("b1") },
            ),
        )
        assertTrue(firstPlan is PlanDecision.NeedsConfirmation)
        assertTrue((firstPlan as PlanDecision.NeedsConfirmation).impact is Impact.FirstChatGptPlanUse)

        val switchEngine = ResolveTurnPlan.evaluate(
            TurnPlanInput(
                chatId = "c1",
                origin = EntryOrigin.FOREGROUND_COMPOSER,
                requestedEngine = EngineId.CODEX,
                requestedFunding = FundingRef.ChatGptPlan(ConnectionId("cgpt_1"), 2L, "Personal"),
                requestedModelId = "gpt-5.2",
                requestedEffortId = null,
                capability = cap(),
                existingBinding = ExistingChatBindingSnapshot(
                    bindingId = BindingId("b_old"),
                    revision = 3L,
                    engineId = EngineId.KIYORI,
                    fundingKind = "existing_config",
                    modelId = "gpt-4o",
                    hasHistory = true,
                ),
                expectedSelectionStamp = null,
                registration = registration(),
                catalog = catalog("cgpt_1", 2L, "gpt-5.2"),
                workspaceGrant = null,
                newBindingIdGenerator = { BindingId("b_new") },
            ),
        )
        assertTrue(switchEngine is PlanDecision.NeedsConfirmation)
        assertTrue((switchEngine as PlanDecision.NeedsConfirmation).impact is Impact.SwitchEngineOnExistingChat)
    }

    @Test
    fun `supports fake-dsh test adapter extensibility and hides unsupported capabilities`() {
        val fakeDshId = EngineId("fake-dsh")
        val decision = ResolveTurnPlan.evaluate(
            TurnPlanInput(
                chatId = "c_dsh",
                origin = EntryOrigin.FOREGROUND_COMPOSER,
                requestedEngine = fakeDshId,
                requestedFunding = FundingRef.HostAccount(
                    runtime = RuntimeId("test:fake-dsh"),
                    registration = ConnectionId("dsh_1"),
                    grantEpoch = 1L,
                    displayAlias = "DSH Test",
                ),
                requestedModelId = "deepseek-chat",
                requestedEffortId = null,
                capability = cap(engine = fakeDshId, attachments = false),
                existingBinding = null,
                expectedSelectionStamp = null,
                registration = registration(id = "dsh_1", epoch = 1L),
                catalog = null,
                workspaceGrant = null,
                hasUnsupportedAttachments = true,
                allowTestAdapters = true,
                newBindingIdGenerator = { BindingId("b_dsh") },
            ),
        )
        assertEquals(BlockCode.CONTEXT_UNSUPPORTED, (decision as PlanDecision.Blocked).reason)
    }
}
