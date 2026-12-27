package io.legado.app.help.readaloud.playback

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException

class AudioDownloadCommitTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun source(bytes: ByteArray) = folder.newFile().apply { writeBytes(bytes) }
    private fun target() = File(folder.newFolder(), "sentence.mp3")

    @Test
    fun interruptedCopyLeavesOldPlaceholderAndOtherRequestsFilesUntouched() = runTest {
        val bytes = ByteArray(DEFAULT_BUFFER_SIZE + 1) { 7 }
        val source = source(bytes)
        val target = target()
        val old = ByteArray(2160) { 3 }
        target.writeBytes(old)
        val other = File(target.parentFile, "other.part").apply { writeText("other") }
        val result = ReadAloudAudioStore.publishDownload(source, target) {
            object : ByteArrayInputStream(bytes) {
                override fun read(buffer: ByteArray, off: Int, len: Int): Int {
                    if (pos > 0) {
                        assertArrayEquals(old, target.readBytes())
                        throw IOException("interrupted")
                    }
                    return super.read(buffer, off, len)
                }
            }
        }
        assertNull(result)
        assertArrayEquals(old, target.readBytes())
        assertEquals("other", other.readText())
        assertEquals(setOf(other, target), target.parentFile!!.listFiles()!!.toSet())
        assertEquals(target, ReadAloudAudioStore.publishDownload(source, target))
        assertArrayEquals(bytes, target.readBytes())
    }

    @Test
    fun badSourceShortOrExtraInputAndFailedCloseCannotPublish() = runTest {
        val target = target()
        val bytes = byteArrayOf(1, 2, 3)
        for (size in listOf(0, 2160)) {
            assertNull(ReadAloudAudioStore.publishDownload(source(ByteArray(size)), target))
        }
        val source = source(bytes)
        for (size in listOf(2, 4)) {
            assertNull(ReadAloudAudioStore.publishDownload(source, target) { ByteArray(size).inputStream() })
        }
        assertNull(ReadAloudAudioStore.publishDownload(source, target) {
            object : ByteArrayInputStream(bytes) {
                override fun close() {
                    throw IOException("close failed")
                }
            }
        })
        assertTrue(target.parentFile!!.listFiles()!!.isEmpty())
    }

    @Test
    fun changedSourceFailsAndAnExistingDownloadDoesNotNeedTheSynthesisCache() = runTest {
        val bytes = byteArrayOf(1, 2, 3)
        val source = source(bytes)
        val target = target()
        assertNull(ReadAloudAudioStore.publishDownload(source, target) {
            it.writeBytes(byteArrayOf(4))
            bytes.inputStream()
        })
        assertTrue(target.parentFile!!.listFiles()!!.isEmpty())
        target.writeBytes(bytes)
        assertTrue(source.delete())
        assertEquals(target, ReadAloudAudioStore.publishDownload(source, target))
        assertArrayEquals(bytes, target.readBytes())
    }

    @Test
    fun cancellationAfterCopyAndBeforePublicationLeavesNoVisibleFile() = runTest {
        val bytes = byteArrayOf(1, 2, 3)
        val target = target()
        val writer = launch {
            val job = currentCoroutineContext().job
            ReadAloudAudioStore.publishDownload(source(bytes), target) {
                object : ByteArrayInputStream(bytes) {
                    override fun close() = job.cancel()
                }
            }
        }
        writer.join()
        assertTrue(writer.isCancelled)
        assertTrue(target.parentFile!!.listFiles()!!.isEmpty())
    }

    @Test
    fun cancellingOwnerCannotLetThirdWriterBypassAnExistingWaiter() = runTest {
        val first = source(byteArrayOf(1))
        val second = source(byteArrayOf(2))
        val third = source(byteArrayOf(3))
        val target = target()
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val a = launch(start = CoroutineStart.UNDISPATCHED) {
            ReadAloudAudioStore.publishDownload(first, target) { awaitCancellation() }
        }
        val b = async(start = CoroutineStart.UNDISPATCHED) {
            ReadAloudAudioStore.publishDownload(second, target) {
                entered.complete(Unit)
                release.await()
                it.inputStream()
            }
        }
        assertFalse(entered.isCompleted)
        a.cancelAndJoin()
        entered.await()
        val c = async(start = CoroutineStart.UNDISPATCHED) {
            ReadAloudAudioStore.publishDownload(third, target) { error("must reuse the committed file") }
        }
        assertFalse(c.isCompleted)
        assertFalse(target.exists())
        release.complete(Unit)
        assertEquals(target, b.await())
        assertEquals(target, c.await())
        assertArrayEquals(byteArrayOf(2), target.readBytes())
        assertEquals(listOf(target), target.parentFile!!.listFiles()!!.toList())
    }
}
