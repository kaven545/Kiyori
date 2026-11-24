package com.kiyori.feature.chat.components

import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Test

class ChatMessageTextSelectionTest {

    @Test
    fun resolveChatMessageMenuActions_aiReplyMatchesExactOrder() {
        val actions =
            resolveChatMessageMenuActions(
                sender = "ai",
                isHiddenUserMessage = false,
                isLoading = false,
                isStreamingMessage = false,
                hasReadableText = true,
            )

        assertEquals(
            listOf(
                ChatMessageActionId.COPY,
                ChatMessageActionId.SELECT_TEXT,
                ChatMessageActionId.REGENERATE,
                ChatMessageActionId.READ_ALOUD,
                ChatMessageActionId.EDIT,
                ChatMessageActionId.DELETE,
                ChatMessageActionId.REPLY,
                ChatMessageActionId.INSERT_SUMMARY,
                ChatMessageActionId.CREATE_BRANCH,
                ChatMessageActionId.INFO,
                ChatMessageActionId.MULTI_SELECT,
            ),
            actions.map { it.id },
        )
        assertTrue(actions.all { it.enabled })
        assertTrue(actions.first { it.id == ChatMessageActionId.DELETE }.isDestructive)
    }

    @Test
    fun resolveChatMessageMenuActions_userMessageMatchesParallelOrder() {
        val actions =
            resolveChatMessageMenuActions(
                sender = "user",
                isHiddenUserMessage = false,
                isLoading = false,
                isStreamingMessage = false,
                hasReadableText = true,
            )

        assertEquals(
            listOf(
                ChatMessageActionId.COPY,
                ChatMessageActionId.SELECT_TEXT,
                ChatMessageActionId.ROLLBACK,
                ChatMessageActionId.READ_ALOUD,
                ChatMessageActionId.EDIT,
                ChatMessageActionId.DELETE,
                ChatMessageActionId.REPLY,
                ChatMessageActionId.INSERT_SUMMARY,
                ChatMessageActionId.CREATE_BRANCH,
                ChatMessageActionId.INFO,
                ChatMessageActionId.MULTI_SELECT,
            ),
            actions.map { it.id },
        )
    }

    @Test
    fun resolveChatMessageMenuActions_hiddenUserMessageOmitsTextActions() {
        val actions =
            resolveChatMessageMenuActions(
                sender = "user",
                isHiddenUserMessage = true,
                isLoading = false,
                isStreamingMessage = false,
                hasReadableText = false,
            )

        assertEquals(
            listOf(
                ChatMessageActionId.ROLLBACK,
                ChatMessageActionId.DELETE,
                ChatMessageActionId.INSERT_SUMMARY,
                ChatMessageActionId.CREATE_BRANCH,
                ChatMessageActionId.INFO,
                ChatMessageActionId.MULTI_SELECT,
            ),
            actions.map { it.id },
        )
    }

    @Test
    fun resolveChatMessageMenuActions_disablesMutationsWhileLoadingOrStreaming() {
        val actions =
            resolveChatMessageMenuActions(
                sender = "ai",
                isHiddenUserMessage = false,
                isLoading = true,
                isStreamingMessage = true,
                hasReadableText = true,
            )
        val byId = actions.associateBy { it.id }

        assertTrue(byId.getValue(ChatMessageActionId.COPY).enabled)
        assertFalse(byId.getValue(ChatMessageActionId.SELECT_TEXT).enabled)
        assertFalse(byId.getValue(ChatMessageActionId.REGENERATE).enabled)
        assertFalse(byId.getValue(ChatMessageActionId.EDIT).enabled)
        assertFalse(byId.getValue(ChatMessageActionId.DELETE).enabled)
        assertFalse(byId.getValue(ChatMessageActionId.INSERT_SUMMARY).enabled)
        assertFalse(byId.getValue(ChatMessageActionId.CREATE_BRANCH).enabled)
        assertTrue(byId.getValue(ChatMessageActionId.INFO).enabled)
        assertTrue(byId.getValue(ChatMessageActionId.MULTI_SELECT).enabled)
    }

    @Test
    fun chatTextSelectionToolbarOffset_prefersAboveSelectionAndClampsHorizontally() {
        val offset =
            chatTextSelectionToolbarOffset(
                area = IntSize(width = 1080, height = 1800),
                menu = IntSize(width = 600, height = 100),
                anchorCenterXPx = 120,
                anchorTopYPx = 500,
                anchorBottomYPx = 620,
                topInsetPx = 120,
                bottomInsetPx = 200,
                marginPx = 20,
            )

        // X 贴左安全边距 20；Y 优先落在选区上方 (500 - 100 - 20 = 380)
        assertEquals(IntOffset(x = 20, y = 380), offset)
    }

