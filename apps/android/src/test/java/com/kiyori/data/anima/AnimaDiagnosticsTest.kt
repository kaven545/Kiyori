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
        assertTrue(report.lineSequence().count() <= 162)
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
