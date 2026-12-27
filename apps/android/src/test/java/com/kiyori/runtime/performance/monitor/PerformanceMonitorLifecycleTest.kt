package com.kiyori.runtime.performance.monitor

import android.app.Application
import com.kiyori.runtime.performance.monitor.PerformanceMonitor.RecordingSeal
import com.kiyori.runtime.performance.monitor.PerformanceMonitor.RecordingStop
import java.io.File
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class)
class PerformanceMonitorLifecycleTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun recording(id: String = "test", count: Int = 1) = MutableStateFlow(
        MonitorState(
            running = true, recording = true, overlay = true, recordId = id,
            recordStartedMs = 1L, recordSamples = count,
        ),
    )

    @Test
    fun onlySealedRecordCanAnnounceAutomaticSaveAtLimit() = runBlocking {
        val records = PerformanceRecords(tempFolder.root)
        val writer = records.create(MonitorConfig())
        val limit = PerformanceRecords.MAX_SAMPLES
        val state = recording(writer.id, limit - 1)
        fun appendPoint(index: Int) {
            writer.append(MonitorSample(index.toLong(), index.toLong(), emptyMap()))
        }
        repeat(limit - 1) { appendPoint(it) }
        val reached = PerformanceMonitor.appendAndPublish(limit - 1, { appendPoint(limit - 1) }) { count ->
            state.value = state.value.copy(recordSamples = count)
            val result = PerformanceMonitor.closeAndPublish(state, RecordingStop.Limit, writer::finish)
            assertSame(RecordingSeal.Sealed, result)
        }
        assertTrue(reached)
        assertEquals(limit, records.summary(writer.id).samples)
        assertTrue(File(tempFolder.root, "${writer.id}.jsonl").isFile)
        assertFalse(File(tempFolder.root, "${writer.id}.pending").exists())
        assertTrue(state.value.error.orEmpty().contains("记录已自动封口保存"))
        assertTrue(state.value.paused)
        assertTrue(state.value.overlay)
        assertFalse(state.value.recording)
        assertFalse(state.value.running)
        assertNull(state.value.recordId)
        assertNull(state.value.recordStartedMs)
        assertEquals(limit, state.value.recordSamples)
    }

    @Test
    fun failedMoveAtLimitKeepsPendingAndLaterServiceCleanupKeepsTheWarning() = runBlocking {
        val records = PerformanceRecords(tempFolder.root)
        val writer = records.create(MonitorConfig())
        val pending = File(tempFolder.root, "${writer.id}.pending")
        val original = pending.readBytes()
        // 使用目录阻挡目标改名，实际经过 Writer.finish 的同步、关闭和 activeId 释放。
        assertTrue(File(tempFolder.root, "${writer.id}.jsonl").mkdir())
        val state = recording(writer.id, PerformanceRecords.MAX_SAMPLES)
        val result = PerformanceMonitor.closeAndPublish(state, RecordingStop.Limit, writer::finish)
        assertTrue(result is RecordingSeal.Interrupted)
        assertTrue(pending.readBytes().contentEquals(original))
        val warning = requireNotNull(state.value.error)
        assertTrue(warning.contains(PerformanceRecords.MAX_SAMPLES.toString()))
        assertTrue(warning.contains("封口失败"))
        assertFalse(warning.contains("已自动封口保存"))
        assertEquals(RecordingSeal.NoWriter, PerformanceMonitor.closeAndPublish(state, RecordingStop.Service, null))
        assertEquals(warning, state.value.error)
        assertFalse(state.value.overlay)
        assertFalse(state.value.recording)
        records.create(MonitorConfig()).finish()
    }

    @Test
    fun syncFailureIsVisibleOnManualStopServiceReleaseAndSamplingError() = runBlocking {
        val failure = IOException("fsync")
        val reasons = listOf(RecordingStop.Manual, RecordingStop.Service, RecordingStop.SamplingFailure("探针失败"))
        for (reason in reasons) {
            val state = recording()
            var calls = 0
            val result = PerformanceMonitor.closeAndPublish(state, reason) {
                calls++
                throw failure
            }
            assertSame(failure, (result as RecordingSeal.Interrupted).cause)
            assertEquals(1, calls)
            assertEquals(reason != RecordingStop.Service, state.value.overlay)
            assertFalse(state.value.recording)
            assertFalse(state.value.running)
            assertNull(state.value.recordId)
            assertTrue(state.value.error.orEmpty().contains("封口失败"))
            if (reason is RecordingStop.SamplingFailure) {
                assertTrue(state.value.error.orEmpty().contains(reason.message))
                assertTrue(state.value.paused)
            }
        }
    }

    @Test
    fun missingWriterCannotClaimSuccessOrInventFailureForPreview() = runBlocking {
        val state = recording(count = PerformanceRecords.MAX_SAMPLES)
        assertSame(RecordingSeal.NoWriter, PerformanceMonitor.closeAndPublish(state, RecordingStop.Limit, null))
        assertTrue(state.value.error.orEmpty().contains("无法确认"))
        assertFalse(state.value.error.orEmpty().contains("已自动封口保存"))
        val preview = MutableStateFlow(MonitorState(running = true))
        PerformanceMonitor.closeAndPublish(preview, RecordingStop.SamplingFailure("采样超时"), null)
        assertEquals("采样超时", preview.value.error)
        assertTrue(preview.value.paused)
    }

    @Test
    fun pauseDuringLastAppendCannotLoseTheCountOrAllowAnExtraPoint() = runBlocking {
        val limit = PerformanceRecords.MAX_SAMPLES
        val appended = CompletableDeferred<Unit>()
        val release = CountDownLatch(1)
        var rows = limit - 1
        var published = limit - 1
        val job = launch {
            PerformanceMonitor.appendAndPublish(published, {
                rows++
                appended.complete(Unit)
                check(release.await(5, TimeUnit.SECONDS))
            }) { published = it }
        }
        try {
            withTimeout(5_000L) { appended.await() }
            job.cancel()
        } finally {
            release.countDown()
        }
        withTimeout(5_000L) { job.join() }
        assertEquals(limit, published)
        val failure = runCatching {
            PerformanceMonitor.appendAndPublish(published, { rows++ }) { published = it }
        }.exceptionOrNull()
        assertTrue(failure is IllegalStateException)
        assertEquals(limit, rows)
    }

    @Test
    fun cancellationWhileSealingPublishesOnceAndPreservesLatestOverlay() = runBlocking {
        val state = recording(count = PerformanceRecords.MAX_SAMPLES)
        val started = CompletableDeferred<Unit>()
        val release = CountDownLatch(1)
        var calls = 0
        val job = launch {
            PerformanceMonitor.closeAndPublish(state, RecordingStop.Limit) {
                calls++
                started.complete(Unit)
                check(release.await(5, TimeUnit.SECONDS))
            }
        }
        try {
            withTimeout(5_000L) { started.await() }
            job.cancel()
            state.value = state.value.copy(overlay = false)
            assertTrue(state.value.recording)
            assertNull(state.value.error)
        } finally {
            release.countDown()
        }
        withTimeout(5_000L) { job.join() }
        assertEquals(1, calls)
        assertTrue(job.isCancelled)
        assertFalse(state.value.recording)
        assertFalse(state.value.overlay)
        assertTrue(state.value.error.orEmpty().contains("已自动封口保存"))
    }

    @Test
    fun `atomic prefs writes preserve valid JSON across rapid updates without leftover tmp files`() {
        val dir = tempFolder.newFolder("perf-prefs")
        val target = File(dir, "prefs.json")

        for (i in 1..60) {
            assertTrue(
                PerformanceMonitor.writePrefsAtomically(
                    target = target,
                    intervalMs = if (i % 2 == 0) 1_000L else 500L,
                    overlayConfig = OverlayConfig(
                        style = OverlayStyle.entries[i % OverlayStyle.entries.size],
                        opacity = (0.5f + (i % 5) * 0.1f).coerceIn(0.45f, 1.0f),
                        snapToEdge = i % 2 == 0,
                    ),
                ),
            )
        }

        // 写盘后最终文件必须是完整合法 JSON，且不遗留 .tmp 临时文件。
        val parsed = JSONObject(target.readText(Charsets.UTF_8))
        assertTrue(parsed.getLong("interval_ms") in MonitorConfig.SUPPORTED_INTERVALS)
        assertTrue(dir.listFiles()?.none { it.name.endsWith(".tmp") } == true)

        // 明确提交最终版本后，必须精确落盘该版本。
        val expectedStyle = OverlayStyle.entries.last()
        assertTrue(
            PerformanceMonitor.writePrefsAtomically(
                target = target,
                intervalMs = 2_000L,
                overlayConfig = OverlayConfig(style = expectedStyle, opacity = 0.72f, snapToEdge = false),
            ),
        )
        val latest = JSONObject(target.readText(Charsets.UTF_8))
        assertEquals(2_000L, latest.getLong("interval_ms"))
        assertEquals(expectedStyle.name, latest.getString("overlay_style"))
        assertEquals(0.72, latest.getDouble("overlay_opacity"), 0.001)
        assertEquals(false, latest.getBoolean("overlay_snap"))
    }
}
