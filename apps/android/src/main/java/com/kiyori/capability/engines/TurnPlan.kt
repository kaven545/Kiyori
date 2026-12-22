package com.kiyori.capability.engines

import com.kiyori.capability.accounts.ConnectionId

sealed interface FundingRef {
    val kindId: String

    data class ExistingConfig(
        val configId: String,
        val revision: String,
        val displayAlias: String,
        val officialOpenAiSingleKey: Boolean = false,
    ) : FundingRef {
        override val kindId: String = "existing_config"
    }

    data class ChatGptPlan(
        val registration: ConnectionId,
        val grantEpoch: Long,
        val workspaceAlias: String,
    ) : FundingRef {
        override val kindId: String = "chatgpt_plan"
    }

    data class HostAccount(
        val runtime: RuntimeId,
        val registration: ConnectionId,
        val grantEpoch: Long,
        val displayAlias: String,
    ) : FundingRef {
        override val kindId: String = "host_account"
    }
}

enum class EntryOrigin(val allowsNewEngineRoutes: Boolean) {
    FOREGROUND_COMPOSER(true),
    PROJECT_ACTION(true),
    QUEUED_USER_CONFIRMED(true),
    QUEUED_AUTO(false),
    VOICE(false),
    CHARACTER_AUTO(false),
    GROUP_ORCHESTRATION(false),
    AUTO_CONTINUATION(false),
    SUBAGENT(false),
    EXTERNAL_HTTP(false),
    EXTERNAL_INTENT(false),
    NON_PERSISTENT(false),
    LEGACY_UNSPECIFIED(false),
}

data class SelectionStamp(
    val bindingId: BindingId?,
    val revision: Long,
    val engineId: EngineId,
    val fundingKind: String,
    val modelId: String,
    val workspaceRevision: Long = 0L,
)

data class TurnPlan(
    val chatId: String,
    val bindingId: BindingId,
    val revision: Long,
    val engine: EngineId,
    val runtime: RuntimeId,
    val funding: FundingRef,
    val modelId: String,
    val effortId: String?,
    val capabilityRevision: String,
    val workspaceGrantId: String?,
    val policyRevision: Long,
    val origin: EntryOrigin,
    val guidance: String = "",
    val webSearch: String = "disabled",
    val images: List<InlineEngineImage> = emptyList(),
    val enabledTools: Set<String> = emptySet(),
    val hostGrantId: String? = null,
    val imageConfigId: String? = null,
    val parentChatId: String? = null,
) {
    val isExternalEngine: Boolean
        get() = engine != EngineId.KIYORI

    val isChatGptPlanDirect: Boolean
        get() = engine == EngineId.KIYORI && funding is FundingRef.ChatGptPlan
}

enum class BlockCode {
    ORIGIN_DENIED,
    BINDING_STALE,
    BINDING_CORRUPTED,
    GRANT_REQUIRED,
    GRANT_REVOKED,
    MODEL_UNAVAILABLE,
    HOST_UNTRUSTED,
    HOST_INCOMPATIBLE,
    HOST_NOT_INSTALLED,
    HOST_BUSY,
    CONTEXT_UNSUPPORTED,
    USAGE_LIMIT,
    WORKSPACE_CHANGED,
    SUBMISSION_UNCERTAIN,
    FUNDING_COMBINATION_UNSUPPORTED,
    CHARACTER_BINDING_CONFLICT,
}

enum class NextAction {
    RETURN_TO_CHAT,
    REVIEW_SELECTION,
    CONNECT_ACCOUNT,
    REAUTHORIZE_PLAN,
    SELECT_MODEL,
    OPEN_ENGINE_MANAGEMENT,
    REMOVE_UNSUPPORTED_CONTEXT,
    OPEN_USAGE_PORTAL,
    REVIEW_WORKSPACE_DIFF,
    RECONCILE_PREVIOUS_RUN,
    CONTINUE_IN_NEW_CHAT,
}

sealed interface Impact {
    data class FirstChatGptPlanUse(val workspaceAlias: String) : Impact
    data class SwitchPlanToApi(val targetConfigAlias: String) : Impact
    data class SwitchEngineOnExistingChat(val fromEngine: EngineId, val toEngine: EngineId) : Impact
    data class SwitchFundingOnExistingChat(val fromKind: String, val toKind: String) : Impact
    data class WorkspaceAccessGrant(val fileCount: Int, val totalBytes: Long, val rootAlias: String) : Impact
    data class CharacterCardOverride(val characterName: String) : Impact
}

sealed interface PlanDecision {
    data class Ready(val plan: TurnPlan) : PlanDecision
    data class Blocked(
        val reason: BlockCode,
        val action: NextAction,
        val detail: String? = null,
        val allowSingleCatalogRefresh: Boolean = false,
    ) : PlanDecision

    data class NeedsConfirmation(
        val impact: Impact,
        val revision: Long,
        val pendingPlan: TurnPlan,
    ) : PlanDecision
}

data class WorkspaceGrantSummary(
    val grantId: String,
    val chatId: String,
    val rootAlias: String,
    val fileCount: Int,
    val totalBytes: Long,
    val excludedCount: Int,
    val grantEpoch: Long,
    val workspaceRevision: Long,
    val valid: Boolean,
)

enum class PatchProposalState {
    PENDING_REVIEW,
    APPROVED,
    APPLIED,
    REJECTED,
    CONFLICT,
    UNDONE,
    EXPIRED,
}

data class PatchProposalSummary(
    val proposalId: String,
    val runId: RunId,
    val fileRef: String,
    val relativePath: String,
    val rootAlias: String,
    val baseDigest: String,
    val targetDigest: String,
    val addedLines: Int,
    val removedLines: Int,
    val explanation: String,
    val state: PatchProposalState,
    val updatedAtMillis: Long,
)
