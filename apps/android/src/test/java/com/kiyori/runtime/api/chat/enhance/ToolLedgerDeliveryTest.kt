package com.kiyori.runtime.api.chat.enhance

import android.app.Application
import androidx.room.Room
import com.ai.assistance.operit.core.tools.StringResultData
import com.ai.assistance.operit.core.tools.ToolPackage
import com.ai.assistance.operit.data.db.AppDatabase
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ChatEntity
import com.ai.assistance.operit.data.model.ProviderExecutionEntity
import com.ai.assistance.operit.data.model.ProviderExecutionStatus
import com.ai.assistance.operit.data.model.ToolInvocation
import com.ai.assistance.operit.data.model.ToolInvocationLedgerEntity
import com.ai.assistance.operit.data.model.ToolInvocationStatus
import com.ai.assistance.operit.data.model.ToolParameter
import com.ai.assistance.operit.data.model.ToolResult
import com.kiyori.data.audit.ConversationAuditHasher
import com.kiyori.data.audit.ConversationAuditRepository
import com.kiyori.data.repository.KiyoriToolInvocationCoordinator.Action
import com.kiyori.data.repository.KiyoriToolInvocationCoordinator.Decision
import com.kiyori.data.repository.ProviderExecutionRepository
import com.kiyori.feature.permissions.ToolPermissionSystem
import com.kiyori.platform.util.stream.StreamCollector
import com.kiyori.runtime.chat.AssistantReplayHistoryProjector
import com.kiyori.runtime.extensions.toolpkg.PackageManager
import com.kiyori.runtime.tools.AIToolHandler
import com.kiyori.runtime.tools.AIToolHookDecision
import com.kiyori.runtime.tools.ToolExecutor
import com.kiyori.runtime.tools.builtin.standard.StandardCalculator
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** 使用真实 Room 与 JNI 决定，单独观察执行、发布、返回批次和历史投影。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE, application = Application::class)
class ToolLedgerDeliveryTest {
    private class Fixture(val context: Application, val db: AppDatabase) {
        val repository = ProviderExecutionRepository.from(context)
        val calls = AtomicInteger()
        val published = mutableListOf<ToolResult>()
        val stream = StringBuilder()
        var returnedBatches = 0
        var allowed = true
        var businessFailure = false
        var beforeAuthorization: () -> Unit = {}
        var beforeClaim: () -> Unit = {}
        private val handler = mock<AIToolHandler>()
        private val packages = mock<PackageManager>()
        private val permission = mock<ToolPermissionSystem>()
        private val collector = object : StreamCollector<String> {
            override suspend fun emit(value: String) { stream.append(value) }
        }

        suspend fun configure() {
            whenever(packages.getAvailablePackages()).thenAnswer {
                beforeClaim()
                emptyMap<String, ToolPackage>()
            }
            whenever(packages.toolPkgSubpackageByPackageNameInternal).thenReturn(mutableMapOf())
            whenever(handler.getToolPermissionSystem()).thenReturn(permission)
            whenever(permission.checkToolPermission(any())).thenAnswer {
                beforeAuthorization()
                allowed
            }
            whenever(handler.checkToolInterception(any())).thenReturn(AIToolHookDecision.Allow)
            whenever(handler.getToolExecutorOrActivate("calculate")).thenReturn(object : ToolExecutor {
                override fun invoke(tool: AITool): ToolResult {
                    calls.incrementAndGet()
                    return if (businessFailure) ToolResult(tool.name, false, StringResultData(""), "not available")
                    else ToolResult(tool.name, true, StandardCalculator.calculateExpression("6*7"))
                }
            })
        }

        suspend fun row(id: String) = requireNotNull(db.toolInvocationLedgerDao().getInvocation("p", "r", id))

        suspend fun register(id: String): ToolInvocationLedgerEntity {
            val args = JSONObject().put("expression", "6*7").toString()
            return repository.registerToolInvocation(ToolInvocationLedgerEntity(
                provider = "p", remoteResponseId = "r", callId = id, localExecutionId = "exec",
                toolName = "calculate", argumentsJson = args, argumentsSha256 = ConversationAuditHasher.sha256(args),
                status = ToolInvocationStatus.PENDING.name, createdAt = 1L, updatedAt = 1L,
            )).invocation
        }

