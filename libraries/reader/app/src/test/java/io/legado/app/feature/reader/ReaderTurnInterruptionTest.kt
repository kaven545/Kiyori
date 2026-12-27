package io.legado.app.feature.reader

import android.app.Application
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import io.legado.app.domain.model.settings.AppUiConfiguration
import io.legado.app.feature.reader.core.gesture.ReaderTapActionGrid
import io.legado.app.feature.reader.core.model.ReaderPage
import io.legado.app.feature.reader.core.model.ReaderPageId
import io.legado.app.feature.reader.core.navigation.ReaderPageNavigator
import io.legado.app.feature.reader.core.transition.ReaderPageTurnSpeed
import io.legado.app.feature.reader.core.transition.ReaderTransitionMode
import io.legado.app.feature.reader.core.transition.ReaderTurnDirection
import io.legado.app.support.ReaderRobolectricTestRunner
import io.legado.app.ui.theme.AppTheme
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.emptyFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode

@RunWith(ReaderRobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w400dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class ReaderTurnInterruptionTest {
    @get:Rule val compose = createComposeRule()
    private val pages = List(3) { index ->
        ReaderPage(ReaderPageId(1, index), "", index.toString(), 320, 480, 0f, 480f, emptyList(), 1L)
    }
    private var host by mutableStateOf(ReaderPageNavigator.window(pages, 0))
    private var mode by mutableStateOf(ReaderTransitionMode.COVER)
    private var automatic by mutableStateOf(false)
    private var visible by mutableStateOf(true)
    private val keys = MutableSharedFlow<ReaderTurnDirection>(extraBufferCapacity = 1)
    private val requests = mutableListOf<Int>()
    private var accept = true
    private val surface get() = compose.onNodeWithTag("surface")

    private fun mount(ink: Boolean = false) {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            CompositionLocalProvider(LocalInspectionMode provides true) {
                AppTheme(AppUiConfiguration()) {
                    if (visible) ReaderCanvasSurface(
                        hostPages = host,
                        redrawRevision = 1L,
                        transitionMode = mode,
                        pageTurnSpeed = ReaderPageTurnSpeed.Default,
                        backgroundColor = Color.White,
                        backgroundImage = null,
                        backgroundRevision = 0L,
                        backgroundImageAlpha = 1f,
                        selectionColor = Color.Blue,
                        textAccentColor = Color.Black,
                        autoPageIndicatorColor = Color.Gray,
                        modifier = Modifier.size(320.dp, 480.dp).testTag("surface"),
                        onPreviousPage = { error("Unexpected reverse turn") },
                        onNextPage = {
                            val index = requireNotNull(host.current).id.pageIndex
                            requests.add(index)
                            if (accept) ReaderPageNavigator.window(pages, index + 1).also { host = it } else null
                        },
                        onPageBoundaryReached = {},
                        hasNextChapter = { false },
                        hasPreviousChapter = { false },
                        onToggleMenu = {},
                        onToggleBookmark = {},
                        swipeToBookmarkEnabled = false,
                        hasBookmarkOnCurrentPage = { false },
                        cachedImage = { null },
                        loadImage = { null },
                        autoPageActive = automatic,
                        autoPagePaused = false,
                        autoReadSpeedSeconds = 1,
                        isEInkMode = ink,
                        onAutoPageStop = { automatic = false },
                        onShowSelectionMenu = { _, _, _ -> },
                        onDismissSelectionMenu = {},
                        onElementClick = { false },
                        onElementLongPress = { _, _, _ -> false },
                        selectionEnabled = false,
                        selectionHapticsEnabled = false,
                        tapActionGrid = ReaderTapActionGrid.fromLegacyValues(1, 1, 1, 1, 1, 1, 1, 1, 1),
                        onTapAction = {},
                        onReaderInteraction = {},
                        configuredTouchSlopPx = 4,
                        noAnimationScrollPage = true,
                        externalPageTurns = keys,
                        externalSelectionCancels = emptyFlow(),
                        externalSelections = emptyFlow(),
                        onVisibleBodyTextPositionProvider = {},
                    )
                }
            }
        }
        compose.mainClock.advanceTimeBy(64)
        compose.waitForIdle()
    }

    private fun dragAndHold() {
        surface.performTouchInput {
            down(Offset(280f, 200f))
            moveTo(Offset(240f, 200f))
            moveTo(Offset(80f, 200f))
        }
    }

    @Test
    fun samePageReflowThenDownCannotConsumeThePreviousTap() {
        mount()
        for (animation in ReaderTransitionMode.entries.filter {
            it != ReaderTransitionMode.NONE && it != ReaderTransitionMode.SCROLL
        }) {
            compose.runOnIdle { mode = animation }
            compose.mainClock.advanceTimeBy(48)
            surface.performTouchInput { click() }
            compose.mainClock.advanceTimeBy(96)
            compose.runOnIdle {
                val current = requireNotNull(host.current)
                host = host.copy(current = current.copy(layoutRevision = current.layoutRevision + 1))
            }
            compose.mainClock.advanceTimeBy(48)
            surface.performTouchInput { down(center) }
            compose.runOnIdle { assertTrue(animation.name, requests.isEmpty()) }
            surface.performTouchInput { cancel() }
            compose.mainClock.advanceTimeBy(640)
            compose.runOnIdle { assertTrue(animation.name, requests.isEmpty()) }
        }
    }

    @Test
    fun nextDownAndAnimationCompletionConsumeOnlyOneDecision() {
        mount()
        surface.performTouchInput { click() }
        compose.mainClock.advanceTimeBy(96)
        surface.performTouchInput { down(center) }
        compose.runOnIdle { assertEquals(listOf(0), requests) }
        surface.performTouchInput { cancel() }
        compose.mainClock.advanceTimeBy(500)
        compose.runOnIdle { assertEquals(listOf(0), requests) }
        surface.performTouchInput { click() }
        compose.mainClock.advanceTimeBy(500)
        compose.runOnIdle { assertEquals(listOf(0, 1), requests) }
    }

    @Test
    fun ordinaryAutoPageInvalidatesHeldDrag() = autoPageWhileHeld(ink = false)

    @Test
    fun discreteAutoPageInvalidatesHeldDrag() = autoPageWhileHeld(ink = true)

    private fun autoPageWhileHeld(ink: Boolean) {
        automatic = true
        mount(ink)
        dragAndHold()
        compose.mainClock.advanceTimeBy(1100)
        compose.runOnIdle {
            assertEquals(listOf(0), requests)
            automatic = false
        }
        compose.mainClock.advanceTimeBy(48)
        surface.performTouchInput {
            moveTo(Offset(32f, 200f))
            up()
        }
        compose.mainClock.advanceTimeBy(500)
        compose.runOnIdle { assertEquals(listOf(0), requests) }
        surface.performTouchInput { click() }
        compose.mainClock.advanceTimeBy(500)
        compose.runOnIdle { assertEquals(listOf(0, 1), requests) }
    }

    @Test
    fun heldDragBlocksKeysAndAccessibilityAndCannotCommitAfterCancel() {
        mount()
        dragAndHold()
        compose.runOnIdle {
            assertEquals(1, keys.subscriptionCount.value)
            assertTrue(keys.tryEmit(ReaderTurnDirection.NEXT))
        }
        surface.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 1f) }
        compose.mainClock.advanceTimeBy(500)
        surface.performTouchInput { cancel() }
        compose.mainClock.advanceTimeBy(500)
        compose.runOnIdle { assertTrue(requests.isEmpty()) }
        surface.performTouchInput { click() }
        compose.mainClock.advanceTimeBy(500)
        compose.runOnIdle { assertEquals(listOf(0), requests) }
    }

    @Test
    fun reverseDragAndModeSwitchDiscardTheOldOperation() {
        mount()
        dragAndHold()
        surface.performTouchInput {
            moveTo(Offset(180f, 200f))
            up()
        }
        compose.mainClock.advanceTimeBy(500)
        compose.runOnIdle { assertTrue(requests.isEmpty()) }
        surface.performTouchInput { click() }
        compose.mainClock.advanceTimeBy(240)
        compose.runOnIdle { mode = ReaderTransitionMode.NONE }
        compose.mainClock.advanceTimeBy(500)
        compose.runOnIdle {
            assertTrue(requests.isEmpty())
            assertEquals(1, keys.subscriptionCount.value)
            assertTrue(keys.tryEmit(ReaderTurnDirection.NEXT))
        }
        compose.mainClock.advanceTimeBy(48)
        compose.runOnIdle { assertEquals(listOf(0), requests) }
    }

    @Test
    fun rejectedResultAndDisposalCannotLeaveAQueuedCommit() {
        accept = false
        mount()
        surface.performTouchInput { click() }
        compose.mainClock.advanceTimeBy(500)
        compose.runOnIdle {
            assertEquals(listOf(0), requests)
            mode = ReaderTransitionMode.GOOGLE_CURL
        }
        compose.mainClock.advanceTimeBy(48)
        surface.performTouchInput { click() }
        compose.runOnIdle { visible = false }
        compose.mainClock.advanceTimeBy(1200)
        compose.runOnIdle { assertEquals(listOf(0), requests) }
    }
}
