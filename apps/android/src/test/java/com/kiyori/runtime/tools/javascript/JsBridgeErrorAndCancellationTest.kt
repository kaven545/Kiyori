package com.kiyori.runtime.tools.javascript

import com.ai.assistance.operit.core.tools.StringResultData
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolResult
import com.kiyori.runtime.api.chat.enhance.ToolExecutionManager
import com.kiyori.runtime.tools.AIToolHandler
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.SupervisorJob
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.mockito.kotlin.any

class JsBridgeErrorAndCancellationTest {
    @Test
    fun `init runtime createUserFacingError constructs a real Error instance with data`() {
        val modules = buildInitRuntimeModules("/sdcard/Download/Kiyori", "/sdcard/Download/Kiyori/clean_on_exit")
        val script = modules.single { it.fileName == "quickjs/init/runtime-tool-call.js" }.source
        assertTrue(script.contains("var err = new Error(text);"))
        assertTrue(script.contains("err.data = detailData;"))
    }

    @Test
    fun `callToolAsync propagates ToolRuntimeContext and interrupts blocking tool when parentJob cancels`() {
        val started = CountDownLatch(1)
        val interrupted = CountDownLatch(1)
        val observedChatId = AtomicReference<String?>(null)
        val callbackCount = AtomicInteger(0)

        val toolHandler = mock(AIToolHandler::class.java)
        `when`(toolHandler.executeTool(any<AITool>())).thenAnswer {
            observedChatId.set(ToolExecutionManager.currentToolRuntimeContext()?.callerChatId)
            started.countDown()
            try {
                Thread.sleep(10_000L)
            } catch (e: InterruptedException) {
                interrupted.countDown()
                Thread.currentThread().interrupt()
                throw e
            }
            ToolResult(toolName = "run_ui_subagent", success = true, result = StringResultData("done"))
        }

        val parentJob = SupervisorJob()
        val runtimeContext = ToolExecutionManager.ToolRuntimeContext(
            callerChatId = "chat-audit-123",
            callerCardId = null,
        )

        JsNativeInterfaceDelegates.callToolAsync(
            toolHandler = toolHandler,
            callbackId = "cb-1",
            toolType = "default",
            toolName = "run_ui_subagent",
            paramsJson = """{"intent":"play latest video"}""",
            binaryDataRegistry = ConcurrentHashMap(),
            binaryHandlePrefix = "__bin__",
            binaryDataThreshold = 65536,
            sendToolResult = { _, _, _ -> callbackCount.incrementAndGet() },
            runtimeContext = runtimeContext,
            parentJob = parentJob,
        )

        assertTrue("Expected tool execution to start", started.await(3, TimeUnit.SECONDS))
        assertEquals("chat-audit-123", observedChatId.get())

        parentJob.cancel(CancellationException("user stopped chat"))
        assertTrue("Expected blocking tool thread to be interrupted on parentJob cancel", interrupted.await(3, TimeUnit.SECONDS))
        assertFalse(parentJob.isActive)
        assertEquals(0, callbackCount.get())
    }
}
