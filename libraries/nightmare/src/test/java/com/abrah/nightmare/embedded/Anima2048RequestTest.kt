package com.abrah.nightmare.embedded

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.test.core.app.ApplicationProvider
import com.abrah.nightmare.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/** 实际采样节点到 host 的协议检查；host 明确为模拟，不能证明手机出图或耗时。 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Anima2048RequestTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun png(width: Int, height: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(0xff336699.toInt())
        return java.io.ByteArrayOutputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            bitmap.recycle()
            out.toByteArray()
        }
    }

    private fun runRequest(withPhoto: Boolean) = runBlocking {
        val host = RequestHost(withPhoto)
        val photo = if (withPhoto) tmp.newFile("base.png").apply { writeBytes(png(96, 64)) } else null
        val graph = Graph(listOfNotNull(
            Node("prompt", "core.prompt", mapOf("prompt" to "a mountain village, watercolor illustration", "negative" to "")),
            photo?.let { Node("image", "core.image", mapOf("uri" to it.absolutePath)) },
            Node("generate", SdSampler.ANIMA_DIT.name, mapOf(
                "model" to "anima_turbo_1_1", "width" to "2048", "height" to "2048",
                "steps" to "10", "cfg" to "1.0", "scheduler" to "euler", "seed" to "12345", "denoise" to "0.65",
            ), mapOf("prompt" to Source("prompt")) + if (photo != null) mapOf("image" to Source("image")) else emptyMap()),
        ))
        val result = Executor(host, android = ApplicationProvider.getApplicationContext()).run(graph)
        assertEquals(result.error?.toString(), null, result.error)
        assertEquals("Exactly one complete 2048 request, no small canvas or host encode/sample substitution", 1, host.calls)
    }

    @Test fun textToImageKeepsTheComplete2048Request() = runRequest(false)
    @Test fun imageToImageSendsTheFramedPhotoAndDenoiseAt2048() = runRequest(true)

    @Test fun sixteenGiBUsesExistingCacheWithoutApproximateStepPrediction() {
        val spec = ModelCatalog.builtIn.single { it.id == "anima_turbo_1_1" }
        val env = BackendProcess.ditSpeedEnv(spec, 16L shl 30, false)
        assertEquals("1", env["NM_KEEP_RUNNERS"])
        assertFalse(env.containsKey("NM_SPECTRUM"))
        assertEquals(81, DeviceProbe.archFromPartNumber("SM8850"))
    }

    private inner class RequestHost(private val photo: Boolean) : OpHost {
        var calls = 0
        override suspend fun residentHandles(): Set<String> = emptySet()
        override suspend fun generate(
            prompt: String, negative: String, steps: Int, cfg: Double, seed: Int,
            width: Int, height: Int, imagePng: ByteArray?, denoise: Double, maskPng: ByteArray?,
            referencePngs: List<ByteArray>, loras: List<Pair<String, Double>>,
            onProgress: (Ops.Progress) -> Unit, scheduler: String?,
        ): Ops.Result<Ops.Decoded> {
            calls++
            assertEquals(2048, width)
            assertEquals(2048, height)
            assertEquals(10, steps)
            assertEquals(1.0, cfg, 0.0)
            assertEquals(12345, seed)
            assertEquals("euler", scheduler)
            assertEquals(0.65, denoise, 0.0)
            assertEquals(photo, imagePng != null)
            assertNull(maskPng)
            assertTrue(referencePngs.isEmpty())
            assertTrue(loras.isEmpty())
            imagePng?.let { bytes ->
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                assertEquals(2048, bounds.outWidth)
                assertEquals(2048, bounds.outHeight)
            }
            return Ops.Result.Ok(Ops.Decoded(png(width, height), "mock-request-only", 1L, 2L))
        }

        override suspend fun encodeText(prompt: String, negative: String): Ops.Result<Ops.Cond> = error("Unexpected split path")
        override suspend fun vaeEncode(png: ByteArray, seed: Int, width: Int, height: Int): Ops.Result<Ops.Sampled> = error("Unexpected split path")
        override suspend fun vaeDecode(latentHandle: String, width: Int, height: Int): Ops.Result<Ops.Decoded> = error("Unexpected split path")
        override suspend fun latentBlend(a: String, b: String, maskPng: ByteArray): Ops.Result<Ops.Blended> = error("Unexpected split path")
        override suspend fun sample(
            steps: Int, cfg: Double, seed: Int, width: Int, height: Int, latentHandle: String?, denoise: Double,
            scheduler: String, condHandle: String, aspect: String?, inpaintImage: ByteArray?, inpaintMask: ByteArray?,
            template: Ops.TemplateInputs?, variation: Ops.Variation?, onProgress: (Ops.Progress) -> Unit,
        ): Ops.Result<Ops.Sampled> = error("Unexpected split path")
        override suspend fun upscale(rgb: ByteArray, width: Int, height: Int, upscalerPath: String): Ops.Result<Ops.Upscaled> = error("No upscale allowed")
    }
}
