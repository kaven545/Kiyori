package com.kiyori.platform.services.core

import android.app.Application
import androidx.room.Room
import com.ai.assistance.operit.data.db.AppDatabase
import com.ai.assistance.operit.data.model.ChatEntity
import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.data.model.InputProcessingState
import com.ai.assistance.operit.data.model.MessageEntity
import com.ai.assistance.operit.data.model.ProviderExecutionEntity
import com.ai.assistance.operit.data.model.ToolInvocationLedgerEntity
import com.kiyori.data.agent.AgentTask
import com.kiyori.data.agent.AgentTaskRepository
import com.kiyori.data.agent.ArtifactUnavailable
import com.kiyori.data.agent.TaskConflict
import com.kiyori.data.agent.TaskDraft
import com.kiyori.data.agent.TaskPhase
import com.kiyori.runtime.chat.AgentTaskRun
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE, application = Application::class)
class AgentTaskControllerTest {
    @get:Rule val folder = TemporaryFolder()
    private val draft = TaskDraft("prepare report", "check data sources", "review\nwrite", "result.md", 2)

    private fun fixture(block: suspend CoroutineScope.(AppDatabase, AgentTaskRepository) -> Unit) = runBlocking {
        org.robolectric.nativeruntime.DefaultNativeRuntimeLoader.injectAndLoad()
        val context: Application = RuntimeEnvironment.getApplication()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        try {
            db.chatDao().insertChat(ChatEntity(id = "chat", title = "fixture", workspace = folder.newFolder("work").path))
            withTimeout(30000) { block(db, AgentTaskRepository(db)) }
        } finally {
            db.close()
        }
    }

    private suspend fun AgentTaskRepository.awaitPhase(phase: TaskPhase): AgentTask =
        observe("chat").first { it.firstOrNull()?.phase == phase }.first()

    private fun reply(time: Long) = ChatMessage("ai", "I finished", timestamp = time, completedAt = time + 1)

    @Test fun proposalIsOnlyAppliedFromTheExactReviewedReplyAndNeverChangesAuthority() = fixture { db, repo ->
        val initial = repo.create("chat", draft)
        repo.claim(initial, "r")
        repo.bind(initial.id, "r", "receipt", 7)
        val text = "Checked sources.\n```kiyori-plan\nNeed two formats\nwrite\nverify PDF\n```"
        val message = reply(7).copy(
            content = text, providerRequestCount = 2, providerUsageRequestCount = 2,
            providerTotalInputTokens = 130L, providerUncachedInputTokens = 130L, providerOutputTokens = 45L,
        )
        db.messageDao().insertMessage(MessageEntity.fromChatMessage("chat", message, 1))
        val review = repo.finish(initial.id, "r", AgentTaskRun.Progress(), message, "COMPLETED")
        val preview = repo.review(review)
        assertEquals(130L, preview.reportedInput)
        assertEquals(45L, preview.reportedOutput)
        val suggestion = checkNotNull(preview.suggestion)
        assertEquals(listOf("write", "verify PDF"), suggestion.pending)
        assertEquals(initial.plan.steps, repo.awaitPhase(TaskPhase.REVIEW).plan.steps)
        assertTrue(runCatching {
            repo.accept(review, suggestion.copy(pending = listOf("replace workspace")))
        }.exceptionOrNull() is TaskConflict)
        val revised = repo.accept(review, suggestion)
        assertEquals(TaskPhase.READY, revised.phase)
        assertEquals(2, revised.plan.planVersion)
        assertEquals(initial.plan.steps[1].id, revised.plan.next?.id)
        assertEquals("r", revised.plan.steps.first().acceptedRun)
        assertEquals("Need two formats", revised.plan.attempts.single().acceptedChangeReason)
        assertEquals(initial.plan.toolLimit, revised.plan.toolLimit)
        assertEquals(initial.plan.workspace, revised.plan.workspace)
        assertEquals(initial.plan.artifact, revised.plan.artifact)
        assertTrue(runCatching { repo.accept(review, suggestion) }.exceptionOrNull() is TaskConflict)
    }

