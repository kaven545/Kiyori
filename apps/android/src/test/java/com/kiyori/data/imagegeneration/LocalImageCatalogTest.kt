package com.kiyori.data.imagegeneration

import java.io.File
import java.security.MessageDigest
import java.util.concurrent.CancellationException
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = android.app.Application::class)
class LocalImageCatalogTest {
    @get:Rule val folder = TemporaryFolder()
    private fun sha(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    private val values = LocalImageFormat.KLEIN.requiredFiles.associateWith { "content:$it".toByteArray() }
    private fun spec() = LocalImageDownloadSpec("localdream-00000000-0000-0000-0000-000000000047", "Klein fixture", "a".repeat(40), "",
        values.values.sumOf { it.size.toLong() }, "b".repeat(64), values.mapValues { it.value.size.toLong() } + ("KLEIN" to 0L),
        LocalImageFormat.KLEIN, "author/model", resources = values.map { (name, bytes) ->
            LocalImageDownloadResource(name, "author/model", "a".repeat(40), "weights/$name", bytes.size.toLong(), sha(bytes))
        }, defaults = LocalImageModelDefaults(steps = 4, cfg = 1f, scheduler = "euler"))

    @Test fun pinnedCatalogCoversUpstreamFamiliesWithCompleteFilesAndCompatibleDeviceBounds() {
        val catalog = LocalImageDownloadCatalog.all(RuntimeEnvironment.getApplication())
        assertEquals(37, catalog.size)
        assertEquals(catalog.size, catalog.map { it.modelId }.distinct().size)
        assertTrue(catalog.map { it.format }.containsAll(setOf(LocalImageFormat.ANIMA_QNN, LocalImageFormat.SD15_MNN,
            LocalImageFormat.SD15_QNN, LocalImageFormat.SDXL_QNN, LocalImageFormat.ZIMAGE, LocalImageFormat.KLEIN, LocalImageFormat.QWEN_IMAGE, LocalImageFormat.KREA)))
        catalog.forEach {
            assertTrue(it.files.keys.containsAll(it.format.requiredFiles))
            assertNull("${it.name}: ${it.unsupportedReason("SM8850", 37)}", it.unsupportedReason("SM8850", 37))
            assertNotNull(it.unsupportedReason("SM8850", 34))
            if (it.format.qnn) assertNotNull(it.unsupportedReason("MT6991", 37))
        }
    }

    @Test fun multiFileCancellationResumesVerifiedPartsAndPublishesOnlyCompleteModel() {
        val store = LocalImageModelStore(folder.newFolder()); val download = LocalImageModelDownload(store, spec())
        var received = 0
        assertThrows(CancellationException::class.java) {
            download.install("SM8850", LocalImageDownloadSource.HF_MIRROR, { false }, { _, _, _ -> }) { url, file, offset, total, _, update ->
                assertTrue(url.startsWith("https://hf-mirror.com/author/model/resolve/")); assertEquals(0L, offset)
                val name = url.substringAfterLast('/'); val bytes = values.getValue(name)
                if (++received == 2) { file.writeBytes(bytes.copyOf(3)); update(3); throw CancellationException() }
                file.writeBytes(bytes); update(total)
            }
        }
        assertTrue(store.list().isEmpty()); assertTrue(download.pendingBytes() > 3)
        var resumed = false
        val result = download.install("SM8850", LocalImageDownloadSource.HUGGING_FACE, { false }, { _, done, total -> assertTrue(done in 0..total) }) {
            url, file, offset, total, _, update ->
            val bytes = values.getValue(url.substringAfterLast('/'))
            if (offset == 3L) resumed = true
            assertTrue("Previously verified first file must be reused", url.substringAfterLast('/') != values.keys.first())
            file.appendBytes(bytes.copyOfRange(offset.toInt(), bytes.size)); update(total)
        }
        assertTrue(resumed); assertFalse(result.cleanupPending); assertEquals(0, download.pendingBytes())
        assertEquals(4, result.model.defaultSteps); assertEquals(4, store.read(result.model.id).defaultSteps)
        store.acquire(result.model.id).use { assertTrue(File(it.directory, "KLEIN").isFile) }
    }

    @Test fun damagedResourceAndCacheMutationDuringImportNeverPublish() {
        val store = LocalImageModelStore(folder.newFolder()); val download = LocalImageModelDownload(store, spec())
        assertEquals("ANIMA_LOCAL_DOWNLOAD_DIGEST_MISMATCH", assertThrows(IllegalStateException::class.java) {
            download.install("SM8850", LocalImageDownloadSource.HUGGING_FACE, { false }, { _, _, _ -> }) { url, file, _, total, _, update ->
                val bytes = values.getValue(url.substringAfterLast('/')).copyOf().apply { this[0] = 0 }
                file.writeBytes(bytes); update(total)
            }
        }.message)
        assertTrue(store.list().isEmpty())
        val parts = values.mapValues { (name, bytes) -> File(folder.root, name).apply { writeBytes(bytes) } }
        val first = parts.keys.first()
        File(folder.root, first).appendText("changed")
        assertThrows(IllegalArgumentException::class.java) {
            store.importFilesWithId(parts, values.mapValues { sha(it.value) }, "Changed", LocalImageFormat.KLEIN, "", spec().modelId, { false }) { _, _ -> }
        }
        assertTrue(store.list().isEmpty()); assertFalse(File(store.root, ".import-${spec().modelId}").exists())
    }
}
