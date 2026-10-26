package com.kiyori.data.anima

import java.io.File
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.StandardOpenOption
import java.util.concurrent.CancellationException
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class AnimaExtraStepsTest {
    private fun asset(name: String): ByteArray {
        val root = generateSequence(File(requireNotNull(System.getProperty("user.dir")))) { it.parentFile }
            .first { File(it, "tools/anima/harem_1mp_source.json").isFile }
        return File(root, "apps/android/src/main/assets/$name").readBytes()
    }
    private fun extra() = AnimaModelManifest.parse(asset(AnimaHaremManifest.EXTRA_ASSET), AnimaModelCatalog.harem1mp)
    // 事务测试只布置真实固定清单与旧文件哨兵，不宣称已完整安装/校验3.44GB基础模型。
    private fun seed(root: File): File = File(root, AnimaModelCatalog.harem1mp.id).apply {
        mkdirs(); File(this, "manifest.json").writeBytes(asset(AnimaHaremManifest.ASSET))
        File(this, "models/miaomiao8").mkdirs(); File(this, "keep.txt").writeText("old data")
    }

    @Test fun closedProfilesPreserveBaseAndOnlyAddRealRecipes() {
        val base = AnimaModelManifest.parse(asset(AnimaHaremManifest.ASSET), AnimaModelCatalog.harem1mp)
        val next = extra()
        assertEquals(listOf(8, 12), base.supportedSteps)
        assertEquals(listOf(6, 8, 10, 12), next.supportedSteps)
        assertEquals(base.files, next.files.take(base.files.size))
        assertEquals(AnimaHaremManifest.EXTRA_BYTES, next.totalBytes - base.totalBytes)
        for (steps in listOf(6, 10)) {
            AnimaGenerationRequest("garden", 42, steps).validateForGeneration()
            assertThrows(IllegalArgumentException::class.java) {
                AnimaGenerationRequest("garden", 42, steps, modelId = AnimaModelCatalog.turbo512.id).validate()
            }
        }
        val corrupt = next.json.copyOf().apply { this[lastIndex] = 32 }
        assertThrows(IllegalArgumentException::class.java) { AnimaModelManifest.parse(corrupt, next.catalog) }
    }

    @Test fun cancelDigestFailureAndForgedDtoPreserveOriginalManifest() {
        val root = Files.createTempDirectory("anima-extra-failure").toFile()
        try {
            val directory = seed(root); val store = AnimaModelStore(root); val next = extra()
            val original = File(directory, "manifest.json").readBytes()
            assertThrows(CancellationException::class.java) {
                store.installExtraSteps(next, cancelled = { true }) { _, _, _, _ -> fail("Cancelled before receive") }
            }
            assertThrows(IllegalArgumentException::class.java) {
                store.installExtraSteps(next.copy(supportedSteps = listOf(8, 12))) { _, _, _, _ -> fail("Forged DTO") }
            }
            assertThrows(IllegalArgumentException::class.java) {
                store.installExtraSteps(next) { record, file, _, _ ->
                    java.io.RandomAccessFile(file, "rw").use { it.setLength(record.bytes) }
                }
            }
            assertArrayEquals(original, File(directory, "manifest.json").readBytes())
            assertEquals("old data", File(directory, "keep.txt").readText())
            assertEquals(listOf(8, 12), store.inspect(next.catalog.id)!!.manifest.supportedSteps)
            assertFalse(root.listFiles()!!.any { it.name.startsWith(".install-") })
        } finally { root.deleteRecursively() }
    }

    @Test fun sharedOsLeasePreventsUpdateBeforeDownloadOrMutation() {
        val root = Files.createTempDirectory("anima-extra-lock").toFile()
        try {
            val directory = seed(root); val store = AnimaModelStore(root)
            val original = File(directory, "manifest.json").readBytes()
            FileChannel.open(store.lockFile(AnimaModelCatalog.harem1mp.id).toPath(), StandardOpenOption.CREATE,
                StandardOpenOption.READ, StandardOpenOption.WRITE).use { channel ->
                channel.lock(0, Long.MAX_VALUE, true).use {
                    assertThrows(IllegalArgumentException::class.java) {
                        store.installExtraSteps(extra()) { _, _, _, _ -> fail("Locked update reached receiver") }
                    }
                }
            }
            assertArrayEquals(original, File(directory, "manifest.json").readBytes())
        } finally { root.deleteRecursively() }
    }

    @Test fun realPublicAmorAssetsCancelThenReuseVerifiedFileAndAtomicallyCommit() {
        val source = System.getenv("KIYORI_ANIMA_EXTRA_ASSETS")
        assumeTrue("Explicit public 16.65MB AMOD input is not bundled in test sources", source != null)
        val root = Files.createTempDirectory("anima-extra-real").toFile()
        try {
            val directory = seed(root); val store = AnimaModelStore(root); val next = extra()
            val original = File(directory, "manifest.json").readBytes()
            var cancel = false
            assertThrows(CancellationException::class.java) {
                store.installExtraSteps(next, cancelled = { cancel }, progress = { done, _ -> if (done == 6_242_324L) cancel = true }) {
                    record, target, _, _ -> File(source!!, File(record.path).name).copyTo(target)
                }
            }
            assertArrayEquals(original, File(directory, "manifest.json").readBytes())
            assertTrue(File(directory, "models/miaomiao8/modsq16s4_4032_6.bin").isFile)
            val received = mutableListOf<String>()
            val installed = AnimaModelStore(root).installExtraSteps(next) { record, target, offset, _ ->
                assertEquals(0L, offset); received.add(record.path)
                File(source!!, File(record.path).name).copyTo(target)
            }
            assertEquals(listOf("models/miaomiao8/modsq16s4_4032_10.bin"), received)
            assertArrayEquals(next.json, File(directory, "manifest.json").readBytes())
            assertEquals(listOf(6, 8, 10, 12), installed.manifest.supportedSteps)
            store.installExtraSteps(next) { _, _, _, _ -> fail("Already current must not download") }
            assertEquals("old data", File(directory, "keep.txt").readText())
            assertFalse(root.listFiles()!!.any { it.name.startsWith(".install-") })
        } finally { root.deleteRecursively() }
    }
}