    @Test fun malformedSuggestionsAndIncompleteAccountingNeverProduceAnActionOrInventUsage() = fixture { _, repo ->
        val plan = repo.create("chat", draft).plan
        val valid = com.kiyori.data.agent.PlanSuggestion.parse("result\n```kiyori-plan\nreason\nread\n```", plan)
        assertEquals(listOf("read"), valid?.pending)
        for (body in listOf("reason\n${plan.steps.first().text}", "reason\nwrite", "reason\nnew\nnew", "reason\n<tool>",
            "reason\n" + "x".repeat(401), "reason\n```kiyori-plan\nmore", "reason", " \nstep")) {
            val message = reply(7).copy(
                content = "result\n```kiyori-plan\n$body\n```", providerRequestCount = 2, providerUsageRequestCount = 1,
            )
            val preview = com.kiyori.data.agent.TaskReview.from(MessageEntity.fromChatMessage("chat", message, 1), plan)
            assertNull(preview.suggestion)
            assertNull(preview.reportedInput)
            assertNull(preview.reportedOutput)
        }
    }

    @Test fun admittedStepsRequirePersistedEvidenceRevisionAndRealArtifact() = fixture { db, repo ->
        val slots = ChatTurnAdmissionCoordinator()
        var time = 10L
        val controller = AgentTaskController(repo, this, { task, run, _ ->
            val result = slots.tryAdmit(task.chatId) as ChatTurnSubmissionResult.Accepted
            val receipt = result.receipt
            run.beforeProvider(receipt, ++time)
            val message = reply(time)
            db.messageDao().insertMessage(MessageEntity.fromChatMessage("chat", message, time.toInt()))
            assertTrue(slots.releaseIfMatches("chat", receipt.turnId, InputProcessingState.Completed, message))
            result
        }, { _, _ -> fail() })
        val initial = repo.create("chat", draft)
        controller.start(initial)
        val review = repo.awaitPhase(TaskPhase.REVIEW)
        assertNotNull(review.plan.attempts.single().submissionId)
        assertEquals(11L, review.plan.attempts.single().timestamp)
        val next = repo.accept(review)
        val revised = repo.revise(next, draft.copy(pending = "write and verify"))
        assertEquals(initial.plan.steps.first().id, revised.plan.steps.first().id)
        assertNotNull(revised.plan.steps.first().acceptedRun)
        assertNotEquals(initial.plan.steps.last().id, revised.plan.steps.last().id)
        assertEquals(2, revised.plan.planVersion)
        controller.start(revised)
        val finalReview = repo.awaitPhase(TaskPhase.REVIEW)
        assertTrue(runCatching { repo.accept(finalReview) }.exceptionOrNull() is ArtifactUnavailable)
        val file = File(folder.root, "work/result.md")
        file.createNewFile()
        assertTrue(runCatching { repo.accept(finalReview) }.exceptionOrNull() is ArtifactUnavailable)
        file.writeText("verified")
        val completed = repo.accept(finalReview)
        assertEquals(TaskPhase.COMPLETED, completed.phase)
        assertEquals(2, completed.plan.attempts.size)
        assertNotNull(completed.plan.artifactDigest)
        assertTrue(runCatching { repo.accept(finalReview) }.exceptionOrNull() is TaskConflict)
        assertTrue(runCatching { repo.claim(completed, "stale") }.isFailure)
    }

    @Test fun exactCancellationDuringPermissionCheckDoesNotAdvanceOrKillNextTurn() = fixture { db, repo ->
        val slots = ChatTurnAdmissionCoordinator()
        val checking = CompletableDeferred<ChatTurnSubmissionReceipt>()
        val controller = AgentTaskController(repo, this, { task, run, _ ->
            val result = slots.tryAdmit(task.chatId) as ChatTurnSubmissionResult.Accepted
            run.beforeProvider(result.receipt, 8)
            run.checkingPermission(true)
            checking.complete(result.receipt)
            result
        }, { id, turn -> slots.releaseIfMatches(id, turn, InputProcessingState.Idle) })
        controller.start(repo.create("chat", draft))
        val receipt = checking.await()
        val running = repo.awaitPhase(TaskPhase.RUNNING)
        assertEquals(0, db.chatDao().updateChatWorkspace("chat", "/other", "linux", running.plan.workspace, null))
        assertTrue(checkNotNull(controller.progress(running)).value.checkingPermission)
        controller.stop(running, false)
        val paused = repo.awaitPhase(TaskPhase.PAUSED)
        assertTrue(paused.needsReconciliation)
        assertTrue(runCatching { controller.start(paused) }.exceptionOrNull() is IllegalArgumentException)
        assertEquals(paused, repo.awaitPhase(TaskPhase.PAUSED))
        val next = repo.claim(paused, "next")
        assertTrue(runCatching {
            repo.finish(next.id, paused.plan.attempts.single().id, AgentTaskRun.Progress(), reply(8), "COMPLETED")
        }.exceptionOrNull() is TaskConflict)
        val fresh = slots.tryAdmit("chat") as ChatTurnSubmissionResult.Accepted
        assertFalse(slots.releaseIfMatches("chat", receipt.turnId, InputProcessingState.Completed))
        assertSame(fresh.receipt, slots.activeReceipt("chat"))
        repo.stop(next, true)
        val cancelled = repo.finish(next.id, "next", AgentTaskRun.Progress(), reply(8), "COMPLETED")
        assertEquals(TaskPhase.CANCELLED, cancelled.phase)
        assertTrue(cancelled.plan.steps.all { it.acceptedRun == null })
    }

