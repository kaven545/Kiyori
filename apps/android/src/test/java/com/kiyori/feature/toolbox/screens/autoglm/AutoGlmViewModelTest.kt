package com.kiyori.feature.toolbox.screens.autoglm

import androidx.lifecycle.ViewModelStore
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
import org.mockito.kotlin.mock

@OptIn(ExperimentalCoroutinesApi::class)
class AutoGlmViewModelTest {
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
