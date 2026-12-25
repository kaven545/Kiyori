package com.kiyori.app.shell

import android.app.Application
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.OnBackPressedDispatcherOwner
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.core.app.ApplicationProvider
import com.ai.assistance.operit.R
import com.kiyori.app.ai.AiHomeQuickAction
import com.kiyori.design.theme.KiyoriTheme
import com.kiyori.design.theme.resolveKiyoriColorScheme
import com.kiyori.ui.common.gestures.ownAiContentHorizontalGestureOnTouch
import com.kiyori.ui.common.gestures.rememberAiContentHorizontalGestureOwner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w360dp-h800dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class KiyoriHomeTouchRegressionTest {

    @get:Rule
    val rule = createComposeRule()

    private class Harness {
        var shellState by mutableStateOf(KiyoriShellState())
        var aiHostIsRoot by mutableStateOf(true)
        var openAiHomeCount by mutableIntStateOf(0)
        var openWindowsCount by mutableIntStateOf(0)
        val quickActions = mutableListOf<AiHomeQuickAction>()
        var aiHostRawPointerDowns by mutableIntStateOf(0)
        var aiActionClicks by mutableIntStateOf(0)
        var aiDraftText by mutableStateOf("unsent-ai-draft-42")
        var aiHorizontalScrollValue by mutableIntStateOf(0)
        var aiHostCompositionCount by mutableIntStateOf(0)
    }

    private fun mountShell(harness: Harness) {
        val lifecycleOwner = object : LifecycleOwner {
            val registry = LifecycleRegistry(this).apply {
                currentState = Lifecycle.State.RESUMED
            }
            override val lifecycle: Lifecycle get() = registry
        }
        val backOwner = object : OnBackPressedDispatcherOwner {
            override val lifecycle: Lifecycle get() = lifecycleOwner.lifecycle
            override val onBackPressedDispatcher = OnBackPressedDispatcher()
        }

        rule.setContent {
            CompositionLocalProvider(
                LocalLifecycleOwner provides lifecycleOwner,
                LocalOnBackPressedDispatcherOwner provides backOwner,
            ) {
                KiyoriTheme(colorScheme = resolveKiyoriColorScheme(darkTheme = false)) {
                    KiyoriAppShell(
                        state = harness.shellState,
                        onStateChange = { harness.shellState = it },
                        aiHostIsRoot = harness.aiHostIsRoot,
                        aiHomeGestureBlocked = false,
                        selectedAiEntryId = null,
                        aiDrawerEntries = emptyList(),
                        isNetworkAvailable = true,
                        networkType = "WIFI",
                        browserWindowCount = 3,
                        onAiDrawerEntrySelected = {},
                        onOpenDocumentOffice = {},
                        onOpenToolboxEntry = {},
                        onOpenAiHome = {
                            harness.openAiHomeCount += 1
                            harness.shellState = harness.shellState.showSoftwareHomePage(SoftwareHomePage.AI_HOME)
                        },
                        onCloseAi = {},
                        onAiQuickAction = { action -> harness.quickActions += action },
                        onAiHomeSettled = {},
                        onOpenBrowserWindows = { harness.openWindowsCount += 1 },
                        onQueueForegroundBrowserUrl = {},
                        onOpenBookmarkInTab = { _, _ -> },
                        onOpenAccountConnectionsFromKiyoriSettings = {},
                        onOpenAiAssistantFromKiyoriSettings = {},
                        onOpenBrowserSettingsFromKiyoriSettings = {},
                        onOpenAppearanceSettingsFromKiyoriSettings = {},
                        onOpenDataSettingsFromKiyoriSettings = {},
                        onOpenSettingsDetail = { _, _ -> },
                        onOpenBrowserWorkspace = {},
                        onSubmitWebSearch = {},
                        onRequestExit = {},
                        onExitApp = {},
                        browserHome = { modifier, _ ->
                            Box(modifier.testTag("browser-home"))
                        },
                        aiHost = {
                            TestAiHostSurface(harness)
                        },
                    )
                }
            }
        }
    }

    @Composable
    private fun TestAiHostSurface(harness: Harness) {
        val persistedDraft by rememberSaveable { mutableStateOf(harness.aiDraftText) }
        val tableScroll = rememberScrollState()
        val horizontalOwner = rememberAiContentHorizontalGestureOwner()
        harness.aiHorizontalScrollValue = tableScroll.value
        harness.aiDraftText = persistedDraft

        Box(
            modifier = Modifier
                .fillMaxSize()
                .testTag("ai-host-root")
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            if (event.changes.any { it.pressed && !it.previousPressed }) {
                                harness.aiHostRawPointerDowns += 1
                            }
                        }
                    }
                },
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp)
                        .testTag("ai-prose-drag-zone"),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(text = "AI_DRAFT:$persistedDraft")
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(80.dp)
                        .testTag("ai-action-button")
                        .clickable(role = Role.Button) {
                            harness.aiActionClicks += 1
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(text = "AI_SEND_ACTION")
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(120.dp)
                        .onPlaced(horizontalOwner::place)
                        .ownAiContentHorizontalGestureOnTouch(horizontalOwner, enabled = true)
                        .horizontalScroll(tableScroll)
                        .testTag("ai-wide-table"),
                ) {
                    Spacer(Modifier.width(1200.dp).height(120.dp))
                }
            }
        }
    }

    private fun tapRootAt(target: Offset) {
        rule.onRoot().performTouchInput {
            down(target)
            advanceEventTime(40L)
            up()
        }
        rule.waitForIdle()
    }

    private fun swipeRootHorizontally(
        startFractionX: Float,
        endFractionX: Float,
        fractionY: Float = 0.25f,
        durationMs: Long = 260L,
        steps: Int = 12,
    ) {
        val rootBounds = rule.onRoot().fetchSemanticsNode().boundsInRoot
        val y = rootBounds.top + rootBounds.height * fractionY
        val startX = rootBounds.left + rootBounds.width * startFractionX
        val endX = rootBounds.left + rootBounds.width * endFractionX
        val stepTime = (durationMs / steps).coerceAtLeast(16L)
        rule.onRoot().performTouchInput {
            down(Offset(startX, y))
            for (step in 1..steps) {
                advanceEventTime(stepTime)
                val fraction = step.toFloat() / steps.toFloat()
                moveTo(Offset(startX + (endX - startX) * fraction, y))
            }
            advanceEventTime(16L)
            up()
        }
        rule.waitForIdle()
    }

    @Test
    fun r01_rootCoordinateClicksOnSoftwareHomeReachTargetsWithoutAiHostInterception() {
        val harness = Harness()
        mountShell(harness)
        rule.waitForIdle()

        // 1. Tap browser windows button by real root coordinates
        val windowsCenter = rule.onNodeWithContentDescription("3 个浏览器窗口")
            .fetchSemanticsNode().boundsInRoot.center
        tapRootAt(windowsCenter)
        assertEquals("Windows button must fire once via root touch", 1, harness.openWindowsCount)
        assertEquals("Background AI host must receive zero pointer downs", 0, harness.aiHostRawPointerDowns)

        // 2. Tap attachment quick action by real root coordinates
        val attachCenter = rule.onNodeWithContentDescription("添加附件")
            .fetchSemanticsNode().boundsInRoot.center
        tapRootAt(attachCenter)
        assertEquals(listOf(AiHomeQuickAction.OPEN_ATTACHMENTS), harness.quickActions)
        assertEquals(0, harness.aiHostRawPointerDowns)

        val ctx = ApplicationProvider.getApplicationContext<Application>()
        val aiActionLabel = ctx.getString(R.string.kiyori_shell_ai_action)
        val aiHintText = ctx.getString(R.string.kiyori_shell_ai_hint)

        // 3. Tap Search/AI toggle to switch mode, then tap primary search frame
        val aiToggleCenter = rule.onNodeWithText(aiActionLabel)
            .fetchSemanticsNode().boundsInRoot.center
        tapRootAt(aiToggleCenter)
        val aiHintCenter = rule.onNodeWithText(aiHintText)
            .fetchSemanticsNode().boundsInRoot.center
        tapRootAt(aiHintCenter)
        assertEquals("Switching to AI mode and tapping frame must open AI home once", 1, harness.openAiHomeCount)
        assertEquals(SoftwareHomePage.AI_HOME, harness.shellState.softwareHomePage)
    }

    @Test
    fun r01_searchModeFrameOpensFullScreenWebSearchByRootTouch() {
        val harness = Harness()
        mountShell(harness)
        rule.waitForIdle()

        val ctx = ApplicationProvider.getApplicationContext<Application>()
        val searchHintText = ctx.getString(R.string.kiyori_shell_search_hint)
        val searchHintCenter = rule.onNodeWithText(searchHintText)
            .fetchSemanticsNode().boundsInRoot.center
        tapRootAt(searchHintCenter)
        assertEquals(KiyoriShellChild.FULL_SCREEN_WEB_SEARCH, harness.shellState.child)
        assertEquals(0, harness.aiHostRawPointerDowns)
    }

    @Test
    fun r02_r03_continuousSwipesBetweenMinusOneHomeAndAiPreserveDraftAndRecoverAfterCancel() {
        val harness = Harness()
        mountShell(harness)
        rule.waitForIdle()

        // HOME (1) -> swipe right -> MINUS_ONE (0)
        swipeRootHorizontally(startFractionX = 0.15f, endFractionX = 0.88f)
        assertEquals(SoftwareHomePage.MINUS_ONE, harness.shellState.softwareHomePage)

        // MINUS_ONE (0) -> swipe left -> HOME (1)
        swipeRootHorizontally(startFractionX = 0.88f, endFractionX = 0.15f)
        assertEquals(SoftwareHomePage.HOME, harness.shellState.softwareHomePage)

        // Short drag cancel (only 12% left) must settle back on HOME and leave clicks intact
        swipeRootHorizontally(startFractionX = 0.65f, endFractionX = 0.53f, durationMs = 450L)
        assertEquals(SoftwareHomePage.HOME, harness.shellState.softwareHomePage)
        val windowsCenter = rule.onNodeWithContentDescription("3 个浏览器窗口")
            .fetchSemanticsNode().boundsInRoot.center
        tapRootAt(windowsCenter)
        assertEquals(1, harness.openWindowsCount)

        // Quick drag left 25%, reverse back to origin and hold briefly before release -> settles back on HOME
        val rootBounds = rule.onRoot().fetchSemanticsNode().boundsInRoot
        val revY = rootBounds.top + rootBounds.height * 0.25f
        rule.onRoot().performTouchInput {
            down(Offset(rootBounds.left + rootBounds.width * 0.72f, revY))
            for (step in 1..6) {
                advanceEventTime(20L)
                moveTo(Offset(rootBounds.left + rootBounds.width * (0.72f - 0.04f * step), revY))
            }
            for (step in 1..6) {
                advanceEventTime(45L)
                moveTo(Offset(rootBounds.left + rootBounds.width * (0.48f + 0.04f * step), revY))
            }
            advanceEventTime(120L)
            up()
        }
        rule.waitForIdle()
        assertEquals(SoftwareHomePage.HOME, harness.shellState.softwareHomePage)

        // HOME (1) -> swipe left -> AI_HOME (2)
        swipeRootHorizontally(startFractionX = 0.88f, endFractionX = 0.12f)
        assertEquals(SoftwareHomePage.AI_HOME, harness.shellState.softwareHomePage)

        // AI_HOME is interactive and draft is preserved
        val aiButtonCenter = rule.onNodeWithTag("ai-action-button")
            .fetchSemanticsNode().boundsInRoot.center
        tapRootAt(aiButtonCenter)
        assertEquals(1, harness.aiActionClicks)
        assertEquals("unsent-ai-draft-42", harness.aiDraftText)

        // AI_HOME (2) -> swipe right on prose drag zone -> back to HOME (1)
        swipeRootHorizontally(startFractionX = 0.12f, endFractionX = 0.88f, fractionY = 0.10f)
        assertEquals(SoftwareHomePage.HOME, harness.shellState.softwareHomePage)

        // Immediately tapping Software Home after returning from AI must succeed on first tap
        tapRootAt(windowsCenter)
        assertEquals(2, harness.openWindowsCount)
    }

    @Test
    fun r04_wideTableInsideAiHostOwnsHorizontalDragWithoutSwitchingPager() {
        val harness = Harness()
        harness.shellState = KiyoriShellState().showSoftwareHomePage(SoftwareHomePage.AI_HOME)
        mountShell(harness)
        rule.waitForIdle()

        val tableBounds = rule.onNodeWithTag("ai-wide-table").fetchSemanticsNode().boundsInRoot
        val start = Offset(tableBounds.right - 20f, tableBounds.center.y)
        val end = Offset(tableBounds.left + 20f, tableBounds.center.y)
        rule.onRoot().performTouchInput {
            down(start)
            for (step in 1..10) {
                advanceEventTime(20L)
                val f = step / 10f
                moveTo(Offset(start.x + (end.x - start.x) * f, start.y))
            }
            advanceEventTime(16L)
            up()
        }
        rule.waitForIdle()

        assertEquals(SoftwareHomePage.AI_HOME, harness.shellState.softwareHomePage)
        assertTrue("Wide table must scroll horizontally", harness.aiHorizontalScrollValue > 0)
    }

    @Test
    fun r05_r06_settingsTabAndAiDrawerIsolateBackgroundAiWhilePreservingDraft() {
        val harness = Harness()
        harness.shellState = KiyoriShellState().showSoftwareHomePage(SoftwareHomePage.AI_HOME)
        mountShell(harness)
        rule.waitForIdle()

        // Switch to SETTINGS_HOME
        harness.shellState = harness.shellState.selectPrimary(PrimaryDestination.SETTINGS_HOME)
        rule.waitForIdle()
        val downBeforeSettingsTap = harness.aiHostRawPointerDowns

        // Tap center of screen while in Settings Home: AI host must receive zero touches
        val rootCenter = rule.onRoot().fetchSemanticsNode().boundsInRoot.center
        tapRootAt(rootCenter)
        assertEquals(downBeforeSettingsTap, harness.aiHostRawPointerDowns)
        assertEquals(0, harness.aiActionClicks)

        // Return to AI_HOME -> draft survives and tapping AI button works again
        harness.shellState = harness.shellState.showSoftwareHomePage(SoftwareHomePage.AI_HOME)
        rule.waitForIdle()
        assertEquals("unsent-ai-draft-42", harness.aiDraftText)
        val aiButtonCenter = rule.onNodeWithTag("ai-action-button")
            .fetchSemanticsNode().boundsInRoot.center
        tapRootAt(aiButtonCenter)
        assertEquals(1, harness.aiActionClicks)

        // Open download drawer overlay over AI_HOME -> tapping top scrim dismisses drawer without clicking AI underneath
        harness.shellState = harness.shellState.openDownloadDrawer()
        rule.waitForIdle()
        val rootBounds = rule.onRoot().fetchSemanticsNode().boundsInRoot
        tapRootAt(Offset(rootBounds.center.x, rootBounds.top + 32f))
        assertEquals("Tapping scrim must close download drawer", false, harness.shellState.isDownloadDrawerOpen)
        assertEquals("Scrim tap must not leak through to AI action button", 1, harness.aiActionClicks)

        // First tap after drawer closes must immediately hit AI button
        tapRootAt(aiButtonCenter)
        assertEquals(2, harness.aiActionClicks)
    }

    @Test
    fun r01_n08_switchingHomeModeToAiAndTappingPrimaryOpensAiOnceAndReturnRestoresHomeTouch() {
        val harness = Harness()
        mountShell(harness)
        rule.waitForIdle()

        val context = ApplicationProvider.getApplicationContext<Application>()
        val aiModeBounds = rule.onNodeWithText(context.getString(R.string.kiyori_shell_ai_action))
            .fetchSemanticsNode().boundsInRoot
        tapRootAt(aiModeBounds.center)

        val aiHintBounds = rule.onNodeWithText(context.getString(R.string.kiyori_shell_ai_hint))
            .fetchSemanticsNode().boundsInRoot
        tapRootAt(aiHintBounds.center)

        assertEquals(1, harness.openAiHomeCount)
        assertEquals(SoftwareHomePage.AI_HOME, harness.shellState.softwareHomePage)
        assertEquals("unsent-ai-draft-42", harness.aiDraftText)

        // Open Settings from AI, then navigate back to HOME: HOME touch must work on very first tap
        harness.shellState = harness.shellState.openSettings(KiyoriSettingsOrigin.AI_HOST)
        rule.waitForIdle()
        harness.shellState = harness.shellState.selectPrimary(PrimaryDestination.SOFTWARE_HOME)
        rule.waitForIdle()

        val aiDownsBeforeHomeTap = harness.aiHostRawPointerDowns
        val addBounds = rule.onNodeWithContentDescription(context.getString(R.string.add_attachment))
            .fetchSemanticsNode().boundsInRoot
        tapRootAt(addBounds.center)
        assertEquals(aiDownsBeforeHomeTap, harness.aiHostRawPointerDowns)
        assertEquals(listOf(AiHomeQuickAction.OPEN_ATTACHMENTS), harness.quickActions)
    }

    @Test
    fun r03_shortDragCancelAndImmediateTapStillHitsSoftwareHomeTarget() {
        val harness = Harness()
        mountShell(harness)
        rule.waitForIdle()

        val rootBounds = rule.onRoot().fetchSemanticsNode().boundsInRoot
        val dragY = rootBounds.top + rootBounds.height * 0.25f
        rule.onRoot().performTouchInput {
            down(Offset(rootBounds.center.x, dragY))
            advanceEventTime(16L)
            moveTo(Offset(rootBounds.center.x - 18f, dragY))
            advanceEventTime(16L)
            moveTo(Offset(rootBounds.center.x, dragY))
            advanceEventTime(16L)
            up()
        }
        rule.waitForIdle()

        assertEquals(SoftwareHomePage.HOME, harness.shellState.softwareHomePage)
        val context = ApplicationProvider.getApplicationContext<Application>()
        val searchHintBounds = rule.onNodeWithText(context.getString(R.string.kiyori_shell_search_hint))
            .fetchSemanticsNode().boundsInRoot
        tapRootAt(searchHintBounds.center)
        assertEquals(KiyoriShellChild.FULL_SCREEN_WEB_SEARCH, harness.shellState.child)
    }
}
