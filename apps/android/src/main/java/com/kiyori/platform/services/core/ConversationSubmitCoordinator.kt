package com.kiyori.platform.services.core

import com.kiyori.capability.engines.RunId
import com.kiyori.capability.engines.SteerOutcome
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException

enum class InTurnFollowUpAction {
    STEER_CURRENT_TURN,
    QUEUE_FOR_NEXT_TURN,
    BLOCKED_WAIT_INTERACTION_OR_VERIFY,
}

data class FrozenFollowUpDraft(
    val chatId: String,
    val expectedRunId: RunId?,
    val rawText: String,
    val hasAttachments: Boolean,
    val draftVersion: Long,
)

sealed interface FollowUpSubmitResult {
    /** Steer accepted AND caller's draft still matches snapshot (safe to clear composer draft). */
    data class SteeredAndClearDraft(val trimmedText: String) : FollowUpSubmitResult

    /** Steer accepted, but user already edited draft or switched chats — DO NOT clear new draft (C02)! */
    data class SteeredKeepModifiedDraft(val trimmedText: String) : FollowUpSubmitResult

    /** User chose or needs queue; caller should enqueue cleanly. */
    data object RouteToQueue : FollowUpSubmitResult

    /** Steer delivery status is unknown (timeout/disconnect): keep draft, NEVER auto-queue or resend (C03)! */
    data class SteerUnknownKeepDraft(val code: String) : FollowUpSubmitResult

    /** Steer rejected by peer or before send: keep draft and explain without silently queuing (S10)! */
    data class SteerRejectedKeepDraft(val reason: String) : FollowUpSubmitResult

    /** Blocked because an unresolved approval/question or uncertain run needs attention first. */
    data class Blocked(val message: String) : FollowUpSubmitResult

    /** Duplicate rapid tap coalesced while an identical follow-up is already in flight. */
    data object DuplicateInFlightIgnored : FollowUpSubmitResult
}

/**
 * Single composer follow-up coordinator shared by Agent and Classic input bars (S10 / §7.1 / C01–C04).
 *
 * Guarantees:
 * - Explicitly distinguishes "补充本轮" (`STEER_CURRENT_TURN`) from "排到下一条" (`QUEUE_FOR_NEXT_TURN`).
 * - Attachments always route to queue ("附件将在下一轮发送") since `turn/steer` is text-only.
 * - After a user requests `STEER_CURRENT_TURN`, ANY failure or `Unknown` timeout preserves the
 *   user's draft and NEVER silently falls back to queuing or resending!
 * - Successful steer ONLY clears the composer if the current chat + draft text still match the
 *   frozen snapshot captured at click time (C02).
 */
class ConversationSubmitCoordinator {
    private val inFlightByChat = ConcurrentHashMap<String, String>()

    fun resolveInTurnAction(
        followUpMode: String,
        isExternalHosted: Boolean,
        isLiveRunning: Boolean,
        hasAttachments: Boolean,
        hasPendingInteractionOrUncertain: Boolean,
        supportsLiveSteer: Boolean = true,
    ): InTurnFollowUpAction {
        if (hasPendingInteractionOrUncertain) {
            return InTurnFollowUpAction.BLOCKED_WAIT_INTERACTION_OR_VERIFY
        }
        if (isExternalHosted && isLiveRunning && supportsLiveSteer && !hasAttachments && followUpMode == "steer") {
            return InTurnFollowUpAction.STEER_CURRENT_TURN
        }
        return InTurnFollowUpAction.QUEUE_FOR_NEXT_TURN
    }

    companion object {
        fun formatSteerRejectionMessage(reason: String): String = when (reason.trim().uppercase()) {
            "STEER_UNSUPPORTED" -> "当前运行时不支持中途补充本轮，草稿已保留"
            "NO_ACTIVE_RUN", "NO_ACTIVE_PEER", "SESSION_CLOSED_OR_EMPTY" -> "本轮已结束或尚未建立连接，草稿已保留"
            "TURN_NOT_STARTED", "MISSING_THREAD_ID" -> "本轮尚在准备中，请稍后再试，草稿已保留"
            "STALE_DRAFT" -> "当前回合状态已更新，草稿已保留"
            "EMPTY_DRAFT" -> "请输入要补充的内容"
            else -> "补充本轮未成功（$reason），草稿已保留"
        }
    }

    suspend fun submitSteer(
        snapshot: FrozenFollowUpDraft,
        dispatchSteer: suspend (chatId: String, text: String, expectedRunId: RunId?) -> SteerOutcome,
        draftStillMatches: () -> Boolean,
    ): FollowUpSubmitResult {
        val trimmed = snapshot.rawText.trim()
        if (trimmed.isEmpty()) {
            return FollowUpSubmitResult.SteerRejectedKeepDraft("EMPTY_DRAFT")
        }
        if (snapshot.hasAttachments) {
            return FollowUpSubmitResult.RouteToQueue
        }
        val dedupToken = "${snapshot.expectedRunId?.value.orEmpty()}|${snapshot.draftVersion}|$trimmed"
        if (inFlightByChat.putIfAbsent(snapshot.chatId, dedupToken) != null) {
            return FollowUpSubmitResult.DuplicateInFlightIgnored
        }
        return try {
            when (val outcome = dispatchSteer(snapshot.chatId, trimmed, snapshot.expectedRunId)) {
                is SteerOutcome.Accepted -> {
                    if (draftStillMatches()) {
                        FollowUpSubmitResult.SteeredAndClearDraft(trimmed)
                    } else {
                        FollowUpSubmitResult.SteeredKeepModifiedDraft(trimmed)
                    }
                }
                is SteerOutcome.Unknown -> FollowUpSubmitResult.SteerUnknownKeepDraft(outcome.code)
                is SteerOutcome.RejectedByPeer -> FollowUpSubmitResult.SteerRejectedKeepDraft(outcome.code)
                is SteerOutcome.RejectedBeforeSend -> FollowUpSubmitResult.SteerRejectedKeepDraft(outcome.reason)
                is SteerOutcome.StaleDraft -> FollowUpSubmitResult.SteerRejectedKeepDraft("STALE_DRAFT")
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } finally {
            inFlightByChat.remove(snapshot.chatId, dedupToken)
        }
    }
}
