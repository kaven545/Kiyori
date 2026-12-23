package com.kiyori.platform.engines.acp

import com.kiyori.capability.engines.EngineId
import com.kiyori.capability.engines.RuntimeId

/**
 * Explicit ACP session resume strategy distinguishing `session/load` (history replay),
 * `session/resume` (no replay), and unsupported resume (must branch — NEVER silently call `new`)
 * (Chapter 09.4 / F16 / B10-05..B10-06).
 */
enum class AcpSessionResumeStrategy {
    /** Peer implements `session/load` and replays historical events; client must deduplicate local history. */
    LOAD_WITH_HISTORY_REPLAY,
    /** Peer implements negotiated `session/resume` without replaying historical messages. */
    RESUME_WITHOUT_REPLAY,
    /** Peer supports neither load nor resume; existing bound conversation MUST NOT call `session/new`! */
    UNSUPPORTED_MUST_BRANCH,
}

/**
 * Protocol dialect & capability profile for an ACP peer (e.g. reserved `Antigravity` preview or
 * future explicit DSH-ACP mode). Keeps Antigravity strictly `productionVisible = false` (B10-07).
 */
data class AcpPeerProfile(
    val engineId: EngineId,
    val runtimeId: RuntimeId,
    val displayName: String,
    val protocolVersion: Int = 1,
    val productionVisible: Boolean = false,
    val supportsLoadSession: Boolean = false,
    val supportsResumeSession: Boolean = false,
    val supportsPromptImage: Boolean = false,
    val exposesHostFs: Boolean = false,
    val exposesHostTerminal: Boolean = false,
) {
    fun resolveResumeStrategy(hasExistingSessionId: Boolean): AcpSessionResumeStrategy {
        if (!hasExistingSessionId) return AcpSessionResumeStrategy.RESUME_WITHOUT_REPLAY
        return when {
            supportsLoadSession -> AcpSessionResumeStrategy.LOAD_WITH_HISTORY_REPLAY
            supportsResumeSession -> AcpSessionResumeStrategy.RESUME_WITHOUT_REPLAY
            else -> AcpSessionResumeStrategy.UNSUPPORTED_MUST_BRANCH
        }
    }

    /**
     * When resuming via `LOAD_WITH_HISTORY_REPLAY`, replayed messages matching already-persisted
     * message IDs or prefixes must be deduplicated; when using `RESUME_WITHOUT_REPLAY`, client
     * keeps existing local messages untouched without duplicating them (B10-06).
     */
    fun shouldDeduplicateReplayedHistory(strategy: AcpSessionResumeStrategy): Boolean =
        strategy == AcpSessionResumeStrategy.LOAD_WITH_HISTORY_REPLAY

    companion object {
        /**
         * Reserved Antigravity preview profile: NEVER executable or visible in release builds (B10-07).
         */
        val ANTIGRAVITY_PREVIEW = AcpPeerProfile(
            engineId = EngineId.ANTIGRAVITY,
            runtimeId = RuntimeId.ACP_ANTIGRAVITY,
            displayName = "Antigravity",
            protocolVersion = 1,
            productionVisible = false,
            supportsLoadSession = false,
            supportsResumeSession = false,
            supportsPromptImage = false,
            exposesHostFs = false,
            exposesHostTerminal = false,
        )
    }
}
