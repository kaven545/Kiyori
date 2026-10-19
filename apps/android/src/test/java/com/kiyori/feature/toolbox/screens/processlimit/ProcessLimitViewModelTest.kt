package com.kiyori.feature.toolbox.screens.processlimit

import androidx.lifecycle.ViewModelStore
import com.kiyori.runtime.tools.system.AndroidShellExecutor.CommandResult
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ProcessLimitViewModelTest {
    @Test fun `first command failure does not mutate sync policy and actual status is read again`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val store = ViewModelStore()
        try {
            val commands = mutableListOf<String>()
            val model = ProcessLimitViewModel { command ->
                commands += command
                if (command.contains(" put ")) CommandResult(false, "", "denied", 1) else CommandResult(true, "32", "", 0)
            }
            store.put("limits", model)
            runCurrent()
            model.executeAction(ProcessLimitAction.REMOVE)
            model.executeAction(ProcessLimitAction.RESTORE)
            runCurrent()
            assertEquals(3, commands.size)
            assertFalse(commands.any { "set_sync" in it })
            assertEquals("32", model.status)
            assertFalse(model.history.single().result.success)
            assertEquals("denied", model.error)
        } finally { store.clear(); Dispatchers.resetMain() }
    }

    @Test fun `partial sync failure is retained while limit status reflects the actual system`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val store = ViewModelStore()
        try {
            var read = 0
            val model = ProcessLimitViewModel { command -> when {
                " get " in command -> CommandResult(true, if (read++ == 0) "32" else "2147483647", "", 0)
                "set_sync" in command -> CommandResult(false, "", "sync denied", 7)
                else -> CommandResult(true, "limit set", "", 0)
            } }
            store.put("limits", model)
            runCurrent()
            model.executeAction(ProcessLimitAction.REMOVE)
            runCurrent()
            assertEquals("2147483647", model.status)
            assertEquals(7, model.history.single().result.exitCode)
            assertFalse(model.history.single().result.success)
            assertEquals("sync denied", model.error)
            assertFalse(model.busy)
        } finally { store.clear(); Dispatchers.resetMain() }
    }

    @Test fun `cleared owner cannot begin a queued system mutation`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val store = ViewModelStore()
        try {
            val commands = mutableListOf<String>()
            val model = ProcessLimitViewModel { commands += it; CommandResult(true, "32", "", 0) }
            store.put("limits", model)
            runCurrent()
            model.executeAction(ProcessLimitAction.REMOVE)
            store.clear()
            runCurrent()
            assertEquals(1, commands.size)
            assertFalse(model.busy)
            assertTrue(model.history.isEmpty())
        } finally { store.clear(); Dispatchers.resetMain() }
    }
}
