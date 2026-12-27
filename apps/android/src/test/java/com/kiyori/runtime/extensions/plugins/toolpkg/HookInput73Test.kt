package com.kiyori.runtime.extensions.plugins.toolpkg

import android.content.Context
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.tools.packTool.ToolPkgContainerRuntime
import com.ai.assistance.operit.core.tools.packTool.ToolPkgFunctionHookRuntime
import com.kiyori.feature.chat.components.style.input.common.ChatInputEvents
import com.kiyori.feature.chat.components.style.input.common.ChatInputHook
import com.kiyori.feature.chat.components.style.input.common.ChatInputHookContext
import com.kiyori.feature.chat.components.style.input.common.ChatInputHookRegistry
import com.kiyori.feature.chat.components.style.input.common.ChatInputHookResult
import com.kiyori.feature.chat.components.style.input.common.ChatInputSubmitActions
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

class HookInput73Test {
    private val context = mock<Context>()
    private val budget = mock<ToolPkgHookExecutionBudget>().apply {
        whenever(remainingMillis()).thenReturn(500L)
    }

    private fun container(name: String, vararg ids: String): ToolPkgContainerRuntime {
        val runtime = mock<ToolPkgContainerRuntime>()
        whenever(runtime.packageName).thenReturn(name)
        whenever(runtime.chatInputHooks).thenReturn(ids.map { ToolPkgFunctionHookRuntime(it, "onInput") })
        return runtime
    }

    private val hooks = ToolPkgChatInputHookBridge.orderedHooks(
        listOf(container("z", "b", "a"), container("a", "c"))
    )

    private fun input(source: String) = ChatInputHookContext(
        context, ChatInputEvents.SUBMIT_REQUESTED, chatId = "chat", text = "甲",
        hasAttachments = true, attachmentCount = 1, submitSource = source
    )

    private suspend fun submit(
        source: String,
        following: MutableList<ChatInputHookContext>,
        invoke: (String, ChatInputHookContext) -> String?,
    ): ChatInputHookResult {
        val bridge = object : ChatInputHook {
            override val id = "test-73-bridge"

            override suspend fun onEvent(context: ChatInputHookContext) =
                ToolPkgChatInputHookBridge.Bridge.dispatch(context, hooks, budget) { hook, current, _ ->
                    Result.success(invoke(hook.hookId, current))
                }
        }
        val observer = object : ChatInputHook {
            override val id = "test-73-observer"

            override suspend fun onEvent(context: ChatInputHookContext): ChatInputHookResult {
                following.add(context)
                return ChatInputHookResult(ChatInputSubmitActions.ALLOW)
            }
        }
        ChatInputHookRegistry.register(bridge)
        ChatInputHookRegistry.register(observer)
        try {
            return ChatInputHookRegistry.dispatchSubmitRequested(input(source))
        } finally {
            ChatInputHookRegistry.unregister(observer.id)
            ChatInputHookRegistry.unregister(bridge.id)
        }
    }

    @Test fun replaceThenAllowReachesNextHostHookOnceForSendAndQueue() = runTest {
        for (source in listOf("send", "queue")) {
            val calls = mutableListOf<Pair<String, String>>()
            val following = mutableListOf<ChatInputHookContext>()
            val result = submit(source, following) { id, current ->
                calls.add(id to current.text)
                when (id) {
                    "a" -> """{"action":"replace","text":"乙稿"}"""
                    "b" -> """{"action":"allow"}"""
                    else -> null
                }
            }
            assertEquals(listOf("a" to "甲", "b" to "乙稿", "c" to "乙稿"), calls)
            assertEquals(input(source).copy(text = "乙稿", selectionStart = 2, selectionEnd = 2), following.single())
            assertEquals(ChatInputSubmitActions.ALLOW, result.action)
            assertEquals("乙稿", result.text)
        }
    }

    @Test fun replaceUsesLastValidTextAndPreservesAnExplicitEmptyReplacement() = runTest {
        val following = mutableListOf<ChatInputHookContext>()
        val result = submit("send", following) { id, _ ->
            when (id) {
                "a" -> "\"first\""
                "b" -> """{"action":"replace","text":""}"""
                else -> """{"action":"replace"}"""
            }
        }
        assertEquals("", result.text)
        assertEquals(input("send").copy(text = ""), following.single())
    }

    @Test fun replaceIgnoresNonStringPayloadsWithoutMovingSelectionOrLosingPriorText() = runTest {
        val following = mutableListOf<ChatInputHookContext>()
        val invalid = """{"action":"replace","text":123}"""
        val original = submit("send", following) { _, _ -> invalid }
        assertEquals("甲", original.text)
        assertEquals(input("send"), following.single())

        following.clear()
        val rewritten = submit("queue", following) { id, _ ->
            if (id == "a") """{"text":"保留"}""" else invalid
        }
        assertEquals("保留", rewritten.text)
        assertEquals(input("queue").copy(text = "保留", selectionStart = 2, selectionEnd = 2), following.single())
    }

    @Test fun replaceThenBlockOrConsumeStopsLaterPluginAndHostDelivery() = runTest {
        for (source in listOf("send", "queue")) {
            for (action in listOf(ChatInputSubmitActions.BLOCK, ChatInputSubmitActions.CONSUME)) {
                val calls = mutableListOf<String>()
                val following = mutableListOf<ChatInputHookContext>()
                val result = submit(source, following) { id, _ ->
                    calls.add(id)
                    if (id == "a") "\"乙\"" else """{"action":"$action","message":"stop","clearInput":true}"""
                }
                assertEquals(listOf("a", "b"), calls)
                assertTrue(following.isEmpty())
                assertEquals(action, result.action)
                assertEquals("stop", result.message)
                assertTrue(result.clearInput)
            }
        }
    }

    @Test fun replaceSurvivesDeadlineWithNotice() = runTest {
        whenever(budget.remainingMillis()).thenReturn(500L).thenReturn(null)
        whenever(context.getString(R.string.toolpkg_hook_timeout_continue_sending_with_plugin, "z:b"))
            .thenReturn("timeout")
        val following = mutableListOf<ChatInputHookContext>()
        val result = submit("queue", following) { _, _ -> "\"乙\"" }
        assertEquals("乙", following.single().text)
        assertEquals("乙", result.text)
        assertEquals("timeout", result.noticeMessage)
    }

    @Test fun approvalAloneDoesNotResetSelectionAndNotificationsIgnoreReplacements() = runTest {
        val following = mutableListOf<ChatInputHookContext>()
        val result = submit("send", following) { _, _ -> """{"action":"allow","text":"ignored"}""" }
        assertEquals(input("send"), following.single())
        assertEquals("甲", result.text)
        for (event in listOf(ChatInputEvents.INPUT_CHANGED, ChatInputEvents.SUBMITTED)) {
            val notification = input("send").copy(eventName = event)
            assertNull(ToolPkgChatInputHookBridge.Bridge.dispatch(notification, hooks, budget) { _, _, _ ->
                Result.success("\"ignored\"")
            })
        }
    }
}
