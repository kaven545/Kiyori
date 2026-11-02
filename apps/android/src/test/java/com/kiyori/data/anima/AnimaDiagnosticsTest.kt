package com.kiyori.data.anima

import android.app.Application
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class)
class AnimaDiagnosticsTest {
    @Test fun flexibleIdentityDistinguishesAttentionClientWithoutPrivateMetadata() {
        val event = org.json.JSONObject().put("event", "local_identity").put("phase", "启动本地引擎")
            .put("done", 0).put("total", 0).put("elapsed_ms", 0)
            .put("request", "00000000-0000-0000-0000-000000000123")
            .put("profile", "kiyori.anima.flexible.v1").put("sdkVersion", "2.51.0.260929")
            .put("sourceKey", "a".repeat(64)).put("binarySha256", "b".repeat(64))
            .put("attentionClientSha256", "c".repeat(64)).put("path", "/private/client.so")
        fun report(value: org.json.JSONObject) = AnimaDiagnostics.format("2026-11-02 15:15:00.000 I/AnimaDiagnostic: $value")
        assertTrue(report(event).contains("\"attentionClientSha256\":\"${"c".repeat(64)}\""))
        assertFalse(report(event).contains("private"))
        assertTrue(report(org.json.JSONObject(event.toString()).put("attentionClientSha256", "/private/client.so")).contains("暂无本版本诊断事件"))
        assertTrue(report(org.json.JSONObject(event.toString()).put("profile", "kiyori.localdream.v1")).contains("暂无本版本诊断事件"))
        event.remove("attentionClientSha256")
        assertTrue(report(event).contains("local_identity")) // 兼容既有报告。
    }

    @Test fun attentionRpcBusySurvivesReportExportWithoutPrivateData() {
        val event = org.json.JSONObject().put("event", "local_engine").put("phase", "本地推理")
            .put("done", 1).put("total", 8).put("elapsed_ms", 10)
            .put("request", "00000000-0000-0000-0000-000000000123")
            .put("schema", 1).put("operation", 28).put("component", 0).put("graph", -1)
            .put("state", 2).put("sampling_step", 1).put("status", 0x80000583L).put("microseconds", 100)
            .put("bytes", 0).put("rss_bytes", 100).put("peak_rss_bytes", 200)
            .put("prompt", "private prompt").put("path", "/private/model.bin")
        val report = AnimaDiagnostics.format("2026-11-02 14:30:00.000 I/AnimaDiagnostic: $event")
        assertTrue(report.contains("flexible_attention_execute") && report.contains("\"status\":2147485059"))
        assertTrue(report.contains("\"sampling_step\":1"))
        assertFalse(report.contains("private"))
    }

    @Test fun nonfiniteGraphFailureRetainsGraphStepWithoutTensorContents() {
        val event = org.json.JSONObject().put("event", "local_engine").put("phase", "本地推理")
            .put("done", 2).put("total", 8).put("elapsed_ms", 10)
            .put("request", "00000000-0000-0000-0000-000000000123")
            .put("schema", 1).put("operation", 18).put("component", 2).put("graph", 6)
            .put("state", 2).put("sampling_step", 1).put("status", 0).put("microseconds", 0)
            .put("bytes", 100).put("rss_bytes", 100).put("peak_rss_bytes", 200)
            .put("tensor", "private contents").put("path", "/private/model.bin")
        val report = AnimaDiagnostics.format("2026-10-30 10:00:00.000 I/AnimaDiagnostic: $event")
        assertTrue(report.contains("tensor_finite") && report.contains("\"sampling_step\":1"))
        assertTrue(report.contains("\"graph\":6") && report.contains("\"state\":2"))
        assertFalse(report.contains("private"))
    }

