package com.kiyori.feature.toolbox.screens.ffmpegtoolbox

import androidx.lifecycle.ViewModelStore
import com.ai.assistance.operit.core.tools.StringResultData
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolResult
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class FFmpegWorkbenchViewModelTest {
    @Test fun `command and inspection share immediate exclusion and freeze submitted input`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val store = ViewModelStore()
        try {
            val pending = CompletableDeferred<ToolResult>()
            val calls = mutableListOf<AITool>()
            val model = FFmpegWorkbenchViewModel { calls += it; pending.await() }
            store.put("ffmpeg", model)
            model.command = "  -i original.mp4 output.mp4  "
            model.runCommand()
            model.inspectRuntime()
            model.command = "new draft"
            runCurrent()
            assertEquals(1, calls.size)
            assertEquals("-i original.mp4 output.mp4", calls.single().parameters.single().value)
            pending.complete(ToolResult("ffmpeg_execute", true, StringResultData("full output")))
            runCurrent()
            assertFalse(model.busy)
            assertEquals("new draft", model.command)
            assertEquals("full output", model.result?.result.toString())
        } finally { store.clear(); Dispatchers.resetMain() }
    }

    @Test fun `blank input is ignored and failure preserves the draft for an explicit retry`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val store = ViewModelStore()
        try {
            var calls = 0
            val model = FFmpegWorkbenchViewModel { tool ->
                calls++
                if (calls == 1) error("decoder unavailable")
                ToolResult(tool.name, true, StringResultData("runtime information"))
            }
            store.put("ffmpeg", model)
            model.command = "  "
            model.runCommand()
            assertFalse(model.busy)
            model.command = "-version"
            model.runCommand()
            runCurrent()
            assertEquals("decoder unavailable", model.result?.error)
            assertEquals("-version", model.command)
            model.inspectRuntime()
            runCurrent()
            assertTrue(model.result?.success == true)
            assertEquals(2, calls)
        } finally { store.clear(); Dispatchers.resetMain() }
    }

    @Test fun `owner cancellation does not turn into a tool failure or retain busy state`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val store = ViewModelStore()
        try {
            var calls = 0
            val model = FFmpegWorkbenchViewModel { calls++; awaitCancellation() }
            store.put("ffmpeg", model)
            model.command = "-version"
            model.runCommand()
            runCurrent()
            store.clear()
            runCurrent()
            assertEquals(1, calls)
            assertFalse(model.busy)
            assertNull(model.result)
            assertEquals("-version", model.command)
        } finally { store.clear(); Dispatchers.resetMain() }
    }
}
