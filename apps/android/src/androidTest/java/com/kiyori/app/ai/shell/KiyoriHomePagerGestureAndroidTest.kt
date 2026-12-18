package com.kiyori.app.ai.shell

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.click
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.res.stringResource
import com.ai.assistance.operit.R
import com.kiyori.feature.chat.components.visual.LocalCodeBlockVisualRenderer
import com.kiyori.feature.chat.components.visual.rememberAiChatVisualBlockRenderer
import com.kiyori.ui.common.markdown.StreamMarkdownRenderer
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kiyori.app.shell.KIYORI_HOME_PAGER_MIN_FLING_VELOCITY_DP_PER_SECOND
import com.kiyori.app.shell.KiyoriAiHomePagerGestureBridge
import com.kiyori.app.shell.observeKiyoriAiHomePagerGesture
import com.kiyori.app.shell.shouldReverseKiyoriPagerDrag
import com.kiyori.ui.common.gestures.AiContentHorizontalGestureOwnership
import com.kiyori.ui.common.gestures.LocalAiContentHorizontalGestureOwnership
import com.kiyori.ui.common.gestures.ownAiContentHorizontalGestureOnTouch
import com.kiyori.ui.common.gestures.rememberAiContentHorizontalGestureOwner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private const val HOST_TAG = "kiyori-pager-bridge-host"
private const val CONTENT_TAG = "kiyori-horizontal-content"