    @Test fun graphSwitchReportKeepsPolicyAndReclaimSnapshotsWithoutPrivateFields() {
        val policy = org.json.JSONObject().put("event", "local_engine").put("phase", "本地推理")
            .put("done", 0).put("total", 0).put("elapsed_ms", 1)
            .put("request", "00000000-0000-0000-0000-000000000123")
            .put("schema", 1).put("operation", 16).put("component", 2).put("graph", -1)
            .put("state", 1).put("sampling_step", 1).put("status", 0).put("microseconds", 0)
            .put("bytes", 0).put("rss_bytes", 100).put("peak_rss_bytes", 200)
            .put("graph_switching", 1).put("persistent_binary", 1).put("graph_count", 7)
            .put("read_budget_mb", 25).put("capability", 0).put("removed_shared_group", 1)
            .put("snapshot", 1).put("prompt", "private prompt").put("path", "/private/model.bin")
        val reclaim = org.json.JSONObject(policy.toString()).put("operation", 17).put("bytes", 2_512_814_080L)
        fun row(json: org.json.JSONObject) = "2026-10-30 09:00:00.000 I/AnimaDiagnostic: $json"
        val report = AnimaDiagnostics.format(row(policy) + "\n" + row(reclaim))
        assertTrue(report.contains("graph_switch_policy") && report.contains("mapped_page_reclaim"))
        assertTrue(report.contains("\"read_budget_mb\":25") && report.contains("\"removed_shared_group\":1"))
        assertEquals(1, Regex("\\\"graph_switching\\\":1").findAll(report).count())
        assertFalse(report.contains("private"))
        assertTrue(AnimaDiagnostics.format(row(policy.put("graph_count", 8))).contains("暂无本版本诊断事件"))
    }

    @Test fun nativeIdentityIsFixedAndRejectsPrivateOrUnrecognizedMetadata() {
        val value = org.json.JSONObject().put("event", "local_identity").put("phase", "启动本地引擎")
            .put("done", 0).put("total", 0).put("elapsed_ms", 0)
            .put("profile", "kiyori.anima.native_global.v1").put("sdkVersion", "2.51.0.260929")
            .put("sourceKey", "a".repeat(64)).put("binarySha256", "b".repeat(64)).put("path", "/private/model.bin")
        fun report(json: org.json.JSONObject) = AnimaDiagnostics.format("2026-10-30 00:01:00.000 I/AnimaDiagnostic: $json")
        val valid = report(value)
        assertTrue(valid.contains("a".repeat(64)) && valid.contains("2.51.0.260929"))
        assertFalse(valid.contains("private"))
        for ((name, invalid) in listOf("sourceKey" to "private", "profile" to "private", "sdkVersion" to "unknown")) {
            assertTrue(report(org.json.JSONObject(value.toString()).put(name, invalid)).contains("暂无本版本诊断事件"))
        }
    }

    @Test fun engineSnapshotsAreValidatedCoalescedAndDoNotExposeNativeText() {
        val request = "00000000-0000-0000-0000-000000000123"
        fun event(index: Int) = org.json.JSONObject().put("event", "local_engine").put("phase", "本地推理")
            .put("done", 0).put("total", 0).put("elapsed_ms", 1).put("request", request)
            .put("schema", 1).put("operation", 13).put("component", 2).put("graph", 3)
            .put("state", 1).put("sampling_step", 12).put("status", 0).put("microseconds", index)
            .put("bytes", 2_512_814_080L).put("rss_bytes", 3_000_000_000L).put("peak_rss_bytes", 4_000_000_000L)
            .put("snapshot", 1).put("prompt", "private prompt").put("path", "/private/model.bin")
        fun row(json: org.json.JSONObject) = "2026-10-30 00:01:00.000 I/AnimaDiagnostic: $json"
        val report = AnimaDiagnostics.format((1..300).joinToString("\n") { row(event(it)) })
        assertEquals(1, Regex("\\\"event\\\":\\\"local_engine\\\"").findAll(report).count())
        assertTrue(report.contains("\"microseconds\":300"))
        assertTrue(report.contains("graph_execute") && report.contains("dit_part1"))
        assertTrue(report.contains("2512814080"))
        assertFalse(report.contains("private"))
        for ((key, invalid) in listOf("schema" to 2, "operation" to 0, "graph" to 7, "snapshot" to "1")) {
            assertTrue(AnimaDiagnostics.format(row(event(1).put(key, invalid))).contains("暂无本版本诊断事件"))
        }
    }

