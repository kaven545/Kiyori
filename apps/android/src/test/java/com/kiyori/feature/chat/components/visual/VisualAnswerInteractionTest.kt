package com.kiyori.feature.chat.components.visual

import android.app.Application
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import com.kiyori.platform.util.markdown.MarkdownNode
import com.kiyori.platform.util.markdown.MarkdownProcessorType
import com.kiyori.ui.common.markdown.CanvasMarkdownNodeRenderer
import com.kiyori.ui.common.markdown.DefaultXmlRenderer
import com.kiyori.ui.common.markdown.toStableNode
import com.kiyori.ui.common.readPlainTextFromClipboard
import androidx.test.core.app.ApplicationProvider
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.kiyori.app.shell.KiyoriAiHomePagerGestureBridge
import com.kiyori.app.shell.observeKiyoriAiHomePagerGesture
import com.kiyori.ui.common.gestures.AiContentHorizontalGestureOwnership
import com.kiyori.ui.common.gestures.LocalAiContentHorizontalGestureOwnership
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class, qualifiers = "zh-rCN-w360dp-h800dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class VisualAnswerInteractionTest {
    @get:Rule val compose = createComposeRule()
    private var actions = 0
    private lateinit var pager: PagerState
    private lateinit var owners: AiContentHorizontalGestureOwnership
    private lateinit var scroll: androidx.compose.foundation.ScrollState
    private val json = """{"v":1,"id":"chart","title":"曲线","kind":"line","summary":"样本","data":{"x":[0,1,2,100],"series":[{"name":"A","values":[12,16,34,55]}]}}"""

    private fun mount(content: @Composable () -> Unit) {
        compose.setContent {
            MaterialTheme {
                pager = rememberPagerState(initialPage = 2) { 3 }
                val bridge = remember { KiyoriAiHomePagerGestureBridge(pager) }
                owners = remember { AiContentHorizontalGestureOwnership(bridge::updateContentGestureOwnership) }
                scroll = rememberScrollState()
                val width = pager.layoutInfo.pageSize
                SideEffect { bridge.updateConfiguration(width.toFloat(), 500f, LayoutDirection.Ltr, false) }
                Box {
                    HorizontalPager(pager, Modifier.fillMaxSize(), userScrollEnabled = false) { }
                    CompositionLocalProvider(LocalAiContentHorizontalGestureOwnership provides owners) {
                        Column(Modifier.fillMaxSize().observeKiyoriAiHomePagerGesture(bridge, width > 0)
                            .scrollable(bridge.scrollableState, Orientation.Horizontal, reverseDirection = true,
                                flingBehavior = bridge.flingBehavior).verticalScroll(scroll)) {
                            Spacer(Modifier.fillMaxWidth().height(64.dp).testTag("prose"))
                            Box(Modifier.fillMaxWidth().combinedClickable(onClick = { actions++ }, onLongClick = { actions++ })) {
                                content()
                            }
                            Spacer(Modifier.height(1000.dp))
                        }
                    }
                }
            }
        }
    }

    @Test fun physicalTapsReachToolbarAndLongPressDoesNotOpenMessage() {
        var starts = 0
        mount {
            CompositionLocalProvider(LocalVisualInteractionStart provides { starts++ }) {
                KiyoriVisualAnswerBlock("node", json, true, true, true)
            }
        }
        compose.onNodeWithContentDescription("复制").performTouchInput { click() }
        compose.runOnIdle {
            val clipboard = ApplicationProvider.getApplicationContext<Application>().readPlainTextFromClipboard()
            assertTrue(clipboard.toString().contains("| 100 | 55 |"))
        }
        compose.onNodeWithContentDescription("全屏查看").performTouchInput { click() }
        compose.onNodeWithContentDescription("关闭").performTouchInput { click() }
        compose.onNodeWithText("曲线").performTouchInput { longClick() }
        compose.runOnIdle {
            assertEquals(3, starts)
            assertEquals(0, actions)
            assertFalse(owners.isOwned)
        }
    }

    @Test fun markdownDragAndTapSurviveRekeyTableAndFullScreen() {
        val version = mutableIntStateOf(1)
        mount {
            val sessions = remember { VisualAnswerSessions() }
            CompositionLocalProvider(
                LocalVisualSessions provides sessions,
                LocalCodeBlockVisualRenderer provides rememberAiChatVisualBlockRenderer(true, false),
            ) {
                key(version.intValue) {
                    // Start after the Android-only streamnative lexer. Exercise the actual renderer and fence dispatch.
                    val node = remember { MarkdownNode(MarkdownProcessorType.CODE_BLOCK, "```kiyori-viz\n$json\n```").toStableNode() }
                    CanvasMarkdownNodeRenderer(
                        nodeKey = "node-${version.intValue}", node = node,
                        textColor = MaterialTheme.colorScheme.onSurface, index = 0,
                        xmlRenderer = remember { DefaultXmlRenderer() },
                    )
                }
            }
        }
        val chart = compose.onNodeWithTag("visual-line", useUnmergedTree = true)
        chart.performTouchInput { swipeLeft() }
        chart.performTouchInput { click(Offset(width * .02f, centerY)) }
        compose.onNodeWithText("34", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithContentDescription("查看数据").performTouchInput { click() }
        compose.onNodeWithText("X", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithContentDescription("返回图形").performTouchInput { click() }
        compose.runOnIdle { version.intValue++ }
        compose.onNodeWithText("34", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithContentDescription("全屏查看").performTouchInput { click() }
        compose.onNode(hasTestTag("visual-line") and hasAnyAncestor(isDialog()), useUnmergedTree = true).performTouchInput {
            swipeRight()
        }
        compose.onNodeWithContentDescription("关闭").performTouchInput { click() }
        compose.onNodeWithText("55", useUnmergedTree = true).assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(2, pager.currentPage)
            assertEquals(0f, pager.currentPageOffsetFraction, .001f)
            assertEquals(0, actions)
            assertFalse(owners.isOwned)
        }
        chart.performTouchInput { swipeUp() }
        compose.runOnIdle { assertTrue(scroll.value > 0) }
    }

    @Test fun narrowCardPagesBarsAndDataWithoutChangingTheHomePage() {
        val labels = (1..13).joinToString(",") { "\"row-$it\"" }
        val values = (1..13).joinToString(",")
        val data = """{"v":1,"id":"bars","kind":"bar","title":"各行读数","data":{"labels":[$labels],"series":[{"name":"S","values":[$values]}]}}"""
        mount { KiyoriVisualAnswerBlock("bar", data, true, true, true, Modifier.width(240.dp)) }
        compose.onNodeWithContentDescription("下一页").performTouchInput { click() }
        compose.onNodeWithText("13–13 / 13", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithContentDescription("查看数据").performTouchInput { click() }
        compose.onNodeWithContentDescription("下一页").performScrollTo().performTouchInput { click() }
        compose.onNodeWithText("row-13", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        compose.runOnIdle { assertEquals(2, pager.currentPage) }
    }

    @Test fun scatteredPointsCanBeScrubbedWithoutPaging() {
        val data = """{"v":1,"id":"dots","kind":"scatter","title":"位置","data":{"points":[{"label":"左","x":1,"y":0},{"label":"右","x":2,"y":0}]}}"""
        mount { KiyoriVisualAnswerBlock("scatter", data, true, true, true) }
        compose.onNodeWithTag("visual-scatter", useUnmergedTree = true).performTouchInput { swipeRight() }
        compose.onNodeWithText("右", useUnmergedTree = true).assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(0f, pager.currentPageOffsetFraction, .001f)
            assertEquals(2, pager.currentPage)
            assertFalse(owners.isOwned)
        }
    }

    @Test fun sliderOwnsHorizontalButReleasesForNextPageGesture() {
        var value by mutableDoubleStateOf(50.0)
        mount { KiyoriEditorialSlider("温度", value.toInt().toString(), value, 0.0, 100.0, { value = it }) }
        val slider = compose.onNodeWithContentDescription("温度")
        slider.performTouchInput { swipeLeft() }
        compose.runOnIdle { assertTrue(value < 10.0) }
        slider.performTouchInput { swipeRight() }
        compose.runOnIdle { assertTrue(value > 90.0) }
        slider.performTouchInput { down(center); cancel() }
        compose.runOnIdle {
            assertFalse(owners.isOwned)
            assertEquals(2, pager.currentPage)
            assertEquals(0f, pager.currentPageOffsetFraction, .001f)
        }
        compose.onNodeWithTag("prose").performTouchInput { swipeRight() }
        compose.runOnIdle { assertEquals(1, pager.currentPage) }
    }

    @Test fun gridOnlyCommitsIntentionalEdits() {
        val data = """{"v":1,"id":"maze","title":"网格","kind":"grid","data":{"template":"shortest_path_v1","rows":5,"cols":5,"start":[0,0],"end":[4,4]}}"""
        val sessions = VisualAnswerSessions()
        mount {
            CompositionLocalProvider(LocalVisualSessions provides sessions) {
                KiyoriVisualAnswerBlock("grid", data, true, true, true)
            }
        }
        val grid = compose.onNodeWithTag("visual-grid", useUnmergedTree = true)
        grid.performTouchInput { down(center); cancel() }
        val state = sessions.session(null, 0, 0, data, null)
        compose.runOnIdle { assertTrue(state.walls.value.isEmpty()) }
        grid.performTouchInput { click() }
        compose.runOnIdle { assertEquals(1, state.walls.value.size) }
        grid.performTouchInput { swipeUp() }
        compose.runOnIdle { assertEquals(1, state.walls.value.size); assertTrue(scroll.value > 0) }
    }
}
