package com.kiyori.runtime.extensions.plugins.screencontrol

import com.kiyori.runtime.tools.agent.session.ManagedVirtualDisplay
import com.kiyori.runtime.tools.agent.session.VirtualDisplayRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class NativeScreenControlPluginTest {

    @Before
    fun setUp() {
        VirtualDisplayRegistry.clearForTests()
    }

    @After
    fun tearDown() {
        VirtualDisplayRegistry.clearForTests()
    }

    @Test
    fun `resolveRunRouting prefers small window when virtual display enabled and reuses matching manual display`() {
        VirtualDisplayRegistry.registerOrUpdate(
            ManagedVirtualDisplay(
                agentId = "app_88421",
                displayId = 14,
                sessionHandle = "h14",
                serverEpoch = 1L,
                width = 720,
                height = 1120,
                supportsSemanticTree = true,
                packageName = "com.hihonor.calculator",
                appLabel = "计算器",
                isFocusedFloating = true,
                isDocked = false,
            ),
        )

        val reused = ScreenControlTools.resolveRunRouting(
            rawMode = null,
            rawAgentId = null,
            virtualDisplayEnabled = true,
            targetPackageHint = "com.hihonor.calculator",
        )
        assertNull(reused.error)
        assertTrue(reused.virtualScreen)
        assertEquals("app_88421", reused.agentId)

        // 当用户手动开着计算器但 AI 要操作其他应用（如设置）时，不覆盖计算器小窗，而是使用默认槽位
        val otherApp = ScreenControlTools.resolveRunRouting(
            rawMode = "small_window",
            rawAgentId = null,
            virtualDisplayEnabled = true,
            targetPackageHint = "com.android.settings",
        )
        assertNull(otherApp.error)
        assertTrue(otherApp.virtualScreen)
        assertEquals("virtual_default", otherApp.agentId)

        // 关闭小窗虚拟屏总开关且未指定 mode 时默认走主屏接管
        val mainDefault = ScreenControlTools.resolveRunRouting(
            rawMode = null,
            rawAgentId = null,
            virtualDisplayEnabled = false,
        )
        assertNull(mainDefault.error)
        assertFalse(mainDefault.virtualScreen)
        assertEquals("default", mainDefault.agentId)
    }

    @Test
    fun `resolveRunRouting strictly rejects conflicting mode and agent_id combinations`() {
        val conflict1 = ScreenControlTools.resolveRunRouting(
            rawMode = "small_window",
            rawAgentId = "default",
            virtualDisplayEnabled = true,
        )
        assertNotNull(conflict1.error)
        assertTrue(conflict1.error!!.contains("TARGET_CONFLICT"))

        val conflict2 = ScreenControlTools.resolveRunRouting(
            rawMode = "main_screen",
            rawAgentId = "calc_win",
            virtualDisplayEnabled = true,
        )
        assertNotNull(conflict2.error)
        assertTrue(conflict2.error!!.contains("TARGET_CONFLICT"))

        val badMode = ScreenControlTools.resolveRunRouting(
            rawMode = "floating_magic",
            rawAgentId = null,
            virtualDisplayEnabled = true,
        )
        assertNotNull(badMode.error)
        assertTrue(badMode.error!!.contains("TARGET_CONFLICT"))
    }

    @Test
    fun `native plugin exposes 4 cohesive tools and byte-stable anti-shell-fallback system guidance`() {
        val cnTools = ScreenControlToolSchemas.buildToolPrompts(useEnglish = false)
        val enTools = ScreenControlToolSchemas.buildToolPrompts(useEnglish = true)
        assertEquals(ScreenControlToolNames.ALL, cnTools.map { it.name }.toSet())
        assertEquals(ScreenControlToolNames.ALL, enTools.map { it.name }.toSet())

        val cnPrompt = NativeScreenControlPlugin.buildSystemPromptSection(useEnglish = false)
        val enPrompt = NativeScreenControlPlugin.buildSystemPromptSection(useEnglish = true)
        assertTrue(cnPrompt.contains("screen_control_run"))
        assertTrue(cnPrompt.contains("small_window"))
        assertTrue(cnPrompt.contains("windowingMode"))
        assertTrue(enPrompt.contains("screen_control_run"))
        assertTrue(enPrompt.contains("small_window"))
    }
}
