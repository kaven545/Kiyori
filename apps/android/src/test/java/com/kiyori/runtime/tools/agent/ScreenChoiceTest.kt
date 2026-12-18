package com.kiyori.runtime.tools.agent

import com.kiyori.runtime.tools.agent.session.*
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ScreenChoiceTest {
    private val tracker = PhoneAgentProgressTracker()
    private var serial = 0

    private fun frame(summary: String, window: Int = 4): ObservationBundle {
        val id = "s${++serial}"
        val target = ScreenTarget.Primary
        val bound = BoundWindow(target, 0, window, null, null, "app", null, 1, 1, 1)
        return ObservationBundle(id, target, bound, FrameCoordinateSpace(720, 1120), "image", null,
            summary.trimIndent().replace("sid/", "$id/"), serial.toLong(), pageKey = "server$serial")
    }

    private fun settings(ratio: Boolean, other: Boolean = false, title: String = "按数值计算") = frame("""
        sid/1 role=TextView id=title bounds=[20,20][600,90] text=百分数加减计算模式 description=
        sid/2 role=Group id=row bounds=[10,100][700,280] click=true text= description=
        sid/3 role=TextView parent=sid/2 id=option_title bounds=[20,110][510,170] text=按比例计算 description=
        sid/4 role=TextView parent=sid/2 id=subtitle bounds=[20,175][510,235] text=按当前数值的百分比加减 description=
        sid/5 role=RadioButton parent=sid/2 bounds=[600,165][660,225] checkable=true checked=$ratio click=false text= description=
        sid/6 role=RadioButton parent=sid/0 bounds=[600,265][660,325] checkable=true checked=${!ratio} text=$title description=
        sid/7 role=Switch checkable=true checked=$other text=声音 description=
    """)

    @Test fun parentClickAndCoordinateClickBothBindToTitleInsteadOfSubtitle() {
        tracker.reset("在计算器里切换为按比例计算")
        val before = tracker.recordObservation(settings(true), 1)
        val parent = ScreenChoice.hit(before.nodes, TypedUiAction.ClickNode("s1/2"))
        assertEquals("按比例计算", parent?.label)
        assertTrue(requireNotNull(parent).checked)
        assertEquals(parent, ScreenChoice.hit(before.nodes, TypedUiAction.Tap(620, 184)))
        assertEquals(setOf("按比例计算"), before.activeSelections.keys)
        assertTrue(tracker.allFacts().single().matchesTaskGoal)
        val duplicate = tracker.recordObservation(settings(true, title = "按比例计算"), 2)
        assertTrue(duplicate.activeSelections.isEmpty())
        assertNull(ScreenChoice.hit(duplicate.nodes, TypedUiAction.ClickNode("s2/2"))?.label)
    }

    @Test fun nestedPreferenceContainerWithDistinctImmediateParentsStillBindsTitle() {
        // Real Android Preference / Honor Calculator row: TextView title+summary inside a text container
        // and RadioButton inside a widget frame, both enclosed by the clickable row LinearLayout.
        val nested = frame("""
            sid/1 role=TextView id=title bounds=[20,20][600,90] text=百分数加减计算模式 description=
            sid/2 role=LinearLayout id=row_ratio bounds=[10,430][690,520] click=true text= description=
            sid/3 role=TextView parent=sid/text_col_1 bounds=[20,440][500,468] text=按比例计算 description=
            sid/4 role=TextView parent=sid/text_col_1 bounds=[20,470][500,498] text=百分数作为比例进行加减运算 description=
            sid/5 role=RadioButton parent=sid/widget_1 bounds=[600,456][660,488] checkable=true checked=true click=false text= description=
            sid/6 role=LinearLayout id=row_value bounds=[10,120][690,210] click=true text= description=
            sid/7 role=TextView parent=sid/text_col_2 bounds=[20,130][500,158] text=按数值计算 description=
            sid/8 role=TextView parent=sid/text_col_2 bounds=[20,160][500,188] text=百分数换算为小数进行加减运算 description=
            sid/9 role=RadioButton parent=sid/widget_2 bounds=[600,146][660,178] checkable=true checked=false click=false text= description=
        """)
        tracker.reset("切换为按比例计算")
        val state = tracker.recordObservation(nested, 1)
        assertEquals(setOf("按比例计算"), state.activeSelections.keys)
        assertTrue(tracker.allFacts().single().matchesTaskGoal)
        val rowHit = ScreenChoice.hit(state.nodes, TypedUiAction.ClickNode("s1/2"))
        assertEquals("按比例计算", rowHit?.label)
        assertTrue(requireNotNull(rowHit).checked)
        val otherRowHit = ScreenChoice.hit(state.nodes, TypedUiAction.ClickNode("s1/6"))
        assertEquals("按数值计算", otherRowHit?.label)
        assertFalse(requireNotNull(otherRowHit).checked)
    }

    @Test fun anUnrelatedToggleOrChangedWindowCannotConfirmTheRequestedSelection() = runTest {
        val before = tracker.recordObservation(settings(false), 1)
        val choice = ScreenChoice.hit(before.nodes, TypedUiAction.Tap(620, 184))
        val expected = requireNotNull(ScreenEvidenceReader.expectedChange(choice, null))
        val result = ScreenEvidenceReader.read(null, before, expected, { true }) {
            settings(false, other = true).let { it.copy(boundWindow = it.boundWindow!!.copy(windowId = 5)) }
        }
        assertEquals("ACTION_EFFECT_PENDING", result?.failure)
        var reads = 0
        val late = ScreenEvidenceReader.read(null, before, expected, { true }) { settings(++reads >= 3) }
        assertNull(late?.failure)
        assertEquals(3, late?.reads)
    }

    @Test fun realPageTransitionsCatchRecreatedSettingsButPermitDifferentMenusAndConsecutiveBack() {
        fun exercise(titles: List<String>, backs: Set<Int>): List<PhoneAgentLoopGuard.Verdict> {
            val guard = PhoneAgentLoopGuard()
            val states = titles.mapIndexed { i, title ->
                tracker.recordObservation(frame("sid/1 role=TextView id=title text=$title description=", i + 10), i)
            }
            return states.zipWithNext().mapIndexed { i, (source, destination) ->
                val isBack = i in backs
                val action = if (isBack) ParsedAgentAction("do", "Back", emptyMap())
                    else ParsedAgentAction("do", "ClickNode", mapOf("node" to "s$i/1"))
                val settlement = tracker.settleTransition(source, destination, requireNotNull(action.actionName))
                guard.recordTransitionAndEvaluate("app", action, if (isBack) "返回" else titles[i + 1],
                    source.pageIdentityKey, destination.pageIdentityKey, settlement.progressMade,
                    sourceStateDigest = source.mutableStateDigest, destStateDigest = destination.mutableStateDigest)
            }
        }
        val loop = exercise(listOf("设置", "百分数", "设置", "百分数", "设置"), setOf(1, 3))
        assertTrue(loop.last() is PhoneAgentLoopGuard.Verdict.Stop)
        val real = exercise(listOf("设置", "声音", "设置", "显示", "设置", "精度", "设置", "计算器"), setOf(1, 3, 5, 6))
        assertTrue(real.all { it == PhoneAgentLoopGuard.Verdict.Allow })
    }
}
