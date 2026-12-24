package com.kiyori.platform.services.core

import com.kiyori.capability.engines.RunId
import com.kiyori.capability.engines.SteerOutcome
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * C01–C04 / S10: Unified composer follow-up submission & steer race tests.
 */
class ComposerSubmissionRaceTest {

    @Test
    fun `C01 steer accepted clears draft only when draft still matches frozen snapshot`() = runBlocking {
        val coordinator = ConversationSubmitCoordinator()
        val draft = FrozenFollowUpDraft(
            chatId = "chat-1",
            expectedRunId = RunId("run-1"),
            rawText = "  also check edge case  ",
            hasAttachments = false,
            draftVersion = 1L,
        )
        val result = coordinator.submitSteer(
            snapshot = draft,
            dispatchSteer = { _, text, _ ->
                assertEquals("also check edge case", text)
                SteerOutcome.Accepted
            },
            draftStillMatches = { true },
        )
        assertTrue(result is FollowUpSubmitResult.SteeredAndClearDraft)
        assertEquals("also check edge case", (result as FollowUpSubmitResult.SteeredAndClearDraft).trimmedText)
    }

    @Test
    fun `C02 steer accepted preserves draft when user edited draft while RPC was in flight`() = runBlocking {
        val coordinator = ConversationSubmitCoordinator()
        var currentComposerText = "first follow up"
        val gate = CompletableDeferred<Unit>()

        val job = async {
            coordinator.submitSteer(
                snapshot = FrozenFollowUpDraft(
                    chatId = "chat-1",
                    expectedRunId = RunId("run-1"),
                    rawText = "first follow up",
                    hasAttachments = false,
                    draftVersion = 1L,
                ),
                dispatchSteer = { _, _, _ ->
                    gate.await()
                    SteerOutcome.Accepted
                },
                draftStillMatches = { currentComposerText == "first follow up" },
            )
        }
        // User types a new message before steer ack arrives!
        currentComposerText = "new draft typed during flight"
        gate.complete(Unit)

        val result = job.await()
        assertTrue(result is FollowUpSubmitResult.SteeredKeepModifiedDraft)
    }

    @Test
    fun `C03 steer unknown timeout or peer rejection keeps draft and never falls back to queue`() = runBlocking {
        val coordinator = ConversationSubmitCoordinator()
        val unknown = coordinator.submitSteer(
            snapshot = FrozenFollowUpDraft("chat-1", RunId("run-1"), "keep me", false, 1L),
            dispatchSteer = { _, _, _ -> SteerOutcome.Unknown("STEER_TIMEOUT") },
            draftStillMatches = { true },
        )
        assertTrue(unknown is FollowUpSubmitResult.SteerUnknownKeepDraft)
        assertEquals("STEER_TIMEOUT", (unknown as FollowUpSubmitResult.SteerUnknownKeepDraft).code)

        val rejected = coordinator.submitSteer(
            snapshot = FrozenFollowUpDraft("chat-1", RunId("run-1"), "keep me too", false, 2L),
            dispatchSteer = { _, _, _ -> SteerOutcome.RejectedByPeer("TURN_ALREADY_DONE") },
            draftStillMatches = { true },
        )
        assertTrue(rejected is FollowUpSubmitResult.SteerRejectedKeepDraft)
        assertEquals("TURN_ALREADY_DONE", (rejected as FollowUpSubmitResult.SteerRejectedKeepDraft).reason)
    }

    @Test
    fun `C04 attachments route to queue and pending interaction blocks follow-up`() {
        val coordinator = ConversationSubmitCoordinator()
        assertEquals(
            InTurnFollowUpAction.QUEUE_FOR_NEXT_TURN,
            coordinator.resolveInTurnAction(
                followUpMode = "steer",
                isExternalHosted = true,
                isLiveRunning = true,
                hasAttachments = true,
                hasPendingInteractionOrUncertain = false,
            ),
        )
        assertEquals(
            InTurnFollowUpAction.STEER_CURRENT_TURN,
            coordinator.resolveInTurnAction(
                followUpMode = "steer",
                isExternalHosted = true,
                isLiveRunning = true,
                hasAttachments = false,
                hasPendingInteractionOrUncertain = false,
            ),
        )
        assertEquals(
            InTurnFollowUpAction.BLOCKED_WAIT_INTERACTION_OR_VERIFY,
            coordinator.resolveInTurnAction(
                followUpMode = "steer",
                isExternalHosted = true,
                isLiveRunning = true,
                hasAttachments = false,
                hasPendingInteractionOrUncertain = true,
            ),
        )
        assertEquals(
            InTurnFollowUpAction.QUEUE_FOR_NEXT_TURN,
            coordinator.resolveInTurnAction(
                followUpMode = "queue",
                isExternalHosted = true,
                isLiveRunning = true,
                hasAttachments = false,
                hasPendingInteractionOrUncertain = false,
            ),
        )
        assertEquals(
            InTurnFollowUpAction.QUEUE_FOR_NEXT_TURN,
            coordinator.resolveInTurnAction(
                followUpMode = "steer",
                isExternalHosted = true,
                isLiveRunning = true,
                hasAttachments = false,
                hasPendingInteractionOrUncertain = false,
                supportsLiveSteer = false,
            ),
        )
        val msg = ConversationSubmitCoordinator.formatSteerRejectionMessage("STEER_UNSUPPORTED")
        assertTrue(msg.contains("不支持") && !msg.contains("STEER_UNSUPPORTED"))
    }
}