    @Test
    fun chatTextSelectionToolbarOffset_fallsBackBelowSelectionWhenNearTop() {
        val offset =
            chatTextSelectionToolbarOffset(
                area = IntSize(width = 1080, height = 1800),
                menu = IntSize(width = 500, height = 100),
                anchorCenterXPx = 540,
                anchorTopYPx = 160,
                anchorBottomYPx = 260,
                topInsetPx = 120,
                bottomInsetPx = 200,
                marginPx = 20,
            )

        // 上方 (160 - 100 - 20 = 40) < safeTop (140)，回落到下方 (260 + 20 = 280)
        assertEquals(IntOffset(x = 290, y = 280), offset)
    }

    @Test
    fun chatTextSelectionToolbarOffset_clampsToSafeTopForFullScreenSelection() {
        val offset =
            chatTextSelectionToolbarOffset(
                area = IntSize(width = 1080, height = 1800),
                menu = IntSize(width = 500, height = 100),
                anchorCenterXPx = 540,
                anchorTopYPx = -200,
                anchorBottomYPx = 2200,
                topInsetPx = 120,
                bottomInsetPx = 200,
                marginPx = 20,
            )

        assertEquals(IntOffset(x = 290, y = 140), offset)
    }

    @Test
    fun fullSelectionToolbar_avoidsVisibleMessageBanner() {
        assertEquals(IntOffset(40, 198), chatTextSelectionToolbarOffset(
            area = IntSize(360, 640), menu = IntSize(280, 48),
            anchorCenterXPx = 180, anchorTopYPx = 188, anchorBottomYPx = 1200,
            topInsetPx = 60, bottomInsetPx = 100, marginPx = 10,
            bannerTopYPx = 64, bannerBottomYPx = 188,
        ))
    }

    @Test
    fun toolbar_usesSpaceAboveLowBannerAndIgnoresOffscreenBanner() {
        // 选区已低于可用区域，先贴底；贴底与状态栏冲突后使用状态栏上方的最近空位。
        assertEquals(IntOffset(40, 142), chatTextSelectionToolbarOffset(
            IntSize(360, 400), IntSize(280, 48), 180, 260, 900, 60, 100, 10, 200, 260,
        ))
        assertEquals(IntOffset(40, 70), chatTextSelectionToolbarOffset(
            IntSize(360, 400), IntSize(280, 48), 180, -300, 900, 60, 100, 10, -380, -320,
        ))
    }

    @Test
    fun toolbar_doesNotCoverExitOrInputWhenWindowHasNoSpace() {
        assertNull(chatTextSelectionToolbarOffset(
            IntSize(360, 180), IntSize(280, 48), 180, 100, 900, 60, 100, 10,
        ))
        assertNull(chatTextSelectionToolbarOffset(
            IntSize(360, 250), IntSize(280, 48), 180, 170, 900, 60, 60, 10, 60, 170,
        ))
    }

    @Test
    fun toolbar_neverIntersectsBannerAcrossScrollingAndFontSizes() {
        for (height in listOf(48, 72, 96)) {
            for (bannerTop in -200..600 step 20) {
                val bannerBottom = bannerTop + 60
                val offset = chatTextSelectionToolbarOffset(
                    IntSize(280, 500), IntSize(260, height), 140,
                    bannerBottom, bannerBottom + 900, 56, 100, 10, bannerTop, bannerBottom,
                ) ?: continue
                assertTrue(offset.y >= 66 && offset.y + height <= 390)
                assertTrue(offset.y + height + 10 <= bannerTop || offset.y >= bannerBottom + 10)
            }
        }
    }

    @Test
    fun appendQuotedSelectionToInput_formatsEmptyAndNonEmptyDrafts() {
        assertEquals("「量子纠缠」\n", appendQuotedSelectionToInput("", "  量子纠缠  "))
        assertEquals(
            "帮我解释一下\n「量子纠缠」\n",
            appendQuotedSelectionToInput("帮我解释一下  ", "量子纠缠"),
        )
        assertEquals("原草稿", appendQuotedSelectionToInput("原草稿", "   "))
    }
}
