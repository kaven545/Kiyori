package com.kiyori.integration.ai.engines

import com.kiyori.capability.accounts.ConnectionId
import com.kiyori.capability.engines.EngineId
import com.kiyori.capability.engines.ExecutionRoute
import com.kiyori.capability.engines.FundingRef
import com.kiyori.capability.engines.PlanDecision
import com.kiyori.capability.engines.ReconcileResult
import com.kiyori.capability.engines.RuntimeRegistration
import com.kiyori.platform.services.core.FrozenComposerSubmission
import com.kiyori.platform.services.core.PrepareTurnRequest
import com.kiyori.runtime.api.chat.llmprovider.AccessProfile
import com.kiyori.runtime.api.chat.llmprovider.AccountInferenceProfile

/**
 * Single authoritative route resolver separating:
 * - [ExecutionRoute.Existing]: classic Kiyori ModelConfig / API key / local model
 * - [ExecutionRoute.BuiltInPlan]: native Kiyori chat (`EnhancedAIService`) backed by a restricted
 *   ChatGPT Plan Responses lease (zero dependency on Codex companion APK)
 * - [ExecutionRoute.Hosted]: external hosted runtime session (Codex / DSH / ACP)
 *
 * Never defaults an unspecified or unknown engine to Codex or silently downgrades a bound chat to Kiyori.
 */
