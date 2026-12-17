package com.kiyori.runtime.tools.agent

import com.kiyori.runtime.extensions.plugins.screencontrol.ScreenControlTools
import com.kiyori.runtime.tools.agent.session.ActionFeedbackGeometry
import com.kiyori.runtime.tools.agent.session.AutomationSource
import com.kiyori.runtime.tools.agent.session.BoundWindow
import com.kiyori.runtime.tools.agent.session.ControlArbiter
import com.kiyori.runtime.tools.agent.session.FrameCoordinateSpace
import com.kiyori.runtime.tools.agent.session.ManagedVirtualDisplay
import com.kiyori.runtime.tools.agent.session.ObservationBundle
import com.kiyori.runtime.tools.agent.session.OwnerIdentity
import com.kiyori.runtime.tools.agent.session.PhoneActionPolicy
import com.kiyori.runtime.tools.agent.session.PhoneAutomationCoordinator
import com.kiyori.runtime.tools.agent.session.ReceiptStatus
import com.kiyori.runtime.tools.agent.session.ScreenTarget
import com.kiyori.runtime.tools.agent.session.TypedUiAction
import com.kiyori.ui.common.displays.isFeedbackEligibleForRender
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ScreenControlHardeningRegressionTest {

    private fun makeBundle(
        snapshotId: String,
        pkg: String,
        windowId: Int,
        summary: String,
        displayWidth: Int = 720,
        displayHeight: Int = 1120,
    ): ObservationBundle {
        val target = ScreenTarget.Hosted("sv2h_test", 1L, 53)
        return ObservationBundle(
            snapshotId = snapshotId,
            target = target,
            boundWindow = BoundWindow(target, 53, windowId, null, null, pkg, null, 1L, 1L, 100L),
            coordinateSpace = FrameCoordinateSpace(displayWidth, displayHeight),
            imageLink = "<link type=\"image\" id=\"$snapshotId\"></link>",
            accessibilityObservation = null,
            nodeSummary = summary,
            capturedAtUptimeMs = 1_000L,
        )
    }

    @Test
    fun `case A - extracts sibling radio selection and blocks redundant re-entry from summary-less settings page`() {
        val tracker = PhoneAgentProgressTracker()
        tracker.reset("在小窗打开计算器，在设置里将百分数加减计算模式切换为按比例计算，回到计算器，按860-25%+18=，告诉我到手价")
        val guard = PhoneAgentLoopGuard()

        val modePageBefore = """
            sv2_53_1/0 role=android.widget.TextView id=title bounds=[110,48][560,112] enabled=true click=false longClick=false edit=false scroll=false checkable=false checked=false selected=false focused=false text=百分数加减计算模式 description=
            sv2_53_1/1 role=android.widget.TextView id=opt1 bounds=[48,200][460,256] enabled=true click=false longClick=false edit=false scroll=false checkable=false checked=false selected=false focused=false text=按数值计算 description=
            sv2_53_1/2 role=android.widget.RadioButton id=radio1 bounds=[600,204][668,268] enabled=true click=true longClick=false edit=false scroll=false checkable=true checked=true selected=false focused=false text= description=
            sv2_53_1/3 role=android.widget.TextView id=opt2 bounds=[48,540][460,596] enabled=true click=false longClick=false edit=false scroll=false checkable=false checked=false selected=false focused=false text=按比例计算 description=
            sv2_53_1/4 role=android.widget.RadioButton id=radio2 bounds=[600,544][668,608] enabled=true click=true longClick=false edit=false scroll=false checkable=true checked=false selected=false focused=false text= description=
            sv2_53_1/5 role=android.widget.TextView id=sample2 bounds=[480,640][620,710] enabled=true click=false longClick=false edit=false scroll=false checkable=false checked=false selected=false focused=false text=120 description=
        """.trimIndent()

        val modePageAfter = modePageBefore
            .replace("id=radio1 bounds=[600,204][668,268] enabled=true click=true longClick=false edit=false scroll=false checkable=true checked=true", "id=radio1 bounds=[600,204][668,268] enabled=true click=true longClick=false edit=false scroll=false checkable=true checked=false")
            .replace("id=radio2 bounds=[600,544][668,608] enabled=true click=true longClick=false edit=false scroll=false checkable=true checked=false", "id=radio2 bounds=[600,544][668,608] enabled=true click=true longClick=false edit=false scroll=false checkable=true checked=true")

        val settingsPage = """
            sv2_53_3/0 role=android.widget.ImageButton id=back bounds=[24,44][96,116] enabled=true click=true longClick=false edit=false scroll=false checkable=false checked=false selected=false focused=false text= description=返回
            sv2_53_3/1 role=android.widget.TextView id=title bounds=[110,48][300,112] enabled=true click=false longClick=false edit=false scroll=false checkable=false checked=false selected=false focused=false text=设置 description=
            sv2_53_3/2 role=android.widget.TextView id=mode_entry bounds=[48,180][560,248] enabled=true click=true longClick=false edit=false scroll=false checkable=false checked=false selected=false focused=false text=百分数加减计算模式 description=
            sv2_53_3/3 role=android.widget.TextView id=voice bounds=[48,300][560,368] enabled=true click=false longClick=false edit=false scroll=false checkable=false checked=false selected=false focused=false text=语音播报 description=
        """.trimIndent()

        val s1 = tracker.recordObservation(makeBundle("sv2_53_1", "com.hihonor.calculator", 11, modePageBefore), 2, "百分数加减计算模式")
        assertEquals(setOf("按数值计算"), s1.activeSelections.keys)

        val s2 = tracker.recordObservation(makeBundle("sv2_53_2", "com.hihonor.calculator", 11, modePageAfter), 3, "按比例计算")
        assertEquals(setOf("按比例计算"), s2.activeSelections.keys)
        val settlement = tracker.settleTransition(s1, s2, "ClickNode")
        assertEquals(ReceiptStatus.EFFECT_OBSERVED, settlement.settledStatus)
        assertTrue(settlement.progressMade)

        // 返回无摘要的设置页后，跨页已核验事实仍完整保留且发前直接拦截重进
        val s3 = tracker.recordObservation(makeBundle("sv2_53_3", "com.hihonor.calculator", 11, settingsPage), 4, "返回")
        val satisfied = tracker.findSatisfiedFactForEntryLabel(s3.pageIdentityKey, "百分数加减计算模式")
        assertNotNull(satisfied)
        assertTrue(satisfied!!.matchesTaskGoal)
        assertTrue(tracker.formatForCompletionVerifier().contains("按比例计算"))
        assertTrue(tracker.formatForCompletionVerifier().contains("sv2_53_2"))

        val reentryAction = ParsedAgentAction("do", "ClickNode", mapOf("node" to "sv2_53_3/2"))
        val preVerdict = guard.evaluateBeforeDispatch(
            packageName = "com.hihonor.calculator",
            action = reentryAction,
            targetHint = "百分数加减计算模式",
            currentPageKey = s3.pageIdentityKey,
            satisfiedSubgoalSummary = satisfied.summary,
        )
        assertTrue(preVerdict is PhoneAgentLoopGuard.PreDispatchVerdict.BlockAndReplan)

        // 人工接管后必须失效旧跨页事实
        tracker.invalidateAll()
        assertTrue(tracker.allFacts().isEmpty())
    }

    @Test
    fun `case B - catches ClickNode-back and Tap-back oscillation with changing node IDs without blocking progressive repeats`() {
        // 1. ClickNode(返回) <-> ClickNode(模式入口) 往返且每次节点 ID 变化
        val guard1 = PhoneAgentLoopGuard()
        val enter1 = ParsedAgentAction("do", "ClickNode", mapOf("node" to "sv2_1/9"))
        val backNode = ParsedAgentAction("do", "ClickNode", mapOf("node" to "sv2_2/1"))
        val enter2 = ParsedAgentAction("do", "ClickNode", mapOf("node" to "sv2_3/14"))
        val backNode2 = ParsedAgentAction("do", "ClickNode", mapOf("node" to "sv2_4/2"))

        assertEquals(
            PhoneAgentLoopGuard.Verdict.Allow,
            guard1.recordTransitionAndEvaluate("com.app", enter1, "百分数加减计算模式", "pageA", "pageB", progressChanged = false, hasTransitionEvidence = true),
        )
        assertEquals(
            PhoneAgentLoopGuard.Verdict.Allow,
            guard1.recordTransitionAndEvaluate("com.app", backNode, "返回", "pageB", "pageA", progressChanged = false, hasTransitionEvidence = true),
        )
        assertTrue(
            guard1.recordTransitionAndEvaluate("com.app", enter2, "百分数加减计算模式", "pageA", "pageB", progressChanged = false, hasTransitionEvidence = true)
                is PhoneAgentLoopGuard.Verdict.Warn,
        )
        assertTrue(
            guard1.recordTransitionAndEvaluate("com.app", backNode2, "返回", "pageB", "pageA", progressChanged = false, hasTransitionEvidence = true)
                is PhoneAgentLoopGuard.Verdict.Stop,
        )

        // 2. 反例：连打 1111 / 10000 且每次屏幕显示均推进（progressChanged=true）不得被误杀
        val guardDigits = PhoneAgentLoopGuard()
        val tapOne = ParsedAgentAction("do", "Tap", mapOf("element" to "[200,700]"))
        repeat(5) {
            assertEquals(
                PhoneAgentLoopGuard.Verdict.Allow,
                guardDigits.recordTransitionAndEvaluate("com.calc", tapOne, "1", "keypad", "keypad", progressChanged = true, hasTransitionEvidence = true),
            )
        }

        // 3. 反例：逐层返回不同页面（P4 -> P3 -> P2 -> P1 -> P0）不得被误杀
        val guardMultiBack = PhoneAgentLoopGuard()
        val back = ParsedAgentAction("do", "Back", emptyMap())
        listOf("p4" to "p3", "p3" to "p2", "p2" to "p1", "p1" to "p0").forEach { (from, to) ->
            assertEquals(
                PhoneAgentLoopGuard.Verdict.Allow,
                guardMultiBack.recordTransitionAndEvaluate("com.app", back, null, from, to, progressChanged = true, hasTransitionEvidence = true),
            )
        }
    }

    @Test
    fun `case C - preview and display coordinate mapping are exact inverses and reject outside letterbox`() {
        val left = 20f
        val top = 40f
        val contentW = 360f
        val contentH = 560f
        val dispW = 720
        val dispH = 1120

        // 四角与中心双向可逆误差严格为 0
        val sampleDisplayPoints = listOf(
            0f to 0f,
            (dispW - 1).toFloat() to 0f,
            0f to (dispH - 1).toFloat(),
            (dispW - 1).toFloat() to (dispH - 1).toFloat(),
            360f to 560f,
        )
        for ((dx, dy) in sampleDisplayPoints) {
            val preview = PhoneActionPolicy.mapDisplayPointToPreview(dx, dy, left, top, contentW, contentH, dispW, dispH)
            assertNotNull(preview)
            val roundTrip = PhoneActionPolicy.mapPreviewPointToDisplay(
                preview!!.first, preview.second, left, top, contentW, contentH, dispW, dispH,
            )
            assertNotNull(roundTrip)
            assertEquals(dx, roundTrip!!.first, 0.01f)
            assertEquals(dy, roundTrip.second, 0.01f)
        }

        // 落在外部留白与黑边必须返回 null，绝不夹逼
        assertNull(PhoneActionPolicy.mapPreviewPointToDisplay(10f, 100f, left, top, contentW, contentH, dispW, dispH))
        assertNull(PhoneActionPolicy.mapPreviewPointToDisplay(100f, 10f, left, top, contentW, contentH, dispW, dispH))
        assertNull(PhoneActionPolicy.mapPreviewPointToDisplay(385f, 100f, left, top, contentW, contentH, dispW, dispH))

        // 模型归一化端点基线校验（1080x2400）
        val space = FrameCoordinateSpace(1080, 2400)
        assertEquals(540 to 1200, space.mapNormalizedToDisplay(500, 500))
        assertEquals(1079 to 2399, space.mapNormalizedToDisplay(1000, 1000))
        assertNull(space.mapNormalizedToDisplay(-1, 500))
        assertNull(space.mapNormalizedToDisplay(1001, 500))
    }

    @Test
    fun `case E and H - feedback drops immediately on page change, epoch change, preview switch, or staleness`() {
        val fb = ActionFeedbackGeometry(
            id = 1L,
            isSwipe = false,
            isLongPress = false,
            x1 = 300,
            y1 = 400,
            displayWidth = 720,
            displayHeight = 1120,
            runId = "run-1",
            requestId = "req-1",
            controlEpoch = 3L,
            sourcePageKey = "calc#11#settings",
            createdAtUptimeMs = 5_000L,
        )

        assertTrue(isFeedbackEligibleForRender(fb, "calc#11#settings", 3L, 4_000L, 5_200L))
        // 换页后旧页波纹绝不显示
        assertFalse(isFeedbackEligibleForRender(fb, "calc#11#mode", 3L, 4_000L, 5_200L))
        // 控制代次变化后迟到回执波纹绝不显示
        assertFalse(isFeedbackEligibleForRender(fb, "calc#11#settings", 4L, 4_000L, 5_200L))
        // 切换镜像模式/恢复小窗（previewAttachedAtMs 更新）绝不回放旧波纹
        assertFalse(isFeedbackEligibleForRender(fb, "calc#11#settings", 3L, 5_100L, 5_200L))
        // 超过时效窗口绝不重画
        assertFalse(isFeedbackEligibleForRender(fb, "calc#11#settings", 3L, 4_000L, 5_900L))

        // Coordinator 页面切换与暂停均立即清空 activeFeedback
        val runId = "run_feedback_${System.nanoTime()}"
        val arbiter = ControlArbiter()
        val owner = OwnerIdentity("owner-1", AutomationSource.CHAT, "chat-1", "turn-1", "virtual_default")
        PhoneAutomationCoordinator.registerRun(runId, owner, "测试反馈", "com.app", "App", true, 10, arbiter)
        PhoneAutomationCoordinator.updateCurrentPageKey(runId, "page_a")
        PhoneAutomationCoordinator.publishFeedback(runId, fb.copy(controlEpoch = arbiter.currentEpoch, sourcePageKey = "page_a"))
        assertNotNull(PhoneAutomationCoordinator.findSession(runId)?.activeFeedback)

        PhoneAutomationCoordinator.updateCurrentPageKey(runId, "page_b")
        assertNull(PhoneAutomationCoordinator.findSession(runId)?.activeFeedback)
        PhoneAutomationCoordinator.finishRunCleanup(runId)
    }

    @Test
    fun `case G - coordinate Tap inherits switch and sensitive protection and multi-window rejects ambiguous target`() {
        val summary = """
            sv2_53_9/1 role=android.widget.Switch id=voice_switch bounds=[560,300][680,380] enabled=true click=true longClick=false edit=false scroll=false checkable=true checked=false selected=false focused=false text=语音播报 description=
            sv2_53_9/2 role=android.widget.Button id=pay_btn bounds=[100,800][620,900] enabled=true click=true longClick=false edit=false scroll=false checkable=false checked=false selected=false focused=false text=立即支付 description=
        """.trimIndent()

        // 只读任务对开关坐标 Tap 必须与 ClickNode 一致拦截
        val switchHit = PhoneAgentProgressTracker.findHitNodeDescription(summary, 610, 340)
        assertNotNull(switchHit)
        val roViolation = PhoneActionPolicy.evaluateActionRisk(TypedUiAction.Tap(610, 340), isReadOnlyTask = true, targetNodeDescription = switchHit)
        assertEquals("READ_ONLY_SWITCH_BLOCKED", roViolation?.first)

        // 敏感支付按钮坐标 Tap 必须触发人工确认拦截
        val payHit = PhoneAgentProgressTracker.findHitNodeDescription(summary, 350, 850)
        assertNotNull(payHit)
        val payViolation = PhoneActionPolicy.evaluateActionRisk(TypedUiAction.Tap(350, 850), isReadOnlyTask = false, targetNodeDescription = payHit)
        assertEquals("SENSITIVE_CONFIRMATION_REQUIRED", payViolation?.first)

        // 多窗无焦点禁止猜测回退，必须返回 AMBIGUOUS_TARGET_WINDOW 并列出候选
        val w1 = ManagedVirtualDisplay("virtual_1", 51, "h1", 1L, 720, 1120, true, "com.calc", "计算器", isFocusedFloating = false, isDocked = true)
        val w2 = ManagedVirtualDisplay("virtual_2", 52, "h2", 1L, 720, 1120, true, "com.notes", "笔记", isFocusedFloating = false, isDocked = true)
        val amb = ScreenControlTools.resolveTargetWindowStrict(null, listOf(w1, w2))
        assertTrue(amb is ScreenControlTools.WindowResolution.Error)
        assertEquals("AMBIGUOUS_TARGET_WINDOW", (amb as ScreenControlTools.WindowResolution.Error).reasonCode)
        assertTrue(amb.message.contains("virtual_1") && amb.message.contains("virtual_2"))

        // 单一焦点窗时正常解析
        val focusedRes = ScreenControlTools.resolveTargetWindowStrict(null, listOf(w1.copy(isFocusedFloating = true, isDocked = false), w2))
        assertTrue(focusedRes is ScreenControlTools.WindowResolution.Resolved)
        assertEquals("virtual_1", (focusedRes as ScreenControlTools.WindowResolution.Resolved).display.agentId)
    }
}
