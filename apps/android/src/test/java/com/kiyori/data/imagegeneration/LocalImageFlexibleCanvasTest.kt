package com.kiyori.data.imagegeneration

import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import org.junit.Assume.assumeTrue
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = android.app.Application::class)
class LocalImageFlexibleCanvasTest {
    @get:Rule val temporary = TemporaryFolder()
    private val model = LocalImageModel("localdream-00000000-0000-0000-0000-000000000001", "Flexible", LocalImageFormat.ANIMA_QNN,
        "SM8850", 100, LocalImageFlexibleManifest.requiredFiles, "a".repeat(64), executionProfile = LocalImageFlexibleManifest.profile)
    private fun request(width: Int = 1024, height: Int = 768) = LocalImageRequest(model.id, model.format, "a red apple",
        width = width, height = height, animaFlexible = true)

    @Test fun sameModelAcceptsPortraitLandscapeSquareAndAlignedBoundariesWithoutOutputResize() {
        assertEquals(172, LocalImageFlexibleManifest.graphKeys.size)
        assertEquals(176, LocalImageFlexibleManifest.componentFiles.size)
        assertEquals(4, model.defaultSteps)
        assertEquals(10, model.copy(executionProfile = "").defaultSteps)
        assertTrue(LocalImageCanvas.custom(model)); assertFalse(model.img2img)
        (LocalImageCanvas.presets(model) + listOf(8 to 2048, 2048 to 8, 520 to 776)).forEach { (width, height) ->
            val original = request(width, height)
            val restored = LocalImageRequest.parse(original.json().toString())
            model.validateRequest(restored)
            assertEquals(width, restored.outputWidth); assertEquals(height, restored.outputHeight)
            assertTrue(restored.animaFlexible)
        }
        assertTrue(LocalImageModel.fromJson(model.json()).flexibleAnima)
    }

    @Test fun invalidDimensionsAndCrossProfileOrLegacyFeaturesCannotReachEngine() {
        listOf(7 to 768, 1025 to 768, 2056 to 768, 1024 to 0).forEach { (w, h) ->
            assertThrows(IllegalArgumentException::class.java) { model.validateRequest(request(w, h)) }
        }
        listOf(request().copy(animaFlexible = false), request().copy(animaNativeGlobal = true),
            request().copy(scheduler = "euler_a"), request().copy(previewEnabled = true),
            request().copy(aspectRatio = "16:9"), request().copy(animaSequential = true),
            request().copy(upscale = true)).forEach { invalid ->
            assertThrows(IllegalArgumentException::class.java) { model.validateRequest(invalid) }
        }
        val legacy = model.copy(executionProfile = "", files = LocalImageFormat.ANIMA_QNN.requiredFiles)
        assertThrows(IllegalArgumentException::class.java) { legacy.validateRequest(request()) }
        legacy.validateRequest(request(1024, 1024).copy(animaFlexible = false))
    }

    @Test fun alignedNarrowOutputCanBePublishedReadAndReusedAfterInference() {
        val results = com.kiyori.data.anima.AnimaResultStore(temporary.newFolder())
        for ((width, height) in listOf(8 to 2048, 2048 to 8, 8 to 8, 120 to 768)) {
            val request = request(width, height)
            val png = java.nio.ByteBuffer.allocate(24).order(java.nio.ByteOrder.BIG_ENDIAN)
                .put(byteArrayOf(0x89.toByte(), 80, 78, 71, 13, 10, 26, 10))
                .putInt(13).putInt(0x49484452).putInt(width).putInt(height).array()
            val saved = results.publishLocal(png, request, 1)
            assertEquals(width to height, LocalImageLibrary.resultDimensions(saved.image))
            assertEquals(request, results.localParameters(saved.id))
        }
        assertEquals(4, results.list().size)
    }

    @Test fun actualPackageUsesProductionImportLeaseAndDeletionWhenExplicitlyProvided() {
        val path = System.getProperty("kiyori.anima.archive")
        assumeTrue("Full model is a private explicit input", path != null)
        val archive = java.io.File(requireNotNull(path))
        require(archive.isFile)
        val store = LocalImageModelStore(temporary.newFolder())
        val imported = archive.inputStream().use { store.importZip(it, "Anima Flexible", LocalImageFormat.ANIMA_QNN, "SM8850") }
        assertTrue(imported.flexibleAnima)
        assertEquals(imported, store.read(imported.id))
        store.acquire(imported.id).use { lease ->
            assertEquals(imported, lease.model)
            for ((width, height) in LocalImageCanvas.presets(imported)) {
                imported.validateRequest(request(width, height).copy(modelId = imported.id))
            }
            assertThrows(IllegalArgumentException::class.java) { store.delete(imported.id) }
        }
        store.delete(imported.id)
        assertTrue(store.list().isEmpty())
    }
}
