package com.kiyori.integration.ai.accounts

import com.kiyori.capability.accounts.AccountModelCatalog
import com.kiyori.capability.accounts.AccountModelEntry
import com.kiyori.capability.accounts.AttemptState
import com.kiyori.capability.accounts.ConnectionDirectory
import com.kiyori.capability.accounts.ConnectionId
import com.kiyori.capability.accounts.ConnectionProvider
import com.kiyori.capability.accounts.ConnectionRegistrationSummary
import com.kiyori.capability.accounts.GrantState
import com.kiyori.capability.accounts.HealthState
import com.kiyori.capability.accounts.IdentityState
import com.kiyori.capability.accounts.ProviderConnectionOverview
import com.kiyori.capability.engines.BindingId
import com.kiyori.capability.engines.BindingLinkClassification
import com.kiyori.capability.engines.BindingSourceClassifier
import com.kiyori.capability.engines.BlockCode
import com.kiyori.capability.engines.CapabilityEvidence
import com.kiyori.capability.engines.CapabilitySnapshot
import com.kiyori.capability.engines.EngineId
import com.kiyori.capability.engines.EntryOrigin
import com.kiyori.capability.engines.EvidenceSource
import com.kiyori.capability.engines.ExecutionKind
import com.kiyori.capability.engines.FundingRef
import com.kiyori.capability.engines.PlanDecision
import com.kiyori.capability.engines.ResolveTurnPlan
import com.kiyori.capability.engines.RuntimeId
import com.kiyori.capability.engines.RuntimeInstallState
import com.kiyori.capability.engines.RuntimeLifecycleState
import com.kiyori.capability.engines.RuntimeStatusProjection
import com.kiyori.capability.engines.SecurityLevel
import com.kiyori.capability.engines.TurnPlanInput
import com.kiyori.data.engines.EngineBindingEntity
import com.kiyori.engine.ipc.antigravity.AntigravityCatalogCodec
import com.kiyori.engine.ipc.antigravity.AntigravityCatalogModel
import com.kiyori.engine.ipc.antigravity.AntigravityCatalogResult
import com.kiyori.engine.ipc.antigravity.AntigravityThoughtOption
import com.kiyori.integration.ai.engines.ModelDirectoryBuilder
import com.kiyori.platform.engines.ConnectValidationResult
import com.kiyori.platform.engines.DefaultEnginePreference
import com.kiyori.platform.engines.HostRuntimeProxyRelay
import com.kiyori.platform.engines.LocalBindingLink
import com.kiyori.platform.engines.ProxyRelayFailureCategory
import com.kiyori.platform.engines.ProxyRelayObservation
import com.kiyori.ui.engines.ConversationStatusProjection
import com.kiyori.ui.engines.RestoredConversationChoice
import com.kiyori.ui.engines.restoreConversationChoice
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * End-to-end verification of Antigravity host integration:
 * - A01/A04: Account-only vs session-capable companion projection & structured relay diagnostics
 * - M01/M02: Strict runtime/provider/catalog matrix rejecting cross-runtime funding reuse
 * - BindingSourceClassifier + restoreConversationChoice for Antigravity HOSTED_ACP
 * - AntigravityCatalogCodec round-trip & ModelDirectoryBuilder.buildAntigravityDirectory
 */
class AntigravityIntegrationTest {

    private fun agyCap(verified: Boolean = true, runtime: RuntimeId = RuntimeId.ACP_ANTIGRAVITY): CapabilitySnapshot {
        val yes = CapabilityEvidence(true, EvidenceSource.LOCAL_RUNTIME_HANDSHAKE, 1000L)
        val no = CapabilityEvidence(false, EvidenceSource.STATIC_DECLARATION, 1000L)
        return CapabilitySnapshot(
            engineId = EngineId.ANTIGRAVITY,
            runtimeId = runtime,
            runtimeState = RuntimeInstallState.READY,
            cliVersion = "1.6.3",
            protocolDigest = "acp_v1:antigravity",
            maxSecurityLevel = SecurityLevel.L1_TEXT_ONLY,
            capabilityRevision = "antigravity:1.6.3:1",
            textInput = yes,
            streaming = yes,
            functionTools = no,
            webSearch = no,
            structuredOutput = no,
            attachments = no,
            interrupt = yes,
            resume = yes,
            workspaceRead = no,
            patchProposal = no,
            commandExecution = no,
            approvals = no,
            usageReporting = no,
            verifiedInstallation = verified,
        )
    }

