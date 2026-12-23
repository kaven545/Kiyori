package com.kiyori.capability.engines

enum class EngineRunPhase {
    PREPARED,
    START_INTENT,
    RUNNING,
    WAITING_APPROVAL,
    COMPLETED,
    FAILED,
    INTERRUPTED,
    UNCERTAIN,
    ;

    val isTerminal: Boolean
        get() = this == COMPLETED || this == FAILED || this == INTERRUPTED || this == UNCERTAIN
}

enum class EngineTerminalStatus {
    COMPLETED,
    FAILED,
    INTERRUPTED,
    UNCERTAIN,
}

enum class EngineItemKind {
    AGENT_MESSAGE,
    FILE_READ,
    FILE_CHANGE,
    PATCH_PROPOSAL,
    COMMAND_EXECUTION,
    MCP_TOOL,
    DYNAMIC_TOOL,
    WEB_SEARCH,
    IMAGE_GENERATION,
    IMAGE_VIEW,
    AUTO_APPROVAL_REVIEW,
    COLLAB_AGENT,
    CONTEXT_COMPACTION,
    PLAN,
    REASONING_SUMMARY,
    OTHER,
}

enum class EngineActionState {
    PENDING,
    APPROVED,
    CLAIMED,
    APPLIED,
    DENIED,
    EXPIRED,
    FAILED,
    UNKNOWN,
}

data class PendingRequestRef(
    val hostEpoch: Long,
    val threadId: String,
    val turnId: String,
    val rpcId: String,
    val itemId: String?,
    val requestDigest: String,
    val policyRevision: Long,
    val requestKind: String,
    val summary: String,
    val affectedPaths: List<String> = emptyList(),
    val availableDecisions: List<String> = listOf("accept", "decline"),
    val sessionInstanceId: String = "",
    val payload: InteractionPayload? = null,
)

enum class UserDecision(val wireValue: String) {
    ACCEPT("accept"),
    DECLINE("decline"),
    CANCEL("cancel"),
}

enum class DecideOutcome {
    CONFIRMED,
    STALE_EPOCH,
    NOT_FOUND,
    SEND_FAILED,
}

data class EnginePlanStep(
    val id: String,
    val title: String,
    val status: String,
)

enum class EngineCompactionOrigin {
    MANUAL,
    AUTO,
    UNKNOWN,
}

@kotlinx.serialization.Serializable
data class EngineUsageReport(
    val totalInputTokens: Long? = null,
    val totalOutputTokens: Long? = null,
    val totalCachedInputTokens: Long? = null,
    val totalReasoningOutputTokens: Long? = null,
    val totalTokens: Long? = null,
    val lastInputTokens: Long? = null,
    val lastOutputTokens: Long? = null,
    val lastCachedInputTokens: Long? = null,
    val lastReasoningOutputTokens: Long? = null,
    val lastTokens: Long? = null,
    val modelContextWindow: Long? = null,
    val isPreCompaction: Boolean = false,
    val lastCacheWriteTokens: Long? = null,
    val totalCacheWriteTokens: Long? = null,
    // ACP context occupancy is independent of a multi-step turn's billable total.
    val contextUsedTokens: Long? = null,
    val isTurnUsage: Boolean = false,
) {
    /** Secondary constructor preserving compatibility with legacy Int call sites and tests. */
    constructor(
        totalInputTokens: Int?,
        totalOutputTokens: Int?,
        totalCachedInputTokens: Int?,
        lastInputTokens: Int?,
        lastOutputTokens: Int?,
        lastCachedInputTokens: Int?,
    ) : this(
        totalInputTokens = totalInputTokens?.toLong(),
        totalOutputTokens = totalOutputTokens?.toLong(),
        totalCachedInputTokens = totalCachedInputTokens?.toLong(),
        totalReasoningOutputTokens = null,
        totalTokens = if (totalInputTokens != null && totalOutputTokens != null) {
            totalInputTokens.toLong() + totalOutputTokens.toLong()
        } else null,
        lastInputTokens = lastInputTokens?.toLong(),
        lastOutputTokens = lastOutputTokens?.toLong(),
        lastCachedInputTokens = lastCachedInputTokens?.toLong(),
        lastReasoningOutputTokens = null,
        lastTokens = if (lastInputTokens != null && lastOutputTokens != null) {
            lastInputTokens.toLong() + lastOutputTokens.toLong()
        } else null,
        modelContextWindow = null,
        isPreCompaction = false,
    )

    /** Use the immutable pre-turn baseline even when several snapshots arrive for one prompt. */
    fun withTurnTotals(previous: EngineUsageReport?): EngineUsageReport {
        fun sum(base: Long?, value: Long?): Long? = when {
            value == null -> base
            base == null -> value
            base > Long.MAX_VALUE - value -> null
            else -> base + value
        }
        return copy(
            totalInputTokens = sum(previous?.totalInputTokens, lastInputTokens),
            totalOutputTokens = sum(previous?.totalOutputTokens, lastOutputTokens),
            totalCachedInputTokens = sum(previous?.totalCachedInputTokens, lastCachedInputTokens),
            totalCacheWriteTokens = sum(previous?.totalCacheWriteTokens, lastCacheWriteTokens),
            totalReasoningOutputTokens = sum(previous?.totalReasoningOutputTokens, lastReasoningOutputTokens),
            totalTokens = sum(previous?.totalTokens, lastTokens),
        )
    }

    val effectiveLastContextTokens: Long?
        get() = if (isTurnUsage) contextUsedTokens else lastTokens
            ?: if (lastInputTokens != null && lastOutputTokens != null) lastInputTokens + lastOutputTokens
            else lastInputTokens
}

