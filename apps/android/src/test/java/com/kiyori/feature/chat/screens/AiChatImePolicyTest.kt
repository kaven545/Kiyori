package com.kiyori.feature.chat.screens

import android.view.WindowManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AiChatImePolicyTest {
    @Test
    fun embeddedTerminalKeepsWindowFixedAndOwnsViewportInsets() {
        val policy = resolveAiChatImePolicy(
            shouldUseChatLocalImeHandling = false,
            showAiComputer = true,
        )

        assertEquals(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING, policy.requestedSoftInputMode)
        assertFalse(policy.useGlobalImePadding)
    }

    @Test
    fun agentChatKeepsItsExistingLocalImePolicy() {
        val policy = resolveAiChatImePolicy(
            shouldUseChatLocalImeHandling = true,
            showAiComputer = false,
        )

        assertEquals(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING, policy.requestedSoftInputMode)
        assertFalse(policy.useGlobalImePadding)
    }

    @Test
    fun regularScreensRetainGlobalImePaddingWithoutForcingWindowMode() {
        val policy = resolveAiChatImePolicy(
            shouldUseChatLocalImeHandling = false,
            showAiComputer = false,
        )

        assertNull(policy.requestedSoftInputMode)
        assertTrue(policy.useGlobalImePadding)
    }

    @Test
    fun externalGestureBlockedCoversDrawerTerminalDetailsWebViewAndInnerScroll() {
        // 默认纯聊天页未消费手势时放行外层软件首页 Pager
        assertFalse(
            resolveAiChatExternalGestureBlocked(
                chatScreenGestureConsumed = false,
                showChatHistorySelector = false,
                showAiComputer = false,
                showConversationDetails = false,
                showWebView = false,
            )
        )
        // 任一覆盖层展开或内部手势消费时均必须锁定外层 Pager，禁止误退软件首页
        assertTrue(resolveAiChatExternalGestureBlocked(chatScreenGestureConsumed = true))
        assertTrue(resolveAiChatExternalGestureBlocked(chatScreenGestureConsumed = false, showChatHistorySelector = true))
        assertTrue(resolveAiChatExternalGestureBlocked(chatScreenGestureConsumed = false, showAiComputer = true))
        assertTrue(resolveAiChatExternalGestureBlocked(chatScreenGestureConsumed = false, showConversationDetails = true))
        assertTrue(resolveAiChatExternalGestureBlocked(chatScreenGestureConsumed = false, showWebView = true))
        // 组合态同样保持拦截
        assertTrue(
            resolveAiChatExternalGestureBlocked(
                chatScreenGestureConsumed = true,
                showChatHistorySelector = true,
                showAiComputer = true,
                showConversationDetails = true,
                showWebView = true,
            )
        )
        // AI 页不在前台时必须自动释放手势锁，避免锁死软件首页 Pager
        assertFalse(
            resolveAiChatExternalGestureBlocked(
                chatScreenGestureConsumed = true,
                showChatHistorySelector = true,
                showAiComputer = true,
                showConversationDetails = true,
                showWebView = true,
                isCurrentScreen = false,
            )
        )
    }
}
