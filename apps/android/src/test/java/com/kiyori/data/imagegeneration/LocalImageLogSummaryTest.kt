package com.kiyori.data.imagegeneration

import com.kiyori.data.anima.AnimaDiagnostics
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = android.app.Application::class)
class LocalImageLogSummaryTest {
    private val id = "5dfe42bf-cd14-4931-80ac-5b606dd4e0da"
    private fun engine(step: Int, snapshot: Int = 0) = JSONObject().put("event", "local_engine").put("phase", "本地推理")
        .put("done", 0).put("total", 0).put("elapsed_ms", 1).put("schema", 1).put("operation", 20).put("component", 2)
        .put("graph", -1).put("state", 1).put("sampling_step", step).put("status", 0).put("microseconds", step * 1_000_000)
        .put("bytes", 0).put("rss_bytes", 1).put("peak_rss_bytes", 2).put("snapshot", snapshot).put("request", id)
    @Test fun reportPreservesDistinctStepsAndDeduplicatesCompletionSnapshotsWithoutMultiplyingTotal() {
        val lines = listOf(engine(1), engine(2), engine(1, 1), engine(2, 1)).joinToString("\n") { "2026-11-02 12:00:00.000 I/AnimaDiagnostic: $it" }
        val safe = AnimaDiagnostics.format(lines)
        val task = LocalImageLogSummary(safe).request(id)
        assertEquals(listOf(1, 2), task.samplingSteps); assertEquals(3_000_000, task.micros(20))
        assertEquals(1_000_000, task.micros(20, 2, 1)); assertEquals(2, task.engines.size)
    }
    @Test fun lastStepOnlyOldReportIsExplicitlyPartialInsteadOfMultiplyingByRequestedSteps() {
        val task = LocalImageLogSummary(engine(6).toString()).request(id)
        assertEquals(listOf(6), task.samplingSteps); assertEquals(6_000_000, task.micros(20)); assertNull(task.configuration)
    }
    @Test fun boundedAndAdaptiveConfigurationSurviveWhitelistIncludingSmallNativeCanvas() {
        for (cache in listOf("bounded", "adaptive")) {
            val config = JSONObject().put("event", "local_configuration").put("phase", "准备").put("done", 0).put("total", 0).put("elapsed_ms", 0)
                .put("request", id).put("format", "ANIMA_QNN").put("scheduler", "euler").put("aspect_ratio", "1:1").put("anima_graph_cache", cache)
                .put("width", 8).put("height", 2048).put("output_width", 8).put("output_height", 2048).put("steps", 6).put("cfg_x100", 100)
            for (key in listOf("low_ram", "sequential_dit", "preview", "upscale", "opencl", "img2img", "mask")) config.put(key, 0)
            val safe = AnimaDiagnostics.format("2026-11-02 12:00:00.000 I/AnimaDiagnostic: $config")
            assertEquals(cache, LocalImageLogSummary(safe).request(id).configuration?.getString("anima_graph_cache"))
        }
    }
}
