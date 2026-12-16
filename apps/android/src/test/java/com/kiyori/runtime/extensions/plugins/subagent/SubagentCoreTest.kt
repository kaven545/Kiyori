package com.kiyori.runtime.extensions.plugins.subagent

import com.ai.assistance.operit.core.chat.hooks.PromptTurn
import com.ai.assistance.operit.core.chat.hooks.PromptTurnKind
import com.ai.assistance.operit.data.model.ChatEntity
import com.ai.assistance.operit.data.model.ChatHistory
import com.ai.assistance.operit.data.model.ChatMessage
import com.kiyori.data.agent.SubagentBusyReason
import com.kiyori.data.agent.SubagentLivePhase
import com.kiyori.data.agent.SubagentMode
import com.kiyori.data.agent.SubagentModelRoute
import com.kiyori.data.agent.SubagentModelSelectionResult
import com.kiyori.data.agent.SubagentModelSelectionState
import com.kiyori.data.agent.SubagentOnBusyPolicy
import com.kiyori.data.agent.SubagentRunStatus
import com.kiyori.data.agent.SubagentSessionEntity
import com.kiyori.data.agent.SubagentSpawnType
import com.kiyori.data.agent.SubagentStateMachine
import com.kiyori.data.agent.applySubagentModelRouteSelection
import com.kiyori.data.agent.applySubagentModelToggle
import com.kiyori.data.agent.buildSubagentLineageTree
import com.kiyori.data.agent.collectDescendantSubagentIds
import com.kiyori.data.repository.selectChatHistoriesForExport
import com.kiyori.platform.services.core.ChatTurnSubmissionReceipt
import com.kiyori.platform.services.core.ChatTurnSubmissionResult
import com.kiyori.runtime.api.chat.enhance.ConversationInputProjection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SubagentCoreTest {

    @Test
    fun cancelledSubmissionRetainsOnlyItsOwnLateReceipt() = runBlocking {
        val pending = CompletableDeferred<ChatTurnSubmissionResult>()
        val owned = ChatTurnSubmissionReceipt("sent", "child", 4L)
        var captured: ChatTurnSubmissionReceipt? = null
        val submitting = launch(start = CoroutineStart.UNDISPATCHED) {
            awaitSubagentReceipt({ pending }) { captured = it }
        }
        submitting.cancel()
        assertFalse(pending.isCancelled)
        pending.complete(ChatTurnSubmissionResult.Accepted(owned))
        submitting.join()
        assertTrue(submitting.isCancelled)
        assertTrue(owned === captured)
    }

    @Test
    fun concurrentUserTurnIsNeitherClaimedNorRetried() = runBlocking {
        var attempts = 0
        val failure = runCatching {
            awaitSubagentReceipt({
                attempts++
                CompletableDeferred(ChatTurnSubmissionResult.Busy("child", 42L))
            }) { error("Must not claim the user's receipt") }
        }.exceptionOrNull()
        assertTrue(failure is IllegalStateException)
        assertEquals(1, attempts)
    }

    @Test
    fun cancellationAfterPromotionReturnsThePermitToTheNextWaiter() = runBlocking {
        val gate = DynamicConcurrencyGate()
        gate.acquire { 1 }
        val first = launch(start = CoroutineStart.UNDISPATCHED) { gate.acquire { 1 } }
        val next = launch(start = CoroutineStart.UNDISPATCHED) {
            gate.acquire { 1 }
            gate.release()
        }
        gate.release()
        first.cancel()
        kotlinx.coroutines.withTimeout(2_000) {
            first.join()
            next.join()
        }
        assertEquals(0, gate.currentActiveCount())
    }

    @Test
    fun buildLineageTree_buildsNestedHierarchyAndGuardsCycles() {
        val now = 1_000L
        val records = listOf(
            SubagentSessionEntity(
                childChatId = "child-1",
                parentChatId = "root",
                rootChatId = "root",
                depth = 1,
                mode = SubagentMode.CONTINUABLE.wire,
                spawnType = SubagentSpawnType.FRESH.wire,
                taskLabel = "调研认证模块",
                status = SubagentRunStatus.RUNNING.wire,
                createdAt = now + 1,
                updatedAt = now + 1,
            ),
            SubagentSessionEntity(
                childChatId = "child-2",
                parentChatId = "root",
                rootChatId = "root",
                depth = 1,
                mode = SubagentMode.ONE_SHOT.wire,
                spawnType = SubagentSpawnType.FORK.wire,
                taskLabel = "审阅 UI 规范",
                status = SubagentRunStatus.COMPLETED.wire,
                createdAt = now + 2,
                updatedAt = now + 2,
            ),
            SubagentSessionEntity(
                childChatId = "grand-1",
                parentChatId = "child-1",
                rootChatId = "root",
                depth = 2,
                mode = SubagentMode.ONE_SHOT.wire,
                spawnType = SubagentSpawnType.FRESH.wire,
                taskLabel = "检查 Token 刷新",
                status = SubagentRunStatus.AWAITING_APPROVAL.wire,
                pendingApprovalTool = "write_file",
                createdAt = now + 3,
                updatedAt = now + 3,
            ),
            // 故意制造回环边，验证防环逻辑
            SubagentSessionEntity(
                childChatId = "child-1",
                parentChatId = "grand-1",
                rootChatId = "root",
                depth = 3,
                mode = SubagentMode.ONE_SHOT.wire,
                spawnType = SubagentSpawnType.FRESH.wire,
                taskLabel = "循环节点",
                status = SubagentRunStatus.IDLE.wire,
                createdAt = now + 4,
                updatedAt = now + 4,
            ),
        )
        val chats = mapOf(
            "child-1" to ChatEntity(id = "child-1", title = "调研认证模块", providerTotalInputTokens = 1000L, providerOutputTokens = 200L),
            "child-2" to ChatEntity(id = "child-2", title = "审阅 UI 规范", inputTokens = 500, outputTokens = 100),
            "grand-1" to ChatEntity(id = "grand-1", title = "检查 Token 刷新", providerTotalInputTokens = 300L, providerOutputTokens = 50L),
        )

        val tree = buildSubagentLineageTree("root", records, chats)
        assertEquals(2, tree.size)
        assertEquals("child-1", tree[0].childChatId)
        assertEquals(1200L, tree[0].totalTokens)
        assertEquals(1, tree[0].children.size)
        assertEquals("grand-1", tree[0].children[0].childChatId)
        assertTrue(tree[0].children[0].isAwaitingApproval)
        assertTrue(tree[0].children[0].children.isEmpty())

        val descendants = collectDescendantSubagentIds("root", records)
        assertEquals(listOf("child-1", "child-2", "grand-1"), descendants)
    }

    @Test
    fun modelRouteSerialization_roundTripsAndDeduplicates() {
        val routes = listOf(
            SubagentModelRoute("cfg-a", 0),
            SubagentModelRoute("cfg-a", 0),
            SubagentModelRoute("cfg-b", 2),
        )
        val json = SubagentModelRoute.serializeList(routes)
        val parsed = SubagentModelRoute.parseList(json)
        assertEquals(2, parsed.size)
        assertEquals("cfg-a:0", parsed[0].routeKey)
        assertEquals("cfg-b:2", parsed[1].routeKey)
        assertTrue(SubagentModelRoute.parseList("not-json").isEmpty())
    }

    @Test
    fun forkProjector_respectsSummaryBoundaryAndStripsUnclosedTail() {
        val messages = listOf(
            ChatMessage(sender = "user", content = "old question", timestamp = 1L),
            ChatMessage(sender = "ai", content = "old answer", timestamp = 2L),
            ChatMessage(sender = "summary", content = "condensed summary", timestamp = 3L),
            ChatMessage(sender = "user", content = "current task", timestamp = 4L),
            ChatMessage(sender = "ai", content = "completed reasoning and answer", timestamp = 5L),
            ChatMessage(sender = "user", content = "now fork please", timestamp = 6L),
            ChatMessage(sender = "user", content = "variant question", timestamp = 6L),
            ChatMessage(
                sender = "ai",
                content = "selected regenerated answer",
                timestamp = 6L,
                selectedVariantIndex = 2,
                variantCount = 3,
            ),
            // 正在执行 fork_subagent 的未闭合工具调用尾消息，必须被截断排除
            ChatMessage(
                sender = "ai",
                content = "<tool_abc name=\"fork_subagent\"><param name=\"task\">t</param></tool_abc>",
                timestamp = 7L,
            ),
        )
        val snapshot = SubagentForkProjector.projectSafeForkSnapshot(messages)
        assertEquals(6, snapshot.messages.size)
        assertEquals("summary", snapshot.messages[0].sender)
        assertTrue(snapshot.messages.all { it.selectedVariantIndex == 0 && it.variantCount == 1 })
        assertEquals("selected regenerated answer", snapshot.messages[snapshot.messages.size - 1].content)
        assertEquals("variant question", snapshot.messages[snapshot.messages.size - 2].content)
        assertEquals("now fork please", snapshot.messages[snapshot.messages.size - 3].content)
        assertEquals(6L, snapshot.forkFromMessageTimestamp)
    }

    @Test
    fun dynamicConcurrencyGate_enforcesLimitAndHandlesCancellationCleanly() = runBlocking {
        val gate = DynamicConcurrencyGate()
        gate.acquire { 1 }
        assertEquals(1, gate.currentActiveCount())

        val blocked = async {
            gate.acquire { 1 }
            "acquired"
        }
        delay(40L)
        assertFalse(blocked.isCompleted)
        blocked.cancel(CancellationException("cancel waiter"))
        delay(20L)
        assertEquals(1, gate.currentActiveCount())

        gate.release()
        assertEquals(0, gate.currentActiveCount())

        // 放行后再获取应立即成功
        gate.acquire { 1 }
        assertEquals(1, gate.currentActiveCount())
        gate.release()
        assertEquals(0, gate.currentActiveCount())
    }

    @Test
    fun dynamicConcurrencyGate_raisingLimitWakesQueuedWaitersImmediately() = runBlocking {
        val gate = DynamicConcurrencyGate()
        var limit = 1
        gate.acquire { limit }
        val waiting = async {
            gate.acquire { limit }
            "started"
        }
        delay(30L)
        assertFalse(waiting.isCompleted)
        limit = 2
        gate.drainWaiters { limit }
        assertEquals("started", waiting.await())
        assertEquals(2, gate.currentActiveCount())
        gate.release()
        gate.release()
        assertEquals(0, gate.currentActiveCount())
    }

    @Test
    fun modelSelectionPolicy_requiresAnAvailableModelAndRejectsLastRemoval() {
        val routeA = SubagentModelRoute("cfg-a", 0)
        val routeB = SubagentModelRoute("cfg-b", 1)
        val valid = setOf(routeA.routeKey, "cfg-b:0")
        val initial = SubagentModelSelectionState()

        val (enabledWithoutModel, noModelResult) =
            applySubagentModelToggle(initial, enabled = true, validRouteKeys = valid)
        assertEquals(SubagentModelSelectionResult.REJECTED_NO_AVAILABLE, noModelResult)
        assertFalse(enabledWithoutModel.enabled)

        val (withA, addResult) = applySubagentModelRouteSelection(
            state = initial,
            route = routeA,
            selected = true,
            validRouteKeys = valid,
            enableAfterSelect = true,
        )
        assertEquals(SubagentModelSelectionResult.APPLIED, addResult)
        assertTrue(withA.enabled)
        assertEquals(listOf(routeA), withA.routes)

        val (unchanged, removeResult) = applySubagentModelRouteSelection(
            state = withA,
            route = routeA,
            selected = false,
            validRouteKeys = valid,
            enableAfterSelect = false,
        )
        assertEquals(SubagentModelSelectionResult.REJECTED_LAST_AVAILABLE, removeResult)
        assertEquals(withA, unchanged)

        val invalidRoute = SubagentModelRoute("removed", 4)
        val (withStale, _) = applySubagentModelRouteSelection(
            state = withA,
            route = invalidRoute,
            selected = true,
            validRouteKeys = valid,
            enableAfterSelect = false,
        )
        assertEquals(
            SubagentModelSelectionResult.REJECTED_UNAVAILABLE,
            applySubagentModelRouteSelection(
                state = withA,
                route = invalidRoute,
                selected = true,
                validRouteKeys = valid,
                enableAfterSelect = false,
            ).second
        )
        assertEquals(withA, withStale)

        // 失效路由可以被清理，但清理后仍必须保留至少一个可用模型。
        val (cleanStale, cleanResult) = applySubagentModelRouteSelection(
            state = withA.copy(routes = withA.routes + invalidRoute),
            route = invalidRoute,
            selected = false,
            validRouteKeys = valid,
            enableAfterSelect = false,
        )
        assertEquals(SubagentModelSelectionResult.APPLIED, cleanResult)
        assertEquals(listOf(routeA), cleanStale.routes)

        val disabled = applySubagentModelToggle(withA, enabled = false, validRouteKeys = valid)
        assertEquals(SubagentModelSelectionResult.APPLIED, disabled.second)
        assertFalse(disabled.first.enabled)
    }

    @Test
    fun readOnlyToolAllowlist_doesNotGrantMessageOrInterruptControl() {
        assertTrue("read_file" in SubagentToolNames.READ_ONLY_ALLOWED_TOOLS)
        assertFalse(SubagentToolNames.MESSAGE in SubagentToolNames.READ_ONLY_ALLOWED_TOOLS)
        assertFalse(SubagentToolNames.INTERRUPT in SubagentToolNames.READ_ONLY_ALLOWED_TOOLS)
        assertTrue(SubagentToolNames.SPAWN in SubagentToolNames.READ_ONLY_ALLOWED_TOOLS)
    }

    @Test
    fun exportSelection_excludesManagedSubagentChats() {
        val root = ChatHistory(title = "root", messages = emptyList())
        val child = ChatHistory(title = "child", messages = emptyList(), isSubagent = true)
        val exportAll = selectChatHistoriesForExport(listOf(root, child), null)
        assertEquals(listOf(root.id), exportAll.map { it.id })
        assertEquals(emptyList<ChatHistory>(), selectChatHistoriesForExport(listOf(root, child), setOf(child.id)))
        assertEquals(listOf(root.id), selectChatHistoriesForExport(listOf(root, child), setOf(root.id)).map { it.id })
    }

    @Test
    fun conversationInputProjection_withSubagentRosterIsIdempotent() {
        val base = listOf(
            PromptTurn(PromptTurnKind.SYSTEM, "sys"),
            PromptTurn(PromptTurnKind.USER, "hello"),
        )
        val once = ConversationInputProjection.withSubagentRoster(base, "- id=sub-1 | status=running")
        val twice = ConversationInputProjection.withSubagentRoster(once, "- id=sub-2 | status=completed")
        assertEquals(once, twice)
        assertTrue(once.last().content.contains("<subagent_roster_state>"))
        assertEquals(base, ConversationInputProjection.withSubagentRoster(base, "   "))
    }

    @Test
    fun subagentEntity_readOnlyLockedOnlyForTerminalOneShot() {
        val oneShotRunning = SubagentSessionEntity(
            childChatId = "c1",
            parentChatId = "p",
            rootChatId = "p",
            depth = 1,
            mode = SubagentMode.ONE_SHOT.wire,
            spawnType = SubagentSpawnType.FRESH.wire,
            taskLabel = "t",
            status = SubagentRunStatus.RUNNING.wire,
            createdAt = 1L,
            updatedAt = 1L,
        )
        assertFalse(oneShotRunning.isReadOnlyLocked)
        assertTrue(oneShotRunning.copy(status = SubagentRunStatus.COMPLETED.wire).isReadOnlyLocked)
        assertFalse(
            oneShotRunning.copy(
                mode = SubagentMode.CONTINUABLE.wire,
                status = SubagentRunStatus.COMPLETED.wire,
            ).isReadOnlyLocked
        )
    }

    @Test
    fun subagentStateMachine_enforcesContinuableFollowUpsAndOneShotTerminalLock() {
        // IDLE -> RUNNING -> AWAITING_APPROVAL -> RUNNING -> COMPLETED
        assertTrue(SubagentStateMachine.canTransition(SubagentRunStatus.IDLE, SubagentRunStatus.RUNNING, SubagentMode.ONE_SHOT))
        assertTrue(SubagentStateMachine.canTransition(SubagentRunStatus.RUNNING, SubagentRunStatus.AWAITING_APPROVAL, SubagentMode.ONE_SHOT))
        assertTrue(SubagentStateMachine.canTransition(SubagentRunStatus.AWAITING_APPROVAL, SubagentRunStatus.RUNNING, SubagentMode.ONE_SHOT))
        assertTrue(SubagentStateMachine.canTransition(SubagentRunStatus.RUNNING, SubagentRunStatus.COMPLETED, SubagentMode.ONE_SHOT))

        // ONE_SHOT 终态不可直接重入 RUNNING
        assertFalse(SubagentStateMachine.canTransition(SubagentRunStatus.COMPLETED, SubagentRunStatus.RUNNING, SubagentMode.ONE_SHOT))
        assertFalse(SubagentStateMachine.canTransition(SubagentRunStatus.FAILED, SubagentRunStatus.RUNNING, SubagentMode.ONE_SHOT))
        assertFalse(SubagentStateMachine.canTransition(SubagentRunStatus.CANCELLED, SubagentRunStatus.RUNNING, SubagentMode.ONE_SHOT))

        // CONTINUABLE 任意终态均可再次进入 RUNNING 续聊
        assertTrue(SubagentStateMachine.canTransition(SubagentRunStatus.COMPLETED, SubagentRunStatus.RUNNING, SubagentMode.CONTINUABLE))
        assertTrue(SubagentStateMachine.canTransition(SubagentRunStatus.FAILED, SubagentRunStatus.RUNNING, SubagentMode.CONTINUABLE))
        assertTrue(SubagentStateMachine.canTransition(SubagentRunStatus.CANCELLED, SubagentRunStatus.RUNNING, SubagentMode.CONTINUABLE))

        // 解析协议值校验
        assertEquals(SubagentOnBusyPolicy.REJECT, SubagentOnBusyPolicy.parse(null))
        assertEquals(SubagentOnBusyPolicy.WAIT, SubagentOnBusyPolicy.parse("wait"))
        assertEquals(SubagentOnBusyPolicy.INTERRUPT_AND_SEND, SubagentOnBusyPolicy.parse("interrupt_and_send"))
        assertTrue(SubagentLivePhase.QUEUED.isBusy)
        assertFalse(SubagentLivePhase.IDLE.isBusy)
        assertEquals("user_interacting", SubagentBusyReason.USER_INTERACTING.wire)
        assertEquals(SubagentRunStatus.RUNNING, SubagentRunStatus.parse("queued"))
        assertTrue(runCatching { SubagentOnBusyPolicy.parse("interrupt") }.isFailure)

        val prompts = SubagentToolSchemas.buildToolPrompts(
            useEnglish = true,
            canSpawnChildren = true,
            includeModelListing = true,
        )
        val forkParams = prompts.first { it.name == SubagentToolNames.FORK }.parametersStructured.orEmpty()
        val msgParams = prompts.first { it.name == SubagentToolNames.MESSAGE }.parametersStructured.orEmpty()
        assertTrue(forkParams.any { it.name == "context_brief" && !it.required })
        assertTrue(msgParams.any { it.name == "on_busy" && !it.required })
    }
}
