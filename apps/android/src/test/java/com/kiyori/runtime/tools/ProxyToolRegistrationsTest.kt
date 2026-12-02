package com.kiyori.runtime.tools

import com.ai.assistance.operit.core.tools.StringResultData
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolParameter
import com.ai.assistance.operit.data.model.ToolResult
import com.kiyori.data.preferences.ResolvedCharacterCardToolAccess
import com.kiyori.runtime.api.chat.enhance.ToolExecutionManager
import com.kiyori.runtime.tools.climode.CliToolModeSupport
import com.kiyori.runtime.tools.climode.ToolExposureMode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.doSuspendableAnswer
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

class ProxyToolRegistrationsTest {
    private val proxyNames = listOf("package_proxy", CliToolModeSupport.PROXY_TOOL_NAME)
    private val runtimeContext = ToolExecutionManager.ToolRuntimeContext(callerCardId = "role-fixture", toolExposureMode = ToolExposureMode.CLI)
    private fun invocation(proxy: String, target: String = "fixture:target", params: String = "{}") = AITool(
        proxy, listOf(ToolParameter("tool_name", target), ToolParameter("params", params))
    )

    private suspend fun fixture(action: suspend (ToolRegistrationTestFixture) -> Unit) {
        ToolRegistrationTestFixture().use {
            it.allowAccess()
            ToolRegistrationContext(it.handler, it.context).registerProxyTools()
            // This fixture installs only the proxy domain; missing targets must not initialize Android owners.
            (AIToolHandler::class.java.getDeclaredField("defaultToolsRegistered").apply { isAccessible = true }
                .get(it.handler) as java.util.concurrent.atomic.AtomicBoolean).set(true)
            ToolExecutionManager.withToolRuntimeContext(runtimeContext) { action(it) }
        }
    }

    @Test
    fun `both proxies forward every streamed result in order and remap target name`() = runBlocking {
        for (proxy in proxyNames) fixture { fixture ->
            val requested = mutableListOf<AITool>()
            val permissionChecks = mutableListOf<String>()
            val started = mutableListOf<String>()
            fixture.handler.addToolHook(object : AIToolHook {
                override fun onToolCallRequested(tool: AITool) { requested += tool }
                override fun onToolPermissionChecked(tool: AITool, granted: Boolean, reason: String?) {
                    assertTrue(granted)
                    permissionChecks += tool.name
                    assertNull(reason)
                }
                override fun onToolExecutionStarted(tool: AITool) { started += tool.name }
            })
            // Keep target execution different on the sync path so streaming cannot pass by calling invoke().
            fixture.handler.registerTool("fixture:target", executor = object : ToolExecutor {
                override fun invoke(tool: AITool): ToolResult = error("sync path must not run")
                override fun invokeAndStream(tool: AITool) = flow {
                    emit(ToolResult("internal-name", true, StringResultData("first")))
                    emit(ToolResult("another-name", false, StringResultData("second"), "target error"))
                }
            })
            val systemContext = listOf(
                ToolParameter("__operit_package_caller_name", " caller "),
                ToolParameter("__operit_package_chat_id", " chat "),
                ToolParameter("__operit_package_caller_card_id", " card "),
                ToolParameter("__operit_tool_session_id", " session "),
            )
            val tool = invocation(proxy).copy(parameters = invocation(proxy).parameters + systemContext)
            val stream = fixture.handler.executeToolAndStream(tool)
            assertTrue(requested.isEmpty())
            val results = stream.toList()
            assertEquals(listOf(
                ToolResult("fixture:target", true, StringResultData("first")),
                ToolResult("fixture:target", false, StringResultData("second"), "target error")
            ), results)
            assertEquals(listOf(proxy, "fixture:target"), requested.map { it.name })
            assertEquals(listOf(proxy, "fixture:target"), started)
            if (proxy == CliToolModeSupport.PROXY_TOOL_NAME) {
                assertEquals(listOf("fixture:target"), permissionChecks)
                verify(fixture.permissions).checkToolPermission(requested.last())
                verify(fixture.resolver).resolve("role-fixture", fixture.packageManager, null)
            } else {
                assertTrue(permissionChecks.isEmpty())
                verify(fixture.permissions, never()).checkToolPermission(any())
                verify(fixture.resolver, never()).resolve(anyOrNull(), any(), anyOrNull())
            }
            for (parameter in systemContext) {
                assertEquals(parameter.value.trim(), requested.last().parameters.single { it.name == parameter.name }.value)
            }
        }
    }

