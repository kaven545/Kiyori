package com.kiyori.runtime.performance.monitor

import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class SceneMetricParserTest {
    @Test
    fun guestIsNotDoubleCountedAndIoWaitIsIdle() {
        val before = SceneMetricParser.cpuTicks("cpu 100 0 50 200 50 0 0 0 80 0").getValue("cpu")
        val after = SceneMetricParser.cpuTicks("cpu 150 0 50 220 80 0 0 0 120 0").getValue("cpu")
        assertEquals(400, before.total)
        assertEquals(250, before.idle)
        assertEquals(50.0, SceneMetricParser.cpuLoad(before, after)!!, .0001)
        assertNull(SceneMetricParser.cpuLoad(after, before))
        assertNull(SceneMetricParser.cpuLoad(after, after))
        assertNull(SceneMetricParser.cpuLoad(null, before))
        assertTrue(SceneMetricParser.cpuTicks("permission denied\ncpu x 1 2 3").isEmpty())
    }

    @Test
    fun processIdentityHandlesSpacesParenthesesAndPidReuse() {
        val fields = MutableList(20) { "0" }.apply {
            this[0] = "S"
            this[11] = "20"
            this[12] = "30"
            this[19] = "999"
        }
        val process = SceneMetricParser.processTicks("123 (worker (main) name) ${fields.joinToString(" ")}")!!
        assertEquals(ProcessTicks(123, 999, 50), process)
        assertEquals(80.0, SceneMetricParser.processCpu(listOf(process), listOf(process.copy(ticks = 70)), 100, 4)!!, .0001)
        assertNull(SceneMetricParser.processCpu(listOf(process), listOf(process.copy(start = 1000)), 100, 4))
        assertNull(SceneMetricParser.processCpu(listOf(process), emptyList(), 100, 4))
        assertNull(SceneMetricParser.processTicks("123 bad stat"))
    }

    @Test
    fun presentationUsesActualColumnAndRejectsSentinels() {
        val frames = SceneMetricParser.presentedFrames("16666666\n1 100000000 3\n1 100000000 3\n1 0 3\n1 ${Long.MAX_VALUE} 3\n1 120000000 3\ninvalid")
        assertEquals(listOf(100_000_000L, 120_000_000L), frames)
        val tracker = PresentedFrameTracker()
        assertTrue(tracker.accept(frames).isEmpty())
        assertEquals(listOf(20.0), tracker.accept(frames + 140_000_000L))
        assertTrue(tracker.accept(frames + 140_000_000L).isEmpty())
        assertTrue(tracker.accept(listOf(1L, 2L)).isEmpty())
    }

    @Test
    fun overwrittenFrameRingIsMissingEvidenceInsteadOfInventedJank() {
        val tracker = PresentedFrameTracker()
        tracker.accept(listOf(100L))
        assertTrue(tracker.accept((200L..326L).toList()).isEmpty())
        assertTrue(tracker.overwritten)
        assertEquals(listOf(.000001), tracker.accept((201L..327L).toList()))
        assertFalse(tracker.overwritten)
    }

    @Test
    fun frameStatisticsUseSlowestOnePercentTimeMeanAndComputeHistogram() {
        val times = List(99) { 10.0 } + 100.0
        val result = SceneMetricParser.frameStatistics(times)
        assertEquals(10.0, result.onePercentLow!!, .0001)
        assertEquals(10.0, result.pointOnePercentLow!!, .0001)
        assertEquals(10.0, result.p95Ms!!, .0001)
        assertEquals(100_000.0 / 1090, result.fps!!, .0001)
        assertEquals(1, result.jankCount)
        assertEquals(1, result.bigJankCount)
        assertNotNull(result.stabilityScore)
        assertEquals(6, result.histogram.size)
        assertEquals(100, result.histogram.sumOf { it.count })
        assertNull(SceneMetricParser.frameStatistics(listOf(Double.NaN, 0.0, -1.0)).fps)
    }

    @Test
    fun gfxInfoFrameStatsParsesValidRowsAndDeduplicatesIncrementally() {
        val raw = """
            ---PROFILEDATA---
            Flags,IntendedVsync,Vsync,OldestInputEvent,NewestInputEvent,HandleInputStart,AnimationStart,PerformTraversalsStart,DrawStart,SyncQueued,SyncStart,IssueDrawCommandsStart,SwapBuffers,FrameCompleted
            1,100000000,100000000,0,0,0,0,0,0,0,0,0,0,115000000
            0,200000000,200000000,0,0,0,0,0,0,0,0,0,0,212000000
            0,216000000,216000000,0,0,0,0,0,0,0,0,0,0,232000000
            ---PROFILEDATA---
        """.trimIndent()
        val parsed = SceneMetricParser.gfxInfoFrameSamples(raw)
        assertEquals(2, parsed.size)
        assertEquals(12.0, parsed[0].second, 0.001)
        assertEquals(16.0, parsed[1].second, 0.001)

        val tracker = GfxInfoFrameTracker()
        assertTrue(tracker.accept(parsed).isEmpty())
        val next = parsed + (250_000_000L to 18.5)
        assertEquals(listOf(18.5), tracker.accept(next))
        assertTrue(tracker.accept(next).isEmpty())
    }

    @Test
    fun multiVendorGpuFreqAndLoadNormalization() {
        assertEquals(680.0, SceneMetricParser.parseGpuFreqMhz("680000000", "/sys/class/kgsl/kgsl-3d0/devfreq/cur_freq")!!, 0.01)
        assertEquals(680.0, SceneMetricParser.parseGpuFreqMhz("680", "/sys/class/kgsl/kgsl-3d0/clock_mhz")!!, 0.01)
        assertEquals(850.0, SceneMetricParser.parseGpuFreqMhz("2 850000", "/sys/kernel/ged/hal/current_freqency")!!, 0.01)
        assertEquals(900.0, SceneMetricParser.parseGpuFreqMhz("cur_freq: 900000\nloading: 67", "/proc/gpufreqv2/gpufreq_status")!!, 0.01)

        assertEquals(35.0, SceneMetricParser.parseGpuLoadPercent("35 %", "/sys/class/kgsl/kgsl-3d0/gpu_busy_percentage")!!, 0.01)
        assertEquals(42.0, SceneMetricParser.parseGpuLoadPercent("42 40 2", "/sys/kernel/ged/hal/gpu_utilization")!!, 0.01)
        assertEquals(67.0, SceneMetricParser.parseGpuLoadPercent("cur_freq: 900000\nloading: 67", "/proc/gpufreqv2/gpufreq_status")!!, 0.01)
        assertNull(SceneMetricParser.parseGpuLoadPercent("140 %"))
    }

    @Test
    fun memInfoThermalZonesAndCpuClustersParseCleanly() {
        val mem = SceneMetricParser.parseMemInfo(
            """
            MemTotal:       12288000 kB
            MemFree:         1024000 kB
            MemAvailable:    4096000 kB
            Buffers:          102400 kB
            Cached:          2048000 kB
            SwapTotal:       4096000 kB
            SwapFree:        3072000 kB
            """.trimIndent(),
        )!!
        assertEquals(12000.0, mem.totalMiB, 0.1)
        assertEquals(8000.0, mem.usedMiB, 0.1)
        assertEquals(4000.0, mem.availableMiB, 0.1)
        assertEquals(2000.0, mem.cachedMiB!!, 0.1)
        assertEquals(1000.0, mem.swapUsedMiB!!, 0.1)

        val thermals = SceneMetricParser.parseThermalZones(
            """
            0|cpu-1-7-usr|58400
            1|gpuss-0-usr|51200
            2|battery|37500
            3|skin-msm-therm|39200
            4|bad-sensor|-999000
            """.trimIndent(),
        )
        assertEquals(4, thermals.size)
        assertTrue(thermals.any { it.category == ThermalCategory.CPU && it.celsius == 58.4 })
        assertTrue(thermals.any { it.category == ThermalCategory.GPU && it.celsius == 51.2 })
        assertTrue(thermals.any { it.category == ThermalCategory.BATTERY && it.celsius == 37.5 })
        assertTrue(thermals.any { it.category == ThermalCategory.SKIN && it.celsius == 39.2 })

        val cores = listOf(
            MonitorCore(0, MonitorReading(1800.0, "c0"), MonitorReading(20.0, "c0"), maxMhz = 2000.0, governor = "schedutil"),
            MonitorCore(1, MonitorReading(1800.0, "c1"), MonitorReading(30.0, "c1"), maxMhz = 2000.0, governor = "schedutil"),
            MonitorCore(4, MonitorReading(2400.0, "c4"), MonitorReading(50.0, "c4"), maxMhz = 2800.0, governor = "walt"),
            MonitorCore(7, MonitorReading(3100.0, "c7"), MonitorReading(70.0, "c7"), maxMhz = 3300.0, governor = "walt"),
        )
        val clusters = SceneMetricParser.buildCpuClusters(cores, listOf(listOf(0, 1), listOf(4), listOf(7)))
        assertEquals(3, clusters.size)
        assertEquals("效能核", clusters[0].label)
        assertEquals("性能核", clusters[1].label)
        assertEquals("超大核", clusters[2].label)
        assertEquals("walt", clusters[2].governor)
    }

    @Test
    fun foregroundPackageExtractionIgnoresInvalidLines() {
        val dump = "  mCurrentFocus=Window{a1b2c3 u0 com.miHoYo.Yuanshen/com.miHoYo.GetMobileInfo.MainActivity}"
        assertEquals("com.miHoYo.Yuanshen", SceneMetricParser.parseForegroundPackage(dump))
        assertNull(SceneMetricParser.parseForegroundPackage("mCurrentFocus=null"))
    }

    @Test
    fun configAndShellArgumentsCannotEscapeTheirBoundary() {
        assertThrows(IllegalArgumentException::class.java) { MonitorConfig(packageName = "a.b") }
        assertThrows(IllegalArgumentException::class.java) { MonitorConfig(autoDetectForeground = true) }
        assertThrows(IllegalArgumentException::class.java) { MonitorConfig(MonitorAccess.PRIVILEGED, "a.b;id") }
        assertThrows(IllegalArgumentException::class.java) { MonitorConfig(MonitorAccess.PRIVILEGED, "a.b", "bad\nlayer") }
        assertThrows(IllegalArgumentException::class.java) { MonitorConfig(intervalMs = 10) }
        assertThrows(IllegalArgumentException::class.java) { OverlayConfig(opacity = 0.1f) }
        assertEquals(500L, MonitorConfig(intervalMs = 500L).intervalMs)
        assertEquals("'x'\\''${'$'}(id)'", SceneMetricParser.shellQuote("x'${'$'}(id)"))
        assertThrows(IllegalArgumentException::class.java) { SceneMetricParser.shellQuote("x\n") }
    }

    @Test
    fun readTimeoutIsFailureAndParentCancellationStaysCancellation() = runBlocking {
        try {
            monitorReadTimeout(1) { delay(100) }
            fail("Expected timeout failure")
        } catch (expected: IllegalStateException) {
            assertTrue(expected.cause is TimeoutCancellationException)
        }
        val child = launch { monitorReadTimeout { delay(10_000) } }
        yield()
        child.cancelAndJoin()
        assertTrue(child.isCancelled)
        try {
            withTimeout(1) { monitorReadTimeout { delay(100) } }
            fail("Expected parent timeout")
        } catch (_: TimeoutCancellationException) {
            // 父任务取消不可改写为普通失败。
        }
    }
}
