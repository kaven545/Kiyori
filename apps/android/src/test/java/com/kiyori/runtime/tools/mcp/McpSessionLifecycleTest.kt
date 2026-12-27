package com.kiyori.runtime.tools.mcp

import android.content.Context
import com.ai.assistance.operit.data.model.AITool
import com.kiyori.data.mcp.plugins.MCPBridgeClient
import com.kiyori.data.mcp.plugins.McpCallLease
import com.kiyori.platform.logging.KiyoriLogger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.MockedStatic
import org.mockito.Mockito

class McpSessionLifecycleTest {
    private val context = Mockito.mock(Context::class.java) { invocation ->
        if (invocation.method.name == "getString") "localized error"
        else Mockito.RETURNS_DEFAULTS.answer(invocation)
    }
    private val tool = AITool("service:write", emptyList())
    private val commands = mutableListOf<String>()
    private lateinit var logs: MockedStatic<KiyoriLogger>

    @Before fun setUp() {
        logs = Mockito.mockStatic(KiyoriLogger::class.java)
    }

    @After fun tearDown() {
        logs.close()
    }

    private fun client(
        dispatcher: CoroutineDispatcher,
        respond: suspend (String) -> JSONObject? = { success(it) },
    ) = MCPBridgeClient(context, "service", { command ->
        val kind = command.getString("command")
        commands += kind
        respond(kind)
    }, dispatcher)

    private fun success(kind: String): JSONObject {
        val result = when (kind) {
            "list" -> JSONObject().put("active", true).put("ready", true).put(
                "services", JSONArray().put(JSONObject().put("name", "service").put("active", true).put("ready", true))
            )
            "listtools" -> JSONObject().put("tools", JSONArray().put(JSONObject().put("name", "write")))
            "toolcall" -> JSONObject()
            else -> error("Unexpected bridge command: $kind")
        }
        return JSONObject().put("success", true).put("result", result)
    }