    @Test fun nativeLargeConfigurationIsExactBoundedAndPrivate() {
        val json = org.json.JSONObject().put("event", "local_configuration").put("phase", "准备")
            .put("done", 0).put("total", 0).put("elapsed_ms", 0)
            .put("width", 2560).put("height", 1440).put("output_width", 2560).put("output_height", 1440)
            .put("steps", 14).put("cfg_x100", 100).put("format", "ANIMA_QNN").put("scheduler", "euler")
            .put("aspect_ratio", "1:1").put("anima_native_tiled", 1).put("prompt", "private prompt").put("seed", 1234)
        for (name in listOf("low_ram", "sequential_dit", "preview", "upscale", "opencl", "img2img", "mask")) json.put(name, 0)
        fun report(value: org.json.JSONObject) = AnimaDiagnostics.format("2026-10-29 10:00:00.000 I/AnimaDiagnostic: $value")
        val valid = report(json)
        assertTrue(valid.contains("\"anima_native_tiled\":1") && valid.contains("\"output_width\":2560"))
        assertFalse(valid.contains("private prompt") || valid.contains("seed"))
        val global = org.json.JSONObject(json.toString()).put("anima_native_tiled", 0).put("anima_native_global", 1)
        assertTrue(report(global).contains("\"anima_native_global\":1"))
        assertTrue(report(org.json.JSONObject(global.toString()).put("anima_native_tiled", 1)).contains("暂无本版本诊断事件"))
        for ((field, bad) in listOf("anima_native_tiled" to 2, "anima_native_tiled" to 0, "width" to 2561,
            "height" to 4096, "output_width" to 1024, "aspect_ratio" to "16:9", "preview" to 1,
            "upscale" to 1, "img2img" to 1, "format" to "SDXL_QNN")) {
            assertTrue(report(org.json.JSONObject(json.toString()).put(field, bad)).contains("暂无本版本诊断事件"))
        }
    }

