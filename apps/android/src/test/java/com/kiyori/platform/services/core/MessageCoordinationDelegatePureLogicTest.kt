package com.kiyori.platform.services.core

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.ai.assistance.operit.data.model.AttachmentInfo
import com.kiyori.app.ai.PendingChatDraftHandler
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import com.kiyori.platform.util.ChatUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageCoordinationDelegatePureLogicTest {
    @Test
    fun backgroundAndExplicitAttachmentSendsNeverReadAnyDraft() {
        val background = freezeSendInput("B", true, false, null, null, null, null) { error("draft read") }
        val explicit = freezeSendInput("A", false, false, null, null, emptyList(), null) { error("draft read") }
        val automatic = freezeSendInput("A", false, true, null, "ignored", null, null) { error("draft read") }
        for (input in listOf(background, explicit, automatic)) {
            assertEquals("", input.text)
            assertFalse(input.consumeComposerDraftOnAccept)
        }
    }

    @Test
    fun frozenQueueKeepsItsOwnFilesAndDoesNotConsumeComposer() {
        val files = mutableListOf(AttachmentInfo(filePath = "/tmp/a", fileName = "a", mimeType = "text/plain", fileSize = 1L, content = "A"))
        val queue = FrozenComposerSubmission("A", "queued", files, consumeComposerDraftOnAccept = false)
        val input = freezeSendInput("A", false, false, queue, null, null, null) { error("draft read") }
        files.clear()
        assertEquals("queued", input.text)
        assertEquals("a", input.attachments.single().fileName)
        assertFalse(input.consumeComposerDraftOnAccept)
        val direct = freezeSendInput("A", false, false, null, null, null, null) { FrozenComposerSubmission("A", "editing ") }
        assertEquals("editing ", direct.text)
        assertTrue(direct.consumeComposerDraftOnAccept)
    }

    @Test
    fun directedDraftNeverLeaksToOtherChatOrLosesCursorOnSwitch() {
        val drafts = ChatComposerDrafts()
        val initial = TextFieldValue("initial", TextRange(2))
        drafts.edit(initial)
        drafts.select("A")
        assertEquals(initial, drafts.current.value)
        drafts.put("B", TextFieldValue("background"))
        assertEquals("", drafts.textFor("C"))
        assertEquals(initial, drafts.current.value)
        assertTrue(drafts.matches("A", "initial"))
        assertFalse(drafts.matches("B", "background"))
        drafts.select("B")
        assertEquals("background", drafts.current.value.text)
        drafts.consume("A", "initial")
        assertEquals("background", drafts.current.value.text)
        drafts.select("A")
        assertEquals("", drafts.current.value.text)
    }

    @Test
    fun draftConsumptionMatchesRawWhitespaceAndTargetBeforeClearing() {
        val drafts = ChatComposerDrafts()
        drafts.select("A")
        drafts.edit(TextFieldValue("draft "))
        drafts.consume("A", "draft")
        assertEquals("draft ", drafts.textFor("A"))
        drafts.select("B")
        drafts.edit(TextFieldValue("draft "))
        drafts.consume("A", "draft ")
        assertEquals("", drafts.textFor("A"))
        assertEquals("draft ", drafts.current.value.text)
    }

    @Test
    fun repeatedDraftObservationClaimsOnlyOnceAndOldCompletionPreservesNewerRequest() {
        val pending = PendingChatDraftHandler
        val firstId = pending.setPendingDraft("one")
        val first = checkNotNull(pending.pendingRequest.value)
        try {
            assertTrue(pending.claim(first))
            assertFalse(pending.claim(first))
            pending.release(firstId)
            assertTrue(pending.claim(first))
            val secondId = pending.setPendingDraft("two")
            assertFalse(pending.clearPendingDraftIfMatches(firstId))
            assertEquals(secondId, pending.pendingRequest.value?.requestId)
            assertEquals("two", pending.pendingDraft.value)
            assertTrue(pending.clearPendingDraftIfMatches(secondId))
            pending.release(firstId)
            assertFalse(pending.claim(first))
        } finally {
            pending.release(firstId)
            pending.clearPendingDraft()
        }
    }

    @Test
    fun neverStartedPreparationRejectsButDoesNotOverwriteAnExistingResult() = runBlocking {
        val scope = CoroutineScope(Job().apply { cancel() } + Dispatchers.Unconfined)
        val job = scope.launch { error("must not start") }
        val waiting = CompletableDeferred<ChatTurnSubmissionResult>()
        job.observeSubmissionFailure(waiting, "A")
        job.join()
        assertTrue(waiting.isCompleted)
        assertEquals(ChatTurnSubmissionResult.Rejected("A", "Cancelled"), waiting.await())
        val existing: ChatTurnSubmissionResult = ChatTurnSubmissionResult.Busy("B", 3L)
        val settled = CompletableDeferred<ChatTurnSubmissionResult>()
        settled.complete(existing)
        job.observeSubmissionFailure(settled, "B")
        assertSame(existing, settled.await())
    }

    @Test
    fun normalPreparationHandoffDoesNotPrematurelyRejectAdmission() = runBlocking {
        val waiting = CompletableDeferred<ChatTurnSubmissionResult>()
        val job = launch(start = CoroutineStart.UNDISPATCHED) { }
        job.observeSubmissionFailure(waiting, "A")
        job.join()
        assertFalse(waiting.isCompleted)
        waiting.cancel()
    }

    @Test
    fun immediateGroupCompletionReleasesRegisteredOwner() {
        val groups = GroupOrchestrationJobs()
        val scope = CoroutineScope(Dispatchers.Unconfined)
        var observed = false
        assertTrue(groups.tryLaunch(scope, "a", null) { observed = groups.isCurrent("a", it) })
        assertTrue(observed)
        assertFalse(groups.contains("a"))
        scope.coroutineContext[Job]?.cancel()
    }

    @Test
    fun groupCleanupOwnsItsChatUntilFinishedAndOtherChatsRemainAvailable() = runBlocking {
        val groups = GroupOrchestrationJobs()
        val entered = CompletableDeferred<Unit>()
        val cleaning = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        val result = CompletableDeferred<ChatTurnSubmissionResult>()
        assertTrue(groups.tryLaunch(this, "a", result) {
            try {
                entered.complete(Unit)
                awaitCancellation()
            } finally {
                withContext(NonCancellable) {
                    cleaning.complete(Unit)
                    finish.await()
                }
            }
        })
        entered.await()
        groups.cancel("a")
        cleaning.await()
        try {
            assertFalse(groups.tryLaunch(this, "a", null) { error("duplicate") })
            assertTrue(groups.tryLaunch(this, "b", null) { })
        } finally {
            finish.complete(Unit)
        }
        groups.cancelAndWait("a")
        assertTrue(result.isCompleted)
        assertTrue(result.await() is ChatTurnSubmissionResult.Rejected)
        assertFalse(groups.contains("a"))
    }

    @Test
    fun cancelledScopeCannotLeaveAGroupOrAnUnsettledReceipt() = runBlocking {
        val scope = CoroutineScope(Job().apply { cancel() } + Dispatchers.Unconfined)
        val groups = GroupOrchestrationJobs()
        val result = CompletableDeferred<ChatTurnSubmissionResult>()
        assertTrue(groups.tryLaunch(scope, "a", result) { error("must not start") })
        assertFalse(groups.contains("a"))
        assertTrue(result.isCompleted)
        assertTrue(result.await() is ChatTurnSubmissionResult.Rejected)
    }

    @Test
    fun pendingInputTokenEstimateIncludesAttachmentContentAndMetadata() {
        val message = "describe this file"
        val attachment =
            AttachmentInfo(
                filePath = "/tmp/report.txt",
                fileName = "report.txt",
                mimeType = "text/plain",
                fileSize = 128L,
                content = "中文内容".repeat(8),
            )

        val withoutAttachment =
            MessageCoordinationDelegate.estimatePendingInputTokens(message, emptyList())
        val withAttachment =
            MessageCoordinationDelegate.estimatePendingInputTokens(message, listOf(attachment))

        assertEquals(ChatUtils.estimateTokenCount(message), withoutAttachment)
        assertEquals(
            ChatUtils.estimateTokenCount(message) +
                ChatUtils.estimateTokenCount(attachment.content) +
                ChatUtils.estimateTokenCount(attachment.fileName) +
                ChatUtils.estimateTokenCount(attachment.mimeType),
            withAttachment,
        )
        assertTrue(withAttachment > withoutAttachment)
    }

    @Test
    fun composerDraftsConsumeEmptyAttachmentOnlyDraftAndIgnoreBlankChatId() {
        val drafts = ChatComposerDrafts()
        drafts.edit(TextFieldValue("unsaved"))
        drafts.select("   ")
        assertEquals("", drafts.textFor("   "))
        drafts.select("chat-1")
        assertEquals("", drafts.textFor("chat-1"))
        assertTrue(drafts.consume("chat-1", ""))
        drafts.put("chat-1", TextFieldValue("hello"))
        assertFalse(drafts.consume("chat-1", ""))
        assertTrue(drafts.consume("chat-1", "hello"))
        assertTrue(drafts.consume("chat-1", ""))
    }
}