sealed interface EngineEvent {
    val runId: RunId

    data class Started(
        override val runId: RunId,
        val threadId: String,
        val remoteTurnId: String,
        val hostEpoch: Long,
        val confirmedModelId: String? = null,
        val confirmedEffortId: String? = null,
        val confirmedProviderId: String? = null,
    ) : EngineEvent

    data class TextDelta(
        override val runId: RunId,
        val itemId: String,
        val delta: String,
    ) : EngineEvent

    data class ReasoningDelta(
        override val runId: RunId,
        val itemId: String,
        val delta: String,
        val isSummary: Boolean = true,
    ) : EngineEvent

    data class PlanDelta(
        override val runId: RunId,
        val itemId: String,
        val delta: String,
    ) : EngineEvent

    data class ItemUpsert(
        override val runId: RunId,
        val itemId: String,
        val kind: EngineItemKind,
        val state: String,
        val safeSummary: String,
        val finalText: String? = null,
        val toolName: String? = null,
        val detailInput: String? = null,
        val detailOutput: String? = null,
        val imagePath: String? = null,
        val imageBase64: String? = null,
    ) : EngineEvent

    data class ContextCompacted(
        override val runId: RunId,
        val summary: String,
        val origin: EngineCompactionOrigin = EngineCompactionOrigin.UNKNOWN,
        val itemId: String? = null,
    ) : EngineEvent

    data class PlanChanged(
        override val runId: RunId,
        val steps: List<EnginePlanStep>,
    ) : EngineEvent

    data class ApprovalRequested(
        override val runId: RunId,
        val request: PendingRequestRef,
    ) : EngineEvent

    data class ApprovalCleared(
        override val runId: RunId,
        val hostEpoch: Long,
        val rpcId: String,
    ) : EngineEvent

    data class ToolProgress(
        override val runId: RunId,
        val itemId: String,
        val message: String,
        val outputDelta: String? = null,
    ) : EngineEvent

    data class DiffReady(
        override val runId: RunId,
        val unifiedDiff: String,
        val affectedFiles: List<String>,
    ) : EngineEvent

    data class UsageObserved(
        override val runId: RunId,
        val usage: EngineUsageReport,
    ) : EngineEvent

    data class BudgetUpdated(
        override val runId: RunId,
        val limit: Int,
        val used: Int,
        val reserved: Int,
        val ordinaryRemaining: Int,
        val hardRemaining: Int,
        val phase: String,
    ) : EngineEvent

    data class ArtifactCommitted(
        override val runId: RunId,
        val receipt: WorkspaceArtifactReceipt,
    ) : EngineEvent

    data class Terminal(
        override val runId: RunId,
        val status: EngineTerminalStatus,
        val errorCode: String? = null,
        val safeMessage: String? = null,
    ) : EngineEvent
}

fun interface EngineEventSink {
    suspend fun onEvent(event: EngineEvent)
}
