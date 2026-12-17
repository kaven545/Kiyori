package com.kiyori.runtime.extensions.plugins.subagent

import com.ai.assistance.operit.core.chat.hooks.PromptTurn
import com.ai.assistance.operit.core.chat.hooks.PromptTurnKind
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ChatEntity
import com.ai.assistance.operit.data.model.ToolParameter
import com.ai.assistance.operit.data.model.ChatHistory
import com.ai.assistance.operit.data.model.ChatMessage
import com.kiyori.data.agent.ConversationTurnStepEntity
import com.kiyori.data.agent.SubagentApprovalMode
import com.kiyori.data.agent.SubagentPermissionProfile
import com.kiyori.data.agent.groupConversationTurnSteps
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
        val summary = SubagentForkProjector.projectSafeForkSnapshot(messages, "summary")
        assertEquals("condensed summary", summary.messages.single().content)
        assertEquals(3L, summary.forkFromMessageTimestamp)
        assertTrue(SubagentForkProjector.projectSafeForkSnapshot(messages.drop(3), "summary").messages.isEmpty())
        assertTrue(SubagentForkProjector.projectSafeForkSnapshot(messages, "none").messages.isEmpty())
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
        assertFalse("manage_conversation_plan" in SubagentToolNames.READ_ONLY_ALLOWED_TOOLS)
        assertTrue("manage_conversation_plan" in SubagentToolNames.WORKSPACE_WRITE_ALLOWED_TOOLS)
        assertFalse(SubagentToolNames.MESSAGE in SubagentToolNames.READ_ONLY_ALLOWED_TOOLS)
        assertFalse(SubagentToolNames.INTERRUPT in SubagentToolNames.READ_ONLY_ALLOWED_TOOLS)
        assertFalse(SubagentToolNames.SPAWN in SubagentToolNames.READ_ONLY_ALLOWED_TOOLS)
        for (name in SubagentToolNames.ALL) {
            assertFalse(SubagentToolCatalog.isAllowedByProfile(name, SubagentPermissionProfile.FULL, false))
            assertEquals(name !in setOf(SubagentToolNames.MESSAGE, SubagentToolNames.INTERRUPT),
                SubagentToolCatalog.isAllowedByProfile(name, SubagentPermissionProfile.READ_ONLY, true))
        }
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
    fun subagentEntity_allModesKeepInputAvailable() {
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
        for (mode in SubagentMode.entries) for (status in SubagentRunStatus.entries) {
            assertFalse(oneShotRunning.copy(mode = mode.wire, status = status.wire).isReadOnlyLocked)
        }
    }

    @Test
    fun childPolicyCanOnlyNarrowCapabilitiesAndTightenApproval() {
        val profiles = listOf(SubagentPermissionProfile.NO_TOOLS, SubagentPermissionProfile.READ_ONLY,
            SubagentPermissionProfile.WORKSPACE_WRITE, SubagentPermissionProfile.FULL)
        val approvals = listOf(SubagentApprovalMode.INHERIT, SubagentApprovalMode.ASK_WRITES_ONLY,
            SubagentApprovalMode.AUTO_ALLOW)
        for (i in profiles.indices) for (j in profiles.indices) {
            assertEquals(profiles[minOf(i, j)], profiles[i].intersect(profiles[j]))
        }
        for (i in approvals.indices) for (j in approvals.indices) {
            assertEquals(approvals[minOf(i, j)], approvals[i].restrictWith(approvals[j]))
        }
    }

    @Test
    fun turnSteps_orderByTriggerAndStepAndWeightCacheHitsByContext() {
        val first = ConversationTurnStepEntity(
            chatId = "a", turnIndex = 1, stepIndex = 1, triggerMessageTimestamp = 10,
            startedAt = 11, completedAt = 12, stepType = ConversationTurnStepEntity.STEP_TYPE_TOOL_CALL,
            contextTokens = 100, cachedInputTokens = 50, toolCount = 3, failedToolCount = 2,
        )
        val second = first.copy(stepIndex = 2, contextTokens = 300, cachedInputTokens = 250, failedToolCount = 1)
        val event = first.copy(stepIndex = 3, stepType = ConversationTurnStepEntity.STEP_TYPE_COMPACTION,
            contextTokens = 0, cachedInputTokens = 0, toolCount = 0, failedToolCount = 0)
        val next = event.copy(turnIndex = 2, triggerMessageTimestamp = 20, stepIndex = 1,
            stepType = ConversationTurnStepEntity.STEP_TYPE_ANSWER, contextTokens = 80)
        val steps = listOf(next, event, second, first)
        val groups = groupConversationTurnSteps(steps)
        assertEquals(listOf(1, 2), groups.map { it.turnNumber })
        assertEquals(listOf(first, second, event), groups.first().steps.map { it.entity })
        assertEquals(listOf(null, 200L, null, -220L), groups.flatMap { it.steps }.map { it.contextDeltaTokens })
        assertEquals(0.5, groups.first().steps.first().cacheHitRate)
        assertEquals(null, groups.first().steps.last().cacheHitRate)
        assertEquals(0.75, groups.first().cacheHitRate)
        assertEquals(300L, groups.first().latestContextTokens)
        assertEquals(400L, groups.first().cumulativeContextTokens)
        assertEquals(listOf(3, 0), groups.map { it.failedToolCount })
        assertEquals(listOf(first, second, next),
            groupConversationTurnSteps(steps, includeEventSteps = false).flatMap { it.steps }.map { it.entity })
    }

    @Test
    fun subagentStateMachine_allowsTerminalFollowUpsInBothModes() {
        // IDLE -> RUNNING -> AWAITING_APPROVAL -> RUNNING -> COMPLETED
        assertTrue(SubagentStateMachine.canTransition(SubagentRunStatus.IDLE, SubagentRunStatus.RUNNING, SubagentMode.ONE_SHOT))
        assertTrue(SubagentStateMachine.canTransition(SubagentRunStatus.RUNNING, SubagentRunStatus.AWAITING_APPROVAL, SubagentMode.ONE_SHOT))
        assertTrue(SubagentStateMachine.canTransition(SubagentRunStatus.AWAITING_APPROVAL, SubagentRunStatus.RUNNING, SubagentMode.ONE_SHOT))
        assertTrue(SubagentStateMachine.canTransition(SubagentRunStatus.RUNNING, SubagentRunStatus.COMPLETED, SubagentMode.ONE_SHOT))

        for (mode in SubagentMode.entries) {
            for (status in SubagentRunStatus.entries.filter { it.isTerminal }) {
                assertTrue(SubagentStateMachine.canTransition(status, SubagentRunStatus.RUNNING, mode))
                assertFalse(SubagentStateMachine.canTransition(status, SubagentRunStatus.AWAITING_APPROVAL, mode))
            }
        }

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

    @Test
    fun subagentToolCatalog_alignsCreateFileAndBlocksShellInWorkspaceWrite() {
        assertTrue(SubagentToolCatalog.isAllowedByProfile("create_file", SubagentPermissionProfile.WORKSPACE_WRITE, allowDelegation = false))
        assertTrue(SubagentToolCatalog.isAllowedByProfile("edit_file", SubagentPermissionProfile.WORKSPACE_WRITE, allowDelegation = false))
        assertTrue(SubagentToolCatalog.isAllowedByProfile("grep_context", SubagentPermissionProfile.READ_ONLY, allowDelegation = false))
        assertFalse(SubagentToolCatalog.isAllowedByProfile("execute_shell", SubagentPermissionProfile.WORKSPACE_WRITE, allowDelegation = false))
        assertFalse(SubagentToolCatalog.isAllowedByProfile("spawn_subagent", SubagentPermissionProfile.WORKSPACE_WRITE, allowDelegation = false))
        assertTrue(SubagentToolCatalog.isAllowedByProfile("spawn_subagent", SubagentPermissionProfile.WORKSPACE_WRITE, allowDelegation = true))
        assertFalse(SubagentToolCatalog.isAllowedByProfile("create_file", SubagentPermissionProfile.READ_ONLY, allowDelegation = false))
        assertFalse(SubagentToolCatalog.isAllowedByProfile("read_file", SubagentPermissionProfile.NO_TOOLS, allowDelegation = false))
        assertTrue(SubagentToolCatalog.isAllowedByProfile("execute_shell", SubagentPermissionProfile.FULL, allowDelegation = false))
    }

    @Test
    fun workspacePathSandboxGuard_enforcesBoundWorkspaceAndBlocksTraversal() {
        val workspace = "/storage/emulated/0/Download/Kiyori/workspace/subagent-test"
        val createInside = AITool(
            name = "create_file",
            parameters = listOf(ToolParameter("path", "/sdcard/Download/Kiyori/workspace/subagent-test/notes/a.txt")),
        )
        assertNull(WorkspacePathSandboxGuard.validateToolPaths(SubagentPermissionProfile.WORKSPACE_WRITE, workspace, createInside))

        val missingWorkspace = WorkspacePathSandboxGuard.validateToolPaths(SubagentPermissionProfile.WORKSPACE_WRITE, "", createInside)
        assertNotNull(missingWorkspace)
        assertTrue(missingWorkspace!!.startsWith("missing_workspace:"))

        val traversalOutside = AITool(
            name = "create_file",
            parameters = listOf(ToolParameter("path", "$workspace/../../secret.txt")),
        )
        val traversalErr = WorkspacePathSandboxGuard.validateToolPaths(SubagentPermissionProfile.WORKSPACE_WRITE, workspace, traversalOutside)
        assertNotNull(traversalErr)
        assertTrue(traversalErr!!.startsWith("sandbox_violation:"))

        val fullProfileBypass = WorkspacePathSandboxGuard.validateToolPaths(SubagentPermissionProfile.FULL, "", traversalOutside)
        assertNull(fullProfileBypass)
    }

    @Test
    fun timeoutsDoNotInventStepsAndOverlappingApprovalsPauseOnlyOnce() {
        var time = 0L
        val state = SubagentTurnGuardrailState(SubagentBudgetPolicy(), clock = { time })
        state.onPauseForApproval()
        state.onPauseForApproval()
        time = 130_000
        state.onResumeFromApproval()
        assertNull(state.checkTimeout())
        time = 150_000
        state.onResumeFromApproval()
        time += 120_000
        assertEquals("timeout", state.checkTimeout()?.stopReason)
        assertEquals(0, state.stepsExecuted.get())
    }

    @Test
    fun defaultBudgetAndDistinctFailuresStopAtBoundary() {
        val steps = SubagentTurnGuardrailState(SubagentBudgetPolicy())
        repeat(11) { assertNull(steps.recordModelStep(0, 0)) }
        assertEquals("max_steps", steps.recordModelStep(0, 0)?.stopReason)
        val tokens = SubagentTurnGuardrailState(SubagentBudgetPolicy())
        assertEquals("max_tokens", tokens.recordModelStep(119_999, 1)?.stopReason)
        val errors = SubagentTurnGuardrailState(SubagentBudgetPolicy())
        assertNull(errors.recordToolOutcome(AITool("read_file"), false, "missing"))
        assertEquals("circuit_breaker_repeated_error",
            errors.recordToolOutcome(AITool("edit_file"), false, "missing")?.stopReason)
    }

    @Test
    fun sandboxChecksEveryPathAndEnvironment() {
        fun denied(vararg params: Pair<String, String>) = WorkspacePathSandboxGuard.validateToolPaths(
            SubagentPermissionProfile.WORKSPACE_WRITE, "/sdcard/project",
            AITool("copy_file", params.map { ToolParameter(it.first, it.second) }),
        )?.startsWith("sandbox_violation:") == true
        assertTrue(denied("source" to "/sdcard/project/a", "destination" to "/sdcard/project2/b"))
        assertTrue(denied("sources" to """["/sdcard/project/a","/other"]""", "destination" to "/sdcard/project/b"))
        assertTrue(denied("source" to "/sdcard/project/a", "dest_environment" to "linux"))
        assertTrue(denied("path" to "../secret"))
        assertTrue(denied())
    }

    @Test
    fun subagentGuardrailState_tripsOnBudgetAndLoopBreakerWhilePausingForApproval() {
        val state = SubagentTurnGuardrailState(
            policy = SubagentBudgetPolicy(
                maxStepsPerTurn = 3,
                maxTotalTokensPerTurn = 1_000L,
                maxWallClockMsPerTurn = 500L,
                loopBreakerEnabled = true,
            ),
            startedAtMs = 10_000L,
            clock = { 15_200L },
        )
        state.onPauseForApproval(10_100L)
        state.onResumeFromApproval(15_100L)
        assertEquals(200L, state.activeElapsedMs(15_200L))

        assertNull(state.recordModelStep(300L, 100L))
        assertNull(state.recordModelStep(300L, 100L))
        val stepTrip = state.recordModelStep(100L, 50L)
        assertNotNull(stepTrip)
        assertEquals("max_steps", stepTrip!!.stopReason)

        val breakerState = SubagentTurnGuardrailState(
            policy = SubagentBudgetPolicy(maxStepsPerTurn = 12, maxTotalTokensPerTurn = 120_000L, maxWallClockMsPerTurn = 120_000L),
        )
        val failTool = AITool("edit_file", listOf(ToolParameter("path", "missing.txt")))
        assertNull(breakerState.recordToolOutcome(failTool, success = false, errorText = "File does not exist"))
        val trip = breakerState.recordToolOutcome(failTool, success = false, errorText = "File does not exist")
        assertNotNull(trip)
        assertEquals("circuit_breaker_repeated_error", trip!!.stopReason)
    }

    @Test
    fun dispatchPolicyResolver_matrixCoversPlanModeLegacyReadOnlyWorkspaceAndCapabilities() {
        val write = SubagentPermissionProfile.WORKSPACE_WRITE
        val read = SubagentPermissionProfile.READ_ONLY
        fun resolve(
            profile: SubagentPermissionProfile? = write,
            plan: Boolean = false,
            legacy: Boolean = false,
            ceiling: SubagentPermissionProfile = SubagentPermissionProfile.FULL,
            enabled: Boolean = true,
            workspace: String? = "/sdcard/project",
            strict: Boolean = false,
            required: List<String> = emptyList(),
            allowed: List<String>? = null,
        ) = SubagentDispatchPolicyResolver.resolve(
            requestedPermissionProfile = profile,
            defaultPermissionProfile = read,
            legacyReadOnly = legacy,
            parentPlanModeEnabled = plan,
            parentSessionProfile = ceiling,
            toolsGloballyEnabled = enabled,
            parentWorkspace = workspace,
            parentAllowedTools = setOf("read_file", "list_files", "create_file"),
            requestedAllowedTools = allowed,
            parentDeniedTools = setOf("list_files"),
            requireRequestedProfile = strict,
            requiredTools = required,
            availableTools = setOf("read_file", "list_files", "create_file"),
        )
        val bound = resolve(required = listOf("create_file"))
        assertEquals(write, bound.requestedProfile)
        assertEquals(write, bound.effectiveProfile)
        assertTrue(bound.restrictionReasons.isEmpty())
        assertEquals("bound", bound.workspaceCheck)
        assertNull(bound.rejection)

        // NativePlanModePlugin 已取消硬只读锁，父对话开启计划模式不再单边强降 workspace_write。
        val plan = resolve(plan = true, workspace = "/sdcard/project", required = listOf("create_file"))
        assertEquals(write, plan.requestedProfile)
        assertEquals(write, plan.effectiveProfile)
        assertTrue(plan.restrictionReasons.isEmpty())
        assertEquals("bound", plan.workspaceCheck)
        assertNull(plan.rejection)
        val planMissingWs = resolve(plan = true, workspace = null)
        assertEquals("missing_workspace", planMissingWs.rejection?.stopReason)
        val strict = resolve(legacy = true, strict = true, required = listOf("create_file"))
        assertEquals("required_capability_unavailable", strict.rejection?.stopReason)
        assertEquals(listOf("profile:workspace_write", "create_file"), strict.rejection?.missingCapability)

        val legacy = resolve(legacy = true)
        assertEquals(read, legacy.effectiveProfile)
        assertEquals(listOf("legacy_read_only"), legacy.restrictionReasons)
        val missing = resolve(workspace = "")
        assertEquals("missing", missing.workspaceCheck)
        assertEquals("missing_workspace", missing.rejection?.stopReason)
        val restricted = resolve(profile = null, required = listOf("create_file", "list_files", "read_file"))
        assertEquals("default_preference", restricted.requestedProfileSource)
        assertEquals("required_capability_unavailable", restricted.rejection?.stopReason)
        assertEquals(listOf("create_file", "list_files"), restricted.rejection?.missingCapability)
        val disabled = resolve(enabled = false)
        assertEquals(SubagentPermissionProfile.NO_TOOLS, disabled.effectiveProfile)
        assertEquals(listOf("global_tools_disabled"), disabled.restrictionReasons)
        val nested = resolve(ceiling = read)
        assertEquals(read, nested.effectiveProfile)
        assertEquals(listOf("parent_session_ceiling"), nested.restrictionReasons)
        val disjoint = resolve(allowed = listOf("file_exists"))
        assertEquals(SubagentPermissionProfile.NO_TOOLS, disjoint.effectiveProfile)
        assertEquals(listOf("empty_allowed_intersection"), disjoint.restrictionReasons)
    }

    @Test
    fun guardrailState_mixedSuccessFailureSuccessDoesNotTripRepeatedCall() {
        var now = 1_000L
        val state = SubagentTurnGuardrailState(
            policy = SubagentBudgetPolicy(
                maxStepsPerTurn = 12,
                maxTotalTokensPerTurn = 120_000L,
                maxWallClockMsPerTurn = 120_000L,
                loopBreakerEnabled = true,
            ),
            startedAtMs = now,
            clock = { now },
        )
        val readTool = AITool("read_file", listOf(ToolParameter("path", "a.txt")))
        assertNull(state.recordToolOutcome(readTool, success = true, errorText = null))
        assertNull(state.recordToolOutcome(readTool, success = false, errorText = "transient"))
        assertNull(state.recordToolOutcome(readTool, success = true, errorText = null))
        // Now 2 more consecutive identical successes should trip repeated_call (total 3 consecutive successes).
        assertNull(state.recordToolOutcome(readTool, success = true, errorText = null))
        val trip = state.recordToolOutcome(readTool, success = true, errorText = null)
        assertNotNull(trip)
        assertEquals("circuit_breaker_repeated_call", trip!!.stopReason)

        // Approval pause wait accounting
        state.onPauseForApproval(2_000L)
        now = 7_500L
        assertEquals(5_500L, state.approvalWaitMs(now))
        state.onResumeFromApproval(7_500L)
        assertEquals(5_500L, state.approvalWaitMs(9_000L))
    }

    @Test
    fun linuxIdentityPromptIsStaticAndContextHeaderIncludesBoundPathOnlyForWriters() {
        fun prompt(profile: SubagentPermissionProfile, english: Boolean) =
            NativeSubagentPlugin.buildSubagentIdentityPrompt(
                taskLabel = "task-a",
                profile = profile,
                canSpawnMore = false,
                useEnglish = english,
                workspacePath = "/home/project",
                workspaceEnv = "linux",
                subagentId = "sub-1",
                parentChatId = "root-1",
            )
        for (english in listOf(false, true)) {
            val writeA = prompt(SubagentPermissionProfile.WORKSPACE_WRITE, english)
            val writeB = NativeSubagentPlugin.buildSubagentIdentityPrompt(
                taskLabel = "completely different task",
                profile = SubagentPermissionProfile.WORKSPACE_WRITE,
                canSpawnMore = false,
                useEnglish = english,
                workspacePath = "/other/workspace",
                workspaceEnv = "linux",
                subagentId = "sub-999",
                parentChatId = "root-999",
            )
            // 系统提示词严格字节级静态，不同 subagent_id / taskLabel / workspacePath 共享完全相同的前缀缓存。
            assertEquals(writeA, writeB)
            assertTrue(writeA.contains("environment=\"linux\""))
            assertFalse(writeA.contains("/home/project"))
            assertFalse(writeA.contains("sub-1"))

            // 动态路径与元数据全部放在首条 User 消息的 [Subagent Context] 头部，且仅写入档位携带工作区路径。
            val writerHeader = NativeSubagentPlugin.buildSubagentContextHeader(
                subagentId = "sub-1",
                parentChatId = "root-1",
                depth = 1,
                modeWire = "continuable",
                profile = SubagentPermissionProfile.WORKSPACE_WRITE,
                taskLabel = "edit files",
                workspacePath = "/home/project",
                workspaceEnv = "linux",
            )
            assertTrue(writerHeader.contains("subagent_id=sub-1"))
            assertTrue(writerHeader.contains("parent_chat_id=root-1"))
            assertTrue(writerHeader.contains("/home/project"))
            assertTrue(writerHeader.contains("environment=\"linux\""))

            val readerHeader = NativeSubagentPlugin.buildSubagentContextHeader(
                subagentId = "sub-2",
                parentChatId = "root-1",
                depth = 1,
                modeWire = "continuable",
                profile = SubagentPermissionProfile.READ_ONLY,
                taskLabel = "inspect",
                workspacePath = "/home/project",
                workspaceEnv = "linux",
            )
            assertFalse(readerHeader.contains("/home/project"))
        }
    }

    @Test
    fun strictEnumParsersRejectUnknownValues() {
        assertNull(SubagentPermissionProfile.parseStrictOrNull("invalid_profile"))
        assertEquals(SubagentPermissionProfile.READ_ONLY, SubagentPermissionProfile.parseStrictOrNull("read_only"))
        assertEquals(SubagentPermissionProfile.READ_ONLY, SubagentPermissionProfile.parse("invalid_profile"))
        assertNull(SubagentMode.parseStrictOrNull("forever"))
        assertEquals(SubagentMode.ONE_SHOT, SubagentMode.parseStrictOrNull("one_shot"))
        assertNull(SubagentApprovalMode.parseStrictOrNull("yolo"))
        assertEquals(SubagentApprovalMode.ASK_WRITES_ONLY, SubagentApprovalMode.parseStrictOrNull("ask_writes_only"))
    }

    @Test
    fun dispatchPolicyResolverRejectsUnknownAllowedToolsAndReportsEffectiveTools() {
        val available = setOf("read_file", "list_files", "create_file", "execute_shell")
        fun resolve(profile: SubagentPermissionProfile, tools: Set<String>, allowed: List<String>?) =
            SubagentDispatchPolicyResolver.resolve(
                profile, SubagentPermissionProfile.READ_ONLY, false, false, null, true, null,
                requestedAllowedTools = allowed, availableTools = tools,
            )
        val read = SubagentPermissionProfile.READ_ONLY
        assertNotNull(resolve(read, emptySet(), listOf("read_file")).rejection)
        assertNotNull(resolve(SubagentPermissionProfile.NO_TOOLS, available, listOf("read_file")).rejection)
        assertEquals(listOf("list_files", "read_file"), resolve(read, available, null).effectiveTools)
        val unknown = SubagentDispatchPolicyResolver.resolve(
            requestedPermissionProfile = SubagentPermissionProfile.READ_ONLY,
            defaultPermissionProfile = SubagentPermissionProfile.READ_ONLY,
            legacyReadOnly = false,
            parentPlanModeEnabled = false,
            parentSessionProfile = null,
            toolsGloballyEnabled = true,
            parentWorkspace = "/workspace",
            requestedAllowedTools = listOf("no_such_tool_xyz"),
            availableTools = available,
        )
        assertEquals(listOf("no_such_tool_xyz"), unknown.unknownTools)
        assertEquals(SubagentDispatchPolicyResolver.STOP_REQUIRED_CAPABILITY_UNAVAILABLE, unknown.rejection?.stopReason)

        val narrowed = SubagentDispatchPolicyResolver.resolve(
            requestedPermissionProfile = SubagentPermissionProfile.READ_ONLY,
            defaultPermissionProfile = SubagentPermissionProfile.READ_ONLY,
            legacyReadOnly = false,
            parentPlanModeEnabled = false,
            parentSessionProfile = null,
            toolsGloballyEnabled = true,
            parentWorkspace = null,
            requestedAllowedTools = listOf("read_file"),
            availableTools = available,
        )
        assertNull(narrowed.rejection)
        assertEquals(listOf("read_file"), narrowed.effectiveTools)

        val blockedByProfile = SubagentDispatchPolicyResolver.resolve(
            requestedPermissionProfile = SubagentPermissionProfile.READ_ONLY,
            defaultPermissionProfile = SubagentPermissionProfile.READ_ONLY,
            legacyReadOnly = false,
            parentPlanModeEnabled = false,
            parentSessionProfile = null,
            toolsGloballyEnabled = true,
            parentWorkspace = null,
            requestedAllowedTools = listOf("execute_shell"),
            availableTools = available,
        )
        assertEquals(SubagentDispatchPolicyResolver.STOP_REQUIRED_CAPABILITY_UNAVAILABLE, blockedByProfile.rejection?.stopReason)
        assertTrue(blockedByProfile.effectiveTools.isEmpty())
    }

    @Test
    fun guardrailState_allowsSingleStepFinalAnswerWithMaxStepsOneButBlocksToolContinuation() {
        val state = SubagentTurnGuardrailState(
            policy = SubagentBudgetPolicy(
                maxStepsPerTurn = 1,
                maxTotalTokensPerTurn = 120_000L,
                maxWallClockMsPerTurn = 120_000L,
                loopBreakerEnabled = true,
            ),
        )
        // Single-step final answer (no further tool calls) must succeed when maxStepsPerTurn == 1.
        assertNull(state.recordModelStep(stepInputTokens = 100L, stepOutputTokens = 20L, hasMoreToolSteps = false))
        assertEquals(1, state.stepsExecuted.get())
        // Attempting to proceed into a tool call / next step after step 1 must trip max_steps.
        val trip = state.checkStepBudgetBeforeNextStep()
        assertNotNull(trip)
        assertEquals("max_steps", trip!!.stopReason)
    }

    @Test
    fun identityPromptIsStaticAcrossSubagentsAndContextHeaderCarriesMetadata() {
        val promptA = NativeSubagentPlugin.buildSubagentIdentityPrompt(
            taskLabel = "pure math",
            profile = SubagentPermissionProfile.NO_TOOLS,
            canSpawnMore = false,
            useEnglish = true,
            subagentId = "sub-123",
            parentChatId = "root-1",
            depth = 1,
            modeWire = "continuable",
        )
        val promptB = NativeSubagentPlugin.buildSubagentIdentityPrompt(
            taskLabel = "another reasoning task",
            profile = SubagentPermissionProfile.NO_TOOLS,
            canSpawnMore = false,
            useEnglish = true,
            subagentId = "sub-456",
            parentChatId = "root-2",
            depth = 2,
            modeWire = "one_shot",
        )
        assertEquals(promptA, promptB)
        assertTrue(promptA.contains("STRICT NO-TOOL RULE"))
        assertFalse(promptA.contains("sub-123"))

        val header = NativeSubagentPlugin.buildSubagentContextHeader(
            subagentId = "sub-123",
            parentChatId = "root-1",
            depth = 1,
            modeWire = "continuable",
            profile = SubagentPermissionProfile.NO_TOOLS,
            taskLabel = "pure math",
        )
        assertTrue(header.contains("subagent_id=sub-123"))
        assertTrue(header.contains("parent_chat_id=root-1"))
        assertTrue(header.contains("depth=1"))
        assertTrue(header.contains("Task: pure math"))
    }

    @Test
    fun dynamicConcurrencyGateTracksOneBasedQueuePositionsAndGracefulToolFinalization() = runBlocking {
        val gate = DynamicConcurrencyGate()
        gate.acquire(chatId = "runner-1") { 1 }
        val q1 = launch(start = CoroutineStart.UNDISPATCHED) {
            gate.acquire(chatId = "queued-a") { 1 }
            gate.release()
        }
        val q2 = launch(start = CoroutineStart.UNDISPATCHED) {
            gate.acquire(chatId = "queued-b") { 1 }
            gate.release()
        }
        val snap = gate.currentSnapshot()
        assertEquals(1, snap.activeCount)
        assertEquals(2, snap.queuedCount)
        assertEquals(0, snap.queuePositionOf("runner-1"))
        assertEquals(1, snap.queuePositionOf("queued-a"))
        assertEquals(2, snap.queuePositionOf("queued-b"))

        // 取消第 1 位后，原第 2 位应立即前移至第 1 位
        q1.cancel()
        q1.join()
        val afterCancel = gate.currentSnapshot()
        assertEquals(1, afterCancel.queuedCount)
        assertEquals(1, afterCancel.queuePositionOf("queued-b"))

        gate.release()
        q2.join()
        assertEquals(0, gate.currentSnapshot().activeCount)
        assertEquals(0, gate.currentSnapshot().queuedCount)

        // 优雅收尾：触达 max_tool_calls 时不硬熔断，而是标记软收尾等待本批工具落盘后回答
        val guard = SubagentTurnGuardrailState(
            policy = SubagentBudgetPolicy(maxStepsPerTurn = 6, maxToolCallsPerTurn = 2),
        )
        assertNull(guard.recordToolOutcome(AITool("read_file", listOf(ToolParameter("path", "a.kt"))), true, null))
        assertNull(guard.shouldForceFinalAnswer())
        assertNull(guard.recordToolOutcome(AITool("read_file", listOf(ToolParameter("path", "b.kt"))), true, null))
        assertNull(guard.trip)
        assertEquals("max_tool_calls", guard.shouldForceFinalAnswer())

        // 末步前优雅收尾：maxStepsPerTurn = 3 时完成第 2 步后应提示进入无工具末步汇总
        val stepGuard = SubagentTurnGuardrailState(
            policy = SubagentBudgetPolicy(maxStepsPerTurn = 3),
        )
        assertNull(stepGuard.recordModelStep(1_000, 100, hasMoreToolSteps = false, stepCacheReadTokens = 800))
        assertNull(stepGuard.shouldForceFinalAnswer())
        assertNull(stepGuard.recordModelStep(1_200, 100, hasMoreToolSteps = false, stepCacheReadTokens = 900))
        assertEquals("max_model_turns", stepGuard.shouldForceFinalAnswer())
        assertEquals(1_700L, stepGuard.cacheReadTokens.get())

        // 实质产出识别：避免短确认句覆盖主报告
        assertFalse(SubagentRuntimeCoordinator.isSubstantiveSubagentOutput("收到，已完成。", 1, SubagentRunStatus.COMPLETED))
        assertTrue(SubagentRuntimeCoordinator.isSubstantiveSubagentOutput("x".repeat(260), 1, SubagentRunStatus.COMPLETED))
        assertTrue(SubagentRuntimeCoordinator.isSubstantiveSubagentOutput("## 结论\n- 已核验", 1, SubagentRunStatus.COMPLETED))
        assertTrue(SubagentRuntimeCoordinator.isSubstantiveSubagentOutput("done", 2, SubagentRunStatus.COMPLETED))
    }
}
