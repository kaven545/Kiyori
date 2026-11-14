package com.kiyori.data.anima

import java.io.File
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.StandardOpenOption
import java.util.concurrent.CancellationException
import java.util.concurrent.TimeUnit
import java.util.zip.ZipFile
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class AnimaModelStoreTest {
    @Test fun separateJvmLeasePreventsDeleteUntilActualOsLockIsReleased() {
        val directory = Files.createTempDirectory("anima-process-lock").toFile()
        var process: Process? = null
        try {
            val root = File(directory, "models")
            val store = AnimaModelStore(root)
            val model = File(root, AnimaModelCatalog.turbo512.id).apply { mkdir() }
            File(model, "manifest.json").writeText("damaged")
            val source = File(directory, "ModelLockProbe.java")
            javaClass.getResourceAsStream("/anima/ModelLockProbe.java.txt")!!.use { source.writeBytes(it.readBytes()) }
            val ready = File(directory, "ready")
            val release = File(directory, "release")
            val java = File(requireNotNull(System.getProperty("java.home")), "bin/java" + if (System.getProperty("os.name", "").startsWith("Windows")) ".exe" else "")
            val output = File(directory, "process.log")
            process = ProcessBuilder(java.absolutePath, "-Xmx128m", source.absolutePath, store.lockFile(AnimaModelCatalog.turbo512.id).absolutePath,
                ready.absolutePath, release.absolutePath).redirectErrorStream(true).redirectOutput(output).start()
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20)
            while (!ready.exists() && process.isAlive && System.nanoTime() < deadline) Thread.sleep(20)
            assertTrue("Independent JVM failed to lock: ${output.readText()}", ready.exists())
            assertThrows(IllegalArgumentException::class.java) { store.delete(AnimaModelCatalog.turbo512.id) }
            assertTrue(model.exists())
            release.writeText("release")
            assertTrue(process.waitFor(5, TimeUnit.SECONDS))
            assertEquals(output.readText(), 0, process.exitValue())
            store.delete(AnimaModelCatalog.turbo512.id)
            assertFalse(model.exists())
        } finally {
            if (process?.isAlive == true) { process.destroyForcibly(); process.waitFor(5, TimeUnit.SECONDS) }
            directory.deleteRecursively()
        }
    }

    @Test fun invalidImportAndUnknownDeletePreserveOwnedAndUnrelatedFiles() {
        val directory = Files.createTempDirectory("anima-store-test").toFile()
        try {
            val store = AnimaModelStore(File(directory, "models"))
            val unrelated = File(directory, "keep.txt").apply { writeText("keep") }
            val archive = File(directory, "bad.zip").apply { writeText("bad") }
            assertThrows(IllegalArgumentException::class.java) { store.install(archive, AnimaModelCatalog.turbo512) }
            assertThrows(IllegalStateException::class.java) { store.delete("../outside") }
            assertThrows(CancellationException::class.java) { store.install(archive, AnimaModelCatalog.turbo512, cancelled = { true }) }
            assertTrue(store.installed().isEmpty())
            assertEquals("keep", unrelated.readText())
            assertTrue(File(directory, "models").listFiles()!!.isEmpty())
        } finally { directory.deleteRecursively() }
    }

    @Test fun damagedInstalledModelCanBeDeletedButCrossProcessStyleLockProtectsIt() {
        val directory = Files.createTempDirectory("anima-lock-test").toFile()
        try {
            val store = AnimaModelStore(directory)
            val model = File(directory, AnimaModelCatalog.turbo512.id).apply { mkdir() }
            File(model, "manifest.json").writeText("damaged")
            val lockFile = store.lockFile(AnimaModelCatalog.turbo512.id).apply { createNewFile() }
            FileChannel.open(lockFile.toPath(), StandardOpenOption.READ, StandardOpenOption.WRITE).use { channel ->
                channel.lock(0, Long.MAX_VALUE, true).use {
                    assertThrows(IllegalArgumentException::class.java) { store.delete(AnimaModelCatalog.turbo512.id) }
                    assertTrue(model.exists())
                }
            }
            store.delete(AnimaModelCatalog.turbo512.id)
            assertFalse(model.exists())
            assertTrue(directory.listFiles()!!.all { it.name.startsWith(".lock-") })
        } finally { directory.deleteRecursively() }
    }

    @Test fun actualPackageInstallLeaseIntegrityAndDeleteWhenExplicitlyProvided() {
        val archivePath = System.getProperty("kiyori.anima.archive")
        assumeTrue("Explicit local 5GB package is not part of CI source inputs", archivePath != null)
        // 由实际归档识别要验证的固定目录项；install 仍完整核对该项的归档/清单摘要。
        val modelId = ZipFile(File(archivePath!!)).use { zip ->
            val bytes = zip.getInputStream(zip.getEntry("manifest.json")).use {
                it.readNBytes(AnimaModelManifest.MAX_MANIFEST_BYTES + 1)
            }
            require(bytes.size <= AnimaModelManifest.MAX_MANIFEST_BYTES)
            JSONObject(bytes.toString(Charsets.UTF_8)).getString("model_id")
        }
        val catalog = AnimaModelCatalog.entries.single { it.id == modelId }
        val directory = Files.createTempDirectory("anima-real-package-test").toFile()
        try {
            val store = AnimaModelStore(directory)
            var copied = false
            assertThrows(CancellationException::class.java) {
                store.install(File(archivePath), catalog,
                    cancelled = { copied }, progress = { _, _ -> copied = true })
            }
            assertTrue(directory.listFiles()!!.isEmpty())
            val model = store.install(File(archivePath), catalog)
            assertEquals(AnimaModelManifest.fileBounds(catalog).size, model.manifest.files.size)
            store.acquire(model.manifest.catalog.id).use {
                assertThrows(IllegalArgumentException::class.java) { store.delete(model.manifest.catalog.id) }
            }
            // 内容更改必须在生成前发现；失败 acquire 也必须释放锁。
            File(model.directory, "qwen/final-norm.f32").writeBytes(ByteArray(4096))
            assertThrows(IllegalArgumentException::class.java) { store.acquire(model.manifest.catalog.id) }
            store.delete(model.manifest.catalog.id)
            assertTrue(directory.listFiles()!!.all { it.name.startsWith(".lock-") })
        } finally { directory.deleteRecursively() }
    }
}
