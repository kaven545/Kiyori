package com.kiyori.runtime.tools.agent

import android.app.Application
import com.kiyori.platform.util.stream.streamOf
import com.kiyori.runtime.api.chat.llmprovider.AIService
import com.kiyori.runtime.tools.agent.session.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock
import org.mockito.stubbing.Answer
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Exercise the real run loop, guard, parser, receipt reconciliation and independent verifier. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class PhoneAgentReplayTest {
    private val keys = "860-25%+18="
    private val owner = OwnerIdentity("chat:fixture", AutomationSource.CHAT, "fixture", "turn", "default")

    private inner class Calculator(
        override val runId: String,
        val formula: String,
        val result: String,
        val afterSubmit: () -> Unit,
        val reply: ReceiptStatus,
        val queryStatus: ReceiptStatus,
        val stale: Int,
    ) : PhoneExecutionSession by mock<PhoneExecutionSession>() {
        override val owner = this@PhoneAgentReplayTest.owner
        override val target = ScreenTarget.Primary
        override val capabilities = MutableStateFlow(UiCapabilities(
            targetVerified = true, inspectTree = true, captureStill = true, nodeClick = true, touch = true,
        ))
        val sent = StringBuilder()
        val tickets = mutableSetOf<String>()
        var reads = 0
        val screenshots = mutableListOf<Int>()
        var queries = 0
        private var readsAfterEquals = 0
        private val bound = BoundWindow(target, 0, 23, 5, null, "calculator", null, 1, 1, 1)
        private val labels = "0123456789-+%=C"

        override suspend fun observe(request: ObservationRequest): ObservationBundle {
            val snapshot = "s" + ++reads
            assertTrue(request.includeTree)
            if (request.includeScreenshot) screenshots += reads
            val committed = sent.endsWith("=") && ++readsAfterEquals > stale
            val summary = buildString {
                val value = if (committed) result else sent.toString().removeSuffix("=")
                appendLine("$snapshot/f role=EditText id=demo:id/formula edit=true text=$value description=")
                appendLine("$snapshot/r role=TextView id=demo:id/result text=$result description=")
                for ((i, key) in labels.withIndex()) {
                    val x = 120 * (i % 4)
                    val y = 300 + 120 * (i / 4)
                    val b = "[$x,$y][${x + 100},${y + 100}]"
                    appendLine("$snapshot/$i role=Button id=key bounds=$b click=true text=$key description=")
                }
            }
            return ObservationBundle(snapshot, target, bound, FrameCoordinateSpace(720, 1120),
                if (request.includeScreenshot) "frame" else null, null,
                summary, reads.toLong(), pageKey = "server$reads")
        }

        override suspend fun perform(ticket: ActionTicket, action: TypedUiAction): ActionReceipt {
            assertEquals(runId, ticket.runId)
            assertEquals("server$reads", ticket.sourcePageKey)
            assertEquals("s$reads", ticket.snapshotId)
            assertTrue(tickets.add(ticket.requestId))
            val id = (action as TypedUiAction.ClickNode).nodeId
            assertTrue(id.startsWith("s$reads/"))
            val key = labels[id.substringAfter('/').toInt()]
            assertEquals(formula[sent.length], key)
            sent.append(key)
            if (key == '=') afterSubmit()
            return ActionReceipt(ticket.requestId, if (key == '=') reply else ReceiptStatus.ACCEPTED,
                humanMessage = "accepted", eventsSent = 1)
        }

        override suspend fun queryReceipt(requestId: String): ActionReceipt {
            assertTrue(requestId in tickets)
            queries++
            return ActionReceipt(requestId, queryStatus, humanMessage = "queried", eventsSent = 1)
        }
        override suspend fun isWindowContinuous(boundWindow: BoundWindow?) = bound == boundWindow
    }

    private suspend fun replay(
        formula: String = keys, result: String = "663", verifier: String = result,
        afterSubmit: (PhoneAgent) -> Unit = {}, reply: ReceiptStatus = ReceiptStatus.ACCEPTED, stale: Int = 0,
        queryStatus: ReceiptStatus = ReceiptStatus.ACCEPTED,
    ): Pair<PhoneAgent, Calculator> {
        val context = RuntimeEnvironment.getApplication()
        val id = PhoneAutomationCoordinator.newRunId()
        val proposals = ArrayDeque(listOf(
            """do(action="ClickNode", node="s1/${formula.first()}")""",
            """finish(message="Done")""",
            """{"verified":true,"evidence":"$verifier"}""",
        ))
        val service = mock<AIService>(defaultAnswer = Answer { call ->
            when (call.method.name) {
                "getRequiresThinking" -> false
                "sendMessage" -> streamOf(proposals.removeFirst())
                else -> error("Unexpected AIService call: ${call.method.name}")
            }
        })
        val agent = PhoneAgent(context, AgentConfig(31), service, ActionHandler(context, 720, 1120, mock()), runId = id)
        val session = Calculator(id, formula, result, { afterSubmit(agent) }, reply, queryStatus, stale)
        PhoneAutomationCoordinator.registerRun(id, owner, formula, "calculator", "calculator", false, 31, agent.arbiter)
        try {
            agent.runBoundSession("依次按 $formula", session, "fixture")
            val terminal = requireNotNull(PhoneAutomationCoordinator.findSession(id))
            assertEquals(agent.lastOutcomeState, terminal.outcomeState)
            assertEquals(agent.executedActionCount, terminal.executedActionCount)
            assertEquals(formula, session.sent.toString())
            assertEquals(formula.length, session.tickets.size)
            if (agent.completionVerified) {
                assertTrue(proposals.isEmpty())
                assertTrue(terminal.currentStatusText.contains(result))
                assertEquals(formula.length, agent.executedActionCount)
            }
            return agent to session
        } finally {
            PhoneAutomationCoordinator.finishRunCleanup(id)
        }
    }

    @Test fun delayedSubmissionIsReadRepeatedlyAndSentOnce() = runTest {
        val (agent, session) = replay(stale = 2)
        assertTrue(agent.completionVerified)
        assertEquals("11/11", agent.keypadProgress)
        assertEquals(keys.length + 4, session.reads)
        assertEquals(listOf(1, 12, 13, 14, 15), session.screenshots)
    }

    @Test fun repeatedDigitsAreRealProgress() = runTest {
        assertTrue(replay("10000+1111=", "11111").first.completionVerified)
    }

    @Test fun aWrongScreenOrAContradictoryVerifierCannotSucceed() = runTest {
        for (agent in listOf(replay(result = "860.8").first, replay(verifier = "860-2%+18=860.8").first)) {
            assertFalse(agent.completionVerified)
            assertEquals("KEYPAD_RESULT_CONFLICT", agent.lastReasonCode)
        }
        assertEquals("KEYPAD_EFFECT_PENDING", replay(stale = 9).first.lastReasonCode)
    }

    @Test fun uncertainEqualsAndAnInterruptedDispatchCannotReplay() = runTest {
        val (unknown, calculator) = replay(reply = ReceiptStatus.OUTCOME_UNKNOWN)
        assertFalse(unknown.completionVerified)
        assertEquals(1, calculator.queries)
        assertEquals("OUTCOME_UNKNOWN_UNRESOLVED", unknown.lastReasonCode)
        val (confirmed, queried) = replay(reply = ReceiptStatus.OUTCOME_UNKNOWN, queryStatus = ReceiptStatus.EFFECT_OBSERVED)
        assertTrue(confirmed.completionVerified)
        assertEquals(1, queried.queries)
        val (agent, _) = replay(afterSubmit = { it.arbiter.takeOver(); it.arbiter.resumeToAi() })
        assertFalse(agent.completionVerified)
        assertTrue(agent.lastReasonCode.orEmpty().startsWith("OUTCOME_UNKNOWN"))
    }

    @Test fun noEffectCustomTabProvidesNormalizedTapGuidanceAndEnablesRecoveryThinking() = runTest {
        val context = RuntimeEnvironment.getApplication()
        val id = PhoneAutomationCoordinator.newRunId()
        val bound = BoundWindow(ScreenTarget.Primary, 0, 11, 3, null, "tv.danmaku.bili", null, 1, 1, 1)
        var tabSwitched = false
        var reads = 0
        val receivedPrompts = mutableListOf<String>()
        val thinkingFlags = mutableListOf<Boolean>()
        val proposals = ArrayDeque(listOf(
            """do(action="ClickNode", node="b1/1")""",
            """do(action="Tap", element=[500, 960])""",
            """finish(message="已切换到投稿页")""",
            """{"verified":true,"evidence":"投稿页已选中并显示视频列表"}""",
        ))
        val service = mock<AIService>(defaultAnswer = Answer { call ->
            when (call.method.name) {
                "getRequiresThinking" -> false
                "sendMessage" -> {
                    val turns = call.getArgument<List<com.ai.assistance.operit.core.chat.hooks.PromptTurn>>(1)
                    receivedPrompts += turns.lastOrNull()?.content.orEmpty()
                    thinkingFlags += call.getArgument<Boolean>(3)
                    streamOf(proposals.removeFirst())
                }
                else -> error("Unexpected AIService call: ${call.method.name}")
            }
        })
        val session = object : PhoneExecutionSession by mock<PhoneExecutionSession>() {
            override val runId = id
            override val owner = this@PhoneAgentReplayTest.owner
            override val target = ScreenTarget.Primary
            override val capabilities = MutableStateFlow(
                UiCapabilities(targetVerified = true, inspectTree = true, captureStill = true, nodeClick = true, touch = true),
            )
            override suspend fun observe(request: ObservationRequest): ObservationBundle {
                val snap = "b${++reads}"
                val summary = if (!tabSwitched) {
                    "$snap/1 role=android.view.View id=tab bounds=[305,1038][414,1115] enabled=true click=true text=投稿 description="
                } else {
                    "$snap/1 role=android.view.View id=tab bounds=[305,1038][414,1115] enabled=true click=true selected=true text=投稿 description=\n" +
                        "$snap/2 role=android.widget.TextView id=video bounds=[20,1200][700,1300] enabled=true click=true text=最新一期视频 description="
                }
                return ObservationBundle(
                    snap, target, bound, FrameCoordinateSpace(720, 1120),
                    "frame", null, summary, reads.toLong(), pageKey = if (tabSwitched) "p2" else "p1",
                )
            }
            override suspend fun perform(ticket: ActionTicket, action: TypedUiAction): ActionReceipt {
                if (action is TypedUiAction.Tap) {
                    tabSwitched = true
                }
                return ActionReceipt(ticket.requestId, ReceiptStatus.ACCEPTED, humanMessage = "accepted", eventsSent = 1)
            }
            override suspend fun isWindowContinuous(boundWindow: BoundWindow?) = bound == boundWindow
        }
        val agent = PhoneAgent(context, AgentConfig(10), service, ActionHandler(context, 720, 1120, mock()), runId = id)
        PhoneAutomationCoordinator.registerRun(id, owner, "打开投稿页", "tv.danmaku.bili", "哔哩哔哩", false, 10, agent.arbiter)
        try {
            agent.runBoundSession("查看UP主投稿页", session, "fixture")
            assertTrue(agent.completionVerified)
            // Step 1: routine step (thinking=false)
            // Step 2: recovery after NO_EFFECT on ClickNode(投稿) -> receives normalized [498, 960] Tap hint AND thinking=true!
            // Step 3: routine finish after Tap succeeded (thinking=false)
            // Step 4: completion verification -> thinking=true!
            assertEquals(listOf(false, true, false, true), thinkingFlags)
            assertTrue("Expected Tap fallback hint in step 2 prompt, got: ${receivedPrompts[1]}",
                receivedPrompts[1].contains("try do(action=\"Tap\", element=[499, 961])"))
        } finally {
            PhoneAutomationCoordinator.finishRunCleanup(id)
        }
    }
}
