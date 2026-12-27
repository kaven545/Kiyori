package com.kiyori.feature.chat

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.width
import com.ai.assistance.operit.data.model.AttachmentInfo
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriLightColorScheme
import com.kiyori.feature.chat.components.ChatHeader
import com.kiyori.feature.chat.components.ChatHeaderAction
import com.kiyori.feature.chat.components.style.input.common.KiyoriComposerAttachmentStrip
import com.kiyori.feature.chat.components.style.input.common.KiyoriComposerPrimaryMode
import com.kiyori.feature.chat.components.style.input.common.KiyoriComposerPrimarySendButton
import com.kiyori.feature.chat.components.style.input.common.KiyoriComposerStopButton
import com.kiyori.feature.chat.components.style.input.common.KiyoriComposerTextFieldZone
import com.kiyori.feature.chat.components.style.input.common.resolveKiyoriComposerCornerRadius
import com.kiyori.feature.chat.components.style.input.common.resolveKiyoriComposerMaxLines
import com.kiyori.feature.chat.components.style.input.common.resolveKiyoriComposerPrimaryMode
import com.kiyori.feature.chat.components.style.input.common.shouldShowKiyoriComposerFullscreenButton
import com.kiyori.feature.chat.screens.ChatToolbarActions
import com.kiyori.app.ai.navigation.LocalOpenBrowser
import com.kiyori.app.ai.navigation.LocalOpenMusicPlayer
import com.kiyori.app.ai.components.LocalKiyoriOpenFileManager
import com.kiyori.ui.components.KiyoriChatTopBar
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [35],
    application = android.app.Application::class,
    qualifiers = "zh-rCN-w320dp-h900dp-xhdpi",
)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AiHeaderAndComposerRefactorTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun floatingActionRemainsBottomEndThroughTooltip() {
        rule.setContent {
            MaterialTheme(colorScheme = KiyoriLightColorScheme) {
                Box(Modifier.size(240.dp)) {
                    com.kiyori.ui.components.KiyoriLiquidGlassFab(
                        icon = Icons.Outlined.History,
                        contentDescription = "回到最新",
                        onClick = {},
                        size = 44.dp,
                        modifier = Modifier.align(androidx.compose.ui.Alignment.BottomEnd).padding(12.dp),
                    )
                }
            }
        }
        val button = rule.onNodeWithContentDescription("回到最新")
            .assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        val bounds = button.getUnclippedBoundsInRoot()
        assertTrue(bounds.left >= 179.dp && bounds.top >= 179.dp)
        assertTrue(bounds.right <= 229.dp && bounds.bottom <= 229.dp)
    }

    @Test
    fun chatTopBarReservesThreeStableActionsAndRoutesToolsAtLargeFontScale() {
        val longTitle = "一段超过剩余宽度的对话标题"
        var title by mutableStateOf(longTitle)
        val clicks = mutableListOf<Int>()
        var labels = emptyList<String>()
        var tools = emptyList<String>()
        var reveal by mutableStateOf(false)
        var revealLabel = ""
        var cleared = 0
        rule.setContent {
            MaterialTheme(colorScheme = KiyoriLightColorScheme) {
                CompositionLocalProvider(
                    LocalDensity provides Density(2f, fontScale = 1.5f),
                    LocalOpenBrowser provides { clicks += 3 },
                    LocalKiyoriOpenFileManager provides { clicks += 4 },
                    LocalOpenMusicPlayer provides { clicks += 5 },
                ) {
                    labels = listOf(stringResource(R.string.menu), stringResource(R.string.ai_computer),
                        stringResource(R.string.conversation_details_title), stringResource(R.string.ks_more))
                    revealLabel = stringResource(R.string.chat_reveal_shortcuts)
                    tools = listOf(stringResource(R.string.kiyori_shell_browser_home),
                        stringResource(R.string.file_manager_title), stringResource(R.string.ks_music))
                    Box(Modifier.width(320.dp)) {
                        KiyoriChatTopBar(title, "自定义名称", onNavigate = { clicks += 0 }) {
                            ChatToolbarActions(false, false, false, true,
                                onComputer = { clicks += 1 }, onDetails = { clicks += 2 },
                                beforeNavigate = { cleared++ },
                                onRevealShortcuts = if (reveal) ({ reveal = false }) else null)
                        }
                    }
                }
            }
        }
        rule.onAllNodesWithText("自定义名称").assertCountEquals(0)
        val label = rule.onNodeWithText(longTitle).assertIsDisplayed().assertWidthIsAtLeast(96.dp).getUnclippedBoundsInRoot()
        var previousEnd = 0.dp
        labels.forEachIndexed { i, name ->
            val node = rule.onNodeWithContentDescription(name)
            node.assertIsDisplayed().assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
            val bounds = node.getUnclippedBoundsInRoot()
            assertTrue(bounds.left >= previousEnd && bounds.right <= 320.dp)
            if (i == 0) assertTrue(bounds.right <= label.left)
            if (i == 1) assertTrue(label.right <= bounds.left)
            previousEnd = bounds.right
            if (i < 3) node.performClick()
        }
        for (tool in tools) {
            rule.onNodeWithContentDescription(labels.last()).performClick()
            tools.forEach { rule.onNodeWithText(it).assertIsDisplayed().assertHeightIsAtLeast(48.dp) }
            rule.onNodeWithText(tool).performClick()
            rule.waitForIdle()
            rule.onNodeWithText(tool).assertDoesNotExist()
        }
        rule.runOnIdle {
            assertEquals((0..5).toList(), clicks)
            assertEquals(5, cleared)
            title = " "
        }
        rule.onNodeWithText("自定义名称").assertIsDisplayed()
        rule.runOnIdle { reveal = true }
        rule.onNodeWithContentDescription(labels.last()).performClick()
        rule.onNodeWithText(revealLabel).assertIsDisplayed().performClick()
        rule.runOnIdle { assertFalse(reveal) }
        rule.onNodeWithContentDescription(labels.last()).performClick()
        rule.onNodeWithText(revealLabel).assertDoesNotExist()
        rule.onNodeWithText(tools.first()).performClick()
        rule.onNodeWithContentDescription(labels.last()).assertIsDisplayed()
        rule.onAllNodesWithText(longTitle).assertCountEquals(0)
    }

    @Test
    fun compactRoleAndFourComposerButtonsFitBesideUsageRing() {
        val clicks = mutableListOf<Int>()
        rule.setContent {
            MaterialTheme(colorScheme = KiyoriLightColorScheme) {
                CompositionLocalProvider(LocalDensity provides Density(2f, fontScale = 1.5f)) {
                    Row(Modifier.width(320.dp).padding(horizontal = 8.dp)) {
                        ChatHeader(
                            showChatHistorySelector = true,
                            onToggleChatHistorySelector = { clicks += 0 },
                            onLaunchFloatingWindow = { clicks += 1 },
                            modifier = Modifier.weight(1f),
                            activeCharacterName = "完整的角色名称",
                            activeCharacterAvatarUri = null,
                            onCharacterClick = { clicks += 2 },
                        )
                        for (i in 3..4) {
                            ChatHeaderAction(Icons.Outlined.History, "入口$i", MaterialTheme.colorScheme.primary,
                                onClick = { clicks += i })
                        }
                        Box(Modifier.size(48.dp))
                    }
                }
            }
        }
        var end = 8.dp
        listOf(
            rule.onNodeWithTag("chat_header_history_button"),
            rule.onNodeWithTag("chat_header_pip_button"),
            rule.onNodeWithContentDescription("完整的角色名称"),
            rule.onNodeWithContentDescription("入口3"),
            rule.onNodeWithContentDescription("入口4"),
        ).forEach { node ->
            node.assertIsDisplayed().assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
            val bounds = node.getUnclippedBoundsInRoot()
            assertTrue(bounds.left >= end && bounds.right <= 264.dp)
            end = bounds.right
            node.performClick()
        }
        rule.runOnIdle { assertEquals((0..4).toList(), clicks) }
    }

    @Test
    fun `row 2 ChatHeader keeps original History PiP Character order and only removes plus new chat button`() {
        var historyClicks = 0
        var pipClicks = 0
        var characterClicks = 0
        var legacyNewChatClicks = 0

        rule.setContent {
            MaterialTheme(colorScheme = KiyoriLightColorScheme) {
                CompositionLocalProvider(LocalDensity provides Density(density = 2f, fontScale = 1.5f)) {
                    Box(
                        modifier = Modifier
                            .width(320.dp)
                            .padding(horizontal = 16.dp, vertical = 2.dp),
                    ) {
                        ChatHeader(
                            showChatHistorySelector = false,
                            onToggleChatHistorySelector = { historyClicks++ },
                            onLaunchFloatingWindow = { pipClicks++ },
                            isFloatingMode = false,
                            runningTaskCount = 2,
                            activeCharacterName = "城市规划与旅行助手长名称测试",
                            activeCharacterAvatarUri = null,
                            onCharacterClick = { characterClicks++ },
                            onNewChat = { legacyNewChatClicks++ },
                        )
                    }
                }
            }
        }

        // Only the + New Chat button to the right of the character switcher is removed
        rule.onAllNodesWithContentDescription("新建对话").assertCountEquals(0)

        val historyNode = rule.onNodeWithTag("chat_header_history_button")
        val pipNode = rule.onNodeWithTag("chat_header_pip_button")
        val characterNode = rule.onNodeWithTag("chat_header_character_switcher")

        historyNode.assertIsDisplayed().assertHeightIsAtLeast(44.dp)
        pipNode.assertIsDisplayed().assertWidthIsAtLeast(40.dp).assertHeightIsAtLeast(44.dp)
        characterNode.assertIsDisplayed().assertHeightIsAtLeast(48.dp)

        val historyBounds = historyNode.getUnclippedBoundsInRoot()
        val pipBounds = pipNode.getUnclippedBoundsInRoot()
        val characterBounds = characterNode.getUnclippedBoundsInRoot()

        // Preserve exact original left-to-right order: History -> PiP -> Character switcher
        assertTrue(historyBounds.right <= pipBounds.left)
        assertTrue(pipBounds.right <= characterBounds.left)
        assertTrue(abs(historyBounds.top.value - pipBounds.top.value) <= 4f)

        historyNode.performClick()
        pipNode.performClick()
        characterNode.performClick()
        rule.waitForIdle()

        assertEquals(1, historyClicks)
        assertEquals(1, pipClicks)
        assertEquals(1, characterClicks)
        assertEquals(0, legacyNewChatClicks)
    }

    @Test
    fun `row 2 ChatHeader keeps single-circle history button when running tasks under 2`() {
        var historyClicks = 0
        var pipClicks = 0
        var characterClicks = 0

        rule.setContent {
            MaterialTheme(colorScheme = KiyoriLightColorScheme) {
                Box(modifier = Modifier.width(320.dp)) {
                    ChatHeader(
                        showChatHistorySelector = false,
                        onToggleChatHistorySelector = { historyClicks++ },
                        onLaunchFloatingWindow = { pipClicks++ },
                        runningTaskCount = 0,
                        activeCharacterName = "旅行助手",
                        activeCharacterAvatarUri = null,
                        onCharacterClick = { characterClicks++ },
                    )
                }
            }
        }

        val historyNode = rule.onNodeWithTag("chat_header_history_button")
        val pipNode = rule.onNodeWithTag("chat_header_pip_button")
        val characterNode = rule.onNodeWithTag("chat_header_character_switcher")

        historyNode.assertIsDisplayed().assertWidthIsAtLeast(40.dp).assertHeightIsAtLeast(44.dp)
        pipNode.assertIsDisplayed().assertWidthIsAtLeast(40.dp).assertHeightIsAtLeast(44.dp)
        characterNode.assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        rule.onAllNodesWithContentDescription("新建对话").assertCountEquals(0)

        historyNode.performClick()
        pipNode.performClick()
        characterNode.performClick()
        rule.waitForIdle()

        assertEquals(1, historyClicks)
        assertEquals(1, pipClicks)
        assertEquals(1, characterClicks)
    }

    @Test
    fun `shared composer mode and geometry pure functions resolve expected thresholds`() {
        assertEquals(
            KiyoriComposerPrimaryMode.IDLE_MIC,
            resolveKiyoriComposerPrimaryMode(isProcessing = false, hasDraftOrAttachments = false),
        )
        assertEquals(
            KiyoriComposerPrimaryMode.READY_SEND,
            resolveKiyoriComposerPrimaryMode(isProcessing = false, hasDraftOrAttachments = true),
        )
        assertEquals(
            KiyoriComposerPrimaryMode.PROCESSING_STOP,
            resolveKiyoriComposerPrimaryMode(isProcessing = true, hasDraftOrAttachments = false),
        )
        assertEquals(
            KiyoriComposerPrimaryMode.PROCESSING_QUEUE_OR_STEER,
            resolveKiyoriComposerPrimaryMode(isProcessing = true, hasDraftOrAttachments = true),
        )

        assertFalse(shouldShowKiyoriComposerFullscreenButton("", measuredLineCount = 1))
        assertFalse(shouldShowKiyoriComposerFullscreenButton("简短对话", measuredLineCount = 1))
        assertTrue(shouldShowKiyoriComposerFullscreenButton("第一行\n第二行", measuredLineCount = 1))
        assertTrue(shouldShowKiyoriComposerFullscreenButton("折行文本", measuredLineCount = 2))
        assertTrue(shouldShowKiyoriComposerFullscreenButton("x".repeat(48), measuredLineCount = 1))

        assertEquals(6, resolveKiyoriComposerMaxLines(imeVisible = false, fontScale = 1.0f))
        assertEquals(2, resolveKiyoriComposerMaxLines(imeVisible = true, fontScale = 2.0f))
        assertEquals(24.dp, resolveKiyoriComposerCornerRadius(1.0f))
        assertTrue(resolveKiyoriComposerCornerRadius(0.5f) >= 22.dp)
        assertTrue(resolveKiyoriComposerCornerRadius(2.0f) <= 26.dp)
    }

    @Test
    fun `KiyoriComposerPrimarySendButton transitions between mic, send with long-press, stop, and queue`() {
        var mode by mutableStateOf(KiyoriComposerPrimaryMode.IDLE_MIC)
        var clicks = 0
        var longPresses = 0
        var stops = 0

        rule.setContent {
            MaterialTheme(colorScheme = KiyoriLightColorScheme) {
                Row {
                    if (mode == KiyoriComposerPrimaryMode.PROCESSING_QUEUE_OR_STEER) {
                        KiyoriComposerStopButton(onStop = { stops++ })
                    }
                    KiyoriComposerPrimarySendButton(
                        mode = mode,
                        onClick = { clicks++ },
                        onLongPressSendOptions = { longPresses++ },
                    )
                }
            }
        }

        // Empty -> Mic (no long-press send options)
        val primary = rule.onNodeWithTag("composer_primary_button")
        primary.assertIsDisplayed().assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        assertNull(primary.fetchSemanticsNode().config.getOrNull(SemanticsActions.OnLongClick))
        primary.performClick()
        rule.waitForIdle()
        assertEquals(1, clicks)

        // Text -> Send (supports click and long-press send options)
        mode = KiyoriComposerPrimaryMode.READY_SEND
        rule.waitForIdle()
        assertNotNull(primary.fetchSemanticsNode().config.getOrNull(SemanticsActions.OnLongClick))
        primary.performClick()
        primary.performTouchInput { longClick() }
        rule.waitForIdle()
        assertEquals(2, clicks)
        assertEquals(1, longPresses)

        // Loading + empty -> Stop
        mode = KiyoriComposerPrimaryMode.PROCESSING_STOP
        rule.waitForIdle()
        assertNull(primary.fetchSemanticsNode().config.getOrNull(SemanticsActions.OnLongClick))
        primary.performClick()
        rule.waitForIdle()
        assertEquals(3, clicks)

        // Loading + text -> Queue + sibling Stop button
        mode = KiyoriComposerPrimaryMode.PROCESSING_QUEUE_OR_STEER
        rule.waitForIdle()
        rule.onNodeWithTag("composer_stop_button").assertIsDisplayed().performClick()
        primary.performClick()
        rule.waitForIdle()
        assertEquals(1, stops)
        assertEquals(4, clicks)
    }

    @Test
    fun `KiyoriComposerAttachmentStrip renders attachments and invokes removal callback`() {
        val removedPaths = mutableListOf<String>()
        val attachments = listOf(
            AttachmentInfo(
                filePath = "/tmp/plan.md",
                fileName = "plan.md",
                mimeType = "text/markdown",
                fileSize = 512L,
            ),
            AttachmentInfo(
                filePath = "/tmp/notes.txt",
                fileName = "notes.txt",
                mimeType = "text/plain",
                fileSize = 128L,
            ),
        )

        rule.setContent {
            MaterialTheme(colorScheme = KiyoriLightColorScheme) {
                KiyoriComposerAttachmentStrip(
                    attachments = attachments,
                    onRemoveAttachment = { removedPaths += it },
                    onInsertAttachment = {},
                )
            }
        }

        rule.onNodeWithText("plan.md").assertIsDisplayed()
        rule.onNodeWithText("notes.txt").assertIsDisplayed()
        rule.onNodeWithContentDescription("删除附件: plan.md").performClick()
        rule.waitForIdle()

        assertEquals(listOf("/tmp/plan.md"), removedPaths)
    }

    @Test
    fun `KiyoriComposerTextFieldZone shows fullscreen button only when threshold is met`() {
        var showFullscreen by mutableStateOf(false)
        var fullscreenOpened = 0

        rule.setContent {
            MaterialTheme(colorScheme = KiyoriLightColorScheme) {
                KiyoriComposerTextFieldZone(
                    value = TextFieldValue(if (showFullscreen) "第一行\n第二行" else "短文本"),
                    onValueChange = {},
                    placeholderText = "输入问题",
                    enabled = true,
                    maxLines = 4,
                    enableEnterToSend = false,
                    onEnterSubmit = {},
                    onPreviewKeyEvent = { false },
                    focusRequester = FocusRequester(),
                    visualTransformation = VisualTransformation.None,
                    showFullscreenButton = showFullscreen,
                    onOpenFullscreen = { fullscreenOpened++ },
                    onTextLayout = {},
                )
            }
        }

        rule.onAllNodesWithContentDescription("全屏输入").assertCountEquals(0)

        showFullscreen = true
        rule.waitForIdle()
        rule.onNodeWithTag("composer_fullscreen_button")
            .assertIsDisplayed()
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        rule.waitForIdle()
        assertEquals(1, fullscreenOpened)
    }
}