    @Test
    fun `cancelling either proxy cancels the underlying suspend action and runs finally`() = runBlocking {
        for (proxy in proxyNames) fixture { fixture ->
            val entered = CompletableDeferred<Unit>()
            val finished = CompletableDeferred<Unit>()
            fixture.handler.registerSuspendTool("fixture:target") {
                entered.complete(Unit)
                try { withTimeout(5_000) { awaitCancellation() } }
                finally { finished.complete(Unit) }
            }
            var emitted = false
            withTimeout(2_000) {
                val collector = launch { fixture.handler.executeToolAndStream(invocation(proxy)).collect { emitted = true } }
                entered.await()
                collector.cancelAndJoin()
                finished.await()
            }
            assertFalse(emitted)
        }
    }

    @Test
    fun `proxy cancellation also interrupts suspended role resolution and permission checks`() = runBlocking {
        for (stage in listOf("role", "permission")) fixture { fixture ->
            val proxy = CliToolModeSupport.PROXY_TOOL_NAME
            val entered = CompletableDeferred<Unit>()
            val finished = CompletableDeferred<Unit>()
            suspend fun waitUntilCancelled(): Nothing {
                entered.complete(Unit)
                try { withTimeout(5_000) { awaitCancellation() } }
                finally { finished.complete(Unit) }
            }
            if (stage == "role") {
                whenever(fixture.resolver.resolve(anyOrNull(), any(), anyOrNull())).doSuspendableAnswer { waitUntilCancelled() }
            } else {
                whenever(fixture.permissions.checkToolPermission(any())).doSuspendableAnswer { waitUntilCancelled() }
            }
            var executed = false
            var notified = false
            fixture.handler.registerSuspendTool("fixture:target") { executed = true; error("cancelled before execution") }
            fixture.handler.addToolHook(object : AIToolHook {
                override fun onToolPermissionChecked(tool: AITool, granted: Boolean, reason: String?) { notified = true }
            })
            withTimeout(2_000) {
                val collector = launch { fixture.handler.executeToolAndStream(invocation(proxy)).collect() }
                entered.await()
                collector.cancelAndJoin()
                finished.await()
            }
            assertFalse(executed)
            assertFalse(notified)
        }
    }

    @Test
    fun `target stream exception propagates after intermediate result`() = runBlocking {
        for (proxy in proxyNames) fixture { fixture ->
            val failure = IllegalStateException("target failed")
            fixture.handler.registerTool("fixture:target", executor = object : ToolExecutor {
                override fun invoke(tool: AITool): ToolResult = error("sync path must not run")
                override fun invokeAndStream(tool: AITool) = flow {
                    emit(ToolResult("internal", true, StringResultData("progress")))
                    throw failure
                }
            })
            val results = mutableListOf<ToolResult>()
            val actual = try {
                fixture.handler.executeToolAndStream(invocation(proxy)).collect { results += it }
                null
            } catch (error: IllegalStateException) { error }
            assertSame(failure, actual)
            assertEquals(listOf(ToolResult("fixture:target", true, StringResultData("progress"))), results)
        }
    }

    @Test
    fun `parameter errors retain exact results on sync and streaming paths`() = runBlocking {
        for (proxy in proxyNames) fixture { fixture ->
            val valid = invocation(proxy)
            val cases = listOf(
                AITool(proxy) to "Exactly one tool_name parameter is required",
                valid.copy(parameters = valid.parameters + ToolParameter("tool_name", "duplicate")) to "Exactly one tool_name parameter is required",
                invocation(proxy, " ") to "Missing required parameter: tool_name",
                valid.copy(parameters = listOf(ToolParameter("tool_name", "fixture:target"))) to "Exactly one params parameter is required",
                valid.copy(parameters = valid.parameters + ToolParameter("params", "{}")) to "Exactly one params parameter is required",
                invocation(proxy, params = " ") to "params must be a valid JSON object",
                invocation(proxy, params = "[]") to "params must be a valid JSON object",
                valid.copy(parameters = valid.parameters + ToolParameter("unexpected", "1")) to
                    "Unexpected parameters: unexpected. Only tool_name, params, and supported system context parameters are allowed",
                invocation(proxy, proxy) to if (proxy == "package_proxy") "tool_name must use packageName:toolName format" else
                    "Hidden target tool '$proxy' is reserved and cannot be called through proxy."
            )
            for ((tool, message) in cases) {
                val expected = ToolResult(proxy, false, StringResultData(""), message)
                assertEquals(expected, fixture.handler.executeTool(tool))
                assertEquals(listOf(expected), fixture.handler.executeToolAndStream(tool).toList())
            }
            verify(fixture.permissions, never()).checkToolPermission(any())
        }
    }