    @Test fun localConfigurationAndNativeTimingDoNotExposePromptSeedOrPaths() {
        val json = org.json.JSONObject().put("event", "local_configuration").put("phase", "准备")
            .put("done", 0).put("total", 0).put("elapsed_ms", 0)
            .put("width", 1024).put("height", 1024).put("output_width", 576).put("output_height", 1024)
            .put("steps", 10).put("cfg_x100", 100).put("format", "ANIMA_QNN").put("scheduler", "euler").put("aspect_ratio", "9:16")
            .put("prompt", "secret").put("seed", 123456).put("uri", "content://private")
        for (name in listOf("low_ram", "sequential_dit", "preview", "upscale", "opencl", "img2img", "mask")) json.put(name, 0)
        fun report(value: org.json.JSONObject) = AnimaDiagnostics.format("2026-10-28 10:00:00.000 I/AnimaDiagnostic: $value")
        val text = report(json)
        assertTrue(text.contains("ANIMA_QNN") && text.contains("\"output_width\":576") && text.contains("9:16"))
        assertFalse(text.contains("secret") || text.contains("content://") || text.contains("seed"))
        for ((field, bad) in listOf("format" to "private/path", "scheduler" to "unknown", "preview" to 2,
            "output_width" to 0, "cfg_x100" to 0, "aspect_ratio" to "0:1")) {
            assertTrue(report(org.json.JSONObject(json.toString()).put(field, bad)).contains("暂无本版本诊断事件"))
        }
        AnimaDiagnostics.recordLocalConfiguration(com.kiyori.data.imagegeneration.LocalImageRequest(
            "localdream-00000000-0000-0000-0000-000000000001", com.kiyori.data.imagegeneration.LocalImageFormat.ANIMA_QNN,
            "private prompt", aspectRatio = "9:16"), "5dfe42bf-cd14-4931-80ac-5b606dd4e0da")
        assertTrue("local_engine_total" in AnimaDiagnostics.performanceMetrics)
    }
    @Test fun configurationThermalAndPerGraphCountersAreBoundedAndPrivate() {
        val id = "5dfe42bf-cd14-4931-80ac-5b606dd4e0da"
        val config = """{"event":"configuration","phase":"准备","request":"$id","done":0,"total":0,"elapsed_ms":0,"width":896,"height":1152,"steps":6,"cpu_threads":4,"prompt":"secret","uri":"content://private"}"""
        val metric = """{"event":"performance","phase":"NPU 去噪","request":"$id","done":0,"total":0,"elapsed_ms":0,"metric":"dit_graph_3","microseconds":100,"calls":1,"bytes":0}"""
        val memory = """{"event":"resources","phase":"NPU 去噪","done":0,"total":0,"elapsed_ms":0,"java_heap_bytes":100,"java_heap_limit_bytes":200,"native_heap_bytes":300,"process_pss_bytes":400,"system_available_bytes":500,"thermal_status":2,"power_save":0}"""
        fun report(payload: String) = AnimaDiagnostics.format(payload.lineSequence().joinToString("\n") { "2026-10-26 22:00:00.000 I/AnimaDiagnostic: $it" })
        val text = report(config + "\n" + metric + "\n" + metric.replace("100", "300").replace("\"calls\":1", "\"calls\":3") + "\n" + memory)
        assertTrue(text.contains("\"width\":896") && text.contains("\"steps\":6") && text.contains("\"thermal_status\":2"))
        assertFalse(text.contains("secret") || text.contains("content://"))
        assertEquals(1, text.lineSequence().count { it.contains("dit_graph_3") })
        assertTrue(text.contains("\"microseconds\":300"))
        for (bad in listOf(config.replace("896", "0"), config.replace("\"steps\":6", "\"steps\":1.5"),
            memory.replace("\"thermal_status\":2", "\"thermal_status\":7"), memory.replace("\"power_save\":0", "\"power_save\":2")))
            assertTrue(report(bad).contains("暂无本版本诊断事件"))
    }
    @Test fun setupAndCachePhasesRemainWithinTheClosedDiagnosticContract() {
        for (phase in listOf("安装额外采样步数", "补全 6 / 10 步配方", "读取下载缓存")) {
            assertTrue(phase in AnimaDiagnostics.phases)
            AnimaDiagnostics.record("transfer_start", phase)
            AnimaDiagnostics.recordFailure(phase, "ANIMA_DIRECTORY_PART_INVALID", IllegalArgumentException("private message"))
        }
        assertThrows(IllegalArgumentException::class.java) { AnimaDiagnostics.record("transfer_start", "unknown phase /private") }
    }
    @Test fun logicalOutputShapeDiagnosticsRetainOnlyBoundedNumbers() {
        val shape = "Neuron output shape index=0 axis=-1 expected=2 actual=3 graph=3"
        val failure = AnimaFailure.classify(IllegalStateException(shape), "NPU 去噪")
        assertEquals("ANIMA_NEURON_OUTPUT_SHAPE_MISMATCH", failure.code)
        assertTrue(AnimaFailure.safeReason(shape))
        assertTrue(AnimaFailure.safeReason("Neuron boundary output index=0 expected=516096 actual=2080899072 block=-1 graph=3"))
        for (invalid in listOf(shape + " /private", shape.replace("index=0", "index=8"),
            shape.replace("axis=-1", "axis=8"), shape.replace("actual=3", "actual=4294967296"),
            shape.replace("graph=3", "graph=5"), shape.replace("actual=3", "actual=2"))) {
            assertFalse(AnimaFailure.safeReason(invalid))
        }
        for (operation in listOf("getOutputOperandRank", "getOutputOperandDimensions")) {
            val status = AnimaFailure.classify(IllegalStateException("$operation failed with Neuron status 4"), "NPU 去噪")
            assertEquals("ANIMA_NEURON_STATUS_4", status.code)
            assertTrue(AnimaFailure.safeReason(status.reason))
        }
    }
    @Test fun performanceAndMemorySnapshotsPreserveOnlyFixedIntegerFields() {
        val performance = """{"event":"performance","phase":"NPU 去噪","done":0,"total":0,"elapsed_ms":0,"metric":"graph_compute","microseconds":1000000,"calls":140,"bytes":0,"prompt":"secret"}"""
        val memory = """{"event":"resources","phase":"NPU 去噪","done":0,"total":0,"elapsed_ms":0,"java_heap_bytes":100,"java_heap_limit_bytes":200,"native_heap_bytes":300,"process_pss_bytes":400,"system_available_bytes":500,"path":"secret"}"""
        fun report(payload: String) = AnimaDiagnostics.format("2026-10-25 11:00:00.000 I/AnimaDiagnostic: $payload")
        assertTrue(report(performance).contains("graph_compute"))
        assertTrue(report(memory).contains("process_pss_bytes"))
        assertFalse(report(memory).contains("secret"))
        assertFalse(report(performance + "\n" + memory).contains("secret"))
        for (bad in listOf(performance.replace("graph_compute", "secret"), performance.replace("140", "0"),
            performance.replace("1000000", "-1"), performance.replace("1000000", "1.5"),
            memory.replace("\"native_heap_bytes\":300,", ""), memory.replace("500", "-1"))) {
            assertTrue(report(bad).contains("暂无本版本诊断事件"))
        }
        val id = "5dfe42bf-cd14-4931-80ac-5b606dd4e0da"
        assertThrows(IllegalArgumentException::class.java) { AnimaDiagnostics.recordPerformance("NPU 去噪", 999, 1, 1, 0, id) }
        assertThrows(IllegalArgumentException::class.java) { AnimaDiagnostics.recordResources("NPU 去噪", mapOf("path" to 1), id) }
    }
    @Test fun neuronBoundaryReportsOnlyStrictNumericContractAndGraphLocation() {
        val message = "Neuron boundary output index=0 expected=25165824 actual=0 block=0 graph=0"
        val failure = AnimaFailure.classify(IllegalStateException(message), "NPU 去噪")
        assertEquals("ANIMA_NEURON_BOUNDARY_MISMATCH", failure.code)
        assertEquals(message, failure.reason)
        assertTrue(AnimaFailure.safeReason(message))
        AnimaDiagnostics.record("failure", "NPU 去噪", failure = failure)
        val event = "2026-10-24 22:50:00.000 I/AnimaDiagnostic: " +
            """{"event":"failure","phase":"NPU 去噪","done":0,"total":672,"elapsed_ms":0,"reason":"$message","code":"${failure.code}"}"""
        assertTrue(AnimaDiagnostics.format(event).contains(message))
        for (bad in listOf(message + " secret", message.replace("block=0", "block=28"),
            message.replace("graph=0", "graph=5"), message.replace("index=0", "index=128"),
            message.replace("actual=0", "actual=18446744073709551616"),
            message.replace("expected=25165824", "expected=0"), message.replace("actual=0", "actual=25165824"))) {
            assertFalse(AnimaFailure.safeReason(bad))
            assertEquals("unknown", AnimaFailure.classify(IllegalStateException(bad), "NPU 去噪").reason)
        }
    }

