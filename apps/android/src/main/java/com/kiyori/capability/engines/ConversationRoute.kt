package com.kiyori.capability.engines

import com.kiyori.runtime.api.chat.llmprovider.AccountInferenceProfile

/**
 * Three distinct lifecycle timepoints for every runtime/model selection (Section B3):
 * - [NEW_CHAT_PRESET]: default initial values for future new chats only.
 * - [NEXT_TURN_CHOICE]: per-chat mutable next-turn choice keyed by chatId + choiceRevision.
 * - [ACTUAL_EXECUTION]: immutable per-run requested / accepted / reported audit record.
 */
enum class SelectionTimepoint {
    NEW_CHAT_PRESET,
    NEXT_TURN_CHOICE,
    ACTUAL_EXECUTION,
}

/**
 * Version stamp used purely for staleness detection across UI preview, persistence, and
 * final execution admission. Authorization is ALWAYS re-verified from the live owner record.
 */
data class VersionStamp(
    val choice: Long,
    val binding: Long? = null,
    val restore: Long = 0L,
    val grant: Long? = null,
    val catalog: Long? = null,
    val policy: Long = 1L,
    val workspace: Long? = null,
    val runtime: Long? = null,
)

/**
 * Executable route resolved by [com.kiyori.integration.ai.engines.ConversationRouteResolver].
 * Contains NO secret tokens and must never be serialized into route URLs or logs.
 */
sealed interface ExecutionRoute {
    /** Standard Kiyori built-in execution using an existing ModelConfig / API key pool / local model. */
    class Existing(val config: FundingRef.ExistingConfig) : ExecutionRoute

    /**
     * Native Kiyori chat (`EnhancedAIService`) backed by a restricted ChatGPT Plan Responses lease.
     * Never starts the Codex companion process and never enters `ExternalEngineTurnRunner`.
     */
    class BuiltInPlan(
        val plan: TurnPlan,
        val profile: AccountInferenceProfile,
    ) : ExecutionRoute

    /** External hosted runtime session (Codex companion, DSH Host, or ACP client). */
    class Hosted(val plan: TurnPlan) : ExecutionRoute
}

/**
 * Per-turn step identifier for native plan calls so disconnect after sending step N never
 * retries step N silently as potential duplicate billing (Section C2).
 */
data class PlanModelStepId(
    val runId: RunId,
    val stepOrdinal: Int,
    val attemptId: String,
)