    @Test
    fun `CLI mode gate and reserved targets retain exact errors`() = runBlocking {
        fixture { fixture ->
            for (target in listOf("search", "proxy", "package_proxy")) {
                val tool = invocation("proxy", target)
                assertEquals(listOf(ToolResult("proxy", false, StringResultData(""),
                    "Hidden target tool '$target' is reserved and cannot be called through proxy.")), fixture.handler.executeToolAndStream(tool).toList())
            }
            ToolExecutionManager.withToolRuntimeContext(null) {
                val expected = ToolResult("proxy", false, StringResultData(""), "This tool is only available in CLI tool mode.")
                assertEquals(expected, fixture.handler.executeTool(invocation("proxy")))
                assertEquals(listOf(expected), fixture.handler.executeToolAndStream(invocation("proxy")).toList())
            }
        }
    }

    @Test
    fun `permission rejection preserves error and callback without invoking target`() = runBlocking {
        fixture { fixture ->
            val proxy = CliToolModeSupport.PROXY_TOOL_NAME
            var executed = false
            val checks = mutableListOf<Pair<Boolean, String?>>()
            fixture.handler.addToolHook(object : AIToolHook {
                override fun onToolPermissionChecked(tool: AITool, granted: Boolean, reason: String?) {
                    assertEquals("fixture:target", tool.name)
                    checks += granted to reason
                }
            })
            fixture.handler.registerSuspendTool("fixture:target") { executed = true; error("denied target must not execute") }
            whenever(fixture.permissions.checkToolPermission(any())).thenReturn(false)
            assertEquals(listOf(ToolResult("fixture:target", false, StringResultData(""), "User cancelled the tool execution.")),
                fixture.handler.executeToolAndStream(invocation(proxy)).toList())
            assertEquals(listOf(false to "User cancelled the tool execution."), checks)
            assertFalse(executed)
        }
    }

    @Test
    fun `role denial and unavailable target preserve target named errors`() = runBlocking {
        fixture { fixture ->
            val proxy = CliToolModeSupport.PROXY_TOOL_NAME
            assertEquals(listOf(ToolResult("fixture:target", false, StringResultData(""),
                "Hidden target tool 'fixture:target' is unavailable. Use 'search' first to discover a valid hidden tool name and params.")),
                fixture.handler.executeToolAndStream(invocation(proxy)).toList())
            whenever(fixture.resolver.resolve(anyOrNull(), any(), anyOrNull())).thenReturn(
                ResolvedCharacterCardToolAccess(true, emptyMap(), emptySet(), emptySet(), emptySet(), false, false)
            )
            assertEquals(listOf(ToolResult("fixture:target", false, StringResultData(""),
                "The current role card is not allowed to access this hidden tool.")), fixture.handler.executeToolAndStream(invocation(proxy)).toList())
        }
    }

    @Test
    fun `sync proxy uses sync target once and keeps package direct delegation semantics`() = runBlocking {
        for (proxy in proxyNames) fixture { fixture ->
            val calls = mutableListOf<AITool>()
            val lifecycle = mutableListOf<String>()
            fixture.handler.addToolHook(object : AIToolHook {
                override fun onToolCallRequested(tool: AITool) { lifecycle += tool.name }
            })
            fixture.handler.registerTool("fixture:target", executor = { tool ->
                calls += tool
                ToolResult("internal", false, StringResultData("sync"), "sync error")
            })
            assertEquals(ToolResult("fixture:target", false, StringResultData("sync"), "sync error"),
                fixture.handler.executeTool(invocation(proxy, params = "{\"__operit_package_chat_id\":\"inner\"}").copy(
                    parameters = invocation(proxy, params = "{\"__operit_package_chat_id\":\"inner\"}").parameters +
                        ToolParameter("__operit_package_chat_id", "outer")
                )))
            assertEquals(1, calls.size)
            assertEquals("inner", calls.single().parameters.single { it.name == "__operit_package_chat_id" }.value)
            assertEquals(listOf(proxy, "fixture:target"), lifecycle)
            // Mockito verification returns null for suspend Boolean methods; inspect calls without unboxing it.
            val permissionCalls = org.mockito.Mockito.mockingDetails(fixture.permissions).invocations
                .filter { it.method.name == "checkToolPermission" }
            assertEquals(if (proxy == "package_proxy") 0 else 1, permissionCalls.size)
            if (proxy != "package_proxy") assertEquals(calls.single(), permissionCalls.single().arguments.first())
        }
    }
}
