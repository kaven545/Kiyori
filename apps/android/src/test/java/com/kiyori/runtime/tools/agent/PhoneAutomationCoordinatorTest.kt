package com.kiyori.runtime.tools.agent

import com.kiyori.runtime.tools.agent.session.AutomationSource
import com.kiyori.runtime.tools.agent.session.CleanupState
import com.kiyori.runtime.tools.agent.session.ControlArbiter
import com.kiyori.runtime.tools.agent.session.ControlState
import com.kiyori.runtime.tools.agent.session.DrainResult
import com.kiyori.runtime.tools.agent.session.MoveTaskResult
import com.kiyori.runtime.tools.agent.session.ReleaseResult
import com.kiyori.runtime.tools.agent.session.OutcomeState
import com.kiyori.runtime.tools.agent.session.OwnerIdentity
import com.kiyori.runtime.tools.agent.session.PhoneAutomationCoordinator
import com.kiyori.runtime.tools.agent.session.ScreenLeaseManager
import com.kiyori.runtime.tools.agent.session.ScreenTarget
import com.kiyori.runtime.tools.agent.session.StopReason
import com.kiyori.runtime.tools.agent.session.TaskState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneAutomationCoordinatorTest {

    @Test
    fun supplementOpensOnlyOnceAndNeverHandsHumanControlBackImplicitly() {
        val coordinator = PhoneAutomationCoordinator
        val run = coordinator.newRunId()
        val arbiter = ControlArbiter(ControlState.AI)
        coordinator.registerRun(run, OwnerIdentity("test", AutomationSource.CHAT, "test", null, "default"),
            "test", null, null, false, 10, arbiter)
        try {
            assertTrue(coordinator.openSupplement(run))
            val draftEpoch = arbiter.currentEpoch
            assertTrue(coordinator.openSupplement(run))
            assertTrue(requireNotNull(coordinator.findSession(run)).resumeOnDraftCancel)
            assertEquals(draftEpoch, arbiter.currentEpoch)
            coordinator.cancelSupplement(run)
            assertEquals(ControlState.AI, arbiter.currentState)
            arbiter.takeOver()
            coordinator.openSupplement(run)
            assertFalse(requireNotNull(coordinator.findSession(run)).resumeOnDraftCancel)
            coordinator.submitSupplement(run, "只查看，不要修改")
            assertEquals(ControlState.HUMAN, arbiter.currentState)
            assertEquals(1, arbiter.allRevisions().size)
        } finally {
            coordinator.finishRunCleanup(run)
        }
    }

    @Test
    fun moveIsExclusiveAndCanBeStoppedDuringRevocation() = runBlocking {
        val coordinator = PhoneAutomationCoordinator
        val run = coordinator.newRunId()
        val arbiter = ControlArbiter(ControlState.AI)
        val entered = CompletableDeferred<Unit>()
        val proceed = CompletableDeferred<Unit>()
        val outcome = CompletableDeferred<MoveTaskResult>()
        val duplicate = CompletableDeferred<MoveTaskResult>()
        var moves = 0
        coordinator.registerRun(run, OwnerIdentity("test", AutomationSource.CHAT, "test", null, "move"),
            "test", null, null, true, 10, arbiter,
            onRevokeSession = { epoch, _ ->
                entered.complete(Unit)
                proceed.await()
                DrainResult(epoch, false, false)
            },
            onMoveTaskToMain = { moves++; MoveTaskResult(true, message = "moved") },
        )
        try {
            coordinator.requestMoveTaskToMain(run) { outcome.complete(it) }
            withTimeout(5_000) { entered.await() }
            assertEquals(ControlState.REVOKING, arbiter.currentState)
            assertFalse(coordinator.resumeOrHandBack(run))
            assertFalse(coordinator.submitSupplement(run, "继续"))
            coordinator.requestMoveTaskToMain(run) { duplicate.complete(it) }
            assertFalse(withTimeout(5_000) { duplicate.await() }.success)
            assertTrue(coordinator.stop(run))
            proceed.complete(Unit)
            assertEquals("MOVE_CANCELLED", withTimeout(5_000) { outcome.await() }.reasonCode)
            assertEquals(0, moves)
            assertEquals(ControlState.NONE, arbiter.currentState)
        } finally {
            proceed.complete(Unit)
            coordinator.finishRunCleanup(run)
        }
    }

    @Test
    fun moveRequiresDrainAndReportsRealCleanupBeforeTermination() = runBlocking {
        val coordinator = PhoneAutomationCoordinator
        for (confirmed in listOf(false, true)) for (released in listOf(false, true)) {
            val run = coordinator.newRunId()
            val arbiter = ControlArbiter(ControlState.AI)
            val reply = CompletableDeferred<MoveTaskResult>()
            val order = mutableListOf<String>()
            coordinator.registerRun(run, OwnerIdentity("test", AutomationSource.CHAT, "test", null, "move"),
                "test", null, null, true, 10, arbiter,
                onRevokeSession = { epoch, _ ->
                    order += "revoke"
                    DrainResult(epoch + 1, false, false, confirmed)
                },
                onMoveTaskToMain = { order += "move"; MoveTaskResult(true, message = "moved") },
                onReleaseDisplay = {
                    order += "release " + arbiter.currentState
                    ReleaseResult(if (released) CleanupState.RELEASED else CleanupState.FAILED, "test")
                },
            )
            try {
                val stale = arbiter.currentEpoch
                coordinator.requestMoveTaskToMain(run) { reply.complete(it) }
                val result = withTimeout(5_000) { reply.await() }
                assertEquals(confirmed && released, result.success)
                assertFalse(coordinator.togglePause(run, stale))
                if (confirmed) {
                    assertEquals(listOf("revoke", "move", "release REVOKING"), order)
                    assertEquals(OutcomeState.CANCELLED, coordinator.findSession(run)?.outcomeState)
                    assertEquals(if (released) CleanupState.RELEASED else CleanupState.FAILED,
                        coordinator.findSession(run)?.cleanupState)
                    if (!released) assertEquals("RELEASE_UNCONFIRMED", result.reasonCode)
                } else {
                    assertEquals(listOf("revoke"), order)
                    assertEquals(ControlState.PAUSED, arbiter.currentState)
                    assertTrue(coordinator.togglePause(run, arbiter.currentEpoch))
                    assertEquals(ControlState.AI, arbiter.currentState)
                }
            } finally {
                coordinator.finishRunCleanup(run)
            }
        }
    }

    @Test
    fun primaryAliasAndCrossDisplayTransferExcludeEachOther() {
        val primary = ScreenLeaseManager.LeaseHolder("phone", "owner", null, 1L)
        val moving = ScreenLeaseManager.LeaseHolder("move", "owner", null, 2L)
        val hosted = ScreenTarget.Hosted("hosted", 1, 39)
        try {
            assertNull(ScreenLeaseManager.acquireAlias("primary", primary))
            assertNotNull(ScreenLeaseManager.acquirePairOrdered(hosted, ScreenTarget.Primary, moving))
            ScreenLeaseManager.releaseAll(primary.runId)
            assertNull(ScreenLeaseManager.acquirePairOrdered(hosted, ScreenTarget.Primary, moving))
            assertNotNull(ScreenLeaseManager.acquireAlias("primary", primary))
            ScreenLeaseManager.releaseTransferTarget(moving.runId)
            assertNull(ScreenLeaseManager.acquireAlias("primary", primary))
            assertEquals(moving, ScreenLeaseManager.findPhysicalHolder(hosted))
        } finally {
            ScreenLeaseManager.releaseAll(primary.runId)
            ScreenLeaseManager.releaseAll(moving.runId)
        }
    }

    @Test
    fun `control arbiter increments epoch monotonically and keeps HUMAN control after supplement`() {
        val arbiter = ControlArbiter(ControlState.AI)
        val e1 = arbiter.currentEpoch
        assertTrue(arbiter.isEpochCurrent(e1))

        val e2 = arbiter.pause()
        assertTrue(e2 > e1)
        assertFalse(arbiter.isEpochCurrent(e1))
        assertEquals(ControlState.PAUSED, arbiter.currentState)

        val e3 = arbiter.takeOver()
        assertTrue(e3 > e2)
        assertEquals(ControlState.HUMAN, arbiter.currentState)

        // 从人工接管打开补充并提交：保存文本但绝不抢回控制权
        arbiter.openSupplement()
        val (e4, stateAfterSupplement) = arbiter.submitSupplement("只看价格不要下单", resumeIfPaused = true)
        assertTrue(e4 > e3)
        assertEquals(ControlState.HUMAN, stateAfterSupplement)
        assertEquals(ControlState.HUMAN, arbiter.currentState)
        assertEquals(listOf("只看价格不要下单"), arbiter.allRevisions().map { it.text })

        val e5 = arbiter.resumeToAi()
        assertTrue(e5 > e4)
        assertTrue(arbiter.isEpochCurrent(e5))
        assertEquals(ControlState.AI, arbiter.currentState)
    }

    @Test
    fun `control arbiter cancelSupplement restores AI state from AI and HUMAN state from HUMAN`() {
        val arbiter = ControlArbiter(ControlState.AI)
        val before = arbiter.currentEpoch
        val opened = arbiter.openSupplement()
        assertTrue(opened > before)
        assertEquals(ControlState.PAUSED, arbiter.currentState)

        val (_, restoredAi) = arbiter.cancelSupplement()
        assertEquals(ControlState.AI, restoredAi)

        arbiter.takeOver()
        arbiter.openSupplement()
        val (_, restoredHuman) = arbiter.cancelSupplement()
        assertEquals(ControlState.HUMAN, restoredHuman)
    }

    @Test
    fun `coordinator commitOutcomeOnce is write-once and cleanup failure never overwrites VERIFIED`() {
        val runId = "test-run-write-once-${System.nanoTime()}"
        val arbiter = ControlArbiter(ControlState.AI)
        val owner = OwnerIdentity(
            ownerKey = "chat:chat-alpha",
            source = AutomationSource.CHAT,
            callerChatId = "chat-alpha",
            callerTurnId = null,
            legacyAgentId = "virtual_test",
        )

        PhoneAutomationCoordinator.registerRun(
            runId = runId,
            owner = owner,
            intentSummary = "查看订单状态",
            targetAppPackage = "com.example.shop",
            targetAppLabel = "示例商城",
            isHostedDisplay = true,
            maxSteps = 10,
            arbiter = arbiter,
        )

        assertEquals(1, PhoneAutomationCoordinator.activeSessionsForChat("chat-alpha").size)
        assertEquals(0, PhoneAutomationCoordinator.activeSessionsForChat("chat-beta").size)
        assertTrue(PhoneAutomationCoordinator.otherActiveSessions("chat-beta").any { it.runId == runId })

        val firstCommitted = PhoneAutomationCoordinator.commitOutcomeOnce(
            runId = runId,
            outcome = OutcomeState.VERIFIED,
            statusText = "已核验完成",
            lastVerifiedFact = "页面显示已签收",
        )
        assertTrue(firstCommitted)

        // 晚到的停止/失败提交必须被 Write-Once 拒绝
        val secondCommitted = PhoneAutomationCoordinator.commitOutcomeOnce(
            runId = runId,
            outcome = OutcomeState.CANCELLED,
            statusText = StopReason.USER_STOPPED.userMessage,
            reasonCode = StopReason.USER_STOPPED.wireValue,
        )
        assertFalse(secondCommitted)
        assertFalse(PhoneAutomationCoordinator.stop(runId))
        assertFalse(PhoneAutomationCoordinator.resumeOrHandBack(runId))
        PhoneAutomationCoordinator.updateSnapshot(runId) {
            it.copy(taskState = TaskState.ACTING, controlState = ControlState.AI, currentStatusText = "迟到的步骤")
        }

        // 清理失败只记录在 cleanupState，绝不覆写已核验成功的业务终态
        PhoneAutomationCoordinator.updateCleanupState(runId, CleanupState.FAILED)

        val snap = PhoneAutomationCoordinator.findSession(runId)
        assertNotNull(snap)
        assertEquals(TaskState.ENDED, snap!!.taskState)
        assertEquals("已核验完成", snap.currentStatusText)
        assertEquals(ControlState.NONE, snap.controlState)
        assertEquals(OutcomeState.VERIFIED, snap.outcomeState)
        assertEquals(CleanupState.FAILED, snap.cleanupState)
        assertEquals("页面显示已签收", snap.lastVerifiedFact)

        PhoneAutomationCoordinator.finishRunCleanup(runId)
    }

    @Test
    fun handoverBetweenVerificationAndCommitInvalidatesOldEpochEvenAfterResume() {
        val run = "verify-stop-${System.nanoTime()}"
        val arbiter = ControlArbiter(ControlState.AI)
        PhoneAutomationCoordinator.registerRun(runId = run,
            owner = OwnerIdentity("chat:verify", AutomationSource.CHAT, "verify", null, "default"),
            intentSummary = "检验控制权", targetAppPackage = null, targetAppLabel = null,
            isHostedDisplay = false, maxSteps = 10, arbiter = arbiter)
        try {
            val epoch = arbiter.currentEpoch
            arbiter.takeOver()
            arbiter.resumeToAi()
            assertFalse(PhoneAutomationCoordinator.commitOutcomeOnce(
                run, OutcomeState.VERIFIED, "旧核验", expectedAiEpoch = epoch,
            ))
            assertEquals(OutcomeState.PENDING, PhoneAutomationCoordinator.findSession(run)?.outcomeState)
            assertTrue(PhoneAutomationCoordinator.stop(run))
            assertFalse(PhoneAutomationCoordinator.commitOutcomeOnce(run, OutcomeState.VERIFIED, "迟到"))
            assertEquals(OutcomeState.CANCELLED, PhoneAutomationCoordinator.findSession(run)?.outcomeState)
        } finally {
            PhoneAutomationCoordinator.finishRunCleanup(run)
        }
    }

    @Test
    fun `screen lease manager enforces exclusivity and ordered pair acquisition`() {
        val runA = "lease-a-${System.nanoTime()}"
        val runB = "lease-b-${System.nanoTime()}"
        val holderA = ScreenLeaseManager.LeaseHolder(runA, "chat:a", null, 1L)
        val holderB = ScreenLeaseManager.LeaseHolder(runB, "chat:b", null, 2L)
        val alias = "alias-${System.nanoTime()}"
        val hosted = ScreenTarget.Hosted(sessionHandle = "h1", serverEpoch = 99L, displayId = 7)

        try {
            assertNull(ScreenLeaseManager.acquireAlias(alias, holderA))
            assertNotNull(ScreenLeaseManager.acquireAlias(alias, holderB))
            assertNull(ScreenLeaseManager.acquireAlias(alias, holderA)) // 同持有者可重入

            assertNull(ScreenLeaseManager.bindPhysicalTarget(ScreenTarget.Primary, holderA))
            // holderB 尝试同时锁 (hosted, Primary) 时因 Primary 被占用而完整回滚，不残留 hosted 锁
            assertNotNull(ScreenLeaseManager.acquirePairOrdered(hosted, ScreenTarget.Primary, holderB))
            assertNull(ScreenLeaseManager.bindPhysicalTarget(hosted, holderA))

            ScreenLeaseManager.releaseAll(runA)
            assertNull(ScreenLeaseManager.acquirePairOrdered(hosted, ScreenTarget.Primary, holderB))
        } finally {
            ScreenLeaseManager.releaseAll(runA)
            ScreenLeaseManager.releaseAll(runB)
        }
    }
}