    @Test fun nativeAndWrappedNumericErrorsKeepTheirStageSpecificCause() {
        val failure = AnimaFailure.classify(IllegalStateException("wrapper",
            IllegalStateException("restoreFromCompiledNetwork failed with Neuron status 8")), "NPU 去噪")
        assertEquals("ANIMA_NEURON_STATUS_8", failure.code)
        assertEquals("restoreFromCompiledNetwork / 8", failure.reason)
        assertEquals(64, failure.fingerprint.length)
        assertEquals("ANIMA_NEURON_STATUS_12", AnimaFailure.classify(IllegalStateException("ANIMA_NEURON_STATUS_12"), "NPU 去噪").code)
        assertEquals("MNN Qwen CPU session creation failed", AnimaFailure.classify(
            IllegalStateException("MNN Qwen CPU session creation failed"), "文本编码").reason)
        assertEquals("getPreference / 7", AnimaFailure.classify(
            IllegalStateException("getPreference failed with Neuron status 7"), "NPU 去噪").reason)
        assertEquals("Neuron graph has low power or unknown preference", AnimaFailure.classify(
            IllegalStateException("Neuron graph has low power or unknown preference"), "NPU 去噪").reason)
        assertEquals("setPreference / 7", AnimaFailure.classify(
            IllegalStateException("setPreference failed with Neuron status 7"), "NPU 去噪").reason)
    }

