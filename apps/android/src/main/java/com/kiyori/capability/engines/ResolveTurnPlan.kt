package com.kiyori.capability.engines

import com.kiyori.capability.accounts.AccountModelCatalog
import com.kiyori.capability.accounts.ConnectionRegistrationSummary
import com.kiyori.capability.accounts.GrantState
import com.kiyori.capability.accounts.HealthState
import com.kiyori.capability.accounts.IdentityState

data class ExistingChatBindingSnapshot(
    val bindingId: BindingId,
    val revision: Long,
    val engineId: EngineId,
    val fundingKind: String,
    val modelId: String,
    val hasHistory: Boolean,
    val corrupted: Boolean = false,
    val hasUncertainPreviousRun: Boolean = false,
)

data class TurnPlanInput(
    val chatId: String,
    val origin: EntryOrigin,
    val requestedEngine: EngineId,
    val requestedFunding: FundingRef,
    val requestedModelId: String,
    val requestedEffortId: String?,
    val capability: CapabilitySnapshot,
    val existingBinding: ExistingChatBindingSnapshot?,
    val expectedSelectionStamp: SelectionStamp?,
    val currentChoiceRevision: Long? = null,
    val registration: ConnectionRegistrationSummary?,
    val catalog: AccountModelCatalog?,
    val managedCodexConnection: ManagedCodexConnectionSnapshot? = null,
    val workspaceGrant: WorkspaceGrantSummary?,
    val hasUnsupportedAttachments: Boolean = false,
    val hasCharacterCardConflict: Boolean = false,
    val characterCardName: String? = null,
    val firstTimeChatGptPlanConfirmed: Boolean = true,
    val switchPlanToApiConfirmed: Boolean = true,
    val workspaceGrantConfirmed: Boolean = true,
    val allowCodexOpenAiApi: Boolean = false,
    val allowTestAdapters: Boolean = false,
    val policyRevision: Long = 1L,
    val newBindingIdGenerator: () -> BindingId,
)

/**
 * Pure zero-I/O planner shared by both UI preview and actual turn admission.
 * Guarantees deterministic capability intersection, billing boundaries, and anti-fallback semantics.
 */
