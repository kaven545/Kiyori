package com.kiyori.runtime.tools.agent

import com.kiyori.runtime.tools.agent.session.AutomationSource
import com.kiyori.runtime.tools.agent.session.CleanupState
import com.kiyori.runtime.tools.agent.session.ControlArbiter
import com.kiyori.runtime.tools.agent.session.ControlState
import com.kiyori.runtime.tools.agent.session.OutcomeState
import com.kiyori.runtime.tools.agent.session.OwnerIdentity
import com.kiyori.runtime.tools.agent.session.PhoneAutomationCoordinator
import com.kiyori.runtime.tools.agent.session.ScreenLeaseManager
import com.kiyori.runtime.tools.agent.session.ScreenTarget
import com.kiyori.runtime.tools.agent.session.StopReason
import com.kiyori.runtime.tools.agent.session.TaskState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneAutomationCoordinatorTest {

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
        assertEquals(listOf("只看价格不要下单"), arbiter.drainSupplements())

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

        // 清理失败只记录在 cleanupState，绝不覆写已核验成功的业务终态
        PhoneAutomationCoordinator.updateCleanupState(runId, CleanupState.FAILED)

        val snap = PhoneAutomationCoordinator.findSession(runId)
        assertNotNull(snap)
        assertEquals(TaskState.ENDED, snap!!.taskState)
        assertEquals(OutcomeState.VERIFIED, snap.outcomeState)
        assertEquals(CleanupState.FAILED, snap.cleanupState)
        assertEquals("页面显示已签收", snap.lastVerifiedFact)

        PhoneAutomationCoordinator.finishRunCleanup(runId)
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
