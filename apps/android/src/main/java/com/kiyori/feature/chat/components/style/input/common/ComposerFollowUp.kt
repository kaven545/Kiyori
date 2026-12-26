package com.kiyori.feature.chat.components.style.input.common

import android.content.Context
import androidx.compose.ui.text.input.TextFieldValue
import com.ai.assistance.operit.data.model.AttachmentInfo
import com.kiyori.capability.engines.EngineRunPhase
import com.kiyori.integration.ai.engines.EngineAssembly
import com.kiyori.platform.services.core.ConversationSubmitCoordinator
import com.kiyori.platform.services.core.FollowUpSubmitResult
import com.kiyori.platform.services.core.FrozenFollowUpDraft
import com.kiyori.platform.services.core.InTurnFollowUpAction
import com.kiyori.ui.engines.ConversationExecution
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Shared in-turn follow-up dispatcher (Live Steer vs Queue) eliminating duplication between
 * Agent and Classic input sections.
 */
internal fun dispatchComposerInTurnFollowUp(
    context: Context,
    scope: CoroutineScope,
    activeChatId: String?,
    execution: ConversationExecution?,
    userMessageText: String,
    attachments: List<AttachmentInfo>,
    currentChatIdProvider: () -> String?,
    currentMessageTextProvider: () -> String,
    onUserMessageChange: (TextFieldValue) -> Unit,
    onQueueMessage: () -> Unit,
    onShowToast: (String) -> Unit,
) {
    val assembly = EngineAssembly.getInstance(context)
    val runner = assembly.externalTurnRunner
    val activity = activeChatId?.let { runner.activityByChat.value[it] }
    val hasBlocking = activity?.pendingApproval != null || activity?.phase == EngineRunPhase.UNCERTAIN
    val liveSteerSupported = !activeChatId.isNullOrBlank() && runner.supportsLiveSteer(activeChatId)
    val followUpAction = assembly.submitCoordinator.resolveInTurnAction(
        followUpMode = execution?.choice?.followUpMode ?: "queue",
        isExternalHosted = execution?.usesHostedRunner == true,
        isLiveRunning = !activeChatId.isNullOrBlank() && runner.isRunningLive(activeChatId),
        hasAttachments = attachments.isNotEmpty(),
        hasPendingInteractionOrUncertain = hasBlocking,
        supportsLiveSteer = liveSteerSupported,
    )
    when (followUpAction) {
        InTurnFollowUpAction.BLOCKED_WAIT_INTERACTION_OR_VERIFY -> {
            onShowToast("请先处理当前请求或核对本轮状态")
        }
        InTurnFollowUpAction.STEER_CURRENT_TURN -> {
            val frozenChatId = activeChatId ?: return
            val frozenRawText = userMessageText
            val expectedRunId = runner.activeRunId(frozenChatId)
            val snapshot = FrozenFollowUpDraft(
                chatId = frozenChatId,
                expectedRunId = expectedRunId,
                rawText = frozenRawText,
                hasAttachments = false,
                draftVersion = System.nanoTime(),
            )
            scope.launch {
                when (
                    val res = assembly.submitCoordinator.submitSteer(
                        snapshot = snapshot,
                        dispatchSteer = { cid, txt, runId ->
                            runner.steerDetailed(cid, txt, runId)
                        },
                        draftStillMatches = {
                            currentChatIdProvider() == frozenChatId &&
                                currentMessageTextProvider() == frozenRawText
                        },
                    )
                ) {
                    is FollowUpSubmitResult.SteeredAndClearDraft -> {
                        onUserMessageChange(TextFieldValue(""))
                        onShowToast("已补充本轮")
                    }
                    is FollowUpSubmitResult.SteeredKeepModifiedDraft -> {
                        onShowToast("已补充本轮，新草稿已保留")
                    }
                    is FollowUpSubmitResult.SteerUnknownKeepDraft -> {
                        onShowToast("未确认是否送达，已保留草稿，请勿重复发送")
                    }
                    is FollowUpSubmitResult.SteerRejectedKeepDraft -> {
                        onShowToast(ConversationSubmitCoordinator.formatSteerRejectionMessage(res.reason))
                    }
                    is FollowUpSubmitResult.RouteToQueue -> {
                        onQueueMessage()
                    }
                    else -> Unit
                }
            }
        }
        InTurnFollowUpAction.QUEUE_FOR_NEXT_TURN -> {
            if (execution?.usesHostedRunner == true && attachments.isNotEmpty() && execution.choice.followUpMode == "steer") {
                onShowToast("附件将在下一轮发送")
            } else if (execution?.usesHostedRunner == true && !liveSteerSupported && execution.choice.followUpMode == "steer") {
                onShowToast("已加入发送队列，将在本轮结束后自动发送")
            }
            onQueueMessage()
        }
    }
}