    @Test fun racingClaimsHaveOneWinnerAndOrphansRequireReconciliation() = fixture { _, repo ->
        val task = repo.create("chat", draft)
        val claims = (1..6).map { async(Dispatchers.IO) { runCatching { repo.claim(task, "r$it") } } }.awaitAll()
        assertEquals(1, claims.count { it.isSuccess })
        assertTrue(claims.filter { it.isFailure }.all { it.exceptionOrNull() is TaskConflict })
        var count = 0
        val controller = AgentTaskController(repo, this, { _, _, note ->
            assertEquals("checked disk", note)
            count++
            ChatTurnSubmissionResult.Busy("chat", 77)
        }, { _, _ -> fail() })
        val unknown = controller.observe("chat").filterNotNull().first().single()
        assertEquals(TaskPhase.UNKNOWN, unknown.phase)
        assertEquals(0, count)
        controller.start(unknown, "checked disk")
        val blocked = repo.awaitPhase(TaskPhase.BLOCKED)
        assertEquals("BUSY", blocked.plan.attempts.last().outcome)
        assertEquals(1, count)
    }

    @Test fun historicalEvidenceIsRecheckedAndReopeningInvalidatesDependentSteps() = fixture { db, repo ->
        val initial = repo.create("chat", draft.copy(artifact = "", pending = "read\nwrite\nverify"))
        suspend fun review(task: AgentTask, timestamp: Long): AgentTask {
            val id = "run-$timestamp"
            repo.claim(task, id)
            repo.bind(task.id, id, "submission-$timestamp", timestamp)
            val message = reply(timestamp)
            db.messageDao().insertMessage(MessageEntity.fromChatMessage("chat", message, timestamp.toInt()))
            return repo.finish(task.id, id, AgentTaskRun.Progress(), message, "COMPLETED")
        }
        val first = repo.accept(review(initial, 11L))
        val second = repo.accept(review(first, 21L))
        val third = review(second, 31L)
        db.messageDao().deleteMessageByTimestamp("chat", 11L)
        assertTrue(runCatching { repo.accept(third) }.exceptionOrNull() is TaskConflict)
        val reopened = repo.reopen(third, second.plan.steps[1].id)
        assertTrue(runCatching { repo.claim(reopened, "blocked") }.exceptionOrNull() is TaskConflict)
        val repaired = repo.reopen(reopened, first.plan.steps[0].id)
        assertEquals(3, repaired.plan.planVersion)
        assertEquals(3, repaired.plan.attempts.size)
        assertTrue(repaired.needsReconciliation)
        assertTrue(repaired.plan.steps.all { it.acceptedRun == null })
        assertTrue(runCatching { repo.accept(third) }.exceptionOrNull() is TaskConflict)
        val restored = repo.accept(review(repaired, 41L))
        assertEquals("run-41", restored.plan.steps.first().acceptedRun)
        assertEquals("write", restored.plan.next?.text)
    }