object ResolveTurnPlan {
    fun evaluate(input: TurnPlanInput): PlanDecision {
        // 1. Existing corrupted or uncertain chat must be repaired/reconciled first; never downgrade to legacy Kiyori.
        val existing = input.existingBinding
        if (existing != null && existing.corrupted) {
            return PlanDecision.Blocked(
                reason = BlockCode.BINDING_CORRUPTED,
                action = NextAction.REVIEW_SELECTION,
            )
        }
        if (existing != null && existing.hasUncertainPreviousRun) {
            return PlanDecision.Blocked(
                reason = BlockCode.SUBMISSION_UNCERTAIN,
                action = NextAction.RECONCILE_PREVIOUS_RUN,
            )
        }

        // 2. Check frozen selection stamp to prevent stale UI/queue submission after switching accounts/engines.
        val stamp = input.expectedSelectionStamp
        if (stamp != null && existing != null) {
            if (stamp.bindingId != existing.bindingId || stamp.revision != existing.revision) {
                return PlanDecision.Blocked(
                    reason = BlockCode.BINDING_STALE,
                    action = NextAction.REVIEW_SELECTION,
                )
            }
        }
        if (stamp != null && input.currentChoiceRevision != null &&
            stamp.choiceRevision > 0L && stamp.choiceRevision != input.currentChoiceRevision
        ) {
            return PlanDecision.Blocked(
                reason = BlockCode.BINDING_STALE,
                action = NextAction.REVIEW_SELECTION,
            )
        }

        val usesNewRoute = input.requestedEngine != EngineId.KIYORI ||
            input.requestedFunding is FundingRef.ChatGptPlan ||
            input.requestedFunding is FundingRef.CodexManaged ||
            input.requestedFunding is FundingRef.HostAccount

        // 3. Origin gate: non-interactive/background/external origins cannot invoke new engine/account routes.
        if (usesNewRoute && !input.origin.allowsNewEngineRoutes) {
            return PlanDecision.Blocked(
                reason = BlockCode.ORIGIN_DENIED,
                action = NextAction.RETURN_TO_CHAT,
            )
        }

        // 4. Validate legal (Engine x Funding) combination matrix.
        val combinationLegal = when (input.requestedEngine) {
            EngineId.KIYORI -> when (input.requestedFunding) {
                is FundingRef.ExistingConfig -> true
                is FundingRef.ChatGptPlan -> true
                is FundingRef.CodexManaged -> false
                is FundingRef.HostAccount -> false
            }

            EngineId.CODEX -> when (input.requestedFunding) {
                is FundingRef.ChatGptPlan -> true
                is FundingRef.CodexManaged -> true
                is FundingRef.ExistingConfig ->
                    input.allowCodexOpenAiApi && input.requestedFunding.officialOpenAiSingleKey
                is FundingRef.HostAccount -> false
            }

            EngineId.DEEPSEEK_HARNESS -> input.requestedFunding is FundingRef.HostAccount &&
                input.requestedFunding.runtime == RuntimeId.LOCAL_DSH_HOST
            EngineId.ANTIGRAVITY -> input.requestedFunding is FundingRef.HostAccount &&
                input.requestedFunding.runtime == RuntimeId.ACP_ANTIGRAVITY &&
                input.capability.runtimeId == RuntimeId.ACP_ANTIGRAVITY &&
                input.capability.verifiedInstallation
            else -> input.allowTestAdapters // Production strictly rejects unregistered engines (F02 / B01-02)
        }
        if (!combinationLegal) {
            return PlanDecision.Blocked(
                reason = BlockCode.FUNDING_COMBINATION_UNSUPPORTED,
                action = NextAction.REVIEW_SELECTION,
            )
        }

        // 5. Runtime health & install checks.
        when (input.capability.runtimeState) {
            RuntimeInstallState.BUILTIN, RuntimeInstallState.READY -> Unit
            RuntimeInstallState.NOT_INSTALLED, RuntimeInstallState.BINARY_NOT_BUNDLED -> {
                return PlanDecision.Blocked(
                    reason = BlockCode.HOST_NOT_INSTALLED,
                    action = NextAction.OPEN_ENGINE_MANAGEMENT,
                )
            }
            RuntimeInstallState.INCOMPATIBLE_VERSION -> {
                return PlanDecision.Blocked(
                    reason = BlockCode.HOST_INCOMPATIBLE,
                    action = NextAction.OPEN_ENGINE_MANAGEMENT,
                )
            }
            RuntimeInstallState.AUTH_REQUIRED -> {
                return PlanDecision.Blocked(
                    reason = BlockCode.GRANT_REQUIRED,
                    action = NextAction.CONNECT_ACCOUNT,
                )
            }
            // Admission verifies the installed package. open() performs the single mandatory
            // live handshake on the very connection used for the turn, before sending any token.
            RuntimeInstallState.VERIFYING -> if (input.requestedEngine != EngineId.CODEX ||
                !input.capability.verifiedInstallation) return PlanDecision.Blocked(
                    reason = BlockCode.HOST_UNTRUSTED, action = NextAction.OPEN_ENGINE_MANAGEMENT,
                )
            RuntimeInstallState.PAUSED, RuntimeInstallState.FAULTED -> {
                return PlanDecision.Blocked(
                    reason = BlockCode.HOST_UNTRUSTED,
                    action = NextAction.OPEN_ENGINE_MANAGEMENT,
                )
            }
        }

        // 6. Account & grant verification for ChatGPT Plan / Host Account routes.
        when (val funding = input.requestedFunding) {
            is FundingRef.ChatGptPlan -> {
                val reg = input.registration
                if (reg == null || reg.connectionId != funding.registration || reg.grantEpoch != funding.grantEpoch) {
                    return PlanDecision.Blocked(
                        reason = BlockCode.BINDING_STALE,
                        action = NextAction.REVIEW_SELECTION,
                    )
                }
                if (reg.identity == IdentityState.SIGNED_OUT || reg.identity == IdentityState.UNKNOWN) {
                    return PlanDecision.Blocked(
                        reason = BlockCode.GRANT_REQUIRED,
                        action = NextAction.CONNECT_ACCOUNT,
                    )
                }
                if (reg.identity == IdentityState.REAUTH_REQUIRED || reg.grant == GrantState.REVOKED) {
                    return PlanDecision.Blocked(
                        reason = BlockCode.GRANT_REVOKED,
                        action = NextAction.CONNECT_ACCOUNT,
                    )
                }
                if (reg.grant != GrantState.GRANTED) {
                    return PlanDecision.Blocked(
                        reason = BlockCode.GRANT_REQUIRED,
                        action = NextAction.REAUTHORIZE_PLAN,
                    )
                }
                if (reg.health == HealthState.LIMITED) {
                    return PlanDecision.Blocked(
                        reason = BlockCode.USAGE_LIMIT,
                        action = NextAction.OPEN_USAGE_PORTAL,
                    )
                }
                val catalog = input.catalog
                if (catalog == null ||
                    catalog.connectionId != reg.connectionId ||
                    catalog.grantEpoch != reg.grantEpoch ||
                    catalog.models.none { it.slug == input.requestedModelId }
                ) {
                    return PlanDecision.Blocked(
                        reason = BlockCode.MODEL_UNAVAILABLE,
                        action = NextAction.SELECT_MODEL,
                        allowSingleCatalogRefresh = true,
                    )
                }
            }

            is FundingRef.CodexManaged -> {
                if (funding.partitionId.isBlank()) {
                    return PlanDecision.Blocked(
                        reason = BlockCode.GRANT_REQUIRED,
                        action = NextAction.CONNECT_ACCOUNT,
                    )
                }
                val managed = input.managedCodexConnection
                if (managed != null) {
                    if (managed.partitionId != funding.partitionId || managed.grantEpoch != funding.grantEpoch) {
                        return PlanDecision.Blocked(
                            reason = BlockCode.BINDING_STALE,
                            action = NextAction.REVIEW_SELECTION,
                        )
                    }
                    if (!managed.ready) {
                        return PlanDecision.Blocked(
                            reason = BlockCode.GRANT_REVOKED,
                            action = NextAction.CONNECT_ACCOUNT,
                        )
                    }
                    if (managed.modelIds.isNotEmpty() && input.requestedModelId !in managed.modelIds) {
                        return PlanDecision.Blocked(
                            reason = BlockCode.MODEL_UNAVAILABLE,
                            action = NextAction.SELECT_MODEL,
                            allowSingleCatalogRefresh = true,
                        )
                    }
                }
                if (input.requestedModelId.isBlank()) {
                    return PlanDecision.Blocked(
                        reason = BlockCode.MODEL_UNAVAILABLE,
                        action = NextAction.SELECT_MODEL,
                    )
                }
            }

            is FundingRef.HostAccount -> {
                val reg = input.registration
                if (reg == null || reg.connectionId != funding.registration || reg.grantEpoch != funding.grantEpoch) {
                    return PlanDecision.Blocked(
                        reason = BlockCode.BINDING_STALE,
                        action = NextAction.REVIEW_SELECTION,
                    )
                }
                if (!reg.hasInferenceGrant) {
                    return PlanDecision.Blocked(
                        reason = BlockCode.GRANT_REQUIRED,
                        action = NextAction.CONNECT_ACCOUNT,
                    )
                }
                if (funding.runtime == RuntimeId.ACP_ANTIGRAVITY) {
                    val catalog = input.catalog
                    if (catalog == null ||
                        catalog.connectionId != reg.connectionId ||
                        catalog.grantEpoch != reg.grantEpoch ||
                        catalog.models.none { it.slug == input.requestedModelId }
                    ) {
                        return PlanDecision.Blocked(
                            reason = BlockCode.MODEL_UNAVAILABLE,
                            action = NextAction.SELECT_MODEL,
                            allowSingleCatalogRefresh = true,
                        )
                    }
                }
            }

            is FundingRef.ExistingConfig -> {
                if (input.requestedModelId.isBlank()) {
                    return PlanDecision.Blocked(
                        reason = BlockCode.MODEL_UNAVAILABLE,
                        action = NextAction.SELECT_MODEL,
                    )
                }
            }
        }

        // 7. Context & capability intersection checks.
        if (input.hasUnsupportedAttachments && !input.capability.attachments.supported) {
            return PlanDecision.Blocked(
                reason = BlockCode.CONTEXT_UNSUPPORTED,
                action = NextAction.REMOVE_UNSUPPORTED_CONTEXT,
            )
        }
        val grant = input.workspaceGrant
        if (grant != null && !grant.valid) {
            return PlanDecision.Blocked(
                reason = BlockCode.WORKSPACE_CHANGED,
                action = NextAction.REVIEW_WORKSPACE_DIFF,
            )
        }

        val bindingId = existing?.bindingId ?: input.newBindingIdGenerator()
        val revision = existing?.revision ?: 1L
        val plan = TurnPlan(
            chatId = input.chatId,
            bindingId = bindingId,
            revision = revision,
            engine = input.requestedEngine,
            runtime = input.capability.runtimeId,
            funding = input.requestedFunding,
            modelId = input.requestedModelId,
            effortId = input.requestedEffortId,
            capabilityRevision = input.capability.capabilityRevision,
            workspaceGrantId = grant?.grantId,
            policyRevision = input.policyRevision,
            origin = input.origin,
        )

        // 8. Explicit user confirmations (never silent fallback or silent billing switch).
        if (existing != null && existing.hasHistory) {
            if (existing.engineId != input.requestedEngine) {
                return PlanDecision.NeedsConfirmation(
                    impact = Impact.SwitchEngineOnExistingChat(existing.engineId, input.requestedEngine),
                    revision = revision,
                    pendingPlan = plan,
                )
            }
            if (existing.fundingKind != input.requestedFunding.kindId) {
                if (existing.fundingKind == "chatgpt_plan" &&
                    input.requestedFunding is FundingRef.ExistingConfig &&
                    !input.switchPlanToApiConfirmed
                ) {
                    return PlanDecision.NeedsConfirmation(
                        impact = Impact.SwitchPlanToApi(input.requestedFunding.displayAlias),
                        revision = revision,
                        pendingPlan = plan,
                    )
                }
                return PlanDecision.NeedsConfirmation(
                    impact = Impact.SwitchFundingOnExistingChat(existing.fundingKind, input.requestedFunding.kindId),
                    revision = revision,
                    pendingPlan = plan,
                )
            }
        }
        if (input.hasCharacterCardConflict) {
            return PlanDecision.NeedsConfirmation(
                impact = Impact.CharacterCardOverride(input.characterCardName.orEmpty()),
                revision = revision,
                pendingPlan = plan,
            )
        }
        if ((input.requestedFunding is FundingRef.ChatGptPlan || input.requestedFunding is FundingRef.CodexManaged) &&
            !input.firstTimeChatGptPlanConfirmed
        ) {
            val alias = when (val f = input.requestedFunding) {
                is FundingRef.ChatGptPlan -> f.workspaceAlias
                is FundingRef.CodexManaged -> f.workspaceAlias
                else -> "ChatGPT"
            }
            return PlanDecision.NeedsConfirmation(
                impact = Impact.FirstChatGptPlanUse(alias),
                revision = revision,
                pendingPlan = plan,
            )
        }
        if (grant != null && !input.workspaceGrantConfirmed) {
            return PlanDecision.NeedsConfirmation(
                impact = Impact.WorkspaceAccessGrant(grant.fileCount, grant.totalBytes, grant.rootAlias),
                revision = revision,
                pendingPlan = plan,
            )
        }

        return PlanDecision.Ready(plan)
    }
}
