package com.kiyori.runtime.tools.agent

import com.kiyori.runtime.tools.agent.session.ManagedVirtualDisplay
import com.kiyori.runtime.tools.agent.session.VirtualDisplayRegistry
import com.kiyori.runtime.tools.builtin.standard.StandardUITools
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class VirtualDisplayRegistryAndResolverTest {

    @Before
    fun setUp() {
        VirtualDisplayRegistry.clearForTests()
    }

    @After
    fun tearDown() {
        VirtualDisplayRegistry.clearForTests()
    }

    @Test
    fun `single-focus registration docks previous displays and enforces max-3 eviction of oldest idle`() = runTest {
        VirtualDisplayRegistry.registerOrUpdate(
            ManagedVirtualDisplay("calc", 10, "h10", 1L, 720, 1552, true, appLabel = "计算器", isFocusedFloating = true, createdAtUptimeMs = 100L, lastActiveAtUptimeMs = 100L),
        )
        VirtualDisplayRegistry.registerOrUpdate(
            ManagedVirtualDisplay("clock", 11, "h11", 1L, 720, 1552, true, appLabel = "时钟", isFocusedFloating = true, createdAtUptimeMs = 200L, lastActiveAtUptimeMs = 200L),
        )
        VirtualDisplayRegistry.registerOrUpdate(
            ManagedVirtualDisplay("settings", 12, "h12", 1L, 720, 1552, true, appLabel = "设置", activeRunId = "run_busy", isFocusedFloating = true, createdAtUptimeMs = 300L, lastActiveAtUptimeMs = 300L),
        )

        // 单焦点不变量：仅有最后聚焦的 settings 为 focused，其余自动进入 docked
        assertEquals(3, VirtualDisplayRegistry.displays.value.size)
        assertTrue(VirtualDisplayRegistry.find("calc")!!.isDocked)
        assertFalse(VirtualDisplayRegistry.find("calc")!!.isFocusedFloating)
        assertTrue(VirtualDisplayRegistry.find("clock")!!.isDocked)
        assertTrue(VirtualDisplayRegistry.find("settings")!!.isFocusedFloating)

        // 满 3 个时申请第 4 个槽位 -> 驱逐最久闲置的 calc（而非活跃的 settings）
        val evicted = mutableListOf<String>()
        val ok = VirtualDisplayRegistry.ensureSlotAvailable("notepad") { victim ->
            evicted += victim.agentId
        }
        assertTrue(ok)
        assertEquals(listOf("calc"), evicted)
        assertNull(VirtualDisplayRegistry.find("calc"))
        assertNotNull(VirtualDisplayRegistry.find("settings"))

        // 若全部 3 个都在执行活跃任务，则拒绝新建第 4 个
        VirtualDisplayRegistry.markRunActive("clock", "run_clock")
        VirtualDisplayRegistry.registerOrUpdate(
            ManagedVirtualDisplay("notepad", 13, "h13", 1L, 720, 1552, true, activeRunId = "run_note", isFocusedFloating = true, createdAtUptimeMs = 400L, lastActiveAtUptimeMs = 400L),
        )
        val okWhenAllBusy = VirtualDisplayRegistry.ensureSlotAvailable("fourth") {}
        assertFalse(okWhenAllBusy)
    }

    @Test
    fun `idle reaper reclaims only docked idle displays past timeout and preserves busy or focused ones`() = runTest {
        VirtualDisplayRegistry.registerOrUpdate(
            ManagedVirtualDisplay("old_docked", 20, "h20", 1L, 720, 1552, true, isFocusedFloating = false, isDocked = true, createdAtUptimeMs = 1_000L, lastActiveAtUptimeMs = 1_000L),
        )
        VirtualDisplayRegistry.registerOrUpdate(
            ManagedVirtualDisplay("busy_docked", 21, "h21", 1L, 720, 1552, true, activeRunId = "run_active", isFocusedFloating = false, isDocked = true, createdAtUptimeMs = 1_000L, lastActiveAtUptimeMs = 1_000L),
        )
        VirtualDisplayRegistry.registerOrUpdate(
            ManagedVirtualDisplay("focused_standby", 22, "h22", 1L, 720, 1552, true, isFocusedFloating = true, isDocked = false, createdAtUptimeMs = 1_000L, lastActiveAtUptimeMs = 1_000L),
        )

        val now = 1_000L + VirtualDisplayRegistry.IDLE_RECLAIM_TIMEOUT_MS + 10_000L
        val reclaimed = VirtualDisplayRegistry.reapIdleDisplays(nowUptimeMs = now) {}
        assertEquals(listOf("old_docked"), reclaimed)
        assertNull(VirtualDisplayRegistry.find("old_docked"))
        assertNotNull(VirtualDisplayRegistry.find("busy_docked"))
        assertNotNull(VirtualDisplayRegistry.find("focused_standby"))
    }

    @Test
    fun `resolveAppFromCatalog matches Honor and Android system apps by Chinese name and synonym`() {
        val honorLauncherCatalog = mapOf(
            "计算器" to "com.hihonor.calculator",
            "时钟" to "com.hihonor.deskclock",
            "笔记" to "com.hihonor.notepad",
            "设置" to "com.android.settings",
            "图库" to "com.hihonor.photos",
        )

        assertEquals("com.hihonor.calculator", StandardUITools.resolveAppFromCatalog("计算器", honorLauncherCatalog))
        assertEquals("com.hihonor.deskclock", StandardUITools.resolveAppFromCatalog("闹钟", honorLauncherCatalog))
        assertEquals("com.hihonor.notepad", StandardUITools.resolveAppFromCatalog("备忘录", honorLauncherCatalog))
        assertEquals("com.hihonor.notepad", StandardUITools.resolveAppFromCatalog("荣耀笔记", honorLauncherCatalog))
        assertEquals("com.android.settings", StandardUITools.resolveAppFromCatalog("系统设置", honorLauncherCatalog))
        assertEquals("com.hihonor.photos", StandardUITools.resolveAppFromCatalog("相册", honorLauncherCatalog))
    }

    @Test
    fun `computeFreeformVirtualDisplaySpec produces compact system-style portrait proportions with 16px alignment`() {
        val honorFlagship = computeFreeformVirtualDisplaySpec(1440, 3104, 560)
        assertEquals(720, honorFlagship.width)
        assertEquals(1120, honorFlagship.height)
        assertEquals(0, honorFlagship.width % 16)
        assertEquals(0, honorFlagship.height % 16)
        assertTrue(honorFlagship.height.toDouble() / honorFlagship.width.toDouble() in 1.45..1.65)
        assertTrue(honorFlagship.dpi in 260..340)
    }
}