    @Test fun editedReplyOrDifferentWorkspaceCannotPassReview() = fixture { db, repo ->
        val claimed = repo.claim(repo.create("chat", draft), "a")
        repo.bind(claimed.id, "a", "submission", 45)
        val review = repo.finish(claimed.id, "a", AgentTaskRun.Progress(), reply(45), "COMPLETED")
        assertTrue(runCatching { repo.accept(review) }.exceptionOrNull() is TaskConflict)
        val messageId = db.messageDao().insertMessage(MessageEntity.fromChatMessage("chat", reply(45), 1))
        db.messageDao().updateMessageContent(messageId, "edited")
        assertTrue(runCatching { repo.accept(review) }.exceptionOrNull() is TaskConflict)
        db.chatDao().updateChatWorkspace("chat", "/other", "linux", review.plan.workspace, null)
        assertTrue(runCatching { repo.revise(review, draft) }.exceptionOrNull() is TaskConflict)
        assertEquals(TaskPhase.CANCELLED, repo.stop(review, true).phase)
    }

    @Test fun unknownToolEffectBlocksEvenACompletedReply() = fixture { db, repo ->
        val task = repo.claim(repo.create("chat", draft), "run")
        repo.bind(task.id, "run", "s", 52)
        db.providerExecutionDao().insertExecution(ProviderExecutionEntity(
            "exec", "chat", 52, 0, 0, "provider", "model", "RESPONSES", "fingerprint", "COMPLETED",
            remoteResponseId = "response", createdAt = 1, updatedAt = 1,
        ))
        db.toolInvocationLedgerDao().insertIgnoringDuplicate(ToolInvocationLedgerEntity(
            "provider", "response", "call", "exec", "write", "{}", "0".repeat(64), "UNKNOWN",
            createdAt = 1, updatedAt = 1,
        ))
        val result = repo.finish(task.id, "run", AgentTaskRun.Progress(), reply(52), "COMPLETED")
        assertEquals(TaskPhase.UNKNOWN, result.phase)
        assertNull(result.plan.attempts.single().messageDigest)
    }

    @Test fun budgetAndRevokedPermissionStopFurtherDispatch() = fixture { _, repo ->
        val task = repo.claim(repo.create("chat", draft), "run")
        val run = AgentTaskRun("run", 2) { _, _ -> fail() }
        val attempts = (1..16).map { async(Dispatchers.Default) { run.admitTool() } }.awaitAll()
        assertEquals(2, attempts.count { it })
        assertEquals(AgentTaskRun.Stop.BUDGET, run.progress.value.stop)
        val blocked = repo.finish(task.id, "run", run.progress.value, null, "COMPLETED")
        assertEquals(TaskPhase.BLOCKED, blocked.phase)
        assertEquals(2, blocked.plan.attempts.single().calls)
        val revoked = AgentTaskRun("next", 2) { _, _ -> fail() }
        revoked.stop(AgentTaskRun.Stop.PERMISSION)
        assertFalse(revoked.admitTool())
        assertEquals(0, revoked.progress.value.calls)
    }

    @Test fun lostNetworkAndDifferentChatReceiptsAreNeverAccepted() = fixture { _, repo ->
        val task = repo.create("chat", draft)
        val controller = AgentTaskController(repo, this, { _, run, _ ->
            val receipt = ChatTurnSubmissionReceipt("s", "chat", 1)
            run.beforeProvider(receipt, 23)
            receipt.completeTerminal(InputProcessingState.Error("network"), reply(23))
            ChatTurnSubmissionResult.Accepted(receipt)
        }, { _, _ -> fail() })
        controller.start(task)
        val unknown = repo.awaitPhase(TaskPhase.UNKNOWN)
        val wrong = AgentTaskController(repo, this, { _, _, _ ->
            ChatTurnSubmissionResult.Accepted(ChatTurnSubmissionReceipt("s2", "other", 2))
        }, { _, _ -> fail() })
        wrong.start(unknown, "check first")
        val result = repo.awaitPhase(TaskPhase.UNKNOWN)
        assertNull(result.plan.attempts.last().messageDigest)
        assertEquals(2, result.plan.attempts.size)
    }

    @Test fun mainOwnerReconcilesWithoutOpeningAnyPanel() = fixture { _, repo ->
        val claimed = repo.claim(repo.create("chat", draft), "lost")
        repo.bind(claimed.id, "lost", "pending", 31)
        AgentTaskController(repo, this, { _, _, _ -> error("no resend") }, { _, _ -> fail() })
        val orphan = withTimeout(5000) { repo.awaitPhase(TaskPhase.UNKNOWN) }
        assertEquals("pending", orphan.plan.attempts.single().submissionId)
        assertTrue(orphan.needsReconciliation)
    }