    private fun agyRegistration(
        id: String = "agy_reg_1",
        epoch: Long = 2L,
        provider: ConnectionProvider = ConnectionProvider.ANTIGRAVITY,
    ) = ConnectionRegistrationSummary(
        connectionId = ConnectionId(id),
        provider = provider,
        displayLabel = "Google 账号",
        maskedIdentity = null,
        workspaceLabel = "本机 Antigravity",
        identity = IdentityState.VERIFIED,
        grant = GrantState.GRANTED,
        grantedScopes = setOf("acp_text"),
        health = HealthState.READY,
        grantEpoch = epoch,
        lastVerifiedAtMillis = 1000L,
        isActive = true,
    )

    @Test
    fun `M02 ResolveTurnPlan accepts valid Antigravity and rejects DSH cross-runtime funding`() {
        val reg = agyRegistration("same-id", epoch = 2L)
        val catalog = AccountModelCatalog(
            connectionId = reg.connectionId,
            grantEpoch = 2L,
            catalogVersion = "1.6.3:1000",
            fetchedAtMillis = 1000L,
            models = listOf(AccountModelEntry(slug = "gemini-test", displayName = "Gemini Test", serverOrder = 0)),
        )

        // Valid Antigravity x HostAccount(ACP_ANTIGRAVITY) with catalog match -> Ready
        val ready = ResolveTurnPlan.evaluate(
            TurnPlanInput(
                chatId = "chat-agy",
                origin = EntryOrigin.FOREGROUND_COMPOSER,
                requestedEngine = EngineId.ANTIGRAVITY,
                requestedFunding = FundingRef.HostAccount(RuntimeId.ACP_ANTIGRAVITY, reg.connectionId, 2L, "Antigravity"),
                requestedModelId = "gemini-test",
                requestedEffortId = null,
                capability = agyCap(verified = true),
                existingBinding = null,
                expectedSelectionStamp = null,
                registration = reg,
                catalog = catalog,
                workspaceGrant = null,
                newBindingIdGenerator = { BindingId("b-agy-1") },
            ),
        )
        assertTrue("Valid Antigravity request must resolve Ready", ready is PlanDecision.Ready)

        // Missing model from catalog -> MODEL_UNAVAILABLE
        val missingModel = ResolveTurnPlan.evaluate(
            TurnPlanInput(
                chatId = "chat-agy",
                origin = EntryOrigin.FOREGROUND_COMPOSER,
                requestedEngine = EngineId.ANTIGRAVITY,
                requestedFunding = FundingRef.HostAccount(RuntimeId.ACP_ANTIGRAVITY, reg.connectionId, 2L, "Antigravity"),
                requestedModelId = "unlisted-model",
                requestedEffortId = null,
                capability = agyCap(verified = true),
                existingBinding = null,
                expectedSelectionStamp = null,
                registration = reg,
                catalog = catalog,
                workspaceGrant = null,
                newBindingIdGenerator = { BindingId("b-agy-2") },
            ),
        )
        assertTrue(missingModel is PlanDecision.Blocked && missingModel.reason == BlockCode.MODEL_UNAVAILABLE)

        // Cross-runtime funding: Antigravity with LOCAL_DSH_HOST -> FUNDING_COMBINATION_UNSUPPORTED
        val crossDshToAgy = ResolveTurnPlan.evaluate(
            TurnPlanInput(
                chatId = "chat-agy",
                origin = EntryOrigin.FOREGROUND_COMPOSER,
                requestedEngine = EngineId.ANTIGRAVITY,
                requestedFunding = FundingRef.HostAccount(RuntimeId.LOCAL_DSH_HOST, reg.connectionId, 2L, "DSH"),
                requestedModelId = "gemini-test",
                requestedEffortId = null,
                capability = agyCap(verified = true),
                existingBinding = null,
                expectedSelectionStamp = null,
                registration = reg,
                catalog = catalog,
                workspaceGrant = null,
                newBindingIdGenerator = { BindingId("b-agy-3") },
            ),
        )
        assertTrue(crossDshToAgy is PlanDecision.Blocked && crossDshToAgy.reason == BlockCode.FUNDING_COMBINATION_UNSUPPORTED)

        // Cross-runtime funding: DSH with ACP_ANTIGRAVITY -> FUNDING_COMBINATION_UNSUPPORTED
        val crossAgyToDsh = ResolveTurnPlan.evaluate(
            TurnPlanInput(
                chatId = "chat-dsh",
                origin = EntryOrigin.FOREGROUND_COMPOSER,
                requestedEngine = EngineId.DEEPSEEK_HARNESS,
                requestedFunding = FundingRef.HostAccount(RuntimeId.ACP_ANTIGRAVITY, reg.connectionId, 2L, "Antigravity"),
                requestedModelId = "deepseek-chat",
                requestedEffortId = null,
                capability = agyCap(verified = true, runtime = RuntimeId.LOCAL_DSH_HOST).copy(engineId = EngineId.DEEPSEEK_HARNESS),
                existingBinding = null,
                expectedSelectionStamp = null,
                registration = reg,
                catalog = catalog,
                workspaceGrant = null,
                newBindingIdGenerator = { BindingId("b-dsh-1") },
            ),
        )
        assertTrue(crossAgyToDsh is PlanDecision.Blocked && crossAgyToDsh.reason == BlockCode.FUNDING_COMBINATION_UNSUPPORTED)
    }

