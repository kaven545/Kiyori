package com.kiyori.data.anima

import java.io.File
import java.nio.file.Files
import java.util.concurrent.CancellationException
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** 使用实际APK清单，验证身份、URL、断点事务及画布合同，不以小假模型替代真实文件摘要。 */
class AnimaHaremDirectoryTest {
    private fun asset(path: String): File {
        val root = generateSequence(File(requireNotNull(System.getProperty("user.dir")))) { it.parentFile }
            .first { File(it, "tools/anima/harem_1mp_source.json").isFile }
        return File(root, "apps/android/src/main/assets/$path")
    }
    private fun manifestBytes() = asset(AnimaHaremManifest.ASSET).readBytes()
    private fun manifest() = AnimaModelManifest.parse(manifestBytes(), AnimaModelCatalog.harem1mp)

    @Test fun actualManifestPinsAllRemoteAndBundledFilesAndEverySourceUrl() {
        val manifest = manifest()
        assertEquals(34, manifest.files.size)
        assertEquals(8, manifest.files.count { it.bundledAsset != null })
        assertEquals(AnimaHaremManifest.TOTAL_BYTES, manifest.totalBytes)
        assertEquals(AnimaHaremManifest.DOWNLOAD_BYTES, manifest.files.filter { it.bundledAsset == null }.sumOf { it.bytes })
        assertFalse(manifest.files.any { it.path.endsWith("ctx.bin") })
        manifest.files.filter { it.bundledAsset != null }.forEach { file ->
            val path = requireNotNull(file.bundledAsset)
            assertTrue("AAPT2 must not auto-decompress the resource", path.endsWith(".gzip"))
            val raw = java.util.zip.GZIPInputStream(asset(path).inputStream()).use { it.readNBytes((file.bytes + 1).toInt()) }
            assertEquals(file.bytes, raw.size.toLong()); assertEquals(file.sha256, AnimaModelManifest.digest(raw))
        }
        val base = AnimaDownloadSource.DEFAULT.removeSuffix("/models")
        manifest.files.filter { it.bundledAsset == null }.forEach { file ->
            assertEquals("$base/${file.path}", AnimaDownloadSource.directoryFileUrl(AnimaDownloadSource.DEFAULT, file.path))
            assertEquals("$base/${file.path}", AnimaDownloadSource.directoryFileUrl(base, file.path))
        }
        for (path in listOf("../escape", "/aot/stub/a", "aot/stub/../outside", "models/miaomiao8/a?secret=x", "tokenizers/qwen.json"))
            assertThrows(IllegalArgumentException::class.java) { AnimaDownloadSource.directoryFileUrl(base, path) }
        val changed = JSONObject(manifestBytes().toString(Charsets.UTF_8)).put("model_id", "another").toString().toByteArray()
        assertThrows(IllegalArgumentException::class.java) { AnimaModelManifest.parse(changed, AnimaModelCatalog.harem1mp) }
        assertThrows(IllegalArgumentException::class.java) {
            AnimaModelManifest.parse(changed, AnimaModelCatalog.harem1mp.copy(manifestSha256 = AnimaModelManifest.digest(changed)))
        }
    }

    @Test fun networkInterruptionResumesSameFileAndNeverPublishesPartialModel() {
        val root = Files.createTempDirectory("anima-directory-resume").toFile()
        try {
            val store = AnimaModelStore(root)
            val manifest = manifest()
            val partial = byteArrayOf(1, 2, 3, 4, 5)
            assertThrows(CancellationException::class.java) {
                store.installDirectory(manifest) { record, file, offset, progress ->
                    assertEquals(manifest.files.first(), record); assertEquals(0L, offset)
                    file.writeBytes(partial); progress(partial.size.toLong())
                    throw CancellationException("interrupted")
                }
            }
            assertNull(store.inspect(manifest.catalog.id))
            store.recoverInterruptedTransactions()
            assertEquals(partial.size.toLong(), store.pendingBytes(manifest.catalog.id))
            assertThrows(CancellationException::class.java) {
                AnimaModelStore(root).installDirectory(manifest) { record, file, offset, _ ->
                    assertEquals(manifest.files.first(), record); assertEquals(partial.size.toLong(), offset)
                    assertArrayEquals(partial, file.readBytes()); throw CancellationException("second interruption")
                }
            }
            assertThrows(IllegalArgumentException::class.java) { store.deletePending("../outside") }
            store.deletePending(manifest.catalog.id)
            assertEquals(0L, store.pendingBytes(manifest.catalog.id))
            assertFalse(File(root, manifest.catalog.id).exists())
        } finally { root.deleteRecursively() }
    }

    @Test fun oversizedPartUnknownFileAndForgedDtoCannotReachReceiver() {
        val root = Files.createTempDirectory("anima-directory-bounds").toFile()
        try {
            val manifest = manifest(); val store = AnimaModelStore(root)
            assertThrows(IllegalArgumentException::class.java) {
                store.installDirectory(manifest.copy(files = manifest.files.dropLast(1))) { _, _, _, _ -> fail("Must reject forged DTO") }
            }
            assertThrows(CancellationException::class.java) {
                store.installDirectory(manifest, cancelled = { true }) { _, _, _, _ -> fail("Cancelled") }
            }
            val stage = File(root, ".download-${manifest.catalog.id}")
            val unknown = File(stage, "unknown.txt").apply { writeText("keep until explicit clear") }
            assertThrows(IllegalArgumentException::class.java) {
                store.installDirectory(manifest) { _, _, _, _ -> fail("Unknown file must reject") }
            }
            assertTrue(unknown.delete())
            val first = manifest.files.first()
            val part = File(stage, first.path + ".part").apply { parentFile!!.mkdirs() }
            java.io.RandomAccessFile(part, "rw").use { it.setLength(first.bytes + 1) }
            assertThrows(IllegalArgumentException::class.java) {
                store.installDirectory(manifest) { _, _, _, _ -> fail("Oversized partial must reject") }
            }
            java.io.RandomAccessFile(part, "rw").use { it.setLength(first.bytes) }
            assertThrows(IllegalStateException::class.java) {
                store.installDirectory(manifest) { _, _, _, _ -> fail("Full file must be hashed before receiving") }
            }
            assertFalse("Bad full partial is removed for explicit user retry", part.exists())
            assertNull(store.inspect(manifest.catalog.id))
        } finally { root.deleteRecursively() }
    }

    @Test fun allFiveCanvasesAllocateNativeNoiseAndRejectUncompiledOrUncachedRequests() {
        val default = AnimaGenerationRequest("garden", 42, 8)
        assertEquals(896, default.width); assertEquals(1152, default.height)
        for (canvas in AnimaCanvases.harem) {
            val request = default.copy(width = canvas.width, height = canvas.height)
            request.validateForGeneration()
            val noise = AnimaNoise.create(42, canvas.width, canvas.height)
            assertEquals(258048, noise.size)
            assertTrue(noise.all { it.isFinite() })
        }
        for ((width, height) in listOf(512 to 512, 768 to 1024, 2048 to 2048, 3840 to 2160, Int.MAX_VALUE to 8)) {
            assertThrows(IllegalArgumentException::class.java) { default.copy(width = width, height = height).validate() }
            if (width != 512) assertThrows(IllegalArgumentException::class.java) { AnimaNoise.create(42, width, height) }
        }
        assertThrows(IllegalArgumentException::class.java) { default.copy(cacheEnabled = false).validateForGeneration() }
    }
}
