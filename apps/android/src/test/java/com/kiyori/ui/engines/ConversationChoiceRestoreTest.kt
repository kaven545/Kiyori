package com.kiyori.ui.engines

import com.kiyori.capability.accounts.ConnectionId
import com.kiyori.capability.engines.BindingId
import com.kiyori.capability.engines.BindingLinkClassification
import com.kiyori.capability.engines.BindingSourceClassifier
import com.kiyori.capability.engines.CodexSource
import com.kiyori.capability.engines.EngineId
import com.kiyori.capability.engines.ExecutionKind
import com.kiyori.capability.engines.FundingRef
import com.kiyori.data.engines.EngineBindingEntity
import com.kiyori.platform.engines.DefaultEnginePreference
import com.kiyori.platform.engines.LocalBindingLink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Covers R01, R02, R03, R04, S03, S04, S08:
 * - Native Kiyori + ChatGPT Plan (`BuiltInPlan`) restores cleanly after first turn & cold restart
 *   without throwing UNKNOWN_BOUND_ENGINE and without being misclassified as `usesHostedRunner`.
 * - Codex Official (`codex_managed`) preserves real positive `grantEpoch` (e.g. 7) when saved choice
 *   is missing, never falling back to 1L, and rejects stale epoch 6.
 * - Legacy hybrid `chatgpt_plan` bindings carrying a non-null `managedLoginId` are quarantined.
 * - Valid dual-field `codex_managed` bindings where `registrationId == managedLoginId` pass cleanly.
 */
class ConversationChoiceRestoreTest {

    private val defaultCodexPreset = DefaultEnginePreference(
        engineId = EngineId.CODEX.value,
        fundingKind = "chatgpt_plan",
        serviceTier = "fast",
        tools = setOf("files", "terminal"),
        managedLoginId = "default-managed-part",
        managedIdentity = "user@example.com",
    )

    @Test
    fun `R01 S03 kiyori built-in chatgpt_plan restores cleanly and never enters hosted runner`() {
        val entity = EngineBindingEntity(
            chatId = "chat-plan-1",
            bindingId = "bind-plan-1",
            engineId = EngineId.KIYORI.value,
            fundingKind = "chatgpt_plan",
            modelLabel = "GPT-5",
            revision = 1L,
            parentChatId = null,
            updatedAt = 1_800_000_000_000L,
        )
        val link = LocalBindingLink(
            bindingId = "bind-plan-1",
            revision = 1L,
            restoreGeneration = "gen-1",
            engineId = EngineId.KIYORI.value,
            runtimeId = "builtin:kiyori",
            fundingKind = "chatgpt_plan",
            registrationId = "reg-plan-a",
            grantEpoch = 4L,
            actualModelId = "gpt-5",
            effortId = "high",
            committed = true,
            managedLoginId = null,
        )

        val restored = restoreConversationChoice(
            binding = entity,
            link = link,
            corrupted = false,
            saved = null,
            defaults = defaultCodexPreset,
        )
        assertTrue(restored is RestoredConversationChoice.Resolved)
        val resolved = restored as RestoredConversationChoice.Resolved
        assertEquals(ExecutionKind.BUILTIN_PLAN, resolved.executionKind)
        assertEquals(EngineId.KIYORI.value, resolved.choice.engineId)
        assertEquals("chatgpt_plan", resolved.choice.fundingKind)
        assertEquals("reg-plan-a", resolved.choice.registrationId)
        assertEquals(4L, resolved.choice.grantEpoch)
        assertEquals("gpt-5", resolved.choice.modelId)
        assertEquals("high", resolved.choice.effortId)
        // Must NOT inherit Codex tools, speed tier, or managed login id.
        assertTrue(resolved.choice.tools.isEmpty())
        assertNull(resolved.choice.managedLoginId)
        assertEquals("standard", resolved.choice.serviceTier)

        val execution = ConversationExecution(
            chatId = "chat-plan-1",
            choice = resolved.choice,
            bound = true,
            bindingId = BindingId("bind-plan-1"),
            bindingRevision = 1L,
            history = true,
            locked = false,
            editable = true,
            ready = true,
            applyChoice = { _, _ -> },
        )
        assertTrue(execution.hasBinding)
        assertTrue(execution.isBuiltInPlan)
        assertFalse("BuiltInPlan must NEVER be treated as external hosted runner", execution.usesHostedRunner)
        assertFalse(execution.external)
        assertTrue(execution.requiresFrozenSelection)
        assertNull(execution.externalSelection)
    }

