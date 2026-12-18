package com.kiyori.runtime.tools.agent

import com.kiyori.runtime.tools.agent.session.ActionReceipt
import com.kiyori.runtime.tools.agent.session.BoundWindow
import com.kiyori.runtime.tools.agent.session.FrameCoordinateSpace
import com.kiyori.runtime.tools.agent.session.ObservationBundle
import com.kiyori.runtime.tools.agent.session.ReceiptStatus
import com.kiyori.runtime.tools.agent.session.ScreenTarget
import com.kiyori.runtime.tools.agent.session.TypedUiAction
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class KeypadEvidenceTest {
    private val formula = "860-25%+18="
    private val goal = "切换为按比例计算，再依次按 $formula"
    private val target = ScreenTarget.Hosted("host", 7, 31)
    private var revision = 0

    private fun sample(value: String?, preview: String = "663", extras: String = ""): ObservationBundle {
        val id = "s${++revision}"
        val summary = buildString {
            if (value != null) appendLine("$id/f role=EditText id=demo:id/formula edit=true text=$value description=")
            appendLine("$id/r role=TextView id=demo:id/result text=$preview description=")
            for ((i, label) in "0123456789-+%=C".withIndex()) {
                val x = (i % 4) * 120
                val y = 300 + i / 4 * 120
                appendLine("$id/$i role=Button id=key bounds=[$x,$y][${x + 100},${y + 100}] click=true text=$label description=")
            }
            append(extras)
        }
        return ObservationBundle(id, target, BoundWindow(target, 31, 42, 9, null, "demo", null, 1, 1, 1),
            FrameCoordinateSpace(720, 1120), "image", null, summary, revision.toLong())
    }

    private fun ObservationBundle.nodes() = PhoneAgentProgressTracker.parseNodes(nodeSummary)

    private fun submit(): KeypadEvidence {
        val evidence = KeypadEvidence(KeypadSequence.parse(goal))
        for ((index, key) in formula.withIndex()) {
            val frame = sample(formula.take(index))
            val nodes = frame.nodes()
            assertEquals(KeypadEvidence.Check.READY, evidence.observe(frame, nodes))
            assertFalse(evidence.complete)
            val plan = evidence.plan(frame, nodes, true)
            assertEquals(key, plan.key)
            assertFalse(plan.allows(TypedUiAction.Tap(35, 318), nodes, evidence.started))
            assertTrue(plan.allows(TypedUiAction.ClickNode(requireNotNull(plan.nodeId)), nodes, evidence.started))
            evidence.accepted(plan, frame)
            assertEquals(KeypadEvidence.Check.WAIT, evidence.observe(frame, nodes))
            assertNull(evidence.plan(frame, nodes, true).nodeId)
        }
        return evidence
    }

    @Test
    fun delayedEqualsIsReadOnlyUntilFormulaIsReplaced() = runTest {
        val evidence = submit()
        val old = sample(formula.dropLast(1))
        val frames = ArrayDeque(listOf(old, old.copy(windowFromCache = true), old.copy(nodeSummary = null), sample(null)))
        val result = requireNotNull(ScreenEvidenceReader.read(evidence, null, null, { true }) { frames.removeFirst() })
        assertNull(result.failure)
        assertEquals(4, result.reads)
        assertTrue(evidence.complete)
        assertTrue(evidence.proof.contains("663"))
        assertTrue(evidence.corroborates("６６３.0"))
        assertFalse(evidence.corroborates("860.8"))
        assertFalse(evidence.corroborates("按键2、5、%，860−2%+18=860.8"))
        assertFalse(evidence.corroborates("860−2%+18=663"))
        assertNull(evidence.plan(result.bundle, result.bundle.nodes(), true).nodeId)
        val changed = sample("860.8")
        assertEquals(KeypadEvidence.Check.RESULT_CONFLICT, evidence.observe(changed, changed.nodes()))
    }

    @Test
    fun noCompletionFromPreviewWrongNumberOrDifferentWindow() = runTest {
        val evidence = submit()
        val result = ScreenEvidenceReader.read(evidence, null, null, { true }) { sample(formula.dropLast(1)) }
        assertEquals("KEYPAD_EFFECT_PENDING", result?.failure)
        assertFalse(evidence.complete)
        val changed = sample("663").let { it.copy(boundWindow = it.boundWindow!!.copy(windowId = 8)) }
        assertEquals(KeypadEvidence.Check.LOST, evidence.observe(changed, changed.nodes()))
        val wrong = sample("860.8")
        assertEquals(KeypadEvidence.Check.RESULT_CONFLICT, evidence.observe(wrong, wrong.nodes()))
        assertFalse(evidence.complete)
        assertTrue(evidence.submitted)
    }

    @Test
    fun beforeFirstKeyAndOnEveryObservationRequireAnUnambiguousPanel() {
        val evidence = KeypadEvidence(KeypadSequence.parse(goal))
        val initial = sample("663")
        assertFalse(evidence.complete)
        assertNull(evidence.plan(initial, initial.nodes(), false).nodeId)
        assertNull(evidence.plan(initial, initial.nodes(), true).key)
        val explicit = KeypadEvidence(KeypadSequence.parse("请先清零，$goal"))
        assertEquals('C', explicit.plan(initial, initial.nodes(), true).key)
        assertFalse(KeypadSequence.parse("不要清零，$goal").requireClear)
        assertEquals(evidence.request, evidence.request.revisedBy("最后用中文解释"))
        val revised = evidence.request.revisedBy("改为 10+12=")
        assertEquals("10+12=", revised.sequence)
        assertEquals("按比例计算", revised.mode)
        assertEquals("按数值计算", revised.revisedBy("改用按数值计算").mode)
        val duplicate = sample("", extras = "x/99 role=Button bounds=[400,880][500,980] click=true text=5 description=")
        val missing = sample("").let { it.copy(nodeSummary = it.nodeSummary!!.replace("text=5 ", "text= ")) }
        for (frame in listOf(duplicate, missing, initial.copy(truncatedNodeCount = 1),
                initial.copy(coordinateSpace = FrameCoordinateSpace(310, 1120)), initial.copy(evidenceQuality = "FRAME_TREE_SKEWED"))) {
            assertNull(evidence.plan(frame, frame.nodes(), true).nodeId)
        }
        val start = sample("")
        val plan = evidence.plan(start, start.nodes(), true)
        evidence.accepted(plan, start)
        val bad = sample("86")
        assertEquals(KeypadEvidence.Check.MISMATCH, evidence.observe(bad, bad.nodes()))
        assertFalse(evidence.complete)
    }

    @Test
    fun noInputOrEvidenceFromRevokedObservationOrUnknownReceipt() = runTest {
        val evidence = submit()
        var active = true
        val result = ScreenEvidenceReader.read(evidence, null, null, { active }) {
            active = false
            sample("663")
        }
        assertNull(result)
        assertFalse(evidence.complete)
        val unknown = ActionReceipt("r", ReceiptStatus.OUTCOME_UNKNOWN, humanMessage = "")
        assertFalse(canResumeAfterUnknown(unknown))
        assertFalse(canResumeAfterUnknown(unknown.copy(status = ReceiptStatus.ACCEPTED)))
        assertFalse(canResumeAfterUnknown(unknown.copy(status = ReceiptStatus.REJECTED_BEFORE_SEND, eventsSent = 1)))
        assertTrue(canResumeAfterUnknown(unknown.copy(status = ReceiptStatus.REJECTED_BEFORE_SEND)))
    }

    @Test
    fun sourceSurvivesRewordingAndNewTurnDoesNotInheritLock() {
        val turn = ScreenControlTurn("a", goal)
        assertNotNull(turn.admit("只进设置", "a"))
        assertNotNull(turn.admit("按比例计算 860-2%+18=", "a"))
        assertNull(turn.admit("按比例计算 8、6、0、减、2、5、百分号、加、1、8、等于", "b"))
        turn.finish("b", false, "KEYPAD_EFFECT_PENDING")
        assertNotNull(turn.admit(goal, "newAlias"))
        assertTrue(turn.blocksDirectInput())
        assertTrue(turn.unverifiedSequence)
        assertNull(ScreenControlTurn("b", goal).admit(goal, "b"))
    }

    @Test
    fun toolCannotIntroduceAnUnrequestedClearOrSetting() {
        for (prefix in listOf("", "不要清零，", "不用先清零，", "Don't clear, ")) {
            val turn = ScreenControlTurn("a", prefix + formula)
            assertNotNull(turn.admit("先清零，$formula", "a"))
            assertNotNull(turn.admit("按数值计算 $formula", "a"))
            assertNull(turn.admit(formula, "a"))
        }
        val clear = KeypadSequence.parse("先清零，$formula")
        assertTrue(clear.revisedBy("务必核对结果").requireClear)
        assertFalse(clear.revisedBy("不要再清零").requireClear)
        val settings = ScreenControlTurn("b", "将计算器改为按比例计算")
        assertTrue(settings.blocksDirectInput())
        assertNull(settings.admit("使用按比例计算", "a"))
    }

    @Test
    fun clearModeAndOrderedKeysAreAllRequiredByTheTurn() {
        val turn = ScreenControlTurn("t", "计算器从按数值计算改为按比例计算，清零后 $formula")
        assertNotNull(turn.admit(goal, "a"))
        assertNotNull(turn.admit("清零，按数值计算 $formula", "a"))
        assertNull(turn.admit("先清零，$goal", "a"))
        turn.finish("other", true, null)
        assertTrue(turn.unverifiedSequence)
        turn.finish("a", true, null)
        assertFalse(turn.unverifiedSequence)
        assertNotNull(turn.admit("先清零，$goal", "a"))
        assertTrue(KeypadSequence.parse("1,000-5=").conflict)
        assertTrue(KeypadSequence.parse("12+" + "3".repeat(50_000) + "=").conflict)
        assertFalse(KeypadSequence.parse("a=b, max_steps=5").conflict)
    }

    @Test
    fun contradictionVetoIncludesPrecedenceDecimalDivisionAndBothPercentModes() {
        fun matches(input: String, shown: String, mode: String? = null) =
            KeypadArithmetic.consistent(input, mode, shown.toBigDecimal())
        assertTrue(matches("2+3*4-1.5/3=", "13.5"))
        assertFalse(matches("2+3*4-1.5/3=", "19.5"))
        assertTrue(matches("0.1+0.2=", "0.3"))
        assertTrue(matches("1/3=", "0.3333333333"))
        assertTrue(matches("100000/3=", "33333.3333"))
        assertFalse(matches("1/3=", "0.3"))
        assertFalse(matches("1/0=", "0"))
        assertTrue(matches(formula, "877.75", "按数值计算"))
        assertFalse(matches(formula, "663", "按数值计算"))
        assertFalse(matches(formula, "860.8"))
    }

    @Test
    fun localizedDescriptionsResultFinalAndVisualOnlyChannelsWorkCleanly() = runTest {
        assertEquals("8*2/4%=", KeypadSequence.requested("8、乘以、2、除以、4、百分比、等于"))
        val evidence = submit()
        val googleCalcResult = sample(null).let {
            it.copy(
                nodeSummary = it.nodeSummary!!.replace("id=demo:id/result text=663", "id=demo:id/result_final text==663"),
            )
        }
        assertEquals(KeypadEvidence.Check.READY, evidence.observe(googleCalcResult, googleCalcResult.nodes()))
        assertTrue(evidence.complete)
        assertEquals("663", evidence.displayValue)

        // HOSTED_VISUAL intentionally sets windowFromCache=true when carrying lastVerifiedPackage without a tree.
        val visualOnly = sample(null).copy(
            nodeSummary = null,
            windowFromCache = true,
            evidenceQuality = "VISUAL_ONLY",
        )
        val nonKeypadRead = ScreenEvidenceReader.read(null, null, null, { true }) { visualOnly }
        assertNull(nonKeypadRead?.failure)
        val cachedTreeRead = ScreenEvidenceReader.read(null, null, null, { true }) {
            visualOnly.copy(evidenceQuality = "WINDOW_CACHED")
        }
        assertEquals("OBSERVATION_UNSTABLE", cachedTreeRead?.failure)
        val keypadVisualRead = ScreenEvidenceReader.read(KeypadEvidence(KeypadSequence.parse(goal)), null, null, { true }) { visualOnly }
        assertEquals("KEYPAD_TREE_UNAVAILABLE", keypadVisualRead?.failure)
        assertTrue(evidence.corroborates("663"))
        assertTrue(evidence.corroborates("=663"))
        assertFalse(evidence.corroborates("860.8"))
        assertFalse(evidence.corroborates("663 (computed)"))
    }

    @Test
    fun keypadVerifierPromptHandlesHiddenFormulaAndTurnIgnoresZeroActionOpenFailure() {
        val prompt = buildCompletionVerificationPrompt(
            goal = goal,
            keypadVerificationContext = "Ordered keys 11/11 ($formula) and one equals accepted. Read the final display independently.",
            verifiedCrossPageFacts = "按比例计算",
            recentTrace = "#18 ClickNode(=)",
            finishClaim = "withheld for independent reading",
            observationText = "Screen shows 663",
        )
        assertTrue(prompt.contains("Calculator post-equals rule"))
        assertTrue(prompt.contains("MUST NOT cause verified=false"))
        assertTrue(prompt.contains("do NOT perform mental arithmetic"))

        // Pre-launch 0-action failure (e.g. display open/handshake error) must not masquerade as unverified keypad input.
        val prelaunchFailTurn = ScreenControlTurn("open_fail", goal)
        assertNull(prelaunchFailTurn.admit(goal, "virtual_default"))
        assertTrue(prelaunchFailTurn.unverifiedSequence)
        prelaunchFailTurn.finish("virtual_default", verified = false, reason = "DISPLAY_OPEN_UNKNOWN", executedActions = 0)
        assertFalse(prelaunchFailTurn.unverifiedSequence)

        // Executed unverified keypad run must remain flagged as unverifiedSequence.
        val executedFailTurn = ScreenControlTurn("exec_fail", goal)
        assertNull(executedFailTurn.admit(goal, "virtual_default"))
        executedFailTurn.finish("virtual_default", verified = false, reason = "COMPLETION_UNVERIFIED", executedActions = 17)
        assertTrue(executedFailTurn.unverifiedSequence)
    }

    @Test
    fun firstLaunchOnAnUndrawnDisplayDoesNotGrantKeyOrCoordinatePermission() = runTest {
        val evidence = KeypadEvidence(KeypadSequence.parse(goal))
        val blank = sample("").let { it.copy(boundWindow = null, nodeSummary = null, imageLink = null) }
        val launched = ScreenEvidenceReader.read(evidence, null, null, { true }, allowInitialLaunch = true) { blank }
        assertNull(launched?.failure)
        val plan = evidence.plan(blank, emptyList(), false)
        assertTrue(plan.allows(TypedUiAction.Launch("demo", "resume"), emptyList(), false))
        assertFalse(plan.allows(TypedUiAction.Tap(30, 30), emptyList(), false))
        assertFalse(plan.allows(TypedUiAction.ClickNode("old/1"), emptyList(), false))
        val missing = ScreenEvidenceReader.read(evidence, null, null, { true }) { blank }
        assertEquals("KEYPAD_TREE_UNAVAILABLE", missing?.failure)
    }
}
