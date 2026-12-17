package com.kiyori.runtime.tools.agent

import com.kiyori.runtime.extensions.plugins.screencontrol.ScreenControlTools
import com.kiyori.runtime.tools.agent.session.ActionFeedbackGeometry
import com.kiyori.runtime.tools.agent.session.AutomationSource
import com.kiyori.runtime.tools.agent.session.AutomationStepSummary
import com.kiyori.runtime.tools.agent.session.BoundWindow
import com.kiyori.runtime.tools.agent.session.ControlArbiter
import com.kiyori.runtime.tools.agent.session.FrameCoordinateSpace
import com.kiyori.runtime.tools.agent.session.HostedShowerSession
import com.kiyori.runtime.tools.agent.session.ManagedVirtualDisplay
import com.kiyori.runtime.tools.agent.session.ObservationBundle
import com.kiyori.runtime.tools.agent.session.OwnerIdentity
import com.kiyori.runtime.tools.agent.session.PhoneActionPolicy
import com.kiyori.runtime.tools.agent.session.PhoneAutomationCoordinator
import com.kiyori.runtime.tools.agent.session.ReceiptStatus
import com.kiyori.runtime.tools.agent.session.SafeAutomationEvent
import com.kiyori.runtime.tools.agent.session.ScreenTarget
import com.kiyori.runtime.tools.agent.session.TypedUiAction
import com.kiyori.runtime.tools.agent.session.VirtualDisplayRegistry
import com.kiyori.runtime.tools.agent.session.VisualFrameDigest
import com.kiyori.ui.common.displays.isFeedbackEligibleForRender
import kotlinx.coroutines.runBlocking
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
        serverPageKey: String = "",
        frameContentDigest: String = "",
        imageLinkOverride: String? = null,
    ): ObservationBundle {
        val target = ScreenTarget.Hosted("sv2h_test", 1L, 53)
        return ObservationBundle(
            snapshotId = snapshotId,
            target = target,
            boundWindow = BoundWindow(target, 53, windowId, null, null, pkg, null, 1L, 1L, 100L),
            coordinateSpace = FrameCoordinateSpace(displayWidth, displayHeight),
            imageLink = imageLinkOverride ?: "<link type=\"image\" id=\"$snapshotId\"></link>",
            accessibilityObservation = null,
            nodeSummary = summary,
            capturedAtUptimeMs = 1_000L,
            pageKey = serverPageKey,
            frameContentDigest = frameContentDigest,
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

    @Test
    fun `case I - decouples server dispatchPageKey from client progressPageKey and aligns feedback domain`() {
        val tracker = PhoneAgentProgressTracker()
        val serverKeyPage1 = "demo#7#0011223344556677"
        val serverKeyPage2 = "demo#7#8899aabbccddeeff"
        val summaryPage1 = """
            sv2_53_1/0 role=android.widget.TextView id= bounds=[40,100][680,180] enabled=true click=true longClick=false edit=false scroll=false checkable=false checked=false selected=false focused=false text=Settings description=
            sv2_53_1/1 role=android.widget.TextView id= bounds=[40,200][680,280] enabled=true click=true longClick=false edit=false scroll=false checkable=false checked=false selected=false focused=false text=Save description=
            sv2_53_1/2 role=android.widget.TextView id= bounds=[40,300][680,380] enabled=true click=false longClick=false edit=false scroll=false checkable=false checked=false selected=false focused=false text=1 description=
        """.trimIndent()

        val state1 = tracker.recordObservation(
            makeBundle("sv2_53_1", "demo", 7, summaryPage1, serverPageKey = serverKeyPage1),
            stepNumber = 1,
        )
        // 服务端派发键原样透传，绝不被客户端进度键覆盖
        assertEquals(serverKeyPage1, state1.dispatchPageKey)
        assertTrue(state1.pageIdentityKey.isNotBlank())
        assertTrue(state1.pageIdentityKey != state1.dispatchPageKey)
        assertEquals(serverKeyPage1, state1.feedbackPageKey)

        // HostedShowerSession 解析派发键时：有显式服务端键用显式值；同快照可复用；跨快照无服务端键必须返回空串，绝不复用旧页键
        assertEquals(
            serverKeyPage1,
            HostedShowerSession.resolveDispatchPageKey(serverKeyPage1, "sv2_53_1", "sv2_53_1", serverKeyPage1),
        )
        assertEquals(
            serverKeyPage1,
            HostedShowerSession.resolveDispatchPageKey(null, "sv2_53_1", "sv2_53_1", serverKeyPage1),
        )
        assertEquals(
            "",
            HostedShowerSession.resolveDispatchPageKey(null, "vis_53_2", "sv2_53_1", serverKeyPage1),
        )
        assertEquals(
            "",
            HostedShowerSession.resolveDispatchPageKey("", "vis_53_2", "vis_53_2", ""),
        )

        // 反馈与 Coordinator 页面键同处服务端派发域：同页保留、换页立刻清空
        val runId = "run_dispatch_domain_${System.nanoTime()}"
        val arbiter = ControlArbiter()
        val owner = OwnerIdentity("owner-2", AutomationSource.CHAT, "chat-2", "turn-2", "virtual_default")
        PhoneAutomationCoordinator.registerRun(runId, owner, "测试同域反馈", "demo", "Demo", true, 10, arbiter)
        PhoneAutomationCoordinator.updateCurrentPageKey(runId, state1.feedbackPageKey)
        val fb = ActionFeedbackGeometry(
            id = 2L,
            isSwipe = false,
            isLongPress = false,
            x1 = 120,
            y1 = 140,
            displayWidth = 720,
            displayHeight = 1120,
            runId = runId,
            requestId = "req-2",
            controlEpoch = arbiter.currentEpoch,
            sourcePageKey = serverKeyPage1,
            createdAtUptimeMs = 5_000L,
        )
        PhoneAutomationCoordinator.publishFeedback(runId, fb)
        val activeSnap = PhoneAutomationCoordinator.findSession(runId)
        assertNotNull(activeSnap?.activeFeedback)
        assertTrue(
            isFeedbackEligibleForRender(
                feedback = activeSnap!!.activeFeedback!!,
                currentPageKey = activeSnap.currentPageKey,
                currentControlEpoch = activeSnap.controlEpoch,
                previewAttachedAtMs = 4_000L,
                nowUptimeMs = 5_200L,
            ),
        )

        PhoneAutomationCoordinator.updateCurrentPageKey(runId, serverKeyPage2)
        assertNull(PhoneAutomationCoordinator.findSession(runId)?.activeFeedback)
        PhoneAutomationCoordinator.finishRunCleanup(runId)
    }

    @Test
    fun `case J - structured failureStage and eventsSent are preserved in SafeAutomationEvent and step summary`() {
        val event = SafeAutomationEvent(
            runId = "run123456789",
            stage = "dispatch",
            screenKind = "small_window",
            backend = "shower_v2",
            step = 3,
            actionType = "Tap",
            reasonCode = "TARGET_DRIFTED_BEFORE_SEND",
            elapsedMs = 42L,
            outcome = "REJECTED_BEFORE_SEND",
            failureStage = "PRE_VERIFY_TARGET",
            eventsSent = 0,
        )
        val logLine = event.toLogLine()
        assertTrue(logLine.contains("reason=TARGET_DRIFTED_BEFORE_SEND"))
        assertTrue(logLine.contains("failureStage=PRE_VERIFY_TARGET"))
        assertTrue(logLine.contains("eventsSent=0"))

        val step = AutomationStepSummary(
            stepNumber = 3,
            title = "目标已变化，重新定位",
            action = "Tap",
            status = ReceiptStatus.REJECTED_BEFORE_SEND,
            refreshRequired = true,
            message = "执行前检测到目标控件已漂移或被遮挡",
            elapsedMs = 42L,
            reasonCode = "TARGET_DRIFTED_BEFORE_SEND",
            failureStage = "PRE_VERIFY_TARGET",
            eventsSent = 0,
        )
        assertEquals("TARGET_DRIFTED_BEFORE_SEND", step.reasonCode)
        assertEquals("PRE_VERIFY_TARGET", step.failureStage)
        assertEquals(0, step.eventsSent)
    }

    @Test
    fun `case K - Honor Calculator 30-node keypad detects Chinese operator formula and result deltas without false LOOP_DETECTED`() {
        val tracker = PhoneAgentProgressTracker()
        val guard = PhoneAgentLoopGuard()
        val serverKey = "com.hihonor.calculator#3145#05039d66ca49afea"

        // 模拟真实荣耀计算器：前 26 个为键盘按钮节点（超过旧版 24 节点上限），formula 与 result 位于后部，且含中文“减”字
        fun buildCalcSummary(snap: String, formula: String, result: String): String {
            val sb = StringBuilder()
            val keys = listOf(
                "C", "÷", "×", "删除",
                "7", "8", "9", "-",
                "4", "5", "6", "+",
                "1", "2", "3", "%",
                "0", ".", "=", "(", ")", "M+", "M-", "MR", "MC", "切换",
            )
            keys.forEachIndexed { idx, label ->
                sb.appendLine(
                    "$snap/$idx role=android.widget.Button id=com.hihonor.calculator:id/btn_$idx " +
                        "bounds=[0,500][100,600] enabled=true click=true longClick=false edit=false scroll=false " +
                        "checkable=false checked=false selected=false focused=false text=$label description=",
                )
            }
            sb.appendLine(
                "$snap/26 role=android.widget.EditText id=com.hihonor.calculator:id/formula " +
                    "bounds=[20,120][700,260] enabled=true click=false longClick=false edit=false scroll=false " +
                    "checkable=false checked=false selected=false focused=false text=$formula description=",
            )
            sb.appendLine(
                "$snap/27 role=android.widget.TextView id=com.hihonor.calculator:id/result " +
                    "bounds=[20,270][700,340] enabled=true click=false longClick=false edit=false scroll=false " +
                    "checkable=false checked=false selected=false focused=false text=$result description=",
            )
            return sb.toString().trimIndent()
        }

        val steps = listOf(
            Triple("", "", "初始"),
            Triple("8", "", "8"),
            Triple("86", "", "6"),
            Triple("860", "", "0"),
            Triple("860减", "", "-"),
            Triple("860减 2", "", "2"),
            Triple("860减 25", "", "5"),
            Triple("860减 25%", "645", "%"),
            Triple("860减 25%加", "645", "+"),
            Triple("860减 25%加18", "663", "8"),
            Triple("663", "", "="),
        )

        var prevState = tracker.recordObservation(
            makeBundle("sv2_0", "com.hihonor.calculator", 3145, buildCalcSummary("sv2_0", "", ""), serverPageKey = serverKey),
            stepNumber = 1,
        )
        for (i in 1 until steps.size) {
            val (formula, result, keyLabel) = steps[i]
            val curState = tracker.recordObservation(
                makeBundle("sv2_$i", "com.hihonor.calculator", 3145, buildCalcSummary("sv2_$i", formula, result), serverPageKey = serverKey),
                stepNumber = i + 1,
            )
            // 同页服务端派发键保持不变，但全量语义指纹必须精确捕捉每一步公式/结果变化
            assertEquals(serverKey, curState.dispatchPageKey)
            val settlement = tracker.settleTransition(prevState, curState, "ClickNode")
            assertEquals("Step $i ($keyLabel -> $formula) must be EFFECT_OBSERVED", ReceiptStatus.EFFECT_OBSERVED, settlement.settledStatus)
            assertTrue(settlement.progressMade)
            assertTrue(settlement.summary.contains("formula") || settlement.summary.contains("result"))

            val verdict = guard.recordTransitionAndEvaluate(
                packageName = "com.hihonor.calculator",
                action = ParsedAgentAction("do", "ClickNode", mapOf("node" to "sv2_$i/5")),
                targetHint = keyLabel,
                sourcePageKey = prevState.pageIdentityKey,
                destPageKey = curState.pageIdentityKey,
                progressChanged = settlement.progressMade,
                hasTransitionEvidence = true,
                stepNumber = i,
                sourceStateDigest = prevState.mutableStateDigest,
                destStateDigest = curState.mutableStateDigest,
                deltaSummary = settlement.summary,
            )
            assertEquals(PhoneAgentLoopGuard.Verdict.Allow, verdict)
            prevState = curState
        }

        // 反例：同页反复 8 -> C -> 8 -> C 清屏重试震荡必须被拦截并输出可观测轨迹
        val clearGuard = PhoneAgentLoopGuard()
        val click8 = ParsedAgentAction("do", "ClickNode", mapOf("node" to "sv2/5"))
        val clickC = ParsedAgentAction("do", "ClickNode", mapOf("node" to "sv2/0"))
        assertEquals(PhoneAgentLoopGuard.Verdict.Allow, clearGuard.recordTransitionAndEvaluate("com.calc", click8, "8", "p1", "p1", true, true, 1, "s0", "s8", "formula: ->8"))
        assertEquals(PhoneAgentLoopGuard.Verdict.Allow, clearGuard.recordTransitionAndEvaluate("com.calc", clickC, "C", "p1", "p1", true, true, 2, "s8", "s0", "formula: 8->"))
        assertTrue(clearGuard.recordTransitionAndEvaluate("com.calc", click8, "8", "p1", "p1", true, true, 3, "s0", "s8", "formula: ->8") is PhoneAgentLoopGuard.Verdict.Warn)
        val stop = clearGuard.recordTransitionAndEvaluate("com.calc", clickC, "C", "p1", "p1", true, true, 4, "s8", "s0", "formula: 8->")
        assertTrue(stop is PhoneAgentLoopGuard.Verdict.Stop)
        assertTrue((stop as PhoneAgentLoopGuard.Verdict.Stop).reason.contains("最近轨迹"))
    }

    @Test
    fun `case L - visual progress digest uses perceptual pixels instead of random image UUID`() {
        val tracker = PhoneAgentProgressTracker()
        val digestA = VisualFrameDigest.hashBuckets(720, 1120, IntArray(256) { 5 })
        val digestB = VisualFrameDigest.hashBuckets(720, 1120, IntArray(256) { if (it < 64) 12 else 5 })

        val s1 = tracker.recordObservation(
            makeBundle("vis_1", "com.game", 9, "", frameContentDigest = digestA, imageLinkOverride = "<link type=\"image\" id=\"uuid-111\"></link>"),
            stepNumber = 1,
        )
        // 相同像素换新图片 UUID -> 必须判为无变化（NO_EFFECT）
        val s2SamePixelsNewUuid = tracker.recordObservation(
            makeBundle("vis_2", "com.game", 9, "", frameContentDigest = digestA, imageLinkOverride = "<link type=\"image\" id=\"uuid-222\"></link>"),
            stepNumber = 2,
        )
        val noProgress = tracker.settleTransition(s1, s2SamePixelsNewUuid, "Tap")
        assertFalse(noProgress.progressMade)
        assertEquals(ReceiptStatus.NO_EFFECT, noProgress.settledStatus)

        // 像素真实变化且沿用相同图片 ID -> 必须判为有进展（EFFECT_OBSERVED）
        val s3ChangedPixels = tracker.recordObservation(
            makeBundle("vis_3", "com.game", 9, "", frameContentDigest = digestB, imageLinkOverride = "<link type=\"image\" id=\"uuid-222\"></link>"),
            stepNumber = 3,
        )
        val hasProgress = tracker.settleTransition(s2SamePixelsNewUuid, s3ChangedPixels, "Tap")
        assertTrue(hasProgress.progressMade)
        assertEquals(ReceiptStatus.EFFECT_OBSERVED, hasProgress.settledStatus)
    }

    @Test
    fun `case M - observe and act share unified strict target resolution`() {
        assertEquals(
            ScreenControlTools.DirectTargetResolution.SmallWindow("virtual_1"),
            ScreenControlTools.resolveDirectTarget(null, "virtual_1"),
        )
        assertEquals(
            ScreenControlTools.DirectTargetResolution.MainScreen,
            ScreenControlTools.resolveDirectTarget(null, null),
        )
        assertEquals(
            ScreenControlTools.DirectTargetResolution.MainScreen,
            ScreenControlTools.resolveDirectTarget("main_screen", "default"),
        )
        assertTrue(ScreenControlTools.resolveDirectTarget("bogus_target", null) is ScreenControlTools.DirectTargetResolution.Error)
        assertTrue(ScreenControlTools.resolveDirectTarget("main_screen", "virtual_1") is ScreenControlTools.DirectTargetResolution.Error)
        assertTrue(ScreenControlTools.resolveDirectTarget("small_window", "default") is ScreenControlTools.DirectTargetResolution.Error)
        assertTrue(ScreenControlTools.resolveDirectTarget(null, "   ") is ScreenControlTools.DirectTargetResolution.Error)
    }

    @Test
    fun `case N - arbiter epoch sync, ordered revisions, dynamic read-only policy, and geometry feedback drop`() {
        val arbiter = ControlArbiter()
        assertEquals(1L, arbiter.currentEpoch)
        assertEquals(7L, arbiter.syncEpochAtLeast(7L))
        assertEquals(7L, arbiter.syncEpochAtLeast(3L)) // 绝不回退

        // 连续提交两条相同文字补充必须按递增版本号保留，且切换到只读策略立即生效
        arbiter.submitSupplement("先不要修改，只查看当前状态", resumeIfPaused = false)
        arbiter.submitSupplement("先不要修改，只查看当前状态", resumeIfPaused = false)
        val revs = arbiter.allRevisions()
        assertEquals(2, revs.size)
        assertEquals(1L, revs[0].version)
        assertEquals(2L, revs[1].version)
        assertTrue(PhoneActionPolicy.resolveEffectiveReadOnly("打开设置修改选项", revs.map { it.text }))

        // 统一 previewEpoch 严格递增
        val e1 = ShowerController.nextPreviewEpoch("unit_test_agent")
        val e2 = ShowerController.nextPreviewEpoch("unit_test_agent")
        assertTrue(e2 > e1)

        // 转屏 geometryRevision 变化时反馈立即丢弃
        val fb = ActionFeedbackGeometry(
            id = 9L,
            isSwipe = false,
            isLongPress = false,
            x1 = 100,
            y1 = 200,
            displayWidth = 720,
            displayHeight = 1120,
            controlEpoch = 7L,
            sourcePageKey = "pkg#1#abc",
            geometryRevision = 2L,
            createdAtUptimeMs = 5_000L,
        )
        assertTrue(isFeedbackEligibleForRender(fb, "pkg#1#abc", 7L, 4_000L, 5_100L, currentGeometryRevision = 2L))
        assertFalse(isFeedbackEligibleForRender(fb, "pkg#1#abc", 7L, 4_000L, 5_100L, currentGeometryRevision = 3L))
    }

    @Test
    fun `case O - registry handle-scoped removal protects reopened display and blocks busy eviction`() = runBlocking {
        VirtualDisplayRegistry.clearForTests()
        try {
            val d1 = ManagedVirtualDisplay("virtual_1", 11, "handle_old", 1L, 720, 1120, true, activeRunId = "run_1")
            val d2 = ManagedVirtualDisplay("virtual_2", 12, "handle_2", 1L, 720, 1120, true, activeRunId = "run_2")
            val d3 = ManagedVirtualDisplay("virtual_3", 13, "handle_3", 1L, 720, 1120, true, activeRunId = "run_3")
            VirtualDisplayRegistry.registerOrUpdate(d1)
            VirtualDisplayRegistry.registerOrUpdate(d2)
            VirtualDisplayRegistry.registerOrUpdate(d3)

            // 3 个屏都在执行任务 -> 必须拒绝第 4 个屏且绝不驱逐任何忙屏
            var evicted = false
            val slotOk = VirtualDisplayRegistry.ensureSlotAvailable("virtual_4") { evicted = true }
            assertFalse(slotOk)
            assertFalse(evicted)

            // 同名重开后，旧句柄延迟 removeEntry 不得误删新句柄条目
            VirtualDisplayRegistry.registerOrUpdate(d1.copy(sessionHandle = "handle_new", activeRunId = null))
            VirtualDisplayRegistry.removeEntry("virtual_1", expectedSessionHandle = "handle_old")
            assertEquals("handle_new", VirtualDisplayRegistry.find("virtual_1")?.sessionHandle)

            VirtualDisplayRegistry.removeEntry("virtual_1", expectedSessionHandle = "handle_new")
            assertNull(VirtualDisplayRegistry.find("virtual_1"))
        } finally {
            VirtualDisplayRegistry.clearForTests()
        }
    }
}
