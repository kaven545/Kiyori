package com.kiyori.feature.chat.components.part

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
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kiyori.platform.util.markdown.MarkdownNodeStable
import com.kiyori.platform.util.markdown.MarkdownProcessorType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ExecutionTracePanelAndroidTest {
    @get:Rule val compose = createComposeRule()

    private fun timeline(size: Int): ExecutionTimeline {
        val nodes = (1..size).flatMap { index ->
            val status = if (index % 3 == 0) "error" else "ok"
            listOf(
                """<tool name="read_file" provider_call_id="$index"/>""",
                """<tool_result name="read_file" provider_call_id="$index" status="$status" duration_ms="254"><content>output</content></tool_result>""",
            ).map { MarkdownNodeStable(MarkdownProcessorType.XML_BLOCK, it, emptyList()) }
        }
        return ToolCallPairingResolver.TraceIndex(0).timeline(TraceInput(nodes, null, true, true))
    }

    @Test
    fun loadingSingleFailureAndLargeBatchKeepTheFollowingParagraphAtTheSamePixel() {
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
    fun verticalDragOverThePreviewScrollsOnlyTheConversation() {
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
}
