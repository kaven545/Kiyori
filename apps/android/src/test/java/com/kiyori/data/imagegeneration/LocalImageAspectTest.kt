package com.kiyori.data.imagegeneration

import com.kiyori.data.anima.AnimaResultStore
import com.kiyori.runtime.imagegeneration.LocalDreamRunner
import com.kiyori.runtime.imagegeneration.LocalDreamStream
import java.io.StringReader
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = android.app.Application::class)
class LocalImageAspectTest {
    @get:Rule val folder = TemporaryFolder()
    private val id = "localdream-00000000-0000-0000-0000-000000000001"
    private fun request(aspect: String = "1:1") = LocalImageRequest(id, LocalImageFormat.ANIMA_QNN, "a cat", aspectRatio = aspect)
    private fun model(encoder: Boolean = true) = LocalImageModel(id, "Anima", LocalImageFormat.ANIMA_QNN, "SM8850", 100,
        LocalImageFormat.ANIMA_QNN.requiredFiles + if (encoder) setOf("vae_encoder.bin") else emptySet(), "a".repeat(64))
    private fun png(width: Int, height: Int) = ByteBuffer.allocate(32).order(ByteOrder.BIG_ENDIAN)
        .put(byteArrayOf(0x89.toByte(), 80, 78, 71, 13, 10, 26, 10)).putInt(13).putInt(0x49484452).putInt(width).putInt(height).array()
    private fun event(request: LocalImageRequest, width: Int = request.outputWidth, height: Int = request.outputHeight) = JSONObject()
        .put("type", "complete").put("format", "png").put("seed", request.seed).put("width", width).put("height", height)
        .put("image", Base64.getEncoder().encodeToString(png(width, height)))
    private fun read(request: LocalImageRequest, json: JSONObject) = LocalDreamStream.read(StringReader("data: $json\n\n"),
        request.outputWidth, request.outputHeight, request.seed, { false }) { _, _, _ -> }

    @Test fun allRatiosKeepCompiledCanvasAndMatchPinnedParserAlignment() {
        for (ratio in LocalImageAspectRatio.entries) {
            val request = request(ratio.key)
            model().validateRequest(request)
            assertEquals(1024, request.width); assertEquals(1024, request.height)
            val (a, b) = ratio.key.split(':').map(String::toInt)
            assertEquals(if (a >= b) 1024 else (1024 * a / b / 8) * 8, request.outputWidth)
            assertEquals(if (b >= a) 1024 else (1024 * b / a / 8) * 8, request.outputHeight)
            assertEquals(request, LocalImageRequest.parse(request.json().toString()))
        }
    }

    @Test fun missingEncoderFailsBeforeLaunchingInsteadOfIgnoringAspect() {
        model(false).validateRequest(request())
        val failure = assertThrows(IllegalArgumentException::class.java) { model(false).validateRequest(request("3:4")) }
        assertEquals("ANIMA_LOCAL_ASPECT_ENCODER_REQUIRED", failure.message)
        val sdxl = model(false).copy(format = LocalImageFormat.SDXL_QNN)
        assertThrows(IllegalArgumentException::class.java) { sdxl.validateRequest(request("3:4").copy(format = sdxl.format)) }
    }

    @Test fun invalidRatiosAndOtherBackendsCannotReachFixedCanvasAspectPath() {
        for (aspect in listOf("", "0:1", "3:0", "9:9999", "1:1/private", "03:04"))
            assertThrows(IllegalArgumentException::class.java) { request(aspect).validate() }
        for (format in LocalImageFormat.entries.filterNot { it == LocalImageFormat.ANIMA_QNN || it == LocalImageFormat.SDXL_QNN })
            assertThrows(IllegalArgumentException::class.java) { request("3:4").copy(format = format).validate() }
        assertThrows(IllegalArgumentException::class.java) { request("3:4").copy(width = 768).validate() }
    }

    @Test fun oldPresetsRetainSquareAndPreviewBehaviorWhileNewTasksDisablePreview() {
        val old = request().json().apply { remove("aspect_ratio"); remove("preview_enabled") }
        val parsed = LocalImageRequest.parse(old.toString())
        assertEquals("1:1", parsed.aspectRatio); assertTrue(parsed.previewEnabled)
        assertFalse(request().previewEnabled)
    }

    @Test fun actualEnginePayloadRetainsGraphSizeAndMakesPreviewExplicit() {
        val payload = LocalDreamRunner.payload(request("9:16"))
        assertEquals(1024, payload.getInt("width")); assertEquals(1024, payload.getInt("height"))
        assertEquals("9:16", payload.getString("aspect_ratio"))
        assertFalse(payload.getBoolean("show_diffusion_process"))
        assertTrue(LocalDreamRunner.payload(request().copy(previewEnabled = true)).getBoolean("show_diffusion_process"))
    }

    @Test fun croppedResultMustMatchActualOutputAndCannotSilentlyReturnSquare() {
        val request = request("9:16")
        assertEquals(576, read(request, event(request)).width)
        assertThrows(IllegalArgumentException::class.java) { read(request, event(request, 1024, 1024)) }
        assertThrows(IllegalArgumentException::class.java) { read(request, event(request).put("height", 576)) }
    }

    @Test fun publicationAndParameterReusePreserveOutputAndCompiledSizesSeparately() {
        val request = request("2:3")
        val store = AnimaResultStore(folder.newFolder())
        val saved = store.publishLocal(png(680, 1024), request, 100)
        assertEquals(680 to 1024, LocalImageLibrary.resultDimensions(saved.image))
        assertEquals(request, store.localParameters(saved.id))
        val metadata = JSONObject(saved.metadata.readText())
        assertEquals(680, metadata.getInt("width")); assertEquals(1024, metadata.getJSONObject("request").getInt("width"))
        assertThrows(IllegalArgumentException::class.java) { store.publishLocal(png(1024, 1024), request, 100) }
        assertEquals(1, store.list().size)
    }

    @Test fun nativeTimingsAreOptionalBoundedIntegers() {
        val request = request()
        val complete = event(request).put("generation_time_ms", 71000).put("first_step_time_ms", 7000)
        val result = read(request, complete)
        assertEquals(71000L, result.generationTimeMs); assertEquals(7000L, result.firstStepTimeMs)
        assertNull(read(request, event(request)).generationTimeMs)
        // 高分辨率可以等待超过一小时，合法完成不能因旧计时上限而丢失。
        assertEquals(7_200_000L, read(request, event(request).put("generation_time_ms", 7_200_000)).generationTimeMs)
        for (bad in listOf<Any>(-1, 86_400_001, 0.5, "secret", JSONObject.NULL))
            assertThrows(IllegalArgumentException::class.java) { read(request, event(request).put("generation_time_ms", bad)) }
    }

    @Test fun nativeLargeResultPublishesExactPixelsAndRetainsItsExecutionProfile() {
        val request = request().copy(width = 1920, height = 1080, animaNativeTiled = true)
        val result = read(request, event(request))
        assertEquals(1920, result.width); assertEquals(1080, result.height)
        val store = AnimaResultStore(folder.newFolder())
        val saved = store.publishLocal(result.png, request, 100)
        assertEquals(request, store.localParameters(saved.id))
        assertEquals("kiyori-anima-native-tiled-v1", JSONObject(saved.metadata.readText()).getString("runtime"))
        assertThrows(IllegalArgumentException::class.java) { store.publishLocal(png(1024, 1024), request, 100) }
    }
}