    @Test fun unknownMessagesAndUntrustedNativeOperationsNeverReachReport() {
        val input = "prompt secret https://private/?token=secret /data/user/0/private"
        val failure = AnimaFailure.classify(IllegalStateException(input), "文本编码")
        assertEquals("unknown", failure.reason)
        assertEquals("ANIMA_GENERATION_FAILED", failure.code)
        assertFalse(failure.toString().contains("secret"))
        assertEquals("unknown", AnimaFailure.classify(IllegalStateException("secret failed with Neuron status 4"), "NPU 去噪").reason)
        assertEquals("ANIMA_THERMAL_LIMIT", AnimaFailure.classify(IllegalStateException(input), "文本编码", cancelled = true, thermal = true).code)
        assertEquals("ANIMA_OPERATION_CANCELLED", AnimaFailure.classify(java.util.concurrent.CancellationException(input), "文本编码").code)
    }

    @Test fun snapshotFiltersUnrelatedLinesAndUnknownFieldsAndBoundsHistory() {
        val payload = """{"event":"failure","phase":"NPU 去噪","done":2,"total":8,"elapsed_ms":30,"code":"ANIMA_NEURON_STATUS_8","reason":"restoreFromCompiledNetwork / 8","prompt":"secret","uri":"https://secret","type":"IllegalStateException"}"""
        val line = "2026-10-24 21:00:00.000 I/AnimaDiagnostic: $payload\n"
        val report = AnimaDiagnostics.format("2026-10-24 I/Other: secret\n" + line.repeat(400) + "broken /AnimaDiagnostic: secret")
        assertFalse(report.contains("secret"))
        assertTrue(report.contains("ANIMA_NEURON_STATUS_8"))
        assertTrue(report.length <= AnimaDiagnostics.MAX_REPORT_CHARS)
        assertTrue(report.lineSequence().count() <= 258)
        assertTrue(report.lineSequence().drop(2).all { it.startsWith("2026-10-24 21:00:00.000 I/AnimaDiagnostic: ") })
        assertTrue(AnimaDiagnostics.format("unrelated private path").contains("暂无本版本诊断事件"))
    }

    @Test fun writerRejectsUnsafeDetailsBeforeTheyReachSharedLog() {
        assertThrows(IllegalArgumentException::class.java) {
            AnimaDiagnostics.record("failure", "文本编码", failure = AnimaFailure("ANIMA_GENERATION_FAILED", "private prompt", "Exception", "0".repeat(64)))
        }
        assertThrows(IllegalArgumentException::class.java) { AnimaDiagnostics.record("start", "private prompt") }
    }
}