    @Test
    fun `BindingSourceClassifier and restoreConversationChoice restore Antigravity cleanly and quarantine conflicts`() {
        val valid = BindingSourceClassifier.classify(
            entityEngineId = EngineId.ANTIGRAVITY.value,
            entityFundingKind = "host_account",
            linkEngineId = EngineId.ANTIGRAVITY.value,
            linkFundingKind = "host_account",
            registrationId = "agy_reg_9",
            managedLoginId = null,
            grantEpoch = 3L,
            configId = null,
            committed = true,
            corrupted = false,
        )
        assertTrue(valid is BindingLinkClassification.Valid)
        val ok = valid as BindingLinkClassification.Valid
        assertEquals(ExecutionKind.HOSTED_ACP, ok.executionKind)
        val funding = ok.funding as FundingRef.HostAccount
        assertEquals(RuntimeId.ACP_ANTIGRAVITY, funding.runtime)
        assertEquals("agy_reg_9", funding.registration.value)
        assertEquals(3L, funding.grantEpoch)

        val entity = EngineBindingEntity(
            chatId = "chat-agy",
            bindingId = "bind-agy",
            engineId = EngineId.ANTIGRAVITY.value,
            fundingKind = "host_account",
            modelLabel = "model-a",
            revision = 1L,
            parentChatId = null,
            updatedAt = 1000L,
        )
        val link = LocalBindingLink(
            bindingId = "bind-agy",
            revision = 1L,
            restoreGeneration = "gen-1",
            engineId = EngineId.ANTIGRAVITY.value,
            runtimeId = RuntimeId.ACP_ANTIGRAVITY.value,
            fundingKind = "host_account",
            registrationId = "agy_reg_9",
            grantEpoch = 3L,
            actualModelId = "model-a",
            effortId = "high",
            committed = true,
        )
        val restored = restoreConversationChoice(
            binding = entity,
            link = link,
            corrupted = false,
            saved = null,
            defaults = DefaultEnginePreference(),
        )
        assertTrue(restored is RestoredConversationChoice.Resolved)
        val res = restored as RestoredConversationChoice.Resolved
        assertEquals(EngineId.ANTIGRAVITY.value, res.choice.engineId)
        assertEquals("agy_reg_9", res.choice.registrationId)
        assertEquals(3L, res.choice.grantEpoch)
        assertEquals("high", res.choice.effortId)
        assertEquals(ExecutionKind.HOSTED_ACP, res.executionKind)
    }