    @Test
    fun `R03 S08 codex_managed preserves real grantEpoch 7 when saved choice is deleted and rejects stale epoch 6`() {
        val entity = EngineBindingEntity(
            chatId = "chat-managed-1",
            bindingId = "bind-m-1",
            engineId = EngineId.CODEX.value,
            fundingKind = "codex_managed",
            modelLabel = "gpt-5.3-codex",
            revision = 2L,
            parentChatId = null,
            updatedAt = 1_800_000_000_000L,
        )
        val link = LocalBindingLink(
            bindingId = "bind-m-1",
            revision = 2L,
            restoreGeneration = "gen-1",
            engineId = EngineId.CODEX.value,
            runtimeId = "companion:codex-app-server",
            fundingKind = "codex_managed",
            registrationId = "part-official-a",
            managedLoginId = "part-official-a",
            grantEpoch = 7L,
            actualModelId = "gpt-5.3-codex",
            effortId = "medium",
            committed = true,
        )

        // Saved choice missing (e.g. cold start after clearing choice file) -> must restore epoch 7, NOT 1!
        val restoredNoSaved = restoreConversationChoice(
            binding = entity,
            link = link,
            corrupted = false,
            saved = null,
            defaults = defaultCodexPreset,
            activeManagedPartitionId = "part-official-a",
            activeManagedDisplayLabel = "a***@example.com · Pro",
        ) as RestoredConversationChoice.Resolved

        assertEquals(ExecutionKind.HOSTED_CODEX, restoredNoSaved.executionKind)
        assertEquals(7L, restoredNoSaved.choice.grantEpoch)
        assertEquals("part-official-a", restoredNoSaved.choice.managedLoginId)

        val exec = ConversationExecution(
            chatId = "chat-managed-1",
            choice = restoredNoSaved.choice,
            bound = true,
            bindingId = BindingId("bind-m-1"),
            bindingRevision = 2L,
            history = true,
            locked = false,
            editable = true,
            ready = true,
            applyChoice = { _, _ -> },
        )
        val extSel = requireNotNull(exec.externalSelection)
        val managedFunding = extSel.funding as FundingRef.CodexManaged
        assertEquals("part-official-a", managedFunding.partitionId)
        assertEquals(7L, managedFunding.grantEpoch)

        // Stale saved choice with epoch 6 -> MUST be quarantined (not silently accepted!)
        val staleSaved = restoredNoSaved.choice.copy(grantEpoch = 6L)
        val restoredStale = restoreConversationChoice(
            binding = entity,
            link = link,
            corrupted = false,
            saved = staleSaved,
            defaults = defaultCodexPreset,
        )
        assertTrue(restoredStale is RestoredConversationChoice.Quarantined)
        assertEquals("SAVED_CHOICE_IDENTITY_CONFLICT", (restoredStale as RestoredConversationChoice.Quarantined).code)
    }

