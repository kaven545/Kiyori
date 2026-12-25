package com.kiyori.feature.chat

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.kiyori.platform.services.core.ChatComposerDrafts
import com.kiyori.platform.services.core.StarterPromptApplyResult
import com.kiyori.platform.services.core.StarterPromptDraftMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P0 回归测试：空会话推荐卡不得覆盖用户未发送草稿、附件、提及或跨会话切换后的新对话。
 */
class ChatDraftProtectionTest {

    @Test
    fun `starter prompt fills blank draft and places cursor at end without auto sending`() {
        val drafts = ChatComposerDrafts()
        drafts.select("chat-empty")

        val result =
            drafts.applyStarterPrompt(
                expectedChatId = "chat-empty",
                prompt = "  帮我梳理本周任务  ",
            )

        assertEquals(StarterPromptApplyResult.FILLED, result)
        assertEquals("帮我梳理本周任务", drafts.current.value.text)
        assertEquals(TextRange("帮我梳理本周任务".length), drafts.current.value.selection)
    }

    @Test
    fun `starter prompt preserves existing unsent draft by default`() {
        val drafts = ChatComposerDrafts()
        drafts.select("chat-1")
        val existing = TextFieldValue("已经写了两百字的未发送草稿", TextRange(5))
        drafts.edit(existing)

        val result =
            drafts.applyStarterPrompt(
                expectedChatId = "chat-1",
                prompt = "覆盖推荐词",
                mode = StarterPromptDraftMode.FILL_IF_BLANK,
            )

        assertEquals(StarterPromptApplyResult.PRESERVED_EXISTING_DRAFT, result)
        assertEquals("已经写了两百字的未发送草稿", drafts.current.value.text)
        assertEquals(TextRange(5), drafts.current.value.selection)
    }

    @Test
    fun `starter prompt preserves blank text draft when attachments are already attached`() {
        val drafts = ChatComposerDrafts()
        drafts.select("chat-attached")

        val result =
            drafts.applyStarterPrompt(
                expectedChatId = "chat-attached",
                prompt = "帮我分析图片",
                mode = StarterPromptDraftMode.FILL_IF_BLANK,
                hasBlockingAttachments = true,
            )

        assertEquals(StarterPromptApplyResult.PRESERVED_EXISTING_DRAFT, result)
        assertEquals("", drafts.current.value.text)
    }

    @Test
    fun `stale starter click after switching chats never writes into new chat`() {
        val drafts = ChatComposerDrafts()
        drafts.select("chat-old")
        drafts.select("chat-new")
        drafts.edit(TextFieldValue("新会话草稿", TextRange(5)))

        val staleResult =
            drafts.applyStarterPrompt(
                expectedChatId = "chat-old",
                prompt = "旧会话迟到点击",
            )

        assertEquals(StarterPromptApplyResult.STALE_CHAT, staleResult)
        assertEquals("新会话草稿", drafts.current.value.text)
        assertEquals("", drafts.textFor("chat-old"))
    }

    @Test
    fun `stale starter click after switching to blank new chat is still rejected`() {
        val drafts = ChatComposerDrafts()
        drafts.select("chat-old")
        drafts.select("chat-new-blank")

        val staleResult =
            drafts.applyStarterPrompt(
                expectedChatId = "chat-old",
                prompt = "旧会话迟到点击",
            )

        assertEquals(StarterPromptApplyResult.STALE_CHAT, staleResult)
        assertEquals("", drafts.current.value.text)
    }

    @Test
    fun `explicit insert mode inserts at selection boundaries while preserving surrounding mentions`() {
        val drafts = ChatComposerDrafts()
        drafts.select("chat-mention")
        drafts.edit(TextFieldValue("@角色A 请看这段内容", TextRange(4, 4)))

        val result =
            drafts.applyStarterPrompt(
                expectedChatId = "chat-mention",
                prompt = "总结重点",
                mode = StarterPromptDraftMode.INSERT_AT_SELECTION,
            )

        assertEquals(StarterPromptApplyResult.INSERTED, result)
        assertEquals("@角色A 总结重点 请看这段内容", drafts.current.value.text)
        assertTrue(drafts.current.value.selection.collapsed)
    }

    @Test
    fun `explicit insert mode replaces active selection range cleanly`() {
        val drafts = ChatComposerDrafts()
        drafts.select("chat-replace")
        drafts.edit(TextFieldValue("帮我处理[占位]并输出", TextRange(4, 8)))

        val result =
            drafts.applyStarterPrompt(
                expectedChatId = "chat-replace",
                prompt = "季度报表",
                mode = StarterPromptDraftMode.INSERT_AT_SELECTION,
            )

        assertEquals(StarterPromptApplyResult.INSERTED, result)
        assertEquals("帮我处理 季度报表 并输出", drafts.current.value.text)
    }

    @Test
    fun `rapid repeated starter clicks do not duplicate content after first fill`() {
        val drafts = ChatComposerDrafts()
        drafts.select("chat-rapid")

        val first = drafts.applyStarterPrompt("chat-rapid", "推荐提示一")
        val second = drafts.applyStarterPrompt("chat-rapid", "推荐提示二")

        assertEquals(StarterPromptApplyResult.FILLED, first)
        assertEquals(StarterPromptApplyResult.PRESERVED_EXISTING_DRAFT, second)
        assertEquals("推荐提示一", drafts.current.value.text)
    }

    @Test
    fun `blank prompt is rejected without advancing draft version`() {
        val drafts = ChatComposerDrafts()
        drafts.select("chat-blank-prompt")
        val beforeVersion = drafts.version()

        val result = drafts.applyStarterPrompt("chat-blank-prompt", "   \n\t ")

        assertEquals(StarterPromptApplyResult.BLANK_PROMPT, result)
        assertEquals(beforeVersion, drafts.version())
        assertEquals("", drafts.current.value.text)
    }
}