        suspend fun claim(id: String): ToolInvocationLedgerEntity {
            val approved = repository.coordinateToolInvocation(register(id), Action.APPROVE)
            val owner = repository.coordinateToolInvocation(approved.invocation, Action.CLAIM)
            assertEquals(Decision.EXECUTE, owner.decision)
            return owner.invocation
        }

        private fun call(id: String) =
            "<tool_exec name=\"calculate\" provider_call_id=\"$id\"><param name=\"expression\">6*7</param></tool_exec>"

        suspend fun deliver(vararg ids: String, state: SubtaskExecutionState? = null): List<ToolResult> {
            val invocations = ids.map { id ->
                ToolInvocation(AITool("calculate", listOf(ToolParameter("expression", "6*7"))),
                    call(id), IntRange.EMPTY, "p", id, "r")
            }
            return ToolExecutionManager.executeInvocations(
                invocations, context, handler, packages, collector, subtaskExecution = state,
                onPublished = { _, result -> published.add(result) },
            ).also { returnedBatches++ }
        }

        suspend fun assertStopped(action: Action, decision: Decision, vararg ids: String, state: SubtaskExecutionState? = null) {
            val error = runCatching { deliver(*ids, state = state) }.exceptionOrNull()
            require(error is ToolExecutionManager.UnsettledInvocation)
            assertEquals(action, error.action)
            assertEquals(decision, error.decision)
            assertEquals(0, calls.get())
            assertEquals(0, returnedBatches)
            assertTrue(published.isEmpty() && stream.isEmpty())
            val history = AssistantReplayHistoryProjector.project("safe" + ids.joinToString("") { call(it) } + stream)
            assertEquals("safe", history.content)
            assertEquals(ids.size, history.pendingToolCallCount)
        }
    }

    @Test
    fun unsettledInspectDoesNotCloseTheCallOrPreventALateOwnerReceipt() = withLedger {
        val owner = claim("first")
        assertStopped(Action.INSPECT, Decision.ALREADY_RUNNING, "first")
        assertEquals(owner, row("first"))
        val cancelling = repository.coordinateToolInvocation(owner, Action.REQUEST_CANCEL)
        assertStopped(Action.INSPECT, Decision.CANCELLING, "first")
        assertEquals(cancelling.invocation, row("first"))
        val unknown = repository.coordinateToolInvocation(owner, Action.UNKNOWN)
        repeat(2) { assertStopped(Action.INSPECT, Decision.UNKNOWN, "first") }
        assertEquals(unknown.invocation, row("first"))
        val payload = JSONObject().put("toolName", "calculate").put("success", true).put("result", "42")
        val resolved = repository.coordinateToolInvocation(owner, Action.COMPLETE, payload.toString())
        assertEquals(Decision.REUSE, resolved.decision)
        assertTrue(deliver("first").single().success)
        assertEquals(1, published.size)
        assertEquals(resolved.invocation, row("first"))
        assertEquals(0, calls.get())
    }

    @Test
    fun unsettledClaimLostToAnotherOwnerNeverCreatesSubtaskEvidence() = withLedger {
        val observations = listOf(
            Decision.ALREADY_RUNNING to null,
            Decision.CANCELLING to Action.REQUEST_CANCEL,
            Decision.UNKNOWN to Action.UNKNOWN,
        )
        for ((decision, transition) in observations) {
            val id = "race-${decision.wire}"
            val state = SubtaskExecutionState(1)
            lateinit var owner: ToolInvocationLedgerEntity
            // 权限已记入 Room，真正领取前交另一调用者先领取同一次调用。
            beforeClaim = {
                owner = runBlocking {
                    val winner = repository.coordinateToolInvocation(row(id), Action.CLAIM)
                    assertEquals(Decision.EXECUTE, winner.decision)
                    if (transition == null) winner.invocation
                    else repository.coordinateToolInvocation(winner.invocation, transition).invocation
                }
            }
            assertStopped(Action.CLAIM, decision, id, state = state)
            assertEquals(owner, row(id))
            val outcome = JSONObject(requireNotNull(state.takeOutcomeJson()))
            assertEquals("execution_error", outcome.getString("reason"))
            assertEquals(0, outcome.getInt("executedToolCount"))
            assertEquals(0, outcome.getJSONArray("tools").length())
        }
    }

