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

    /**
     * Codex companion-managed official ChatGPT login (isolated UID partition, no SIWC token lease).
     * Valid exclusively for [EngineId.CODEX].
     */
    data class CodexManaged(
        val partitionId: String,
        val grantEpoch: Long,
        val workspaceAlias: String,
    ) : FundingRef {
        override val kindId: String = "codex_managed"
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
    val choiceRevision: Long = 0L,
    val policyRevision: Long = 1L,
    val characterRevision: Long = 0L,
    val grantEpoch: Long? = null,
    val declarationFingerprint: String? = null,
)

enum class CodexPermissionPreset(
    val id: String,
    val approvalPolicy: String,
    val approvalsReviewer: String?,
    val sandboxMode: String,
) {
    ASK("ask", "on-request", "user", "workspace-write"),
    AUTO_REVIEW("auto_review", "on-request", "auto_review", "workspace-write"),
    FULL_ACCESS("full_access", "never", null, "danger-full-access"),
    READ_ONLY("read_only", "on-request", "user", "read-only"),
    ;

    companion object {
        fun parse(raw: String?): CodexPermissionPreset =
            entries.firstOrNull { it.id.equals(raw?.trim(), ignoreCase = true) } ?: ASK
    }
}

enum class CodexReasoningSummary(val wireValue: String) {
    AUTO("auto"),
    CONCISE("concise"),
    DETAILED("detailed"),
    NONE("none"),
    ;

    companion object {
        fun parse(raw: String?): CodexReasoningSummary =
            entries.firstOrNull { it.wireValue.equals(raw?.trim(), ignoreCase = true) } ?: DETAILED
    }
}

enum class CodexOutputVerbosity(val wireValue: String) {
    LOW("low"),
    MEDIUM("medium"),
    HIGH("high"),
    ;

    companion object {
        fun parse(raw: String?): CodexOutputVerbosity =
            entries.firstOrNull { it.wireValue.equals(raw?.trim(), ignoreCase = true) } ?: HIGH
    }
}

enum class CodexServiceTier(val id: String, val wireValue: String?) {
    STANDARD("standard", null),
    FAST("fast", "fast"),
    ;

    companion object {
        fun parse(raw: String?): CodexServiceTier =
            entries.firstOrNull { it.id.equals(raw?.trim(), ignoreCase = true) } ?: STANDARD
    }
}

enum class CodexFollowUpMode(val id: String) {
    STEER("steer"),
    QUEUE("queue"),
    ;

    companion object {
        fun parse(raw: String?): CodexFollowUpMode =
            entries.firstOrNull { it.id.equals(raw?.trim(), ignoreCase = true) } ?: STEER
    }
}

enum class CodexImageSourceMode(val id: String) {
    /** Only the explicitly linked official app-server login can provide this tool. */
    CODEX_OFFICIAL("codex_official"),
    /** Explicit Kiyori drawing extension selected in Engine Tool Connections. */
    KIYORI_EXTENSION("kiyori_extension"),
    OPENAI_API("openai_api"),
    /** Legacy value kept for decoding; never guesses an extension automatically. */
    LOCAL_NIGHTMARE("local_nightmare"),
    DISABLED("disabled"),
    ;

    companion object {
        fun parse(raw: String?): CodexImageSourceMode =
            entries.firstOrNull { it.id.equals(raw?.trim(), ignoreCase = true) } ?: DISABLED
    }
}

data class CodexWorkspaceRoot(
    val displayPath: String,
    val hostPath: String,
    val terminalPath: String,
    val environment: String, // "android" | "linux"
    val isDefaultPolicy: Boolean = false,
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
    val permissionPreset: CodexPermissionPreset = CodexPermissionPreset.ASK,
    val reasoningSummary: CodexReasoningSummary = CodexReasoningSummary.DETAILED,
    val outputVerbosity: CodexOutputVerbosity = CodexOutputVerbosity.HIGH,
    val serviceTier: CodexServiceTier = CodexServiceTier.STANDARD,
    val resolvedServiceTierForTurn: String = "default",
    val followUpMode: CodexFollowUpMode = CodexFollowUpMode.STEER,
    val imageSourceMode: CodexImageSourceMode = CodexImageSourceMode.DISABLED,
    val imageProviderId: String? = null,
    val webSearchProviderId: String? = null,
    val workspaceRoots: List<String> = emptyList(),
    val workspaceBindings: List<CodexWorkspaceRoot> = emptyList(),
    val codeModeEnabled: Boolean = true,
    val toolDeclarationFingerprint: String = "",
    val managedLoginId: String? = null,
    val nativeImages: Boolean = false,
    val allowedToolIds: Set<String>? = null,
    val characterCardId: String? = null,
    val characterCardRevision: Long = 0L,
    val characterStylePrompt: String = "",
    val characterForbiddenTools: Set<String> = emptySet(),
    val characterAllowedTools: Set<String>? = null,
    val guidanceExplicitlySet: Boolean = false,
    val modelSupportsVision: Boolean = true,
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
    TOOL_DECLARATION_CHANGED,
    HOST_SESSION_UNSUPPORTED,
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
