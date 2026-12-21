package com.kiyori.feature.chat.components.part

import android.app.Application
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.ai.assistance.operit.R
import com.kiyori.platform.util.markdown.MarkdownNodeStable
import com.kiyori.platform.util.markdown.MarkdownProcessorType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ExecutionTracePanelUiTest {
    @get:Rule val compose = createComposeRule()

    private fun timeline(size: Int, failEvery: Int = 3): ExecutionTimeline {
        val nodes = (1..size).flatMap { index ->
            val status = if (failEvery > 0 && index % failEvery == 0) "error" else "ok"
            listOf(
                """<tool name="read_file" provider_call_id="$index"><param name="path">/work/file_$index.kt</param></tool>""",
                """<tool_result name="read_file" provider_call_id="$index" status="$status" duration_ms="254"><content>output $index</content></tool_result>""",
            ).map { MarkdownNodeStable(MarkdownProcessorType.XML_BLOCK, it, emptyList()) }
        }
        return ToolCallPairingResolver.TraceIndex(0).timeline(TraceInput(nodes, null, true, true))
    }

    @Test
    fun fixedHeightStaysExactAcrossLoadingSingleFailureAndLargeBatches() {
        val snapshot = mutableStateOf<ExecutionTimeline?>(null)
        val expanded = mutableStateOf(true)
        var top = -1f
        compose.setContent {
            MaterialTheme {
                val density = Density(LocalDensity.current.density, fontScale = 1.5f)
                CompositionLocalProvider(LocalDensity provides density) {
                    Column(Modifier.width(260.dp).verticalScroll(rememberScrollState())) {
                        ExecutionTracePanel(snapshot.value, expanded.value, Modifier, {}, {})
                        Spacer(Modifier.height(4.dp).onGloballyPositioned { top = it.positionInRoot().y })
                    }
                }
            }
        }
        for (open in listOf(true, false)) {
            compose.runOnIdle { expanded.value = open }
            val expected = compose.runOnIdle { top }
            assertTrue(expected > 0f)
            for (size in listOf(1, 3, 18, 303, 2)) {
                val next = timeline(size)
                compose.runOnIdle { snapshot.value = next }
                compose.runOnIdle { assertEquals(expected, top, 0f) }
            }
        }
    }

    @Test
    fun verticalDragOverPreviewScrollsOnlyConversation() {
        lateinit var parent: ScrollState
        var clicks = 0
        val snapshot = timeline(18)
        compose.setContent {
            MaterialTheme {
                parent = rememberScrollState()
                Column(Modifier.width(300.dp).height(300.dp).verticalScroll(parent)) {
                    ExecutionTracePanel(
                        timeline = snapshot,
                        expanded = true,
                        modifier = Modifier.testTag("preview"),
                        onToggle = { clicks++ },
                        onDetails = { clicks++ },
                    )
                    Spacer(Modifier.height(800.dp))
                }
            }
        }
        compose.onNodeWithTag("preview").performTouchInput {
            swipe(center + Offset(0f, height * 0.18f), center - Offset(0f, height * 0.28f), 500L)
        }
        compose.runOnIdle {
            assertTrue(parent.value > 0)
            assertEquals(0, clicks)
        }
    }

    @Test
    fun drawerColdLoadJumpsOnceAndFailedFilterShowsOriginalOrdinalsAndRecovery() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val snapshot = mutableStateOf<ExecutionTimeline?>(null)
        val reader = TraceReader(groupKey = "chat:1:0:tools-only-0", initialIndex = 0, pendingInitialJump = true)
        compose.setContent {
            MaterialTheme {
                TraceTimelineDrawer(
                    reader = reader,
                    timeline = snapshot.value,
                    reducedMotion = true,
                    onDismiss = {},
                ) { entry, ordinal ->
                    if (entry is ExecutionTraceEntry.PairedToolStep) {
                        PairedToolStepCard(
                            step = entry,
                            enableDialogs = true,
                            textColor = Color.Black,
                            ordinal = ordinal,
                            reducedMotion = true,
                        )
                    }
                }
            }
        }
        val initial = timeline(size = 6, failEvery = 3)
        compose.runOnIdle { snapshot.value = initial }
        compose.waitForIdle()
        assertFalse(reader.pendingInitialJump)

        compose.onNode(
            hasText(context.getString(R.string.trace_page_failed_only, 2)) and hasClickAction(),
        ).performClick()
        compose.waitForIdle()
        assertTrue(reader.failedOnly)
        compose.onNodeWithText("#3").assertIsDisplayed()
        compose.onNodeWithText("#6").assertIsDisplayed()

        // Revise timeline so no failures remain -> empty state + one-tap recovery to all steps.
        compose.runOnIdle { snapshot.value = timeline(size = 6, failEvery = 0) }
        compose.waitForIdle()
        compose.onNodeWithText(context.getString(R.string.execution_timeline_no_failures)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.execution_timeline_show_all)).performClick()
        compose.waitForIdle()
        assertFalse(reader.failedOnly)
    }

    @Test
    fun smokeFailureInspectorShowsFailedStatusInsteadOfTransportSuccess() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val smokeXml =
            """<tool_result name="code_runner:webapp_smoke" status="ok"><content>{"success":true,"data":{"mode":"canvas-simulation","framesRun":1,"framesRequested":4,"ok":false,"missing":["player"],"crashes":[]}}</content></tool_result>"""
        val step =
            ToolCallPairingResolver.TraceIndex(0)
                .timeline(
                    TraceInput(
                        nodes = listOf(MarkdownNodeStable(MarkdownProcessorType.XML_BLOCK, smokeXml, emptyList())),
                        liveIndex = null,
                        streaming = false,
                        showThinking = true,
                    ),
                )
                .entries
                .single() as ExecutionTraceEntry.PairedToolStep

        compose.setContent {
            MaterialTheme {
                PairedToolStepCard(
                    step = step,
                    enableDialogs = true,
                    textColor = Color.Black,
                    ordinal = 1,
                    reducedMotion = true,
                )
            }
        }
        compose.onNodeWithText(context.getString(R.string.trace_smoke_title)).performClick()
        compose.waitForIdle()
        assertTrue(compose.onAllNodesWithText(context.getString(R.string.failed)).fetchSemanticsNodes().isNotEmpty())
        assertTrue(compose.onAllNodesWithText(context.getString(R.string.success)).fetchSemanticsNodes().isEmpty())
    }
}
