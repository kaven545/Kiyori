package com.kiyori.feature.toolbox.screens.autoglm

import androidx.lifecycle.ViewModelStore
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
import org.mockito.kotlin.mock

@OptIn(ExperimentalCoroutinesApi::class)
class AutoGlmViewModelTest {
    @Test fun `refresh outcomes and structured steps survive the final result and can be cleared`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val store = ViewModelStore()
        try {
            val model = AutoGlmViewModel(mock(), hostRunner = { tool, step ->
                step(com.kiyori.runtime.tools.agent.StepResult(false,false,null,null,"Page changed",refreshRequired = true))
                step(com.kiyori.runtime.tools.agent.StepResult(true,false,null,null,"Action accepted"))
                com.ai.assistance.operit.data.model.ToolResult(toolName=tool.name,success=false,
                    result=com.ai.assistance.operit.core.tools.StringResultData(""),error="Unverified")
            })
            store.put("automation",model)
            model.executeTask("task")
            advanceUntilIdle()
            assertEquals(2,model.uiState.value.steps.size)
            assertTrue(model.uiState.value.steps.first().refreshRequired)
            assertEquals("画面更新，重新观察",model.uiState.value.steps.first().status)
            assertEquals("未确认完成",model.uiState.value.status)
            model.clearResult()
            assertTrue(model.uiState.value.steps.isEmpty())
            assertEquals("待执行",model.uiState.value.status)
        } finally { store.clear(); Dispatchers.resetMain() }
    }
    @Test fun `host refusal remains failure and task fields reach the same executor`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val store = ViewModelStore()
        try {
            var submitted: com.ai.assistance.operit.data.model.AITool? = null
            val model = AutoGlmViewModel(mock(), hostRunner = { tool, _ ->
                submitted = tool
                com.ai.assistance.operit.data.model.ToolResult(toolName = tool.name, success = false,
                    result = com.ai.assistance.operit.core.tools.StringResultData(""), error = "Target window not observed")
            })
            store.put("automation", model)
            model.executeTask("play video", targetApp = "tv.danmaku.bili", maxSteps = "25")
            advanceUntilIdle()
            assertEquals("tv.danmaku.bili", submitted!!.parameters.first { it.name == "target_app" }.value)
            assertEquals("25", submitted!!.parameters.first { it.name == "max_steps" }.value)
            assertFalse(model.uiState.value.isLoading)
            assertEquals(false, model.uiState.value.success)
            assertEquals("未确认完成", model.uiState.value.status)
            assertTrue(model.uiState.value.log.contains("Target window not observed"))
            assertFalse(model.uiState.value.log.contains("任务完成"))
        } finally { store.clear(); Dispatchers.resetMain() }
    }

    @Test fun `invalid task step limit never invokes host`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            var calls = 0
            val model = AutoGlmViewModel(mock(), hostRunner = { _, _ -> calls++; error("must not run") })
            model.executeTask("task", maxSteps = "2.5")
            runCurrent()
            assertEquals(0, calls)
            assertEquals("参数无效", model.uiState.value.status)
        } finally { Dispatchers.resetMain() }
    }
    @Test fun `cancelled and completed task callbacks cannot replace a later task`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val store = ViewModelStore()
        try {
            val callbacks = mutableListOf<(AutoGlmUiState) -> Unit>()
            val model = AutoGlmViewModel(mock()) { task, _, publish ->
                callbacks += publish
                publish(AutoGlmUiState(isLoading = true, log = task))
                awaitCancellation()
            }
            store.put("automation", model)
            model.executeTask("first")
            model.executeTask("duplicate")
            runCurrent()
            assertEquals(1, callbacks.size)
            model.cancelTask()
            callbacks.first()(AutoGlmUiState(isLoading = true, log = "late before completion"))
            assertTrue(model.uiState.value.isCancelling)
            assertTrue(model.uiState.value.log.contains("first"))
            model.executeTask("too early")
            runCurrent()
            assertFalse(model.uiState.value.isLoading)
            assertEquals(1, callbacks.size)
            assertTrue(model.uiState.value.log.contains("任务已取消"))
            model.executeTask("second")
            runCurrent()
            callbacks.first()(AutoGlmUiState(log = "stale result"))
            assertEquals("second", model.uiState.value.log)
            assertTrue(model.uiState.value.isLoading)
        } finally { store.clear(); runCurrent(); Dispatchers.resetMain() }
    }

    @Test fun `clearing the owner before dispatch never begins an automation task`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val store = ViewModelStore()
        try {
            var calls = 0
            val model = AutoGlmViewModel(mock()) { _, _, _ -> calls++ }
            store.put("automation", model)
            model.executeTask("task")
            store.clear()
            runCurrent()
            assertEquals(0, calls)
            assertFalse(model.uiState.value.isLoading)
        } finally { store.clear(); Dispatchers.resetMain() }
    }
}
