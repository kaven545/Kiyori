package com.kiyori.runtime.tools.agent

import com.kiyori.data.preferences.ScreenControlFinishBehavior
import com.kiyori.data.preferences.SmallWindowSizePreset
import com.kiyori.runtime.tools.agent.session.LaunchableAppEntry
import com.kiyori.runtime.tools.agent.session.ManagedVirtualDisplay
import com.kiyori.runtime.tools.agent.session.VirtualDisplayAppCatalog
import com.kiyori.runtime.tools.agent.session.VirtualDisplayRegistry
import com.kiyori.runtime.tools.builtin.standard.StandardUITools
import kotlinx.coroutines.delay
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
        val slot = VirtualDisplayRegistry.reserveSlot("notepad") { victim ->
            evicted += victim.agentId
        }
        assertNotNull(slot)
        assertEquals(listOf("calc"), evicted)
        assertNull(VirtualDisplayRegistry.find("calc"))
        assertNotNull(VirtualDisplayRegistry.find("settings"))

        // 若全部 3 个都在执行活跃任务，则拒绝新建第 4 个
        VirtualDisplayRegistry.markRunActive("clock", "run_clock")
        requireNotNull(slot).publish(
            ManagedVirtualDisplay("notepad", 13, "h13", 1L, 720, 1552, true, activeRunId = "run_note", isFocusedFloating = true, createdAtUptimeMs = 400L, lastActiveAtUptimeMs = 400L),
        )
        assertNull(VirtualDisplayRegistry.reserveSlot("fourth") {})
    }

    @Test
    fun reservationsAreExclusiveAndLateCleanupIsBoundToTheOriginalOpen() = runTest {
        val old = requireNotNull(VirtualDisplayRegistry.reserveSlot("calc") {})
        assertNull(VirtualDisplayRegistry.reserveSlot("calc") {})
        old.close()
        val fresh = requireNotNull(VirtualDisplayRegistry.reserveSlot("calc") {})
        old.close()
        assertNull(VirtualDisplayRegistry.reserveSlot("calc") {})
        val display = ManagedVirtualDisplay("calc", 31, "new", 3L, 720, 1120, true, activeRunId = "newRun")
        assertFalse(old.publish(display.copy(sessionHandle = "old")))
        assertTrue(fresh.publish(display))
        fresh.close()
        assertFalse(VirtualDisplayRegistry.removeEntry("calc", "new", "priorRun"))
        assertFalse(VirtualDisplayRegistry.markRunFinished("calc", "priorRun", true, "late"))
        assertNull(VirtualDisplayRegistry.reserveExisting("calc", "new"))
        assertTrue(VirtualDisplayRegistry.markRunFinished("calc", "newRun", true, "done"))
        assertFalse(VirtualDisplayRegistry.markRunFinished("calc", "priorRun", true, "late"))
        assertEquals("new", VirtualDisplayRegistry.find("calc")?.sessionHandle)
        val reuse = requireNotNull(VirtualDisplayRegistry.reserveExisting("calc", "new"))
        assertNull(VirtualDisplayRegistry.reserveExisting("calc", "new"))
        assertTrue(VirtualDisplayRegistry.removeEntry("calc", "new"))
        assertFalse(reuse.publish(display))
        reuse.close()
        assertNull(VirtualDisplayRegistry.find("calc"))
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

    @Test
    fun countdownBelongsToItsSessionAndCannotActOnReusedAlias() = runTest {
        val display = ManagedVirtualDisplay("reuse", 39, "first", 1L, 720, 1120, true,
            isFocusedFloating = true, isDocked = false)
        VirtualDisplayRegistry.registerOrUpdate(display)
        val old = requireNotNull(VirtualDisplayRegistry.scheduleAutoFinishCountdown(null, "reuse", 3, false, 60_000L))
        VirtualDisplayRegistry.registerOrUpdate(display.copy(sessionHandle = "new", displayId = 40))
        old.join()
        assertTrue(old.isCancelled)
        val latest = requireNotNull(VirtualDisplayRegistry.scheduleAutoFinishCountdown(null, "reuse", 2, false, 60_000L))
        VirtualDisplayRegistry.cancelAutoFinish("reuse", "first")
        assertTrue(latest.isActive)
        val reservation = requireNotNull(VirtualDisplayRegistry.reserveExisting("reuse", "new"))
        latest.join()
        assertTrue(latest.isCancelled)
        assertNull(VirtualDisplayRegistry.scheduleAutoFinishCountdown(null, "reuse", 1, true))
        assertFalse(requireNotNull(VirtualDisplayRegistry.find("reuse")).isDocked)
        reservation.close()
    }

    @Test
    fun reapingExcludesNewOwnersUntilTheReleaseFinishes() = runTest {
        val display = ManagedVirtualDisplay("reap", 39, "first", 1L, 720, 1120, true,
            isDocked = true, lastActiveAtUptimeMs = 1L)
        VirtualDisplayRegistry.registerOrUpdate(display)
        val ids = VirtualDisplayRegistry.reapIdleDisplays(10L, 1L) {
            assertNull(VirtualDisplayRegistry.reserveSlot(it.agentId) {})
        }
        assertEquals(listOf("reap"), ids)
        requireNotNull(VirtualDisplayRegistry.reserveSlot("reap") {}).close()
    }

    @Test
    fun `auto finish countdown docks idle display automatically and touch cancels countdown`() = runTest {
        VirtualDisplayRegistry.registerOrUpdate(
            ManagedVirtualDisplay("auto_dock_case", 31, "h31", 1L, 720, 1120, true, appLabel = "计算器", isFocusedFloating = true, isDocked = false),
        )
        VirtualDisplayRegistry.scheduleAutoFinishCountdown(
            context = null,
            agentId = "auto_dock_case",
            seconds = 2,
            destroyOnZero = false,
            stepDelayMs = 30L,
        )
        // 等待真实 IO 协程完成 2 次 30ms tick
        Thread.sleep(160L)
        val docked = VirtualDisplayRegistry.find("auto_dock_case")
        assertNotNull(docked)
        assertTrue(docked!!.isDocked)
        assertFalse(docked.isFocusedFloating)
        assertNull(docked.autoDockRemainingSec)

        // 再次开启倒计时并由用户触摸取消，应保持展开且清空倒计时
        VirtualDisplayRegistry.registerOrUpdate(
            ManagedVirtualDisplay("touch_keep_case", 32, "h32", 1L, 720, 1120, true, appLabel = "笔记", isFocusedFloating = true, isDocked = false),
        )
        VirtualDisplayRegistry.scheduleAutoFinishCountdown(
            context = null,
            agentId = "touch_keep_case",
            seconds = 3,
            destroyOnZero = false,
            stepDelayMs = 80L,
        )
        Thread.sleep(30L)
        VirtualDisplayRegistry.touchActivity("touch_keep_case")
        Thread.sleep(300L)
        val kept = VirtualDisplayRegistry.find("touch_keep_case")
        assertNotNull(kept)
        assertFalse(kept!!.isDocked)
        assertTrue(kept.isFocusedFloating)
        assertNull(kept.autoDockRemainingSec)
    }

    @Test
    fun `launcher app catalog ranks recent and popular apps first and supports Chinese or package filtering`() {
        val raw = listOf(
            LaunchableAppEntry("com.example.zeta", "Zeta 工具", isSystemApp = false),
            LaunchableAppEntry("com.hihonor.calculator", "计算器", isSystemApp = true),
            LaunchableAppEntry("com.example.custom", "自定义测试", isSystemApp = false),
            LaunchableAppEntry("com.tencent.mm", "微信", isSystemApp = false),
        )
        val sorted = VirtualDisplayAppCatalog.sortAppsForLauncher(
            apps = raw,
            recentRank = mapOf("com.example.custom" to 0),
        )
        assertEquals("com.example.custom", sorted[0].packageName)
        assertTrue(sorted[0].isRecent)
        assertEquals("com.hihonor.calculator", sorted[1].packageName)
        assertEquals("com.tencent.mm", sorted[2].packageName)

        assertEquals(listOf("com.hihonor.calculator"), VirtualDisplayAppCatalog.filterApps(sorted, "计算").map { it.packageName })
        assertEquals(listOf("com.tencent.mm"), VirtualDisplayAppCatalog.filterApps(sorted, "tencent").map { it.packageName })
    }

    @Test
    fun `screen control preferences default to auto dock and standard compact window size`() {
        assertEquals(ScreenControlFinishBehavior.AUTO_DOCK, ScreenControlFinishBehavior.fromValue(null))
        assertEquals(ScreenControlFinishBehavior.AUTO_DOCK, ScreenControlFinishBehavior.fromValue("unknown"))
        assertEquals(ScreenControlFinishBehavior.KEEP_OPEN, ScreenControlFinishBehavior.fromValue("keep_open"))
        assertEquals(ScreenControlFinishBehavior.AUTO_DESTROY, ScreenControlFinishBehavior.fromValue("auto_destroy"))

        assertEquals(SmallWindowSizePreset.STANDARD, SmallWindowSizePreset.fromValue(null))
        assertEquals(0.60f, SmallWindowSizePreset.STANDARD.widthFraction, 0.001f)
        assertEquals(SmallWindowSizePreset.COMPACT, SmallWindowSizePreset.fromValue("compact"))
        assertEquals(SmallWindowSizePreset.LARGE, SmallWindowSizePreset.fromValue("large"))
    }
}
