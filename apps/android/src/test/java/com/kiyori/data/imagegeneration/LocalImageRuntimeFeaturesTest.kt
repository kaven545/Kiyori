package com.kiyori.data.imagegeneration

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.kiyori.integration.ai.anima.AnimaGenerationCoordinator
import com.kiyori.integration.ai.anima.LocalImageLanServer
import com.kiyori.runtime.imagegeneration.LocalImageColorCorrection
import com.kiyori.runtime.imagegeneration.LocalDreamStream
import java.io.ByteArrayOutputStream
import java.io.StringReader
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URL
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LocalImageRuntimeFeaturesTest {
    @Test fun optionalModelDefaultsAreTypedBoundedAndRoundTrip() {
        val defaults = LocalImageModelDefaults.parse(JSONObject().put("default_prompt", "a cat").put("default_negative_prompt", "blur")
            .put("default_steps", 7.8).put("default_cfg", 99).put("default_scheduler", "euler"))
        assertEquals(8, defaults.steps); assertEquals(30f, defaults.cfg)
        assertEquals(defaults, LocalImageModelDefaults.parse(defaults.json()))
        val bad = LocalImageModelDefaults.parse(JSONObject().put("default_steps", "wrong").put("default_cfg", "NaN")
            .put("default_scheduler", "not-a-sampler").put("default_prompt", "x\u0000y"))
        assertEquals(LocalImageModelDefaults(), bad)
    }
    @Test fun optionalConfigRejectsMalformedJsonAndOversizedFiles() {
        val directory = java.nio.file.Files.createTempDirectory("local-image-defaults").toFile()
        try {
            assertEquals(LocalImageModelDefaults(), LocalImageModelDefaults.read(directory))
            val config = java.io.File(directory, "config.json")
            config.writeText("not-json")
            assertEquals("ANIMA_LOCAL_MODEL_CONFIG_INVALID", assertThrows(IllegalArgumentException::class.java) {
                LocalImageModelDefaults.read(directory)
            }.message)
            config.writeBytes(ByteArray(256 * 1024 + 1))
            assertThrows(IllegalArgumentException::class.java) { LocalImageModelDefaults.read(directory) }
        } finally { directory.deleteRecursively() }
    }
    @Test fun performanceAndColorRequestSurvivesHistoryRoundTrip() {
        val id = "localdream-00000000-0000-0000-0000-000000000001"
        val request = LocalImagePerformance(animaLowRam = false).apply(LocalImageRequest(id, LocalImageFormat.ANIMA_QNN,
            "a cat", animaFlexible = true, seed = 7, width = 1024, height = 768))
        assertEquals(request, LocalImageRequest.parse(request.json().toString()))
        val accelerated = LocalImagePerformance(ditResident = true).apply(request)
        assertEquals("bounded", accelerated.animaGraphCache)
        assertEquals(accelerated, LocalImageRequest.parse(accelerated.json().toString()))
        val adaptive = LocalImagePerformance(largeMemory = true, ditResident = true).apply(request)
        assertEquals("adaptive", adaptive.animaGraphCache)
        assertEquals(adaptive, LocalImageRequest.parse(adaptive.json().toString()))
        val legacy = request.json().also { it.remove("anima_graph_cache"); it.remove("dit_resident"); it.remove("color_correction"); it.remove("resident_models") }
        assertEquals("off", LocalImageRequest.parse(legacy.toString()).animaGraphCache)
    }
    @Test fun legacyModelMetadataDoesNotReinterpretOldAuxiliaryConfig() {
        val directory = java.nio.file.Files.createTempDirectory("local-image-legacy-defaults").toFile()
        try {
            val model = LocalImageModel("localdream-00000000-0000-0000-0000-000000000001", "Legacy", LocalImageFormat.SD15_MNN,
                "", 1, LocalImageFormat.SD15_MNN.requiredFiles, "a".repeat(64))
            val installed = java.io.File(directory, model.id).apply { mkdirs() }
            java.io.File(installed, "config.json").writeText("legacy opaque auxiliary file")
            java.io.File(installed, ".kiyori-model.json").writeText(model.json().also { it.remove("defaults") }.toString())
            assertEquals(model, LocalImageModelStore(directory).read(model.id))
        } finally { directory.deleteRecursively() }
    }
    @Test fun adjustedImageToImageProgressStillRequiresCompleteEvent() {
        val stream = "data: {\"type\":\"progress\",\"step\":1,\"total_steps\":8}\n" +
            "data: {\"type\":\"progress\",\"step\":2,\"total_steps\":2}\n"
        val failure = assertThrows(IllegalArgumentException::class.java) {
            LocalDreamStream.read(StringReader(stream), 1024, 1024, 1, { false }) { _, _, _ -> }
        }
        assertEquals("ANIMA_LOCAL_STREAM_INCOMPLETE", failure.message)
    }
    @Test fun colorCorrectionKeepsSourceAndDimensionsAndCancellationIsObserved() {
        val bitmap = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(0xff555577.toInt())
        val original = ByteArrayOutputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)); it.toByteArray() }
        bitmap.recycle()
        val before = original.copyOf()
        val processed = LocalImageColorCorrection.apply(original, 2) { false }
        assertArrayEquals(before, original)
        assertFalse(processed.contentEquals(original))
        val result = requireNotNull(BitmapFactory.decodeByteArray(processed, 0, processed.size))
        assertEquals(128, result.width); assertEquals(128, result.height); result.recycle()
        assertThrows(java.util.concurrent.CancellationException::class.java) { LocalImageColorCorrection.apply(original, 1) { true } }
    }
    @Test fun lanRequiresTokenRejectsCrossOriginAndNeverPutsSecretInPublicPage() {
        val context = RuntimeEnvironment.getApplication()
        val results = com.kiyori.data.anima.AnimaResultStore(java.io.File(context.cacheDir, "lan-test-results"))
        val server = LocalImageLanServer(context, AnimaGenerationCoordinator.get(context), results, port = 0, host = "127.0.0.1")
        server.start(2000, true)
        fun request(path: String, token: String? = null, origin: String? = null): Pair<Int, String> {
            val client = okhttp3.OkHttpClient.Builder().proxy(Proxy.NO_PROXY).callTimeout(2, java.util.concurrent.TimeUnit.SECONDS).build()
            val builder = okhttp3.Request.Builder().url("http://127.0.0.1:${server.listeningPort}$path")
            token?.let { builder.header("Authorization", "Bearer $it") }
            origin?.let { builder.header("Origin", it) }
            return try { client.newCall(builder.build()).execute().use { it.code to it.body!!.string() } }
                finally { client.connectionPool.evictAll(); client.dispatcher.executorService.shutdown() }
        }
        try {
            val page = request("/"); assertEquals(200, page.first); assertFalse(page.second.contains(server.token))
            assertEquals(401, request("/models").first)
            assertEquals(401, request("/status", "incorrect").first)
            assertEquals(200, request("/models", server.token).first)
            assertEquals(403, request("/models", server.token, "https://foreign.example").first)
            assertEquals(401, request("/result/not-owned").first)
            assertEquals(404, request("/unknown", server.token).first)
        } finally { server.stop() }
        val next = LocalImageLanServer(context, AnimaGenerationCoordinator.get(context), results, port = 0, host = "127.0.0.1")
        assertNotEquals(server.token, next.token)
    }
}
