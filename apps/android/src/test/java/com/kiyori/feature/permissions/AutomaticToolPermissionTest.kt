package com.kiyori.feature.permissions

import android.app.Application
import com.ai.assistance.operit.data.model.AITool
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AutomaticToolPermissionTest {
    @Test fun automaticReadsHonorOverridesAndNeverPromptInAskMode() = runBlocking {
        val context: Application = RuntimeEnvironment.getApplication()
        val system = ToolPermissionSystem.getInstance(context)
        val name = "read_file_binary"
        assertFalse(system.permitsAutomaticExecution(name))
        system.saveMasterSwitch(PermissionLevel.ALLOW)
        assertTrue(system.permitsAutomaticExecution(name))
        system.saveToolPermission(name, PermissionLevel.FORBID)
        assertFalse(system.permitsAutomaticExecution(name))
        assertFalse(system.checkToolPermission(AITool(name)))
        system.saveToolPermission(name, PermissionLevel.ASK)
        assertFalse(system.permitsAutomaticExecution(name))
        assertFalse(system.hasActivePermissionRequest())
        system.saveMasterSwitch(PermissionLevel.FORBID)
        system.saveToolPermission(name, PermissionLevel.ALLOW)
        assertTrue(system.permitsAutomaticExecution(name))
        assertTrue(system.checkToolPermission(AITool(name)))
        system.clearToolPermission(name)
        assertFalse(system.permitsAutomaticExecution(name))
    }
}
