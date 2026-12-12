package com.kiyori.feature.permissions

import android.app.Application
import com.ai.assistance.operit.data.model.AITool
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AutomaticToolPermissionTest {
    @Test fun taskPermissionObservationCannotGrantApprovalOrIgnoreRevocation() = runBlocking {
        val system = ToolPermissionSystem.getInstance(RuntimeEnvironment.getApplication())
        val tool = "calculate"
        system.saveToolPermission(tool, PermissionLevel.FORBID)
        val refused = system.observeTaskPermission(tool)
        assertFalse(refused.first())
        system.saveToolPermission(tool, PermissionLevel.ALLOW)
        assertFalse(refused.first())
        val granted = system.observeTaskPermission(tool)
        assertTrue(granted.first())
        system.saveToolPermission(tool, PermissionLevel.ASK)
        assertFalse(granted.first())
        val ask = system.observeTaskPermission(tool)
        assertTrue(ask.first())
        assertFalse(system.permitsAutomaticExecution(tool))
        assertFalse(system.hasActivePermissionRequest())
        system.saveToolPermission(tool, PermissionLevel.FORBID)
        assertFalse(ask.first())
    }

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