    @Test fun sameChatDifferentSubmissionCannotSubstituteACompletedReceipt() = fixture { db, repo ->
        val controller = AgentTaskController(repo, this, { _, run, _ ->
            run.beforeProvider(ChatTurnSubmissionReceipt("bound", "chat", 1), 28)
            val other = ChatTurnSubmissionReceipt("other", "chat", 2)
            db.messageDao().insertMessage(MessageEntity.fromChatMessage("chat", reply(28), 1))
            other.completeTerminal(InputProcessingState.Completed, reply(28))
            ChatTurnSubmissionResult.Accepted(other)
        }, { _, _ -> fail() })
        controller.start(repo.create("chat", draft))
        val ended = repo.observe("chat").first { !it.single().running }.single()
        assertEquals(TaskPhase.UNKNOWN, ended.phase)
        assertNull(ended.plan.attempts.single().messageDigest)
    }

    @Test fun deletingAndReinsertingIdenticalReplyDoesNotRestoreEvidence() = fixture { db, repo ->
        val task = repo.claim(repo.create("chat", draft), "r")
        repo.bind(task.id, "r", "receipt", 37)
        val message = MessageEntity.fromChatMessage("chat", reply(37), 1)
        db.messageDao().insertMessage(message)
        val review = repo.finish(task.id, "r", AgentTaskRun.Progress(), reply(37), "COMPLETED")
        db.messageDao().deleteMessageByTimestamp("chat", 37)
        db.messageDao().insertMessage(message)
        assertTrue(runCatching { repo.accept(review) }.exceptionOrNull() is TaskConflict)
    }

    @Test fun lostResponsesExecutionIsNotAProtocolWithoutALedger() = fixture { db, repo ->
        val controller = AgentTaskController(repo, this, { _, run, _ ->
            val receipt = ChatTurnSubmissionReceipt("bound", "chat", 3)
            run.beforeProvider(receipt, 29)
            run.registeredExecution("execution-no-longer-present")
            db.messageDao().insertMessage(MessageEntity.fromChatMessage("chat", reply(29), 1))
            receipt.completeTerminal(InputProcessingState.Completed, reply(29))
            ChatTurnSubmissionResult.Accepted(receipt)
        }, { _, _ -> fail() })
        controller.start(repo.create("chat", draft))
        val ended = repo.observe("chat").first { !it.single().running }.single()
        assertEquals(TaskPhase.UNKNOWN, ended.phase)
        assertNull(ended.plan.attempts.single().messageDigest)
    }

    @Test fun localArtifactCannotEscapeOrBecomeRemote() = fixture { _, repo ->
        for (bad in listOf("../x", "/etc/x", "content://id", "d:\\x", "a/./b")) {
            assertFalse(draft.copy(artifact = bad).valid)
        }
        assertTrue(runCatching {
            repo.create("chat", draft.copy(goal = "password=" + "synthetic"))
        }.exceptionOrNull() is IllegalArgumentException)
        val plan = repo.create("chat", draft).plan
        assertTrue(runCatching { repo.verifyArtifact(plan.copy(environment = "linux")) }.isFailure)
        val outside = folder.newFile("private")
        outside.writeText("outside")
        val link = File(folder.root, "work/result.md")
        Files.createSymbolicLink(link.toPath(), outside.toPath())
        assertTrue(runCatching { repo.verifyArtifact(plan) }.exceptionOrNull() is ArtifactUnavailable)
    }

    @Test fun migrationKeepsChatsAndDeletionCascadesOnlyTaskMetadata() = fixture { db, repo ->
        val sql = db.openHelper.writableDatabase
        sql.execSQL("DROP TABLE agent_project_chats")
        sql.execSQL("DROP TABLE agent_projects")
        sql.execSQL("DROP TABLE agent_tasks")
        AppDatabase.MIGRATION_26_27.migrate(sql)
        AppDatabase.MIGRATION_27_28.migrate(sql)
        assertEquals("fixture", db.chatDao().getChatById("chat")?.title)
        val task = repo.create("chat", draft)
        assertTrue(runCatching { repo.create("chat", draft) }.exceptionOrNull() is TaskConflict)
        db.chatDao().deleteChat("chat")
        assertNull(db.agentTaskDao().get(task.id))
        assertTrue(File(folder.root, "work").isDirectory)
    }
}
