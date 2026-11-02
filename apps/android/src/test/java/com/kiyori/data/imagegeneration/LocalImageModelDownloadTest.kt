package com.kiyori.data.imagegeneration

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.CancellationException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 使用真实 ZIP、摘要、锁和发布目录，只替换网络传输；不代表 DSP 真机验收。 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = android.app.Application::class)
class LocalImageModelDownloadTest {
    @get:Rule val folder = TemporaryFolder()
    private val id = "localdream-00000000-0000-0000-0000-000000000009"
    private val files = (LocalImageFormat.ANIMA_QNN.requiredFiles + "vae_encoder.bin" + "config.json" + "ANIMA")
        .associateWith { when (it) { "ANIMA" -> byteArrayOf(); "config.json" -> "{}".toByteArray(); else -> "fixture:$it".toByteArray() } }
    private fun zip(values: Map<String, ByteArray> = files): ByteArray = ByteArrayOutputStream().use { output ->
        ZipOutputStream(output).use { stream -> values.forEach { (name, bytes) ->
            stream.putNextEntry(ZipEntry("output/qnn_models_anima_8gen3/$name").apply { time = 0 }); stream.write(bytes); stream.closeEntry()
        } }; output.toByteArray()
    }
    private fun spec(bytes: ByteArray = zip()) = LocalImageDownloadSpec(id, "Fixture Anima", "a".repeat(40),
        "anima.zip", bytes.size.toLong(), MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) },
        files.mapValues { it.value.size.toLong() })
    private fun install(download: LocalImageModelDownload, bytes: ByteArray = zip()): LocalImageModelDownload.Result =
        download.install("SM8850", LocalImageDownloadSource.HUGGING_FACE, { false }, { _, _, _ -> }) { url, output, offset, total, _, update ->
            assertTrue(url.startsWith("https://huggingface.co/xororz/anima-qnn/resolve/"))
            assertEquals(bytes.size.toLong(), total)
            output.outputStream().use { it.write(bytes) }; update(total)
            assertEquals(0, offset)
        }

    @Test fun nestedOfficialLayoutAndZeroMarkerPublishOneStableVerifiedModel() {
        val store = LocalImageModelStore(folder.newFolder())
        val download = LocalImageModelDownload(store, spec())
        val result = install(download)
        assertEquals(id, result.model.id); assertEquals("SM8850", result.model.targetSoc)
        assertFalse(result.cleanupPending); assertEquals(0, download.pendingBytes())
        store.acquire(id).use { lease ->
            assertEquals(files.keys, lease.model.files)
            assertTrue(File(lease.directory, "ANIMA").isFile)
            assertEquals(0, File(lease.directory, "ANIMA").length())
        }
        assertEquals(listOf(id), store.list().map { it.id })
    }

    @Test fun cancelledPartialSurvivesAndExplicitResumeStartsAtActualOffset() {
        val bytes = zip(); val store = LocalImageModelStore(folder.newFolder())
        val download = LocalImageModelDownload(store, spec(bytes)); val split = bytes.size / 2
        assertThrows(CancellationException::class.java) {
            download.install("SM8850", LocalImageDownloadSource.HF_MIRROR, { false }, { _, _, _ -> }) { url, output, offset, _, _, update ->
                assertTrue(url.startsWith("https://hf-mirror.com/")); assertEquals(0, offset)
                output.writeBytes(bytes.copyOf(split)); update(split.toLong())
                throw CancellationException("ANIMA_OPERATION_CANCELLED")
            }
        }
        assertEquals(split.toLong(), download.pendingBytes()); assertTrue(store.list().isEmpty())
        download.install("SM8850", LocalImageDownloadSource.HUGGING_FACE, { false }, { _, done, total -> assertTrue(done in 0..total) }) {
            _, output, offset, total, _, update ->
            assertEquals(split.toLong(), offset)
            output.appendBytes(bytes.copyOfRange(offset.toInt(), bytes.size)); update(total)
        }
        assertEquals(0, download.pendingBytes()); store.acquire(id).close()
    }

    @Test fun wrongDigestNeverPublishesAndRemovesOnlyItsOwnInvalidPackage() {
        val store = LocalImageModelStore(folder.newFolder()); val download = LocalImageModelDownload(store, spec())
        val unrelated = File(store.root, "keep.txt").apply { writeText("keep") }
        val bad = zip().apply { this[30] = (this[30].toInt() xor 1).toByte() }
        val error = assertThrows(IllegalStateException::class.java) { install(download, bad) }
        assertEquals("ANIMA_LOCAL_DOWNLOAD_DIGEST_MISMATCH", error.message)
        assertEquals(0, download.pendingBytes()); assertTrue(store.list().isEmpty()); assertEquals("keep", unrelated.readText())
    }

    @Test fun fixedDigestStillRequiresExactFileSetAndNonemptyWeights() {
        listOf(files - "clip.bin", files + ("clip.bin" to byteArrayOf()), files + ("unexpected.bin" to byteArrayOf(1))).forEach { content ->
            val bytes = zip(content); val store = LocalImageModelStore(folder.newFolder())
            val download = LocalImageModelDownload(store, spec(bytes))
            assertThrows(IllegalArgumentException::class.java) { install(download, bytes) }
            assertTrue(store.list().isEmpty())
            download.clear(); assertEquals(0, download.pendingBytes())
        }
    }

    @Test fun completedArchiveIsReusedAfterCancellationDuringInstall() {
        val store = LocalImageModelStore(folder.newFolder()); val download = LocalImageModelDownload(store, spec())
        var cancel = false
        assertThrows(CancellationException::class.java) {
            download.install("SM8850", LocalImageDownloadSource.HUGGING_FACE, { cancel }, { phase, _, _ ->
                if (phase == "安装 Fixture Anima") cancel = true
            }) { _, output, _, total, _, update -> output.writeBytes(zip()); update(total) }
        }
        assertTrue(store.list().isEmpty()); assertEquals(zip().size.toLong(), download.pendingBytes())
        download.install("SM8850", LocalImageDownloadSource.HUGGING_FACE, { false }, { _, _, _ -> }) {
            _, _, _, _, _, _ -> fail("A complete fixed archive must not be downloaded again")
        }
        store.acquire(id).close(); assertEquals(0, download.pendingBytes())
    }

    @Test fun duplicateInstallationDoesNotDownloadOrReplaceAndChecksExistingIntegrity() {
        val store = LocalImageModelStore(folder.newFolder()); val download = LocalImageModelDownload(store, spec())
        val first = install(download).model
        val second = download.install("SM8850", LocalImageDownloadSource.HF_MIRROR, { false }, { _, _, _ -> }) {
            _, _, _, _, _, _ -> fail("Already installed")
        }
        assertEquals(first, second.model)
        store.acquire(id).use {
            assertEquals("ANIMA_MODEL_IN_USE", assertThrows(IllegalStateException::class.java) { install(download) }.message)
        }
        File(store.root, "$id/clip.bin").writeText("broken")
        assertThrows(IllegalArgumentException::class.java) { install(download) }
        assertEquals("broken", File(store.root, "$id/clip.bin").readText())
    }

    @Test fun restartReclaimsOnlyKnownStagingAndNeverReplacesPublishedDirectory() {
        val store = LocalImageModelStore(folder.newFolder())
        val staging = File(store.root, ".import-$id").apply { mkdir() }
        File(staging, "clip.bin").writeText("incomplete")
        val first = install(LocalImageModelDownload(store, spec())).model
        assertFalse(staging.exists())
        assertThrows(IllegalArgumentException::class.java) {
            store.importZipWithId(ByteArrayInputStream(zip()), "replace", LocalImageFormat.ANIMA_QNN, "SM8850", id)
        }
        assertEquals(first, store.read(id))
        val other = "localdream-00000000-0000-0000-0000-000000000010"
        val unknown = File(store.root, ".import-$other").apply { mkdir() }
        File(unknown, "unknown.exe").writeText("keep")
        assertThrows(IllegalArgumentException::class.java) {
            store.importZipWithId(ByteArrayInputStream(zip()), "unsafe", LocalImageFormat.ANIMA_QNN, "SM8850", other)
        }
        assertTrue(File(unknown, "unknown.exe").isFile)
    }

    @Test fun clearPendingPreservesInstalledModelAndOtherFiles() {
        val store = LocalImageModelStore(folder.newFolder()); val download = LocalImageModelDownload(store, spec())
        val model = install(download).model
        val works = folder.newFile("work.png").apply { writeText("published") }
        download.clear(); store.acquire(id).close()
        assertEquals(model, store.read(id)); assertEquals("published", works.readText())
    }

    @Test fun canonicalPrivateRootAliasDoesNotRejectALegitimateInstallation() {
        val actual = folder.newFolder()
        // 不依赖 Windows 创建链接的权限；构造同一私有根的等价路径，模拟 Android 系统路径别名。
        val alias = File(actual, "../${actual.name}")
        assertNotEquals(alias.absoluteFile, alias.canonicalFile)
        val store = LocalImageModelStore(alias)
        val download = LocalImageModelDownload(store, spec())
        install(download)
        store.acquire(id).use { assertEquals(actual.canonicalFile, it.directory.canonicalFile.parentFile) }
        assertEquals(0, download.pendingBytes())
    }

    @Test fun recommendedEntryIsLimitedToSm8850AndPinnedForBothExplicitSources() {
        assertTrue(LocalImageDownloadCatalog.supported("SM8850", 35))
        assertTrue(LocalImageDownloadCatalog.supported("SM8850-AC", 36))
        listOf("MT6991", "SM8750", "SM88501", "").forEach { assertFalse(LocalImageDownloadCatalog.supported(it, 35)) }
        assertFalse(LocalImageDownloadCatalog.supported("SM8850", 34))
        val entry = LocalImageDownloadCatalog.anima
        assertEquals(5_733_890_440L, entry.unpackedBytes)
        assertTrue(entry.url(LocalImageDownloadSource.HUGGING_FACE).contains("/resolve/${entry.revision}/"))
        assertTrue(entry.url(LocalImageDownloadSource.HF_MIRROR).endsWith("/${entry.archive}"))
    }

    @Test fun storagePreflightStopsBeforeAnyNetworkOrPublication() {
        val store = LocalImageModelStore(folder.newFolder())
        val download = LocalImageModelDownload(store, spec()) { 0 }
        assertEquals("ANIMA_INSTALL_SPACE_REQUIRED", assertThrows(IllegalArgumentException::class.java) {
            download.install("SM8850", LocalImageDownloadSource.HUGGING_FACE, { false }, { _, _, _ -> }) {
                _, _, _, _, _, _ -> fail("Insufficient storage must not start network transfer")
            }
        }.message)
        assertTrue(store.list().isEmpty())
    }

    @Test fun animaDefaultsAndExplicitSequentialModeKeepLegacyParametersReadable() {
        val request = LocalImageRequest(id, LocalImageFormat.ANIMA_QNN, "a cat")
        request.validate(); assertEquals(6, request.steps); assertEquals(1f, request.cfg, 0f); assertEquals("euler", request.scheduler)
        assertTrue(request.lowRam); assertFalse(request.animaSequential)
        val sequential = request.copy(animaSequential = true)
        assertEquals(sequential, LocalImageRequest.parse(sequential.json().toString()))
        val legacy = request.json().apply { remove("anima_sequential") }.toString()
        assertFalse(LocalImageRequest.parse(legacy).animaSequential)
        assertThrows(IllegalArgumentException::class.java) { sequential.copy(lowRam = false).validate() }
        assertThrows(IllegalArgumentException::class.java) { sequential.copy(format = LocalImageFormat.SDXL_MNN).validate() }
    }
}
