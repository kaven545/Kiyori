package com.kiyori.runtime.api.chat.enhance

import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolInvocation
import com.ai.assistance.operit.data.model.ToolParameter
import com.kiyori.runtime.tools.climode.CliToolModeSupport
import com.kiyori.runtime.tools.climode.ToolExposureMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ToolInvocationPermissionTest {
    private fun invocation(raw: String) = ToolInvocation(
        tool = AITool(name = "read_file_full"),
        rawText = raw,
        responseLocation = IntRange.EMPTY,
    )

    @Test fun `model denial text or filename never authorizes a forbidden tool`() = runBlocking {
        for (raw in listOf("", "deny_tool", "<deny_tool/>", "<param>notes/deny_tool.txt</param>")) {
            val request = invocation(raw)
            var checked = 0
            val observed = mutableListOf<Boolean>()
            val (granted, result) = ToolExecutionManager.checkInvocationPermission(request, checker = { actual ->
                checked++
                assertSame(request.tool, actual)
                false
            }, observed = { _, approved, _ -> observed.add(approved) })
            assertFalse(granted)
            assertNotNull(result)
            assertFalse(result!!.success)
            assertEquals(1, checked)
            assertEquals(listOf(false), observed)
        }
    }

    @Test fun `approval checks resolved target rather than public proxy`() = runBlocking {
        val proxy = ToolInvocation(AITool(name = "package_proxy", parameters =
            listOf(ToolParameter("tool_name", "terminal:run"), ToolParameter("params", "{}"))),
            "deny_tool", IntRange.EMPTY)
        val (granted, result) = ToolExecutionManager.checkInvocationPermission(proxy, checker = {
            assertEquals("terminal:run", it.name)
            true
        })
        assertTrue(granted)
        assertNull(result)
    }

    @Test fun `invalid proxy target parameters fail before requesting approval`() = runBlocking {
        val proxy = ToolInvocation(AITool(name = "package_proxy", parameters =
            listOf(ToolParameter("tool_name", "terminal:run"))), "deny_tool", IntRange.EMPTY)
        val (granted, result) = ToolExecutionManager.checkInvocationPermission(proxy, checker = {
            fail("Malformed target must not request approval")
            true
        })
        assertFalse(granted)
        assertNotNull(result)
    }

    @Test fun `public CLI search remains explicit and full exposure still requires approval`() = runBlocking {
        val search = ToolInvocation(AITool(name = CliToolModeSupport.SEARCH_TOOL_NAME),
            "deny_tool", IntRange.EMPTY)
        val cli = ToolExecutionManager.checkInvocationPermission(search, ToolExposureMode.CLI, checker = {
            fail("Public CLI catalog search does not execute the discovered tool")
            false
        })
        assertTrue(cli.first)
        assertNull(cli.second)
        var checked = false
        val full = ToolExecutionManager.checkInvocationPermission(search, ToolExposureMode.FULL, checker = {
            checked = true
            false
        })
        assertTrue(checked)
        assertFalse(full.first)
    }

    @Test fun `permission failure or cancellation cannot become approval`() {
        assertThrows(IllegalStateException::class.java) {
            runBlocking { ToolExecutionManager.checkInvocationPermission(invocation("deny_tool"), checker = {
                throw IllegalStateException("permission store failure")
            }) }
        }
        assertThrows(CancellationException::class.java) {
            runBlocking { ToolExecutionManager.checkInvocationPermission(invocation("deny_tool"), checker = {
                throw CancellationException("request closed")
            }) }
        }
    }
}