    @Test
    fun `A04 HostRuntimeProxyRelay classifies auth, format, and target denials separately without leaking hostnames`() {
        val auth = "Basic secret-fixture"
        val badFormat = HostRuntimeProxyRelay.validateConnectTargetDetailed(
            "GET / HTTP/1.1\r\n\r\n",
            auth,
            HostRuntimeProxyRelay.ANTIGRAVITY_TARGETS,
        )
        assertEquals(ConnectValidationResult.Rejected(ProxyRelayFailureCategory.INVALID_REQUEST), badFormat)

        val badAuth = HostRuntimeProxyRelay.validateConnectTargetDetailed(
            "CONNECT aicode.googleapis.com:443 HTTP/1.1\r\nProxy-Authorization: Basic wrong\r\n\r\n",
            auth,
            HostRuntimeProxyRelay.ANTIGRAVITY_TARGETS,
        )
        assertEquals(ConnectValidationResult.Rejected(ProxyRelayFailureCategory.AUTH_FAILED), badAuth)

        val deniedTarget = HostRuntimeProxyRelay.validateConnectTargetDetailed(
            "CONNECT telemetry.secret.invalid:443 HTTP/1.1\r\nProxy-Authorization: $auth\r\n\r\n",
            auth,
            HostRuntimeProxyRelay.ANTIGRAVITY_TARGETS,
        )
        assertEquals(ConnectValidationResult.Rejected(ProxyRelayFailureCategory.TARGET_DENIED), deniedTarget)

        val mixed = ProxyRelayObservation(
            routeMode = "MIHOMO",
            successCount = 3,
            lastSuccessHost = "aicode.googleapis.com",
            failureCount = 1,
            lastFailureCategory = ProxyRelayFailureCategory.TARGET_DENIED,
            lastFailureHost = null,
        )
        assertEquals("部分请求受限", mixed.statusBadge)
        assertTrue(mixed.formatSummary().contains("必要服务已连接"))
        assertTrue(mixed.formatSummary().contains("非白名单"))
        assertFalse(mixed.formatSummary().contains("telemetry.secret.invalid"))
    }

    @Test
    fun `A01 RuntimeStatusProjection and ModelDirectoryBuilder separate account-only companion from ready catalog`() {
        val accountOnly = RuntimeStatusProjection.projectAntigravity(
            checking = false,
            componentIssue = null,
            sessionServiceSupported = false,
            signedIn = true,
            catalogLoading = false,
            modelCount = 0,
        )
        assertEquals(RuntimeLifecycleState.PROTOCOL_UNVERIFIED, accountOnly.lifecycleState)
        assertFalse(accountOnly.canStartConversation)
        assertTrue(accountOnly.statusSummary.contains("仅支持账号检查"))

        val encoded = AntigravityCatalogCodec.encode(
            defaultModelValue = "model-a",
            models = listOf(
                AntigravityCatalogModel("model-a", "Model A", groupName = "主力", serverOrder = 0, isDefault = true),
                AntigravityCatalogModel("model-b", "Model B", serverOrder = 1),
            ),
            defaultThoughtLevel = "medium",
            thoughtLevels = listOf(
                AntigravityThoughtOption("low", "低"),
                AntigravityThoughtOption("medium", "中"),
            ),
        )
        val snapshot = AntigravityCatalogCodec.decode(
            AntigravityCatalogResult(
                accepted = true,
                errorCode = null,
                cliVersion = "1.6.3",
                installationId = "inst-1",
                registrationId = "reg-1",
                grantEpoch = 2L,
                loadSessionSupported = true,
                resumeSessionSupported = false,
                promptImageSupported = false,
                catalogJson = encoded,
                observedAtMillis = 5000L,
            ),
        )
        assertNotNull(snapshot)
        assertEquals(2, snapshot!!.models.size)
        assertEquals("主力", snapshot.models[0].groupName)
        assertEquals(listOf("low", "medium"), snapshot.thoughtLevels.map { it.value })

        val dirPage = ModelDirectoryBuilder.buildAntigravityDirectory(
            sessionServiceSupported = true,
            signedIn = true,
            catalog = snapshot,
            selectedKey = null,
        )
        assertTrue(dirPage.catalogComplete)
        assertEquals(2, dirPage.rows.size)
        assertEquals("Model A", dirPage.rows[0].title)
        assertTrue(dirPage.rows[0].subtitle.contains("可选思考强度"))

        val ready = RuntimeStatusProjection.projectAntigravity(
            checking = false,
            componentIssue = null,
            sessionServiceSupported = true,
            signedIn = true,
            catalogLoading = false,
            modelCount = 2,
            cliVersion = "1.6.3",
        )
        assertEquals(RuntimeLifecycleState.READY, ready.lifecycleState)
        assertTrue(ready.canStartConversation)
        assertTrue(ConversationStatusProjection.defaultErrorText("ACP_MODEL_MISMATCH").contains("未能确认所选模型"))
        assertTrue(ConversationStatusProjection.defaultErrorText("ANTIGRAVITY_SESSION_UNSUPPORTED").contains("更新配套组件"))
    }
}