    @Test
    fun unsettledAuthorizationDoesNotTurnAConcurrentCancellationIntoADenial() = withLedger {
        for (granted in listOf(false, true)) {
            val id = if (granted) "approve" else "deny"
            allowed = granted
            beforeAuthorization = {
                runBlocking { repository.coordinateToolInvocation(row(id), Action.REQUEST_CANCEL) }
            }
            assertStopped(if (granted) Action.APPROVE else Action.DENY, Decision.CANCELLING, id)
            assertEquals(ToolInvocationStatus.CANCELLING.name, row(id).status)
            assertEquals(0L, row(id).executionAttempt)
        }
    }

    @Test
    fun batchInspectsEverySlotBeforePublishingAnEarlierKnownRejection() = withLedger {
        val denied = repository.coordinateToolInvocation(register("denied"), Action.DENY)
        val owner = claim("pending")
        assertStopped(Action.INSPECT, Decision.ALREADY_RUNNING, "denied", "pending", "later")
        assertEquals(denied.invocation, row("denied"))
        assertEquals(owner, row("pending"))
        assertFalse(deliver("denied").single().success)
        assertEquals(1, published.size)
        assertTrue(stream.contains("provider_call_id=\"denied\""))
        assertTrue(stream.contains("provider_result_terminal=\"true\""))
        assertEquals(0, calls.get())
    }

    @Test
    fun batchKeepsIdenticalArgumentsDistinctAndChecksPermissionBeforeReuse() = withLedger {
        val results = deliver("left", "right")
        assertEquals(2, results.size)
        assertTrue(results.all { it.success })
        assertEquals(2, calls.get())
        val left = stream.indexOf("provider_call_id=\"left\"")
        val right = stream.indexOf("provider_call_id=\"right\"")
        assertTrue(left >= 0 && right > left)
        val first = row("left")
        allowed = false
        val revoked = deliver("left").single()
        assertFalse(revoked.success)
        assertEquals("", revoked.result.toString())
        assertEquals(first, row("left"))
        assertEquals(2, calls.get())
    }

    @Test
    fun batchDenialsConfirmedFailuresAndReusedBusinessFailuresStillHaveTerminalResults() = withLedger {
        allowed = false
        assertFalse(deliver("refused").single().success)
        assertEquals(ToolInvocationStatus.DENIED.name, row("refused").status)
        allowed = true
        repository.coordinateToolInvocation(claim("failed"), Action.FAIL, "failure")
        val cancelling = repository.coordinateToolInvocation(register("cancelled"), Action.REQUEST_CANCEL)
        repository.coordinateToolInvocation(cancelling.invocation, Action.CONFIRM_CANCELLED)
        assertTrue(deliver("failed", "cancelled").all { !it.success })
        assertEquals(0, calls.get())
        businessFailure = true
        assertFalse(deliver("business").single().success)
        val committed = row("business")
        assertEquals(ToolInvocationStatus.COMPLETED.name, committed.status)
        assertFalse(deliver("business").single().success)
        assertEquals(committed, row("business"))
        assertEquals(1, calls.get())
        assertEquals(5, published.size)
    }

    private fun withLedger(test: suspend Fixture.() -> Unit) = runBlocking {
        org.robolectric.nativeruntime.DefaultNativeRuntimeLoader.injectAndLoad()
        val context: Application = RuntimeEnvironment.getApplication()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        val dbField = AppDatabase::class.java.getDeclaredField("INSTANCE").apply { isAccessible = true }
        val auditField = ConversationAuditRepository::class.java.getDeclaredField("INSTANCE").apply { isAccessible = true }
        val previousDb = dbField.get(null)
        val previousAudit = auditField.get(null)
        try {
            dbField.set(null, db)
            auditField.set(null, null)
            db.chatDao().insertChat(ChatEntity(id = "chat", title = "fixture", createdAt = 1L, updatedAt = 1L))
            db.providerExecutionDao().insertExecution(ProviderExecutionEntity(
                localExecutionId = "exec", chatId = "chat", messageTimestamp = 1L, variantIndex = 0, hopOrdinal = 0,
                provider = "p", modelName = "fixture", transportKind = "RESPONSES", requestFingerprint = "fixture",
                status = ProviderExecutionStatus.COMPLETED.name, remoteResponseId = "r", createdAt = 1L, updatedAt = 1L,
            ))
            val fixture = Fixture(context, db)
            fixture.configure()
            fixture.test()
        } finally {
            auditField.set(null, previousAudit)
            dbField.set(null, previousDb)
            db.close()
        }
    }
}
