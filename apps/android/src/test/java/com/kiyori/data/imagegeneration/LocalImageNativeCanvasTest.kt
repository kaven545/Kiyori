package com.kiyori.data.imagegeneration

import com.kiyori.runtime.imagegeneration.LocalDreamRunner
import com.kiyori.runtime.imagegeneration.LocalDreamStream
import java.io.StringReader
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = android.app.Application::class)
class LocalImageNativeCanvasTest {
    private val id = "localdream-00000000-0000-0000-0000-000000000001"
    private fun model(format: LocalImageFormat) = LocalImageModel(id, "Test", format, "SM8850", 100, format.requiredFiles, "a".repeat(64))

    @Test fun everyAdvertisedNativePresetPassesRequestAndPayloadWithoutCropping() {
        for (format in LocalImageFormat.entries) {
            val model = model(format)
            for ((width, height) in LocalImageCanvas.presets(model)) {
                val request = LocalImageRequest(id, format, "cat", steps = 14, width = width, height = height,
                    animaNativeTiled = LocalImageCanvas.tiled(format, width, height))
                model.validateRequest(request)
                assertEquals(request, LocalImageRequest.parse(request.json().toString()))
                assertEquals(width, request.outputWidth); assertEquals(height, request.outputHeight)
                val payload = LocalDreamRunner.payload(request)
                assertEquals(width, payload.getInt("width")); assertEquals(height, payload.getInt("height"))
                assertEquals("1:1", payload.getString("aspect_ratio")); assertEquals(14, payload.getInt("steps"))
            }
        }
    }

    @Test fun fixedAnimaRequiresExplicitNativeProfileForHighResolution() {
        val model = model(LocalImageFormat.ANIMA_QNN).let { it.copy(files = it.files + "vae_encoder.bin") }
        assertEquals(1024 to 1024, LocalImageCanvas.presets(model).first())
        assertEquals(listOf(1024 to 1024), LocalImageCanvas.presets(model))
        assertFalse(LocalImageCanvas.custom(model.format))
        for ((w, h) in listOf(1920 to 1080, 2048 to 2048, 768 to 1024))
            assertThrows(IllegalArgumentException::class.java) { model.validateRequest(LocalImageRequest(id, model.format, "cat", width = w, height = h)) }
    }

    @Test fun nativeProfileKeepsExactCanvasAndCannotBecomeImageUpscalingOrRegionCropping() {
        val model = model(LocalImageFormat.ANIMA_QNN).let { it.copy(files = it.files + "anima-global.json", nativeWidth = 1920, nativeHeight = 1080) }
        assertEquals(model, LocalImageModel.fromJson(model.json()))
        assertEquals(listOf(1920 to 1080), LocalImageCanvas.presets(model))
        val request = LocalImageRequest(id, model.format, "cat", steps = 12, width = 1920, height = 1080, animaNativeGlobal = true)
        model.validateRequest(request)
        assertEquals(request, LocalImageRequest.parse(request.json().toString()))
        assertTrue(LocalDreamRunner.payload(request).getBoolean("anima_native_global"))
        assertEquals(1920, request.outputWidth); assertEquals(1080, request.outputHeight)
        for (bad in listOf(request.copy(width = 1016), request.copy(width = 4096, height = 4096), request.copy(width = 1921),
            request.copy(aspectRatio = "16:9"), request.copy(previewEnabled = true), request.copy(upscale = true),
            request.copy(inputId = "00000000-0000-0000-0000-000000000002"), request.copy(format = LocalImageFormat.SD15_MNN)))
            assertThrows(IllegalArgumentException::class.java) { bad.validate() }
        val old = LocalImageRequest(id, model.format, "cat").json().apply { remove("anima_native_tiled") }
        assertFalse(LocalImageRequest.parse(old.toString()).animaNativeTiled)
        assertFalse(LocalImageRequest.parse(old.toString()).animaNativeGlobal)
        assertThrows(IllegalArgumentException::class.java) { model.validateRequest(request.copy(width = 2048)) }
        val retired = request.copy(animaNativeGlobal = false, animaNativeTiled = true)
        assertEquals(retired, LocalImageRequest.parse(retired.json().toString()))
        assertEquals("ANIMA_NATIVE_GLOBAL_MODEL_REQUIRED", assertThrows(IllegalArgumentException::class.java) { model.validateRequest(retired) }.message)
    }

    @Test fun dynamicSizesRemainExactAndRejectMisalignmentInsteadOfRounding() {
        assertNull(LocalImageCanvas.error(LocalImageFormat.SD15_MNN, 1920, 1080))
        assertNull(LocalImageCanvas.error(LocalImageFormat.QWEN_IMAGE, 2048, 2048))
        assertNotNull(LocalImageCanvas.error(LocalImageFormat.QWEN_IMAGE, 1920, 1080))
        assertNotNull(LocalImageCanvas.error(LocalImageFormat.SD15_MNN, null, 1080))
        assertNotNull(LocalImageCanvas.error(LocalImageFormat.SD15_MNN, 2056, 1080))
        val qnn = model(LocalImageFormat.SD15_QNN).let { it.copy(files = it.files + "768x512.patch") }
        assertEquals(listOf(512 to 512, 768 to 512), LocalImageCanvas.presets(qnn))
        assertFalse(LocalImageCanvas.custom(qnn.format))
        assertThrows(IllegalArgumentException::class.java) { qnn.validateRequest(LocalImageRequest(id, qnn.format, "cat", width = 1920, height = 1080)) }
    }

    @Test fun modelValidationExposesMissingComponentsBeforeStartingWorker() {
        val model = model(LocalImageFormat.ANIMA_QNN)
        val request = LocalImageRequest(id, model.format, "cat")
        assertThrows(IllegalArgumentException::class.java) { model.validateRequest(request.copy(inputId = "00000000-0000-0000-0000-000000000002")) }
        assertThrows(IllegalArgumentException::class.java) { model.validateRequest(request.copy(upscale = true)) }
    }

    @Test fun imageToImageMayReduceProgressDenominatorAfterEncoding() {
        // 固定引擎在文本编码后根据 denoise 扣除跳过的去噪步，分母可以减少。
        val input = "data: {\"type\":\"progress\",\"step\":1,\"total_steps\":15}\n\n" +
            "data: {\"type\":\"progress\",\"step\":2,\"total_steps\":9}\n\n"
        val updates = mutableListOf<Pair<Int, Int>>()
        val failure = assertThrows(IllegalArgumentException::class.java) {
            LocalDreamStream.read(StringReader(input), 1024, 1024, 0, { false }) { step, total, _ -> updates += step to total }
        }
        assertEquals("ANIMA_LOCAL_STREAM_INCOMPLETE", failure.message)
        assertEquals(listOf(1 to 15, 2 to 9), updates)
    }
}
