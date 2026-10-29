package com.kiyori.data.imagegeneration

import android.app.Application
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import java.util.zip.ZipFile
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 显式加载真实制品，用生产 ModelStore 验证 ZIP64 导入/校验/重读/删除；不执行 QNN。 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class)
class AnimaNativeArtifactImportTest {
    @Test fun actualNativeZipImportsLeasesPersistsAndDeletesThroughTheProductionStore() {
        // 与既有 Robolectric 文件测试共用宿主 provider 初始化方式；不替换存储实现。
        val thread = Thread.currentThread(); val previous = thread.contextClassLoader
        try {
            thread.contextClassLoader = Class.forName("org.apache.sshd.sftp.client.fs.SftpFileSystemProvider", false,
                ClassLoader.getSystemClassLoader()).classLoader
            java.nio.file.spi.FileSystemProvider.installedProviders()
        } finally { thread.contextClassLoader = previous }
        val archive = File(requireNotNull(System.getProperty("kiyori.nativeModelArchive")))
        val report = File(requireNotNull(System.getProperty("kiyori.nativeModelImportReport")))
        val expectedSha256 = requireNotNull(System.getProperty("kiyori.nativeModelSha256"))
        require(archive.isFile && !Files.isSymbolicLink(archive.toPath()) && !report.exists())
        val digest = MessageDigest.getInstance("SHA-256")
        archive.inputStream().buffered().use { input ->
            val buffer = ByteArray(1024 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        val actualSha256 = digest.digest().joinToString("") { "%02x".format(it) }
        assertEquals(expectedSha256, actualSha256)
        val manifest = ZipFile(archive).use { zip ->
            val entry = requireNotNull(zip.getEntry("anima-global.json"))
            require(entry.size in 1..256 * 1024)
            JSONObject(zip.getInputStream(entry).bufferedReader().use { it.readText() })
        }
        val width = manifest.getInt("width"); val height = manifest.getInt("height")
        val parent = requireNotNull(report.absoluteFile.parentFile).apply { mkdirs() }
        val directory = Files.createTempDirectory(parent.toPath(), "native-import-owned-").toFile()
        val started = System.nanoTime()
        var imported: LocalImageModel? = null
        try {
            val store = LocalImageModelStore(directory)
            var observedBytes = 0L
            val model = archive.inputStream().use { input ->
                store.importZip(input, "Anima 原生制品导入验证", LocalImageFormat.ANIMA_QNN, "SM8850", progress = { bytes, _ ->
                    assertTrue(bytes >= observedBytes); observedBytes = bytes
                })
            }
            imported = model
            assertTrue(model.globalAnima)
            assertEquals(width, model.nativeWidth); assertEquals(height, model.nativeHeight)
            assertEquals(model.bytes, observedBytes)
            assertTrue("NVIDIA-Open-Model-License.pdf" in model.files)
            val loaded = LocalImageModelStore(directory).list().single()
            assertEquals(model, loaded)
            store.acquire(model.id).use { lease ->
                assertEquals(model, lease.model)
                for (steps in listOf(12, 14)) {
                    model.validateRequest(LocalImageRequest(model.id, model.format, "a single subject", steps = steps,
                        width = width, height = height, animaSequential = true, animaNativeGlobal = true))
                }
            }
            store.delete(model.id)
            imported = null
            assertTrue(store.list().isEmpty())
            val result = JSONObject().put("schema", 1).put("archive_sha256", actualSha256)
                .put("archive_bytes", archive.length()).put("installed_bytes", model.bytes).put("files", model.files.size)
                .put("model_digest", model.digest).put("width", width).put("height", height)
                .put("production_import", true).put("production_lease_hash_verification", true)
                .put("persisted_identity", true).put("native_12_and_14_step_requests", true).put("production_delete", true)
                .put("seconds", (System.nanoTime() - started) / 1e9).put("qnn_executed", false).put("device_executed", false)
            report.writeText(result.toString(2) + "\n", Charsets.UTF_8)
        } finally {
            imported?.let { LocalImageModelStore(directory).delete(it.id) }
            // 此目录由本次 Files.createTempDirectory 唯一创建，不接管已有模型目录。
            check(directory.canonicalFile.parentFile == parent.canonicalFile && !Files.isSymbolicLink(directory.toPath()))
            check(directory.deleteRecursively())
        }
    }
}
