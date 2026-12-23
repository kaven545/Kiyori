package com.kiyori.platform.services.core

import com.kiyori.capability.accounts.ConnectionDirectory
import com.kiyori.capability.accounts.ConnectionProvider
import com.kiyori.capability.engines.BindingId
import com.kiyori.capability.engines.EngineAdapter
import com.kiyori.capability.engines.EngineId
import com.kiyori.capability.engines.EntryOrigin
import com.kiyori.capability.engines.FundingRef
import com.kiyori.capability.engines.PlanDecision
import com.kiyori.capability.engines.ProbeInput
import com.kiyori.capability.engines.ProbeMode
import com.kiyori.capability.engines.ResolveTurnPlan
import com.kiyori.capability.engines.SelectionStamp
import com.kiyori.capability.engines.TurnPlanInput
import com.kiyori.capability.engines.WorkspaceGrantSummary
import com.kiyori.data.engines.EngineBindingRepository
import java.util.UUID

data class PrepareTurnRequest(
    val chatId: String,
    val origin: EntryOrigin,
    val requestedEngine: EngineId,
    val requestedFunding: FundingRef,
    val requestedModelId: String,
    val requestedEffortId: String?,
    val hasHistory: Boolean,
    val expectedSelectionStamp: SelectionStamp? = null,
    val currentChoiceRevision: Long? = null,
    val workspaceGrant: WorkspaceGrantSummary? = null,
    val hasUnsupportedAttachments: Boolean = false,
    val hasCharacterCardConflict: Boolean = false,
    val characterCardName: String? = null,
    val firstTimeChatGptPlanConfirmed: Boolean = true,
    val switchPlanToApiConfirmed: Boolean = true,
    val workspaceGrantConfirmed: Boolean = true,
    val managedCodexConnection: com.kiyori.capability.engines.ManagedCodexConnectionSnapshot? = null,
)

/**
 * Gathers finite local snapshots from repositories and feeds them into the pure zero-I/O
 * [ResolveTurnPlan.evaluate] planner so UI previews and actual sends make identical decisions.
 */
class PrepareTurnUseCase(
    private val adapterResolver: (EngineId) -> EngineAdapter?,
    private val connectionDirectory: ConnectionDirectory,
    private val bindingRepository: EngineBindingRepository,
) {
    suspend fun prepare(request: PrepareTurnRequest): PlanDecision {
        val adapter = adapterResolver(request.requestedEngine)
            ?: return PlanDecision.Blocked(
                reason = com.kiyori.capability.engines.BlockCode.HOST_NOT_INSTALLED,
                action = com.kiyori.capability.engines.NextAction.OPEN_ENGINE_MANAGEMENT,
            )
        val capability = adapter.inspect(ProbeInput(mode = ProbeMode.LOCAL_SNAPSHOT))
        val existingBinding = bindingRepository.toSnapshot(request.chatId, request.hasHistory)

        val registration = when (val funding = request.requestedFunding) {
            is FundingRef.ChatGptPlan ->
                connectionDirectory.overviewFor(ConnectionProvider.CHATGPT).value.registrations
                    .firstOrNull { it.connectionId == funding.registration }
            is FundingRef.CodexManaged -> null
            is FundingRef.HostAccount -> {
                val provider = when (funding.runtime) {
                    com.kiyori.capability.engines.RuntimeId.LOCAL_DSH_HOST -> ConnectionProvider.DEEPSEEK
                    com.kiyori.capability.engines.RuntimeId.ACP_ANTIGRAVITY -> ConnectionProvider.ANTIGRAVITY
                    else -> null
                }
                provider?.let { p ->
                    connectionDirectory.overviewFor(p).value.registrations
                        .firstOrNull { it.connectionId == funding.registration && it.provider == p }
                }
            }
            is FundingRef.ExistingConfig -> null
        }

        val catalog = when (val funding = request.requestedFunding) {
            is FundingRef.ChatGptPlan -> connectionDirectory.cachedCatalog(funding.registration)
            is FundingRef.HostAccount -> if (funding.runtime == com.kiyori.capability.engines.RuntimeId.ACP_ANTIGRAVITY) {
                connectionDirectory.cachedCatalog(funding.registration)
            } else {
                null
            }
            else -> null
        }

        return ResolveTurnPlan.evaluate(
            TurnPlanInput(
                chatId = request.chatId,
                origin = request.origin,
                requestedEngine = request.requestedEngine,
                requestedFunding = request.requestedFunding,
                requestedModelId = request.requestedModelId,
                requestedEffortId = request.requestedEffortId,
                capability = capability,
                existingBinding = existingBinding,
                expectedSelectionStamp = request.expectedSelectionStamp,
                currentChoiceRevision = request.currentChoiceRevision,
                registration = registration,
                catalog = catalog,
                managedCodexConnection = request.managedCodexConnection,
                workspaceGrant = request.workspaceGrant,
                hasUnsupportedAttachments = request.hasUnsupportedAttachments,
                hasCharacterCardConflict = request.hasCharacterCardConflict,
                characterCardName = request.characterCardName,
                firstTimeChatGptPlanConfirmed = request.firstTimeChatGptPlanConfirmed,
                switchPlanToApiConfirmed = request.switchPlanToApiConfirmed,
                workspaceGrantConfirmed = request.workspaceGrantConfirmed,
                newBindingIdGenerator = { BindingId(UUID.randomUUID().toString()) },
            ),
        )
    }
}