@OptIn(ExperimentalFoundationApi::class)
@RunWith(AndroidJUnit4::class)
class KiyoriHomePagerGestureAndroidTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun longMarkdownAnswerRetainsToolbarAndSliderAfterSeveralScreens() {
        val answer = (1..12).joinToString("\n\n") { index ->
            """
            第 $index 个交互式计算器。调整数据点数量以观察每帧耗时的变化。

            ```kiyori-viz
            {"v":1,"kind":"calculator","id":"t$index","title":"耗时估算器 $index","data":{"inputs":[{"id":"n","label":"点数","min":0,"max":5000,"default":1200,"step":100}],"outputs":[{"label":"耗时","expr":"n*45/1000","unit":"ms"}]}}
            ```
            """.trimIndent()
        }
        lateinit var pager: PagerState
        lateinit var scroll: ScrollState
        lateinit var table: String
        lateinit var chart: String
        composeTestRule.setContent {
            MaterialTheme {
                pager = rememberPagerState(initialPage = 2, pageCount = { 3 })
                scroll = rememberScrollState()
                table = stringResource(R.string.visual_show_data)
                chart = stringResource(R.string.visual_show_chart)
                KiyoriPagerBridgeTestHost(pager, contentOwnsGesture = false) {
                    CompositionLocalProvider(
                        LocalCodeBlockVisualRenderer provides rememberAiChatVisualBlockRenderer(true, false),
                    ) {
                        Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
                            StreamMarkdownRenderer(content = answer)
                        }
                    }
                }
            }
        }
        composeTestRule.waitUntil(15_000) {
            composeTestRule.onAllNodesWithContentDescription("点数", useUnmergedTree = true)
                .fetchSemanticsNodes().size == 12
        }
        for (index in listOf(3, 4, 11, 3)) {
            val slider = composeTestRule.onAllNodesWithContentDescription("点数", useUnmergedTree = true)[index]
            val sliderTop = slider.fetchSemanticsNode().positionInRoot.y
            composeTestRule.runOnIdle { scroll.dispatchRawDelta(sliderTop - scroll.viewportSize / 2f) }
            composeTestRule.waitForIdle()
            slider.performTouchInput { swipeRight() }
            assertTrue(slider.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo].current > .8f)
            val button = composeTestRule.onAllNodesWithContentDescription(table)[index]
            val buttonTop = button.fetchSemanticsNode().positionInRoot.y
            composeTestRule.runOnIdle { scroll.dispatchRawDelta(buttonTop - scroll.viewportSize / 2f) }
            composeTestRule.waitForIdle()
            button.performTouchInput { click() }
            composeTestRule.onNodeWithContentDescription(chart).performTouchInput { click() }
            waitForPagerIdle(pager)
            composeTestRule.runOnIdle { assertEquals(2, pager.settledPage) }
        }
    }

    @Test
    fun slowDragUsesStrictHalfPagePositionThreshold() {
        lateinit var pagerState: PagerState

        composeTestRule.setContent {
            MaterialTheme {
                val state = rememberPagerState(initialPage = 1, pageCount = { 3 })
                pagerState = state
                KiyoriPagerBridgeTestHost(
                    pagerState = state,
                    contentOwnsGesture = false,
                )
            }
        }
        composeTestRule.waitForIdle()

        val host = composeTestRule.onNodeWithTag(HOST_TAG)
        val hostWidth = host.fetchSemanticsNode().boundsInRoot.width
        host.performTouchInput {
            swipe(
                start = Offset(hostWidth * 0.70f, centerY),
                end = Offset(hostWidth * 0.30f, centerY),
                durationMillis = 1_500L,
            )
        }
        waitForPagerIdle(pagerState)
        composeTestRule.runOnIdle {
            assertEquals(1, pagerState.settledPage)
        }

        host.performTouchInput {
            swipe(
                start = Offset(hostWidth * 0.80f, centerY),
                end = Offset(hostWidth * 0.20f, centerY),
                durationMillis = 1_500L,
            )
        }
        waitForPagerIdle(pagerState)
        composeTestRule.runOnIdle {
            assertEquals(2, pagerState.settledPage)
        }
    }

    @Test
    fun activeHorizontalContentOwnerPreventsHomePagerMovement() {
        lateinit var pagerState: PagerState
        var contentScrollValue = 0

        composeTestRule.setContent {
            MaterialTheme {
                val state = rememberPagerState(initialPage = 1, pageCount = { 3 })
                pagerState = state
                KiyoriPagerBridgeTestHost(
                    pagerState = state,
                    contentOwnsGesture = true,
                    onContentScrollValue = { contentScrollValue = it },
                )
            }
        }
        composeTestRule.waitForIdle()

        val content = composeTestRule.onNodeWithTag(CONTENT_TAG)
        val contentWidth = content.fetchSemanticsNode().boundsInRoot.width
        content.performTouchInput {
            swipe(
                start = Offset(contentWidth * 0.80f, centerY),
                end = Offset(contentWidth * 0.20f, centerY),
                durationMillis = 1_500L,
            )
        }
        waitForPagerIdle(pagerState)
        composeTestRule.runOnIdle {
            assertEquals(1, pagerState.settledPage)
            assertTrue(contentScrollValue > 0)
        }
    }

    @Test
    fun outwardFlingAtContentStartCannotLeavePagerBetweenPages() {
        lateinit var pagerState: PagerState
        var contentScrollValue = 0

        composeTestRule.setContent {
            MaterialTheme {
                val state = rememberPagerState(initialPage = 1, pageCount = { 3 })
                pagerState = state
                KiyoriPagerBridgeTestHost(
                    pagerState = state,
                    contentOwnsGesture = true,
                    onContentScrollValue = { contentScrollValue = it },
                )
            }
        }
        composeTestRule.waitForIdle()

        val content = composeTestRule.onNodeWithTag(CONTENT_TAG)
        val contentWidth = content.fetchSemanticsNode().boundsInRoot.width
        content.performTouchInput {
            swipe(
                start = Offset(contentWidth * 0.20f, centerY),
                end = Offset(contentWidth * 0.85f, centerY),
                durationMillis = 150L,
            )
        }
        composeTestRule.waitForIdle()
        waitForPagerIdle(pagerState)
        composeTestRule.runOnIdle {
            assertEquals(0, contentScrollValue)
            assertEquals(1, pagerState.settledPage)
            assertEquals(0f, pagerState.currentPageOffsetFraction, 0.001f)
        }
    }

    private fun waitForPagerIdle(pagerState: PagerState) {
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            !pagerState.isScrollInProgress
        }
    }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun KiyoriPagerBridgeTestHost(
    pagerState: PagerState,
    contentOwnsGesture: Boolean,
    onContentScrollValue: (Int) -> Unit = {},
    answer: (@Composable () -> Unit)? = null,
) {
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val bridge = remember(pagerState) { KiyoriAiHomePagerGestureBridge(pagerState) }
    val ownership =
        remember(bridge) {
            AiContentHorizontalGestureOwnership(
                onOwnershipChanged = bridge::updateContentGestureOwnership,
            )
        }
    val bridgeEnabled = pagerState.layoutInfo.pageSize > 0

    SideEffect {
        bridge.updateConfiguration(
            pageSizePx = pagerState.layoutInfo.pageSize.toFloat(),
            minimumFlingVelocityPxPerSecond =
                with(density) {
                    KIYORI_HOME_PAGER_MIN_FLING_VELOCITY_DP_PER_SECOND.dp.toPx()
                },
            layoutDirection = layoutDirection,
            externalGestureBlocked = false,
        )
    }

    Box(
        modifier =
            Modifier
                .then(if (answer == null) Modifier.width(300.dp).height(200.dp) else Modifier.fillMaxSize())
                .testTag(HOST_TAG)
                .observeKiyoriAiHomePagerGesture(
                    bridge = bridge,
                    ownership = ownership,
                    enabled = bridgeEnabled,
                )
                .scrollable(
                    state = bridge.scrollableState,
                    orientation = Orientation.Horizontal,
                    reverseDirection = shouldReverseKiyoriPagerDrag(layoutDirection),
                    enabled = bridgeEnabled,
                    flingBehavior = bridge.flingBehavior,
                ),
    ) {
        HorizontalPager(
            state = pagerState,
            userScrollEnabled = false,
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(modifier = Modifier.fillMaxSize())
        }

        if (answer != null) {
            CompositionLocalProvider(LocalAiContentHorizontalGestureOwnership provides ownership) { answer() }
        } else if (contentOwnsGesture) {
            CompositionLocalProvider(
                LocalAiContentHorizontalGestureOwnership provides ownership,
            ) {
                val owner = rememberAiContentHorizontalGestureOwner()
                val contentScrollState = rememberScrollState()
                SideEffect {
                    onContentScrollValue(contentScrollState.value)
                }
                Box(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .testTag(CONTENT_TAG)
                            .ownAiContentHorizontalGestureOnTouch(
                                owner = owner,
                                enabled = true,
                            )
                            .horizontalScroll(contentScrollState),
                ) {
                    Box(
                        modifier =
                            Modifier
                                .width(600.dp)
                                .fillMaxHeight(),
                    )
                }
            }
        }
    }
}
