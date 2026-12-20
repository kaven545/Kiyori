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
import com.kiyori.ui.common.markdown.StreamMarkdownRenderer
import com.kiyori.ui.common.markdown.StreamMarkdownRendererState
import com.kiyori.ui.common.markdown.CanvasMarkdownNodeRenderer
import com.kiyori.ui.common.markdown.DefaultXmlRenderer
import com.kiyori.ui.common.markdown.toStableNode
import com.kiyori.ui.common.readPlainTextFromClipboard
import androidx.test.core.app.ApplicationProvider
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.SemanticsActions
import com.kiyori.ui.common.gestures.rememberAiContentHorizontalGestureOwner
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.kiyori.app.shell.KiyoriAiHomePagerGestureBridge
import com.kiyori.app.shell.observeKiyoriAiHomePagerGesture
import com.kiyori.feature.chat.components.style.bubble.AiAnswerBubble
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

    @Test
    fun widgetStateMustBeOneBoundedJsonValue() {
        val limit = "\"" + "证".repeat(16382) + "\""
        for (value in listOf(limit, "null", "true", "-1.5", "[1,2]", """{"k":"</script>"}""")) {
            assertTrue(isWidgetState(value))
        }
        for (value in listOf("", " ", "null false", "1,2", "[1", "{} trailing", "{oops}", limit + " ")) {
            assertFalse(isWidgetState(value))
        }
    }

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
                        Column(Modifier.fillMaxSize().observeKiyoriAiHomePagerGesture(bridge, width > 0, owners)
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

    // Scroll the vertical chat directly. performScrollTo may repeatedly try the outer horizontal bridge.
    private fun SemanticsNodeInteraction.centerInChat(): SemanticsNodeInteraction {
        val y = fetchSemanticsNode().positionInRoot.y
        compose.runOnIdle { scroll.dispatchRawDelta(y - scroll.viewportSize / 2f) }
        compose.waitForIdle()
        return assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "zh-rCN-w360dp-h800dp-xxhdpi")
    fun lateHtmlCardsInOneMarkdownAnswerReceiveTouches() {
        val count = 10
        var starts = 0
        val state = StreamMarkdownRendererState().apply {
            repeat(count) { i ->
                val raw = "```kiyori-widget\n<button>card-$i</button>\n```\n"
                val node = MarkdownNode(MarkdownProcessorType.CODE_BLOCK, raw)
                nodes.add(node)
                renderNodes.add(node.toStableNode())
                collectedContent.append(raw)
            }
            streamParsingCompletedSuccessfully = true
        }
        mount {
            // The host WebView has no messaging provider. Mount the real AndroidView and toolbar at
            // the maximum inline height without requiring JS, exactly where a closed widget is dispatched.
            val renderer = remember {
                CodeBlockVisualRenderer { index, _, raw, _, dialogs, modifier ->
                    VisualSandboxWebViewCard(
                        htmlBody = raw, index = index, title = "演示 $index", enableDialogs = dialogs,
                        minHeight = 420.dp, modifier = modifier,
                    )
                }
            }
            CompositionLocalProvider(
                LocalVisualSessions provides remember { VisualAnswerSessions() },
                LocalVisualInteractionStart provides { starts++ },
                LocalCodeBlockVisualRenderer provides renderer,
            ) {
                StreamMarkdownRenderer(content = state.collectedContent.toString(), state = state)
            }
        }
        for (index in listOf(0, 3, 4, 5, 9, 4, 0)) {
            val button = compose.onAllNodesWithContentDescription("查看源码")[index]
            button.centerInChat()
            val before = starts
            button.performTouchInput { click() }
            compose.runOnIdle {
                assertEquals("card $index, scroll=${scroll.value}", before + 1, starts)
                assertEquals(0, actions)
            }
            compose.onNodeWithContentDescription("返回图形").performTouchInput { click() }
            compose.onNodeWithText("演示 $index", useUnmergedTree = true).centerInChat().performTouchInput { swipeRight() }
            compose.runOnIdle {
                assertEquals(2, pager.currentPage)
                assertFalse(owners.isOwned)
            }
        }
    }

    @Test
    @Config(qualifiers = "zh-rCN-w384dp-h827dp-600dpi")
    fun lateCalculatorInOneLongAnswerOwnsTouch() {
        val calculator = """{"v":1,"id":"calc","title":"数据量–耗时估算器","kind":"calculator","basis":"simulated","summary":"按每千点约 45ms 外推，可拖动调整参数（模拟模型）。","data":{"inputs":[{"id":"n","label":"数据点","min":100,"max":5000,"step":100,"default":1200,"unit":"点"},{"id":"t","label":"每千点耗时","min":0,"max":100,"step":1,"default":45,"unit":"ms"}],"outputs":[{"label":"预估每帧耗时","expr":"n*t/1000","unit":"ms","decimals":1},{"label":"帧预算 16.67ms 占用","expr":"n*t/166.7","unit":"%","decimals":0}]}}"""
        val count = 28
        val sessions = VisualAnswerSessions()
        var starts = 0
        val state = StreamMarkdownRendererState().apply {
            repeat(count) {
                val raw = "```kiyori-viz\n$calculator\n```\n"
                val node = MarkdownNode(MarkdownProcessorType.CODE_BLOCK, raw)
                nodes.add(node)
                renderNodes.add(node.toStableNode())
                collectedContent.append(raw)
            }
            streamParsingCompletedSuccessfully = true
        }
        val tail = state.nodes.drop(4)
        state.nodes.subList(4, count).clear()
        state.renderNodes.subList(4, count).clear()
        mount {
            CompositionLocalProvider(
                LocalVisualSessions provides sessions,
                LocalVisualInteractionStart provides { starts++ },
                LocalCodeBlockVisualRenderer provides rememberAiChatVisualBlockRenderer(true, false),
            ) {
                StreamMarkdownRenderer(content = state.collectedContent.toString(), state = state,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp))
            }
        }
        compose.onAllNodesWithContentDescription("数据点", useUnmergedTree = true)[3]
            .centerInChat().performTouchInput { click() }
        compose.runOnIdle {
            state.nodes.addAll(tail)
            state.renderNodes.addAll(tail.map { it.toStableNode() })
        }
        for (index in listOf(0, 2, 3, 4, 5, 8, 12, 15, 20, 27, 4, 0)) {
            val slider = compose.onAllNodesWithContentDescription("数据点", useUnmergedTree = true)[index]
            slider.centerInChat()
            val before = starts
            slider.performTouchInput { swipeRight() }
            assertTrue(slider.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo].current > .8f)
            val other = compose.onAllNodesWithContentDescription("每千点耗时", useUnmergedTree = true)[index]
            other.centerInChat().performTouchInput { swipeLeft() }
            assertTrue(other.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo].current < .2f)
            compose.runOnIdle {
                assertEquals("card $index, scroll=${scroll.value}", before + 2, starts)
                assertEquals(2, pager.currentPage)
                assertEquals(0f, pager.currentPageOffsetFraction, .001f)
                assertFalse(owners.isOwned)
            }
            compose.onAllNodesWithContentDescription("查看数据")[index].centerInChat().performTouchInput { click() }
            compose.onNodeWithContentDescription("返回图形").performTouchInput { click() }
        }
    }

    @Test
    fun deepSingleCardInBubbleIsInteractiveAndProseAtTheSameScreenPositionCanPage() {
        mount {
            AiAnswerBubble(
                modifier = Modifier.fillMaxWidth(),
                showFrame = true,
                roundedCorners = true,
                backgroundColor = MaterialTheme.colorScheme.surface,
                imageStyle = null,
                waterGlassEnabled = false,
                liquidGlassEnabled = false,
            ) {
                Column {
                    Spacer(Modifier.height(12000.dp).fillMaxWidth())
                    KiyoriVisualAnswerBlock("only", json, true, true, true)
                    Spacer(Modifier.height(300.dp).fillMaxWidth().testTag("after-card"))
                }
            }
        }
        val chart = compose.onNodeWithTag("visual-line", useUnmergedTree = true).centerInChat()
        chart.performTouchInput { swipeLeft() }
        chart.performTouchInput { swipeRight() }
        compose.runOnIdle {
            assertTrue(scroll.value > 10000)
            assertEquals(2, pager.currentPage)
        }
        compose.onNodeWithContentDescription("全屏查看").centerInChat().performTouchInput { click() }
        compose.onNodeWithContentDescription("关闭").performTouchInput { click() }
        compose.onNodeWithContentDescription("复制").centerInChat().performTouchInput { click() }
        compose.runOnIdle {
            val clipboard = ApplicationProvider.getApplicationContext<Application>().readPlainTextFromClipboard()
            assertTrue(clipboard.toString().contains("| 100 | 55 |"))
        }
        compose.onNodeWithTag("after-card", useUnmergedTree = true).centerInChat().performTouchInput { swipeRight() }
        compose.runOnIdle { assertEquals(1, pager.currentPage) }
    }

    @Test
    fun shellExcludesPlacedSurfaceBeforeAnyChildClaimsDownAndReleasesAfterRemoval() {
        val mounted = mutableStateOf(true)
        mount {
            Column {
                Spacer(Modifier.height(9500.dp).fillMaxWidth())
                // Model a surface whose pointer handler has not received DOWN. Only the shell can exclude it.
                val placement = if (mounted.value) {
                    val owner = rememberAiContentHorizontalGestureOwner()
                    Modifier.onPlaced(owner::place)
                } else Modifier
                Box(Modifier.fillMaxWidth().height(100.dp).testTag("region").then(placement))
            }
        }
        val region = compose.onNodeWithTag("region", useUnmergedTree = true).centerInChat()
        region.performTouchInput { swipeRight() }
        compose.runOnIdle {
            assertFalse(owners.isOwned)
            assertEquals(2, pager.currentPage)
            assertEquals(0f, pager.currentPageOffsetFraction, .001f)
            mounted.value = false
        }
        region.performTouchInput { swipeRight() }
        compose.runOnIdle { assertEquals(1, pager.currentPage) }
    }

    @Test fun flatComparisonOpensAsAnInteractiveMatrixAndCopiesOffscreenColumns() {
        val raw = """{"kind":"comparison","title":"路线","columns":["甲","乙","丙","丁"],"recommended":1,"rows":[{"metric":"站点","values":["车站","公园","大桥","博物馆"]}],"verdict":"选择乙"}"""
        mount { KiyoriVisualAnswerBlock("routes", raw, true, true, true) }
        compose.onNodeWithText("选择乙", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithContentDescription("查看数据").performTouchInput { click() }
        compose.onNodeWithContentDescription("返回图形").performTouchInput { click() }
        compose.onNodeWithContentDescription("复制").performTouchInput { click() }
        compose.runOnIdle {
            val copied = ApplicationProvider.getApplicationContext<Application>().readPlainTextFromClipboard().toString()
            assertTrue(copied.contains("博物馆") && copied.contains("选择乙"))
            assertEquals(2, pager.currentPage)
            assertEquals(0, actions)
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

    @Test fun accessibilityAdvancesCoarseSliderAndReachesIrregularLastInterval() {
        val value = mutableDoubleStateOf(0.0)
        mount {
            KiyoriEditorialSlider(
                label = "步长", valueText = value.doubleValue.toString(), value = value.doubleValue,
                min = 0.0, max = 100.0, step = 30.0, onValueChange = { value.doubleValue = it },
            )
        }
        val slider = compose.onNodeWithContentDescription("步长", useUnmergedTree = true)
        slider.performSemanticsAction(SemanticsActions.SetProgress) { it(.05f) }
        compose.runOnIdle { assertEquals(30.0, value.doubleValue, 0.0) }
        slider.performSemanticsAction(SemanticsActions.SetProgress) { it(1f) }
        compose.runOnIdle { assertEquals(100.0, value.doubleValue, 0.0) }
        slider.performSemanticsAction(SemanticsActions.SetProgress) { it(.99f) }
        compose.runOnIdle { assertEquals(90.0, value.doubleValue, 0.0) }
    }

    @Test fun timelineSelectionAndCopyDistinguishSameNameAcrossLanes() {
        val raw = """{"kind":"timeline","title":"流程","data":{"unit":"s","spans":[{"label":"构建","lane":"甲","start":0,"duration":2},{"label":"构建","lane":"乙","start":0,"duration":6}]}}"""
        mount { KiyoriVisualAnswerBlock("timeline", raw, true, true, true) }
        compose.onNodeWithContentDescription("乙 · 构建耗时", useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.SetProgress) { it(.5f) }
        compose.onNodeWithContentDescription("复制").performTouchInput { click() }
        compose.runOnIdle {
            val copied = ApplicationProvider.getApplicationContext<Application>().readPlainTextFromClipboard().toString()
            assertTrue(copied.contains("| 甲 | 构建 | 0 | 2 |"))
            assertTrue(copied.contains("| 乙 | 构建 | 0 | 7.5 |"))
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