    @Test
    fun `R04 S04 legacy hybrid chatgpt_plan with managedLoginId is quarantined and never borrows credentials`() {
        val hybrid = BindingSourceClassifier.classify(
            entityEngineId = EngineId.CODEX.value,
            entityFundingKind = "chatgpt_plan",
            linkEngineId = EngineId.CODEX.value,
            linkFundingKind = "chatgpt_plan",
            registrationId = "reg-plan-a",
            managedLoginId = "part-official-a",
            grantEpoch = 3L,
            configId = null,
            committed = true,
            corrupted = false,
        )
        assertTrue(hybrid is BindingLinkClassification.Quarantined)
        assertEquals("HYBRID_LEGACY_MANAGED_LINK", (hybrid as BindingLinkClassification.Quarantined).code)

        // Conflicting managed partitions are quarantined.
        val conflicting = BindingSourceClassifier.classify(
            entityEngineId = EngineId.CODEX.value,
            entityFundingKind = "codex_managed",
            linkEngineId = EngineId.CODEX.value,
            linkFundingKind = "codex_managed",
            registrationId = "part-a",
            managedLoginId = "part-b",
            grantEpoch = 3L,
            configId = null,
            committed = true,
            corrupted = false,
        )
        assertTrue(conflicting is BindingLinkClassification.Quarantined)
        assertEquals("CONFLICTING_MANAGED_PARTITIONS", (conflicting as BindingLinkClassification.Quarantined).code)

        // Missing epoch is quarantined.
        val missingEpoch = BindingSourceClassifier.classify(
            entityEngineId = EngineId.CODEX.value,
            entityFundingKind = "codex_managed",
            linkEngineId = EngineId.CODEX.value,
            linkFundingKind = "codex_managed",
            registrationId = "part-a",
            managedLoginId = "part-a",
            grantEpoch = null,
            configId = null,
            committed = true,
            corrupted = false,
        )
        assertTrue(missingEpoch is BindingLinkClassification.Quarantined)
        assertEquals("MISSING_GRANT_EPOCH", (missingEpoch as BindingLinkClassification.Quarantined).code)

        // Valid dual-field codex_managed with identical partition succeeds cleanly.
        val validDual = BindingSourceClassifier.classify(
            entityEngineId = EngineId.CODEX.value,
            entityFundingKind = "codex_managed",
            linkEngineId = EngineId.CODEX.value,
            linkFundingKind = "codex_managed",
            registrationId = "part-a",
            managedLoginId = "part-a",
            grantEpoch = 5L,
            configId = null,
            committed = true,
            corrupted = false,
        )
        assertTrue(validDual is BindingLinkClassification.Valid)
        val validFunding = (validDual as BindingLinkClassification.Valid).funding as FundingRef.CodexManaged
        assertEquals("part-a", validFunding.partitionId)
        assertEquals(5L, validFunding.grantEpoch)
    }

    @Test
    fun `unknown bound engine is quarantined instead of silently downgrading to Kiyori`() {
        val entity = EngineBindingEntity(
            chatId = "chat-unk",
            bindingId = "bind-unk",
            engineId = "future-engine-v9",
            fundingKind = "future_funding",
            modelLabel = "model-x",
            revision = 1L,
            parentChatId = null,
            updatedAt = 1_800_000_000_000L,
        )
        val link = LocalBindingLink(
            bindingId = "bind-unk",
            revision = 1L,
            restoreGeneration = "gen-1",
            engineId = "future-engine-v9",
            runtimeId = "future:runtime",
            fundingKind = "future_funding",
            actualModelId = "model-x",
            committed = true,
        )
        val restored = restoreConversationChoice(
            binding = entity,
            link = link,
            corrupted = false,
            saved = null,
            defaults = defaultCodexPreset,
        )
        assertTrue(restored is RestoredConversationChoice.Quarantined)
        assertTrue((restored as RestoredConversationChoice.Quarantined).code.startsWith("UNKNOWN_BOUND_ENGINE"))
    }

    @Test
    fun `CodexSource derives distinct opaque QuotaKeys per funding source and epoch`() {
        val plan = CodexSource.resolve(FundingRef.ChatGptPlan(ConnectionId("reg-1"), 2L, "Team B"))
        val official = CodexSource.resolve(FundingRef.CodexManaged("part-1", 2L, "Personal"))
        val officialNextEpoch = CodexSource.resolve(FundingRef.CodexManaged("part-1", 3L, "Personal"))

        assertEquals("openai_chatgpt_plan", plan.provider)
        assertEquals("openai", official.provider)
        assertFalse(plan.isManagedOfficial)
        assertTrue(official.isManagedOfficial)

        val kPlan = plan.toQuotaKey("gen-1")
        val kOfficial = official.toQuotaKey("gen-1")
        val kOfficialNext = officialNextEpoch.toQuotaKey("gen-1")

        assertTrue(kPlan.toOpaqueSlotId() != kOfficial.toOpaqueSlotId())
        assertTrue(kOfficial.toOpaqueSlotId() != kOfficialNext.toOpaqueSlotId())
        // Opaque slot id must never contain raw account identifiers.
        assertFalse(kOfficial.toOpaqueSlotId().contains("part-1"))
        assertFalse(kPlan.toOpaqueSlotId().contains("reg-1"))
        assertNotNull(kPlan.toString())
    }
}
