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
    WEB_SEARCH,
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
)

enum class UserDecision(val wireValue: String) {
    ACCEPT("accept"),
    DECLINE("decline"),
    CANCEL("cancel"),
}

data class EnginePlanStep(
    val id: String,
    val title: String,
    val status: String,
)

@kotlinx.serialization.Serializable
data class EngineUsageReport(
    val totalInputTokens: Int?,
    val totalOutputTokens: Int?,
    val totalCachedInputTokens: Int?,
    val lastInputTokens: Int?,
    val lastOutputTokens: Int?,
    val lastCachedInputTokens: Int?,
)

sealed interface EngineEvent {
    val runId: RunId

    data class Started(
        override val runId: RunId,
        val threadId: String,
        val remoteTurnId: String,
        val hostEpoch: Long,
    ) : EngineEvent

    data class TextDelta(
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
