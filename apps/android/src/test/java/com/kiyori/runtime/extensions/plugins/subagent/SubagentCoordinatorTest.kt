package com.kiyori.runtime.extensions.plugins.subagent

import android.app.Application
import androidx.room.Room
import com.ai.assistance.operit.data.db.AppDatabase
import com.ai.assistance.operit.data.model.ChatEntity
import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.data.model.InputProcessingState
import com.ai.assistance.operit.data.preferences.ApiPreferences
import com.kiyori.data.agent.SubagentBusyReason
import com.kiyori.data.agent.SubagentLivePhase
import com.kiyori.data.agent.SubagentMode
import com.kiyori.data.agent.SubagentOnBusyPolicy
import com.kiyori.data.agent.SubagentRepository
import com.kiyori.data.agent.SubagentSessionEntity
import com.kiyori.data.agent.SubagentSpawnType
import com.kiyori.platform.services.ChatServiceCore
import com.kiyori.platform.services.core.ChatTurnSubmissionReceipt
import com.kiyori.platform.services.core.ChatTurnSubmissionResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** 运行真实调度器和 Room，只替换远程请求所在的服务边界。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE, application = Application::class)
class SubagentCoordinatorTest {
    private val requests = Channel<ChatTurnSubmissionReceipt>(Channel.UNLIMITED)
    private val cancelled = Channel<Long>(Channel.UNLIMITED)

    private fun fixture(test: suspend CoroutineScope.(SubagentRuntimeCoordinator) -> Unit) = runBlocking {
        val context: Application = RuntimeEnvironment.getApplication()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        val owner = SupervisorJob()
        val core = mock<ChatServiceCore>()
        val repository = SubagentRepository(db)
        try {
            ApiPreferences.getInstance(context).saveSubagentMaxConcurrent(1)
            db.chatDao().insertChat(
                ChatEntity(id = "root", title = "root", createdAt = 1, updatedAt = 1, subagentModeEnabled = true)
            )
            for (id in listOf("a", "b")) {
                db.chatDao().insertChat(
                    ChatEntity(id = id, title = id, createdAt = 1, updatedAt = 1, isSubagent = true,
                        inputTokens = 73, outputTokens = 12)
                )
                repository.registerSubagent(
                    SubagentSessionEntity(
                        childChatId = id, parentChatId = "root", rootChatId = "root", depth = 1,
                        mode = SubagentMode.CONTINUABLE.wire, spawnType = SubagentSpawnType.FRESH.wire,
                        taskLabel = id, createdAt = 1, updatedAt = 1,
                    )
                )
                var sequence = 0L
                whenever(core.submitUserMessage(
                    chatIdOverride = id, messageTextOverride = "task", allowBackgroundSummary = true,
                )).thenAnswer {
                    val receipt = ChatTurnSubmissionReceipt(id, id, ++sequence)
                    doAnswer {
                        cancelled.trySend(receipt.turnId)
                        receipt.completeTerminal(InputProcessingState.Idle)
                        Unit
                    }.whenever(core).cancelMessage(id, receipt.turnId)
                    requests.trySend(receipt)
                    CompletableDeferred<ChatTurnSubmissionResult>(ChatTurnSubmissionResult.Accepted(receipt))
                }
            }
            val coordinator = SubagentRuntimeCoordinator(
                context, CoroutineScope(owner + Dispatchers.IO), lazyOf(repository), { core },
            )
            withTimeout(15_000) { test(coordinator) }
        } finally {
            owner.cancelAndJoin()
            db.close()
        }
    }

    private fun ChatTurnSubmissionReceipt.finish() =
        completeTerminal(InputProcessingState.Completed, ChatMessage("ai", "answer", timestamp = 2))

    @Test
    fun synchronousCompletionAllowsImmediateFollowUpAndPreservesSettledResult() = fixture { coordinator ->
        repeat(2) {
            val result = async { coordinator.messageSubagent("root", "a", "task", wait = true) }
            requests.receive().finish()
            val outcome = result.await()
            assertEquals("completed", outcome.getString("status"))
            assertEquals(73L, outcome.getJSONObject("usage").getLong("input_tokens"))
            assertEquals(SubagentLivePhase.IDLE, coordinator.getLivePhase("a"))
            val stopped = coordinator.interruptSubagent("root", "a")
            assertFalse(stopped.getBoolean("interrupted"))
            assertEquals("completed", stopped.getString("status"))
        }
        assertTrue(cancelled.tryReceive().isFailure)
    }

    @Test
    fun queuedInterruptUnblocksItsWaiterAndLeavesTheRunningTurnAlone() = fixture { coordinator ->
        coordinator.messageSubagent("root", "a", "task", wait = false)
        val active = requests.receive()
        val queued = async { coordinator.messageSubagent("root", "b", "task", wait = true) }
        coordinator.livePhaseByChatId.first { it["b"] == SubagentLivePhase.QUEUED }
        assertTrue(coordinator.interruptSubagent("root", "b").getBoolean("interrupted"))
        assertEquals("cancelled", queued.await().getString("status"))
        assertFalse(active.terminalStateDeferred.isCompleted)
        assertTrue(cancelled.tryReceive().isFailure)
        assertTrue(requests.tryReceive().isFailure)
        active.finish()
        val snapshot = coordinator.checkSubagent("root", null, waitTimeoutSec = 3)
        assertEquals(0, snapshot.getInt("running_count"))
        assertEquals(0, snapshot.getInt("queued_count"))
    }

    @Test
    fun backgroundTerminalCanBeCollectedAndFollowedUpWithoutDelay() = fixture { coordinator ->
        coordinator.messageSubagent("root", "a", "task", wait = false)
        requests.receive().finish()
        coordinator.repository.observeSubagent("a").first { it?.runStatus?.isTerminal == true }
        val children = coordinator.checkSubagent("root", null).getJSONArray("subagents")
        val child = (0 until children.length()).map { children.getJSONObject(it) }
            .single { it.getString("subagent_id") == "a" }
        assertEquals("completed", child.getString("status"))
        assertEquals(12L, child.getJSONObject("usage").getLong("output_tokens"))
        val next = async { coordinator.messageSubagent("root", "a", "task", wait = true) }
        requests.receive().finish()
        assertEquals("completed", next.await().getString("status"))
    }

    @Test
    fun busyPoliciesRejectWaitAndInterruptOnlyTheOwnedTurn() = fixture { coordinator ->
        coordinator.messageSubagent("root", "a", "task", wait = false)
        val first = requests.receive()
        val rejection = runCatching { coordinator.messageSubagent("root", "a", "task", true) }.exceptionOrNull()
        assertEquals(SubagentBusyReason.RUNNING, (rejection as SubagentBusyException).busyReason)
        val wait = async {
            coordinator.messageSubagent("root", "a", "task", true, SubagentOnBusyPolicy.WAIT)
        }
        kotlinx.coroutines.yield()
        assertTrue(requests.tryReceive().isFailure)
        first.finish()
        val second = requests.receive()
        val replacement = async {
            coordinator.messageSubagent("root", "a", "task", true, SubagentOnBusyPolicy.INTERRUPT_AND_SEND)
        }
        assertEquals(second.turnId, cancelled.receive())
        assertEquals("cancelled", wait.await().getString("status"))
        requests.receive().finish()
        assertEquals("completed", replacement.await().getString("status"))
    }
}
