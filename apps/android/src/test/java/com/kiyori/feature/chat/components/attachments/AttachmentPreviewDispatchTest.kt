package com.kiyori.feature.chat.components.attachments

import com.kiyori.platform.util.MediaPoolManager.MediaData
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AttachmentPreviewDispatchTest {
    @get:Rule val temporary = TemporaryFolder()
    private val audio = AttachmentPreviewRequest("media_pool:clip", "audio/*")
    private val data = MediaData("AQID", "audio/mpeg")
    private val previewDir get() = File(temporary.root, "media_pool_preview")

    @Test fun coldAndWarmLookupsAndMetadataUseIoWhileEstimationAndDecodeUseCpu() = runBlocking {
        val io = Executors.newSingleThreadExecutor { Thread(it, "preview-io") }.asCoroutineDispatcher()
        val cpu = Executors.newSingleThreadExecutor { Thread(it, "preview-cpu") }.asCoroutineDispatcher()
        var reads = 0
        try {
            val loader = AttachmentPreviewLoader(
                cacheDir = {
                    assertEquals("preview-io", Thread.currentThread().name)
                    temporary.root
                },
                getMedia = { key ->
                    assertEquals("preview-io", Thread.currentThread().name)
                    assertEquals("clip", key)
                    if (++reads == 1) data.copy() else data
                },
                estimate = {
                    assertEquals("preview-cpu", Thread.currentThread().name)
                    3
                },
                decode = {
                    assertEquals("preview-cpu", Thread.currentThread().name)
                    byteArrayOf(1, 2, 3)
                },
                io = io,
                cpu = cpu,
            )
            val first = requireNotNull(loader.preparePreview(audio) { audio })
            assertEquals("mp3", first.extension)
            assertArrayEquals(byteArrayOf(1, 2, 3), first.readBytes())
            assertEquals(first, loader.preparePreview(audio) { audio })
            assertEquals(4, reads)
            assertEquals(listOf(first), previewDir.listFiles()?.toList())
        } finally {
            io.close()
            cpu.close()
        }
    }

    @Test fun pathsUrisAndInvalidPoolKeysCannotReachThePool() = runBlocking {
        val loader = AttachmentPreviewLoader(
            cacheDir = { error("unexpected write") },
            getMedia = { error("unexpected lookup") },
        )
        val file = temporary.newFile("clip.mp3")
        val local = AttachmentPreviewRequest(file.absolutePath, "audio/mpeg")
        assertEquals(file, loader.preparePreview(local) { local })
        for (id in listOf("content://media/1", "file:///clip.mp3", "media_pool:", "media_pool:..", "media_pool:../clip", "media_pool:a\\b")) {
            val request = AttachmentPreviewRequest(id, "video/*")
            assertNull(loader.preparePreview(request) { request })
        }
    }

    @Test fun estimateAndActualDecodeAreBoundedIndependently() = runBlocking {
        val max = 20 * 1024 * 1024
        var decodes = 0
        for (size in listOf(null, max + 1, max)) {
            val loader = AttachmentPreviewLoader(
                cacheDir = { error("over budget") },
                getMedia = { data },
                estimate = { size },
                decode = {
                    decodes++
                    ByteArray(max + 1)
                },
            )
            assertNull(loader.preparePreview(audio) { audio })
        }
        assertEquals(1, decodes)
        assertFalse(previewDir.exists())
    }

    @Test fun changedIdTypeOrReopenedIdentityRejectsEachLateStage() = runBlocking {
        val replacements = listOf(
            AttachmentPreviewRequest("media_pool:other", audio.mimeType),
            AttachmentPreviewRequest(audio.id, "video/*"),
            AttachmentPreviewRequest(audio.id, audio.mimeType),
        )
        for ((stage, replacement) in replacements.withIndex()) {
            val current = AtomicReference(audio)
            var reads = 0
            val loader = AttachmentPreviewLoader(
                cacheDir = { temporary.root },
                getMedia = {
                    reads++
                    if (stage == 0 || (stage == 2 && reads == 2)) current.set(replacement)
                    data
                },
                decode = {
                    if (stage == 1) current.set(replacement)
                    byteArrayOf(1)
                },
            )
            assertNull(loader.preparePreview(audio) { current.get() })
            assertEquals(if (stage == 2) 2 else 1, reads)
            if (stage < 2) assertFalse(previewDir.exists())
            assertTrue(previewDir.listFiles().isNullOrEmpty())
        }
    }

    @Test fun removedOrReplacedEntryDuringWriteCannotPublishAndLeavesNoPendingFile() = runBlocking {
        for (changed in listOf(null, data.copy(base64 = "AA=="), data.copy(mimeType = "video/mp4"))) {
            var reads = 0
            val loader = AttachmentPreviewLoader(
                cacheDir = { temporary.root },
                getMedia = { if (++reads == 1) data else changed },
                decode = { byteArrayOf(1) },
            )
            assertNull(loader.preparePreview(audio) { audio })
            assertEquals(2, reads)
            assertTrue(requireNotNull(previewDir.listFiles()).isEmpty())
        }
    }

    @Test fun cancellationAfterWriteCleansOnlyTheUnpublishedFile() = runBlocking {
        val task = async {
            val owner = currentCoroutineContext().job
            var reads = 0
            val loader = AttachmentPreviewLoader(
                cacheDir = { temporary.root },
                getMedia = {
                    if (++reads == 2) owner.cancel()
                    data
                },
                decode = { byteArrayOf(1) },
            )
            loader.preparePreview(audio) { audio }
        }
        task.join()
        assertTrue(task.isCancelled)
        assertTrue(requireNotNull(previewDir.listFiles()).isEmpty())
    }

    @Test fun laterVideoBytesDoNotOverwriteAnAlreadySharedFile() = runBlocking {
        val video = AttachmentPreviewRequest("media_pool:clip", "video/*")
        suspend fun load(version: String): File {
            val loader = AttachmentPreviewLoader(
                cacheDir = { temporary.root },
                getMedia = { MediaData(version, "video/mp4") },
                decode = { it.toByteArray() },
            )
            return requireNotNull(loader.preparePreview(video) { video })
        }
        val first = load("AQID")
        val second = load("BAUG")
        assertNotEquals(first, second)
        assertEquals("mp4", second.extension)
        assertEquals("AQID", first.readText())
        assertEquals("BAUG", second.readText())
    }
}
