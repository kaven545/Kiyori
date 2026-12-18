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
import com.kiyori.runtime.tools.agent.session.ScreenLeaseManager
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
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ScreenControlHardeningRegressionTest {

    @Test
    fun receiptMustBindRequestHandleDisplayEpochAndExplicitZeroForUnsent() {
        val raw = org.json.JSONObject().put("protocolVersion", 1).put("requestId", "r")
            .put("sessionHandle", "h").put("boundDisplayId", 17).put("controlEpoch", 3)
            .put("status", "REJECTED_BEFORE_SEND")
        fun problem() = com.kiyori.runtime.tools.agent.session.HostedShowerSession.receiptProblem(raw, "r", "h", 17, 3L)
        assertEquals("RECEIPT_EVENT_COUNT_INVALID", problem())
        raw.put("eventsSent", 0)
        assertNull(problem())
        raw.put("controlEpoch", 1)
        assertEquals("RECEIPT_EPOCH_MISMATCH", problem())
        raw.put("status", "REVOKED")
        assertNull(problem())
        raw.put("sessionHandle", "other")
        assertEquals("RECEIPT_SESSION_MISMATCH", problem())
    }

    @Test
    fun explicitKeyListsHaveTheSameConstraintsAndBudgetAsAnExpression() {
        val list = "依次按 8、6、0、-、2、5、%、+、1、8、="
        for (goal in listOf(list, "８６０－２５％＋１８＝", "860−25%+18=，$list")) {
            assertEquals("860-25%+18=", KeypadSequence.requested(goal))
            assertEquals(31, parsePhoneAgentMaxSteps(null, goal))
        }
        assertNull(KeypadSequence.requested("860-2%+18=，$list"))
    }

    @Test
    fun visualBackAndReentrySurvivesCoordinateJitterAndAlternatingFrames() {
        val guard = PhoneAgentLoopGuard()
        val tracker = PhoneAgentProgressTracker()
        fun frame(i: Int) = tracker.recordObservation(
            makeBundle("v$i", "demo", 0, "", frameContentDigest = "pixels$i"), i,
        )
        var before = frame(0)
        val trace = listOf(null, 207, null, 173, null, 145, null, 168)
        for ((i, y) in trace.withIndex()) {
            val action = if (y == null) ParsedAgentAction("do", "Back", emptyMap())
            else ParsedAgentAction("do", "Tap", mapOf("element" to "[300,${(y * 1000 + 559) / 1119}]"))
            val after = frame(i + 1)
            val effect = tracker.settleTransition(before, after, action.actionName.orEmpty())
            val verdict = guard.recordTransitionAndEvaluate("demo", action, null, before.pageIdentityKey,
                after.pageIdentityKey, effect.progressMade, true)
            if (verdict is PhoneAgentLoopGuard.Verdict.Stop) return
            before = after
        }
        fail("visual loop exhausted the replay without stopping")
    }

    @Test
    fun waitWithObservedProgressAndStaticScrollWithNewIds() {
        val guard = PhoneAgentLoopGuard()
        repeat(4) {
            val verdict = guard.recordTransitionAndEvaluate("demo", ParsedAgentAction("do", "Wait", emptyMap()),
                progressChanged = it == 3)
            assertFalse(verdict is PhoneAgentLoopGuard.Verdict.Stop)
        }
        repeat(4) {
            val verdict = guard.recordTransitionAndEvaluate("demo",
                ParsedAgentAction("do", "ScrollNode", mapOf("node" to "ss_$it/7", "direction" to "down")),
                sourcePageKey = "page", destPageKey = "page", progressChanged = false)
            if (it == 3) assertTrue(verdict is PhoneAgentLoopGuard.Verdict.Stop)
        }
    }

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
        val target = ScreenTarget.Hosted("sh_test", 1L, 53)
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
            ss_53_1/0 role=android.widget.TextView id=title bounds=[110,48][560,112] enabled=true click=false longClick=false edit=false scroll=false checkable=false checked=false selected=false focused=false text=百分数加减计算模式 description=
            ss_53_1/1 role=android.widget.TextView id=opt1 bounds=[48,200][460,256] enabled=true click=false longClick=false edit=false scroll=false checkable=false checked=false selected=false focused=false text=按数值计算 description=
            ss_53_1/2 role=android.widget.RadioButton id=radio1 bounds=[600,204][668,268] enabled=true click=true longClick=false edit=false scroll=false checkable=true checked=true selected=false focused=false text= description=
            ss_53_1/3 role=android.widget.TextView id=opt2 bounds=[48,540][460,596] enabled=true click=false longClick=false edit=false scroll=false checkable=false checked=false selected=false focused=false text=按比例计算 description=
            ss_53_1/4 role=android.widget.RadioButton id=radio2 bounds=[600,544][668,608] enabled=true click=true longClick=false edit=false scroll=false checkable=true checked=false selected=false focused=false text= description=
            ss_53_1/5 role=android.widget.TextView id=sample2 bounds=[480,640][620,710] enabled=true click=false longClick=false edit=false scroll=false checkable=false checked=false selected=false focused=false text=120 description=
        """.trimIndent()

        val modePageAfter = modePageBefore
            .replace("id=radio1 bounds=[600,204][668,268] enabled=true click=true longClick=false edit=false scroll=false checkable=true checked=true", "id=radio1 bounds=[600,204][668,268] enabled=true click=true longClick=false edit=false scroll=false checkable=true checked=false")
            .replace("id=radio2 bounds=[600,544][668,608] enabled=true click=true longClick=false edit=false scroll=false checkable=true checked=false", "id=radio2 bounds=[600,544][668,608] enabled=true click=true longClick=false edit=false scroll=false checkable=true checked=true")

        val settingsPage = """
            ss_53_3/0 role=android.widget.ImageButton id=back bounds=[24,44][96,116] enabled=true click=true longClick=false edit=false scroll=false checkable=false checked=false selected=false focused=false text= description=返回
            ss_53_3/1 role=android.widget.TextView id=title bounds=[110,48][300,112] enabled=true click=false longClick=false edit=false scroll=false checkable=false checked=false selected=false focused=false text=设置 description=
            ss_53_3/2 role=android.widget.TextView id=mode_entry bounds=[48,180][560,248] enabled=true click=true longClick=false edit=false scroll=false checkable=false checked=false selected=false focused=false text=百分数加减计算模式 description=
            ss_53_3/3 role=android.widget.TextView id=voice bounds=[48,300][560,368] enabled=true click=false longClick=false edit=false scroll=false checkable=false checked=false selected=false focused=false text=语音播报 description=
        """.trimIndent()

        val s1 = tracker.recordObservation(makeBundle("ss_53_1", "com.hihonor.calculator", 11, modePageBefore), 2, "百分数加减计算模式")
        assertEquals(setOf("按数值计算"), s1.activeSelections.keys)

        val s2 = tracker.recordObservation(makeBundle("ss_53_2", "com.hihonor.calculator", 11, modePageAfter), 3, "按比例计算")
        assertEquals(setOf("按比例计算"), s2.activeSelections.keys)
        val settlement = tracker.settleTransition(s1, s2, "ClickNode")
        assertEquals(ReceiptStatus.EFFECT_OBSERVED, settlement.settledStatus)
        assertTrue(settlement.progressMade)

        // 返回无摘要的设置页后，跨页已核验事实仍完整保留且发前直接拦截重进
        val s3 = tracker.recordObservation(makeBundle("ss_53_3", "com.hihonor.calculator", 11, settingsPage), 4, "返回")
        val satisfied = tracker.findSatisfiedFactForEntryLabel(s3.pageIdentityKey, "百分数加减计算模式")
        assertNotNull(satisfied)
        assertTrue(satisfied!!.matchesTaskGoal)
        assertTrue(tracker.formatForCompletionVerifier().contains("按比例计算"))
        assertTrue(tracker.formatForCompletionVerifier().contains("ss_53_2"))

        val reentryAction = ParsedAgentAction("do", "ClickNode", mapOf("node" to "ss_53_3/2"))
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
        val enter1 = ParsedAgentAction("do", "ClickNode", mapOf("node" to "ss_1/9"))
        val backNode = ParsedAgentAction("do", "ClickNode", mapOf("node" to "ss_2/1"))
        val enter2 = ParsedAgentAction("do", "ClickNode", mapOf("node" to "ss_3/14"))
        val backNode2 = ParsedAgentAction("do", "ClickNode", mapOf("node" to "ss_4/2"))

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
            ss_53_9/1 role=android.widget.Switch id=voice_switch bounds=[560,300][680,380] enabled=true click=true longClick=false edit=false scroll=false checkable=true checked=false selected=false focused=false text=语音播报 description=
            ss_53_9/2 role=android.widget.Button id=pay_btn bounds=[100,800][620,900] enabled=true click=true longClick=false edit=false scroll=false checkable=false checked=false selected=false focused=false text=立即支付 description=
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
            ss_53_1/0 role=android.widget.TextView id= bounds=[40,100][680,180] enabled=true click=true longClick=false edit=false scroll=false checkable=false checked=false selected=false focused=false text=Settings description=
            ss_53_1/1 role=android.widget.TextView id= bounds=[40,200][680,280] enabled=true click=true longClick=false edit=false scroll=false checkable=false checked=false selected=false focused=false text=Save description=
            ss_53_1/2 role=android.widget.TextView id= bounds=[40,300][680,380] enabled=true click=false longClick=false edit=false scroll=false checkable=false checked=false selected=false focused=false text=1 description=
        """.trimIndent()

        val state1 = tracker.recordObservation(
            makeBundle("ss_53_1", "demo", 7, summaryPage1, serverPageKey = serverKeyPage1),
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
            HostedShowerSession.resolveDispatchPageKey(serverKeyPage1, "ss_53_1", "ss_53_1", serverKeyPage1),
        )
        assertEquals(
            serverKeyPage1,
            HostedShowerSession.resolveDispatchPageKey(null, "ss_53_1", "ss_53_1", serverKeyPage1),
        )
        assertEquals(
            "",
            HostedShowerSession.resolveDispatchPageKey(null, "vis_53_2", "ss_53_1", serverKeyPage1),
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
            backend = "shower",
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
            makeBundle("ss_0", "com.hihonor.calculator", 3145, buildCalcSummary("ss_0", "", ""), serverPageKey = serverKey),
            stepNumber = 1,
        )
        for (i in 1 until steps.size) {
            val (formula, result, keyLabel) = steps[i]
            val curState = tracker.recordObservation(
                makeBundle("ss_$i", "com.hihonor.calculator", 3145, buildCalcSummary("ss_$i", formula, result), serverPageKey = serverKey),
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
                action = ParsedAgentAction("do", "ClickNode", mapOf("node" to "ss_$i/5")),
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

        // 反例 1：发前拦截同页冗余清屏（C -> 8 后模型再拟点 清除 时，发前直接拦截并保留已输入的 8）
        val preBlockGuard = PhoneAgentLoopGuard()
        val click8 = ParsedAgentAction("do", "ClickNode", mapOf("node" to "ss/5"))
        val clickC = ParsedAgentAction("do", "ClickNode", mapOf("node" to "ss/0"))
        assertEquals(PhoneAgentLoopGuard.Verdict.Allow, preBlockGuard.recordTransitionAndEvaluate("com.calc", clickC, "清除", "p1", "p1", true, true, 7, "s663", "s0", "formula: \"663\"→\"\""))
        assertEquals(PhoneAgentLoopGuard.Verdict.Allow, preBlockGuard.recordTransitionAndEvaluate("com.calc", click8, "8", "p1", "p1", true, true, 8, "s0", "s8", "formula: \"\"→\"8\""))
        val preBlocked = preBlockGuard.evaluateBeforeDispatch("com.calc", clickC, "清除", "p1")
        assertTrue(preBlocked is PhoneAgentLoopGuard.PreDispatchVerdict.BlockAndReplan)
        assertTrue((preBlocked as PhoneAgentLoopGuard.PreDispatchVerdict.BlockAndReplan).guidance.contains("Do NOT press Clear/C/AC again"))

        // 反例 2：后置检测只对冗余清屏本身计数，不在清屏后空屏首键（8）上双倍计数误杀
        val clearGuard = PhoneAgentLoopGuard()
        assertEquals(PhoneAgentLoopGuard.Verdict.Allow, clearGuard.recordTransitionAndEvaluate("com.calc", clickC, "清除", "p1", "p1", true, true, 1, "s663", "s0", "formula: \"663\"→\"\""))
        assertEquals(PhoneAgentLoopGuard.Verdict.Allow, clearGuard.recordTransitionAndEvaluate("com.calc", click8, "8", "p1", "p1", true, true, 2, "s0", "s8", "formula: \"\"→\"8\""))
        assertTrue(clearGuard.recordTransitionAndEvaluate("com.calc", clickC, "清除", "p1", "p1", true, true, 3, "s8", "s0", "formula: \"8\"→\"\"") is PhoneAgentLoopGuard.Verdict.Warn)
        // 清屏后空屏重新输入 8 不得被提前误杀，留给模型继续输入 6、0
        assertEquals(PhoneAgentLoopGuard.Verdict.Allow, clearGuard.recordTransitionAndEvaluate("com.calc", click8, "8", "p1", "p1", true, true, 4, "s0", "s8", "formula: \"\"→\"8\""))
        // 再次冗余清屏才止损并附带精简最近轨迹
        val stop = clearGuard.recordTransitionAndEvaluate("com.calc", clickC, "清除", "p1", "p1", true, true, 5, "s8", "s0", "formula: \"8\"→\"\"")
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
            val slot = VirtualDisplayRegistry.reserveSlot("virtual_4") { evicted = true }
            assertNull(slot)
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

    @Test
    fun `case P - page title ignores top icon descriptions and small-window click selector matches resourceId or text`() {
        val calcMainSummary = """
            ss_71_12/7 role=android.widget.ImageView id=android:id/icon1 bounds=[33,0][104,105] enabled=true click=true longClick=false edit=false scroll=false checkable=false checked=false selected=false focused=false text= description=历史记录
            ss_71_12/11 role=android.widget.ImageView id=android:id/icon2 bounds=[616,7][687,97] enabled=true click=true longClick=false edit=false scroll=false checkable=false checked=false selected=false focused=false text= description=计算器切换功能
            ss_71_12/24 role=android.widget.EditText id=com.hihonor.calculator:id/formula bounds=[105,105][675,307] enabled=true click=true longClick=true edit=true scroll=false checkable=false checked=false selected=false focused=true text=8 description=
            ss_71_12/31 role=android.widget.ImageView id=com.hihonor.calculator:id/op_clr bounds=[97,417][217,536] enabled=true click=true longClick=false edit=false scroll=false checkable=false checked=false selected=false focused=false text= description=清除
        """.trimIndent()
        val calcNodes = PhoneAgentProgressTracker.parseNodes(calcMainSummary)
        // 绝不能把顶部图标按钮 icon1 的 description=历史记录 误当成计算器主界面标题
        assertEquals("", PhoneAgentProgressTracker.extractPageTitle(calcNodes, 1120))

        val settingsSubpageSummary = """
            ss_84_1/30 role=android.widget.ImageButton id= bounds=[33,0][104,105] enabled=true click=true longClick=false edit=false scroll=false checkable=false checked=false selected=false focused=false text= description=向上导航
            ss_84_1/33 role=android.widget.TextView id=android:id/action_bar_title bounds=[134,29][431,75] enabled=true click=false longClick=false edit=false scroll=false checkable=false checked=false selected=false focused=false text=百分数加减计算模式 description=
        """.trimIndent()
        val settingsNodes = PhoneAgentProgressTracker.parseNodes(settingsSubpageSummary)
        assertEquals("百分数加减计算模式", PhoneAgentProgressTracker.extractPageTitle(settingsNodes, 1120))

        // 小窗单步 click_element 按 resource_id / content_desc 解析节点
        val matchedClr = ScreenControlTools.resolveSmallWindowNodeBySelector(
            nodeSummary = calcMainSummary,
            resourceId = "com.hihonor.calculator:id/op_clr",
        )
        assertEquals("ss_71_12/31", matchedClr?.nodeId)

        val matchedBack = ScreenControlTools.resolveSmallWindowNodeBySelector(
            nodeSummary = settingsSubpageSummary,
            contentDesc = "向上导航",
        )
        assertEquals("ss_84_1/30", matchedBack?.nodeId)

        // 会话客户端单调控制代次查询不触发 revoke 且保持单调递增
        val client = com.ai.assistance.showerclient.ShowerSessionClient()
        assertEquals(1L, client.lastKnownControlEpoch)
        assertEquals(5L, client.syncControlEpochAtLeast(5L))
        assertEquals(5L, client.lastKnownControlEpoch)
        assertEquals(5L, client.syncControlEpochAtLeast(2L))

        // 死 Binder（isBinderAlive=true 但 pingBinder=false）必须被判定为不可用并立刻清缓存、触发死亡监听
        var deathNotified = 0
        com.ai.assistance.showerclient.ShowerBinderRegistry.addDeathListener { deathNotified++ }
        val staleProxy = object : com.ai.assistance.shower.IShowerService.Stub() {
            override fun ensureDisplay(w: Int, h: Int, dpi: Int, b: Int) = -1
            override fun destroyDisplay(d: Int) = Unit
            override fun launchApp(p: String?, d: Int) = Unit
            override fun tap(d: Int, x: Float, y: Float) = Unit
            override fun swipe(d: Int, x1: Float, y1: Float, x2: Float, y2: Float, dur: Long) = Unit
            override fun touchDown(d: Int, x: Float, y: Float) = Unit
            override fun touchMove(d: Int, x: Float, y: Float) = Unit
            override fun touchUp(d: Int, x: Float, y: Float) = Unit
            override fun injectTouchEvent(d: Int, a: Int, x: Float, y: Float, dt: Long, et: Long, p: Float, s: Float, m: Int, xp: Float, yp: Float, dev: Int, ef: Int) = Unit
            override fun injectKey(d: Int, k: Int) = Unit
            override fun injectKeyWithMeta(d: Int, k: Int, m: Int) = Unit
            override fun requestScreenshot(d: Int): ByteArray? = null
            override fun setVideoSink(d: Int, sink: android.os.IBinder?) = Unit
            override fun moveTaskToFront(t: Int) = false
            override fun moveTaskToDisplay(t: Int, d: Int) = false
            override fun requestSyncFrame(d: Int) = Unit
            override fun openSession(minV: Int, maxV: Int, tag: String?, nonce: String?, owner: android.os.IBinder?): android.os.Bundle? = null
            override fun isBinderAlive(): Boolean = true
            override fun pingBinder(): Boolean = false
        }
        com.ai.assistance.showerclient.ShowerBinderRegistry.setService(staleProxy)
        assertFalse(com.ai.assistance.showerclient.ShowerBinderRegistry.hasAliveService())
        assertNull(com.ai.assistance.showerclient.ShowerBinderRegistry.getService())
        assertTrue(deathNotified >= 1)
    }

    @Test
    fun localizedFormulaBeforeKeypadTracksEveryKeyWithoutPageChanges() {
        val goal = "先检查设置，依次输入 860 - 25% + 18 = ，核对结果"
        val expression = "860-25%+18="
        assertEquals(20 + expression.length, parsePhoneAgentMaxSteps(null, goal))
        assertEquals(9, parsePhoneAgentMaxSteps("9", goal))
        assertNull(KeypadSequence.requested("860-25%+18"))
        assertNull(KeypadSequence.requested("12+3=，或 55-1="))
        val tracker = PhoneAgentProgressTracker()
        val keys = "0123456789-+%=C"
        val spoken = mapOf('-' to "减", '+' to "加", '%' to "百分比符号", '=' to "等于", 'C' to "清除")
        fun frame(i: Int, prefix: String): ObservationBundle {
            val summary = buildString {
                val text = prefix.replace("-", "减 ").replace("+", "加 ")
                appendLine("s$i/f role=EditText id=demo:id/formula bounds=[0,100][720,300] edit=true text=$text description=")
                if ('%' in prefix) appendLine("s$i/r role=TextView id=demo:id/result text=645 description=")
                for ((j, key) in keys.withIndex()) {
                    val label = spoken[key] ?: key.toString()
                    val x = 100 * (j % 4)
                    val y = 400 + 100 * (j / 4)
                    val bounds = "[$x,$y][${x + 80},${y + 80}]"
                    appendLine("s$i/$key role=Button id=demo:id/button bounds=$bounds enabled=true click=true text= description=$label")
                }
            }
            return makeBundle("s$i", "demo", 42, summary, serverPageKey = "server$i")
        }
        val evidence = KeypadEvidence(KeypadSequence.parse(goal))
        var bundle = frame(0, "")
        var state = tracker.recordObservation(bundle, 0)
        for ((i, expected) in expression.withIndex()) {
            val plan = evidence.plan(bundle, state.nodes, modeConfirmed = true)
            assertEquals(expected, plan.key)
            assertEquals("s$i/$expected", plan.nodeId)
            fun allows(key: Char) = plan.allows(
                com.kiyori.runtime.tools.agent.session.TypedUiAction.ClickNode("s$i/$key"), state.nodes, evidence.started,
            )
            assertTrue(allows(expected))
            assertFalse(allows('C'))
            if (i == 2) assertFalse(allows('-'))
            if (i == 5) assertFalse(allows('%'))
            evidence.accepted(plan, bundle)
            bundle = frame(i + 1, if (expected == '=') "663" else expression.take(i + 1))
            val after = tracker.recordObservation(bundle, i + 1)
            assertEquals(KeypadEvidence.Check.READY, evidence.observe(bundle, after.nodes))
            val effect = tracker.settleTransition(state, after, "ClickNode")
            assertFalse(effect.pageChanged)
            assertTrue(effect.progressMade)
            assertEquals("server${i + 1}", after.dispatchPageKey)
            state = after
        }
        assertTrue(evidence.complete)
        assertNull(evidence.plan(bundle, state.nodes, true).nodeId)
        assertFalse(evidence.corroborates("860.8"))
    }

    @Test
    fun singleStepObservationExcludesHandoverAndReleasesBothKeys() {
        val target = ScreenTarget.Hosted("session", 1L, 92)
        val step = ScreenLeaseManager.LeaseHolder("step", "owner", null, 1L)
        val run = step.copy(runId = "run")
        try {
            assertNull(ScreenLeaseManager.acquireHostedStep("demo", target, step))
            assertEquals(step, ScreenLeaseManager.acquireAlias("hosted:demo", run))
            assertEquals(step, ScreenLeaseManager.acquireHostedStep("alias", target, run))
            assertNull(ScreenLeaseManager.findAliasHolder("hosted:alias"))
            ScreenLeaseManager.releaseAll(step.runId)
            assertNull(ScreenLeaseManager.findPhysicalHolder(target))
            assertNull(ScreenLeaseManager.acquireAlias("hosted:demo", run))
            assertEquals(run, ScreenLeaseManager.acquireHostedStep("demo", target, step))
        } finally {
            ScreenLeaseManager.releaseAll(step.runId)
            ScreenLeaseManager.releaseAll(run.runId)
        }
    }

    @Test
    fun singleStepNodeAndCoordinatesBothRespectSensitiveFieldPolicy() {
        val summary = "s/1 role=EditText bounds=[20,30][140,100] edit=true text=[password] description="
        val click = org.json.JSONObject().put("action", "ClickNode").put("nodeId", "s/1")
        val tap = org.json.JSONObject().put("action", "Tap").put("x", 50).put("y", 60)
        assertEquals("SENSITIVE_PASSWORD_NODE", ScreenControlTools.singleStepRisk(summary, click)?.first)
        assertEquals("SENSITIVE_PASSWORD_NODE", ScreenControlTools.singleStepRisk(summary, tap)?.first)
        assertEquals("SNAPSHOT_STALE", ScreenControlTools.singleStepRisk("", click)?.first)
        assertNull(ScreenControlTools.singleStepRisk(summary, tap.put("x", 200)))
    }

    @Test
    fun singleStepSelectorsRejectAmbiguousDisabledAndForeignTargets() {
        val node = "snap/1 role=Button id=demo:id/open enabled=true click=true text=打开 description="
        assertNull(ScreenControlTools.resolveSmallWindowNodeBySelector(node, text = " "))
        assertNull(ScreenControlTools.resolveSmallWindowNodeBySelector(node, resourceId = "other:id/open"))
        assertNull(ScreenControlTools.resolveSmallWindowNodeBySelector(node.replace("enabled=true", "enabled=false"), text = "打开"))
        assertNull(ScreenControlTools.resolveSmallWindowNodeBySelector(node + "\n" + node.replace("/1 ", "/2 "), text = "打开"))
        assertEquals("snap/1", ScreenControlTools.resolveSmallWindowNodeBySelector(node, resourceId = "open")?.nodeId)
    }

    @Test
    fun adaptiveThinkingEnablesVerificationAndRecoveryWhileKeepingRoutineStepsFast() {
        assertEquals(
            ScreenControlThinkingDecision(enableThinking = false, qualityLevel = null),
            resolveScreenControlThinking(requiresThinking = false, userThinkingEnabled = false, isVerification = false, isRecoveryStep = false),
        )
        assertEquals(
            ScreenControlThinkingDecision(enableThinking = true, qualityLevel = 1),
            resolveScreenControlThinking(requiresThinking = false, userThinkingEnabled = true, isVerification = false, isRecoveryStep = false),
        )
        assertEquals(
            ScreenControlThinkingDecision(enableThinking = true, qualityLevel = 2),
            resolveScreenControlThinking(requiresThinking = false, userThinkingEnabled = false, isVerification = false, isRecoveryStep = true),
        )
        assertEquals(
            ScreenControlThinkingDecision(enableThinking = true, qualityLevel = 2),
            resolveScreenControlThinking(requiresThinking = false, userThinkingEnabled = false, isVerification = true, isRecoveryStep = false),
        )
    }

    @Test
    fun nonMutatingClickNodeAllowsTapFallbackGuidanceWhileSubmitAndKeypadStayBlocked() {
        assertTrue(isSafeClickNodeTapFallback("ClickNode", "投稿", "role=android.view.View text=投稿", false, false, false))
        assertFalse(isSafeClickNodeTapFallback("ClickNode", "立即支付", "role=Button text=立即支付", false, false, false))
        assertFalse(isSafeClickNodeTapFallback("ClickNode", "8", "role=Button text=8", true, false, false))
        assertFalse(isSafeClickNodeTapFallback("ClickNode", "按比例计算", "role=RadioButton checkable=true", false, false, true))
        assertEquals(500 to 960, formatNormalizedTapPoint(360, 1075, 720, 1120))
        assertTrue(isScreenChangeRejection("SCREEN_CHANGED"))
        assertFalse(isScreenChangeRejection("NODE_REJECTED"))
        assertFalse(isScreenChangeRejection("NODE_CLICK_REJECTED_USE_TAP"))
    }

    @Test
    fun nonKeypadNavigationLoopAllowsBoundedRecoveryWhileKeypadAndSensitiveStayHardLocked() {
        val navTurn = ScreenControlTurn("nav_1", "打开哔哩哔哩看影视飓风最新视频")
        assertNull(navTurn.admit("打开哔哩哔哩看影视飓风最新视频", "bilibili_window"))
        navTurn.finish("bilibili_window", verified = false, reason = "LOOP_DETECTED", executedActions = 4)
        // First clean loop stop allows direct act and one bounded recovery run
        assertFalse(navTurn.blocksDirectInput())
        assertNull(navTurn.admit("继续点击投稿并查看评论", "bilibili_window"))
        navTurn.finish("bilibili_window", verified = false, reason = "LOOP_DETECTED", executedActions = 2)
        // Second failure closes this target against further loop retries
        assertNotNull(navTurn.admit("再试一次", "bilibili_window"))

        // Sensitive / user-stopped / uncertain outcomes hard-lock immediately
        val sensitiveTurn = ScreenControlTurn("pay_1", "去美团买奶茶")
        assertNull(sensitiveTurn.admit("去美团买奶茶", "default"))
        sensitiveTurn.finish("default", verified = false, reason = "SENSITIVE_CONFIRMATION_REQUIRED", executedActions = 3)
        assertTrue(sensitiveTurn.blocksDirectInput())
        assertNotNull(sensitiveTurn.admit("继续买奶茶", "default"))

        val keypadTurn = ScreenControlTurn("calc_1", "依次按 1+2=")
        assertNull(keypadTurn.admit("依次按 1+2=", "calc"))
        keypadTurn.finish("calc", verified = false, reason = "KEYPAD_RESULT_CONFLICT", executedActions = 4)
        assertTrue(keypadTurn.blocksDirectInput())
        assertTrue(keypadTurn.unverifiedSequence)
        assertNotNull(keypadTurn.admit("依次按 1+2=", "calc"))
    }
}