    @Test fun replacementDuringStatusOrSchemaNeverConsultsTheNewClient() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        for (checkpoint in listOf("list", "listtools")) {
            commands.clear()
            val entered = CompletableDeferred<Unit>()
            val resume = CompletableDeferred<Unit>()
            val old = client(dispatcher) { kind ->
                if (kind == checkpoint && commands.size > 1) {
                    entered.complete(Unit)
                    resume.await()
                }
                success(kind)
            }
            var creations = 0
            val manager = MCPManager { if (++creations == 1) old else client(dispatcher) }
            manager.registerServer("service", "mcp://old")
            val executor = MCPToolExecutor(context, manager)
            val pending = async { executor.invokeSuspend(tool) }
            entered.await()
            assertEquals(1, manager.activeCallCount("service"))
            manager.unregisterServer("service")
            manager.registerServer("service", "mcp://new")
            resume.complete(Unit)
            val rejected = pending.await()
            assertFalse(rejected.success)
            assertEquals(McpCallLease.EXPIRED, rejected.error)
            assertEquals(1, creations)
            assertEquals(listOf("list", "list", "listtools").take(if (checkpoint == "list") 2 else 3), commands)
            assertEquals(0, manager.activeCallCount("service"))
            assertTrue(executor.invokeSuspend(tool).success)
            assertEquals(2, creations)
            assertEquals(1, commands.count { it == "toolcall" })
        }
    }

    @Test fun shutdownBetweenDispatcherHandoffAndSendPreventsImplicitReconnect() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val manager = MCPManager { client(dispatcher) }
        manager.registerServer("service", "mcp://service")
        val response = manager.withToolSession("service", "write") { lease ->
            coroutineScope {
                lease.client.getTools()
                // 已进入 callTool，实际命令仍在另一个 dispatcher 上等待。
                val submission = async(start = CoroutineStart.UNDISPATCHED) {
                    lease.client.callTool("write", JSONObject())
                }
                manager.shutdown()
                requireNotNull(submission.await())
            }
        }
        assertFalse(requireNotNull(response).getBoolean("success"))
        assertEquals(listOf("list", "listtools"), commands)
        assertEquals(0, manager.activeCallCount("service"))
        assertTrue(MCPToolExecutor(context, manager).invokeSuspend(tool).success)
        assertEquals(1, commands.count { it == "toolcall" })
    }

    @Test fun onlyTheBorrowedMethodCanConsumeTheSingleSubmission() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val manager = MCPManager { client(dispatcher) }
        manager.registerServer("service", "mcp://service")
        manager.withToolSession("service", "write") { lease ->
            suspend fun submit(method: String) =
                requireNotNull(lease.client.callTool(method, JSONObject())).getBoolean("success")
            assertFalse(submit("other"))
            assertTrue(submit("write"))
            assertFalse(submit("write"))
        }
        assertEquals(listOf("list", "toolcall"), commands)
        assertEquals(0, manager.activeCallCount("service"))
    }

    @Test fun aReconnectedInstanceCannotSubmitWithAnEarlierSchema() = runTest {
        val entered = CompletableDeferred<Unit>()
        val resume = CompletableDeferred<Unit>()
        val shared = client(StandardTestDispatcher(testScheduler)) { kind ->
            if (kind == "listtools") {
                entered.complete(Unit)
                resume.await()
            }
            success(kind)
        }
        val manager = MCPManager { shared }
        manager.registerServer("service", "mcp://service")
        val executor = MCPToolExecutor(context, manager)
        val pending = async { executor.invokeSuspend(tool) }
        entered.await()
        shared.disconnect()
        assertSame(shared, manager.getOrCreateClientSuspend("service"))
        resume.complete(Unit)
        assertFalse(pending.await().success)
        assertEquals(listOf("list", "list", "listtools", "list"), commands)
        assertEquals(0, manager.activeCallCount("service"))
        assertTrue(executor.invokeSuspend(tool).success)
    }

    @Test fun cancelledHandshakeWaiterReturnsOnlyItsOwnBorrow() = runTest {
        val entered = CompletableDeferred<Unit>()
        val resume = CompletableDeferred<Unit>()
        val dispatcher = StandardTestDispatcher(testScheduler)
        val manager = MCPManager {
            client(dispatcher) { kind ->
                if (commands.size == 1) {
                    entered.complete(Unit)
                    resume.await()
                }
                success(kind)
            }
        }
        manager.registerServer("service", "mcp://service")
        val executor = MCPToolExecutor(context, manager)
        val first = async { executor.invokeSuspend(tool) }
        entered.await()
        val waiter = async(start = CoroutineStart.UNDISPATCHED) { executor.invokeSuspend(tool) }
        assertEquals(2, manager.activeCallCount("service"))
        waiter.cancelAndJoin()
        assertTrue(waiter.isCancelled)
        assertEquals(1, manager.activeCallCount("service"))
        resume.complete(Unit)
        assertTrue(first.await().success)
        assertEquals(0, manager.activeCallCount("service"))
        assertEquals(listOf("list", "list", "listtools", "toolcall"), commands)
    }

    @Test fun firstResponseOrUnknownOutcomeSurvivesShutdownWithoutReplay() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        for (lost in listOf(false, true)) {
            commands.clear()
            val sent = CompletableDeferred<Unit>()
            val resume = CompletableDeferred<Unit>()
            val manager = MCPManager {
                client(dispatcher) { kind ->
                    if (kind == "toolcall") {
                        sent.complete(Unit)
                        resume.await()
                    }
                    if (lost && kind == "toolcall") null else success(kind)
                }
            }
            manager.registerServer("service", "mcp://service")
            val pending = async { MCPToolExecutor(context, manager).invokeSuspend(tool) }
            sent.await()
            manager.shutdown()
            assertEquals(1, manager.activeCallCount("service"))
            resume.complete(Unit)
            assertEquals(!lost, pending.await().success)
            assertEquals(0, manager.activeCallCount("service"))
            assertEquals(listOf("list", "list", "listtools", "toolcall"), commands)
        }
    }
}