internal class ConversationRouteResolver(
    private val assembly: EngineAssembly,
) {
    val routeHandlers: RouteHandlerRegistry = RouteHandlerRegistry().apply {
        register(
            object : RegisteredRouteHandler {
                override val engine: EngineId = EngineId.KIYORI
                override val registration: RuntimeRegistration = RuntimeRegistration.BUILTIN_KIYORI
                override suspend fun prepare(input: FrozenComposerSubmission): ExecutionRoute {
                    val current = assembly.bindingRepository.getResolvedBinding(input.chatId)
                    val resolvedFundingKind = current?.entity?.fundingKind
                        ?: input.resolvedExternalSelection?.funding?.kindId
                        ?: input.execution?.fundingKind
                        ?: "existing_config"
                    return if (resolvedFundingKind == "chatgpt_plan") {
                        prepareBuiltInPlan(input, current)
                    } else {
                        val cfgId = input.execution?.configId?.takeIf { it.isNotBlank() }
                            ?: current?.localLink?.configId?.takeIf { it.isNotBlank() }
                            ?: "functional_default"
                        val cfgRev = input.execution?.revision?.takeIf { it > 0L }?.toString()
                            ?: current?.entity?.revision?.toString()
                            ?: "unresolved"
                        ExecutionRoute.Existing(
                            FundingRef.ExistingConfig(
                                configId = cfgId,
                                revision = cfgRev,
                                displayAlias = "Kiyori",
                            ),
                        )
                    }
                }
            },
        )
        register(
            object : RegisteredRouteHandler {
                override val engine: EngineId = EngineId.CODEX
                override val registration: RuntimeRegistration = RuntimeRegistration.COMPANION_CODEX
                override suspend fun prepare(input: FrozenComposerSubmission): ExecutionRoute =
                    ExecutionRoute.Hosted(assembly.prepareCodex(input))

                override suspend fun reconcile(target: RecoveryTarget): ReconcileResult? =
                    assembly.reconcileChatStatus(target.chatId, expectedRunId = target.runId)
            },
        )
        register(
            object : RegisteredRouteHandler {
                override val engine: EngineId = EngineId.DEEPSEEK_HARNESS
                override val registration: RuntimeRegistration = RuntimeRegistration.LOCAL_DSH
                override suspend fun prepare(input: FrozenComposerSubmission): ExecutionRoute =
                    ExecutionRoute.Hosted(assembly.prepareDsh(input))
            },
        )
    }

    suspend fun resolve(input: FrozenComposerSubmission): ExecutionRoute {
        // Reject contradictory legacy `codex` + generic `externalSelection` payloads immediately.
        val legacyCodex = input.codex
        val explicitExternal = input.externalSelection
        if (legacyCodex != null && explicitExternal != null) {
            check(
                explicitExternal.engineId == EngineId.CODEX &&
                    explicitExternal.modelId == legacyCodex.modelId &&
                    explicitExternal.funding == legacyCodex.funding,
            ) { "CONFLICTING_COMPOSER_SELECTIONS" }
        }

        val current = assembly.bindingRepository.getResolvedBinding(input.chatId)
        val resolvedEngine: EngineId = when {
            current != null -> EngineId(current.entity.engineId)
            input.resolvedExternalSelection != null -> input.resolvedExternalSelection!!.engineId
            input.execution != null -> EngineId(input.execution.engineId)
            else -> EngineId.KIYORI
        }
        val handler = routeHandlers.get(resolvedEngine)
            ?: error("UNSUPPORTED_RUNTIME:${resolvedEngine.value}")
        return handler.prepare(input)
    }

    private suspend fun prepareBuiltInPlan(
        input: FrozenComposerSubmission,
        current: com.kiyori.data.engines.ResolvedChatBinding?,
    ): ExecutionRoute.BuiltInPlan {
        val extSel = input.resolvedExternalSelection
        val funding: FundingRef.ChatGptPlan
        val requestedModelId: String
        val requestedEffortId: String?

        if (current == null) {
            check(input.selectionStamp == null) { "BINDING_STALE" }
            val selFunding = extSel?.funding as? FundingRef.ChatGptPlan
                ?: input.execution?.let { exec ->
                    val regId = exec.registrationId?.takeIf { it.isNotBlank() } ?: error("ACCOUNT_MISSING")
                    val epoch = exec.grantEpoch ?: error("GRANT_REQUIRED")
                    FundingRef.ChatGptPlan(ConnectionId(regId), epoch, "ChatGPT")
                }
                ?: error("ACCOUNT_MISSING")
            funding = selFunding
            requestedModelId = extSel?.modelId?.takeIf { it.isNotBlank() }
                ?: input.execution?.modelId?.takeIf { it.isNotBlank() }
                ?: error("MODEL_UNAVAILABLE")
            requestedEffortId = extSel?.effortId ?: input.execution?.effortId
        } else {
            val link = requireNotNull(current.localLink) { "BINDING_CORRUPTED" }
            check(
                !current.corrupted &&
                    current.entity.engineId == EngineId.KIYORI.value &&
                    link.fundingKind == "chatgpt_plan" &&
                    input.selectionStamp?.bindingId?.value == link.bindingId &&
                    input.selectionStamp.revision == current.entity.revision,
            ) { "BINDING_STALE" }
            val lockedReg = ConnectionId(requireNotNull(link.registrationId) { "BINDING_CORRUPTED" })
            val lockedEpoch = requireNotNull(link.grantEpoch) { "BINDING_CORRUPTED" }
            funding = FundingRef.ChatGptPlan(lockedReg, lockedEpoch, "ChatGPT")
            if (extSel != null) {
                val f = extSel.funding as? FundingRef.ChatGptPlan ?: error("BINDING_STALE")
                check(f.registration == lockedReg && f.grantEpoch == lockedEpoch) { "BINDING_STALE" }
            }
            requestedModelId = extSel?.modelId?.takeIf { it.isNotBlank() }
                ?: input.execution?.modelId?.takeIf { it.isNotBlank() }
                ?: link.actualModelId
            requestedEffortId = extSel?.effortId ?: input.execution?.effortId ?: link.effortId
        }

        val account = assembly.connectionDirectory.chatGpt.value.registrations
            .firstOrNull { it.connectionId == funding.registration }
            ?: error("ACCOUNT_MISSING")
        check(account.hasInferenceGrant && account.grantEpoch == funding.grantEpoch) { "GRANT_REQUIRED" }

        val cached = assembly.connectionDirectory.cachedCatalog(account.connectionId)
        val catalog = if (cached == null || cached.isExpired(System.currentTimeMillis())) {
            assembly.connectionDirectory.chatGptOwner.refreshCatalog(account.connectionId).getOrThrow()
        } else {
            cached
        }
        val model = catalog.models.singleOrNull { it.slug == requestedModelId } ?: error("MODEL_UNAVAILABLE")
        check(requestedEffortId == null || requestedEffortId in model.supportedEfforts) { "MODEL_UNAVAILABLE" }

        val decision = assembly.prepareTurnUseCase.prepare(
            PrepareTurnRequest(
                chatId = input.chatId,
                origin = input.entryOrigin,
                requestedEngine = EngineId.KIYORI,
                requestedFunding = funding,
                requestedModelId = model.slug,
                requestedEffortId = requestedEffortId,
                hasHistory = current != null,
                expectedSelectionStamp = input.selectionStamp,
                currentChoiceRevision = input.execution?.revision,
                firstTimeChatGptPlanConfirmed = (input.execution?.firstChatGptPlanConfirmed == true) || current != null,
            ),
        )
        val plan = when (decision) {
            is PlanDecision.Ready -> decision.plan.copy(
                parentChatId = input.execution?.parentChatId,
                modelSupportsVision = model.supportsVision || !model.visionDeclared,
            )
            is PlanDecision.Blocked -> error(decision.reason.name)
            is PlanDecision.NeedsConfirmation -> error("CONFIRMATION_REQUIRED")
        }

        // Persist Kiyori+ChatGptPlan binding on first turn so subsequent turns & cold restarts
        // stay locked to this subscription funding without ever falling back to API keys.
        if (current == null) {
            assembly.bindingRepository.bindChat(
                chatId = plan.chatId,
                engineId = EngineId.KIYORI,
                runtimeId = plan.runtime,
                funding = funding,
                modelId = model.slug,
                modelLabel = model.displayName.ifBlank { model.slug },
                effortId = requestedEffortId,
                initialId = plan.bindingId,
                parentChatId = plan.parentChatId,
            )
        }

        val profile = AccountInferenceProfile(
            bindingId = plan.bindingId,
            connectionId = funding.registration,
            grantEpoch = funding.grantEpoch,
            modelSlug = model.slug,
            displayName = model.displayName.ifBlank { model.slug },
            effortId = requestedEffortId,
            supportsVision = model.supportsVision,
            supportsTools = model.supportsTools,
            supportsWebSearch = model.supportsWebSearch,
        )
        return ExecutionRoute.BuiltInPlan(plan = plan, profile = profile)
    }
}
