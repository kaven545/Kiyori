package io.legado.app.utils

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderImportTextTest {
    @Test
    fun readsShortUnknownLengthUtf8OffCallerThreadAndClosesAtExactLimit() = runBlocking {
        val caller = Thread.currentThread()
        val text = "\uFEFF[{\"name\":\"词典\"}]\r\n"
        val bytes = text.toByteArray()
        var closes = 0
        val actual = readImportText(maxBytes = bytes.size) {
            assertNotSame(caller, Thread.currentThread())
            object : ByteArrayInputStream(bytes) {
                override fun available() = 0
                override fun read(b: ByteArray, off: Int, len: Int): Int =
                    super.read(b, off, minOf(1, len))

                override fun close() {
                    closes++
                    super.close()
                }
            }
        }
        assertEquals(text, actual)
        assertEquals(1, closes)
        val error = runCatching {
            readImportText(maxBytes = bytes.size - 1) { bytes.inputStream() }
        }.exceptionOrNull()
        assertTrue(error is ImportTooLarge)
    }

    @Test
    fun nullEmptyTruncatedOrFailedStreamsNeverReturnAPrefix() = runBlocking {
        assertTrue(runCatching { readImportText { null } }.exceptionOrNull() is IOException)
        for (bytes in listOf(byteArrayOf(), "  ".toByteArray(), byteArrayOf(65, 0xE4.toByte()))) {
            val error = runCatching { readImportText { bytes.inputStream() } }.exceptionOrNull()
            assertTrue(error is IOException)
        }
        var closed = false
        val failure = runCatching {
            readImportText {
                object : ByteArrayInputStream("partial".toByteArray()) {
                    override fun read(b: ByteArray, off: Int, len: Int): Int {
                        if (pos > 0) throw IOException()
                        return super.read(b, off, len)
                    }

                    override fun close() {
                        closed = true
                        super.close()
                    }
                }
            }
        }.exceptionOrNull()
        assertTrue(failure is IOException)
        assertTrue(closed)
    }

    @Test
    fun multiTtsPreservesPlainYamlAndFirstYamlInZip() = runBlocking {
        val yaml = "角色:\n  - 配音\n"
        assertEquals(yaml, readImportText(multiTts = true) { yaml.byteInputStream() })
        val archive = zip("a.txt" to "skip", "dir/a.YAML" to yaml, "b.yaml" to "later")
        assertEquals(yaml, readImportText(multiTts = true) { archive.inputStream() })
        val error = runCatching {
            readImportText(multiTts = true) { zip("empty.txt" to "skip").inputStream() }
        }.exceptionOrNull()
        assertTrue(error is IOException)
    }

    @Test
    fun multiTtsCountsSkippedInflatedEntriesAndRawBytesAfterFirstYaml() = runBlocking {
        val expanded = zip("a.txt" to "x".repeat(1100), "b.yaml" to "y".repeat(1100))
        assertTrue(expanded.size < 2048)
        val overflow = runCatching {
            readImportText(multiTts = true, maxBytes = 2048) { expanded.inputStream() }
        }.exceptionOrNull()
        assertTrue(overflow is ImportTooLarge)
        val raw = zip("a.yaml" to "first") + ByteArray(9000)
        val trailing = runCatching {
            readImportText(multiTts = true, maxBytes = 8192) { raw.inputStream() }
        }.exceptionOrNull()
        assertTrue(trailing is ImportTooLarge)
    }

    @Test
    fun onlyLatestPickerCanReturnOnceEvenAcrossHostPause() = runBlocking {
        val importer = ReaderImport(this, { it() }) { throw AssertionError(it) }
        val owner = Any()
        val types = arrayOf("application/json")
        val old = importer.beginSelection(owner, types)
        val current = importer.beginSelection(owner, types)
        types[0] = "text/plain"
        assertEquals("application/json", current.types.single())
        importer.cancelReading()
        assertTrue(!importer.takeSelection(old))
        assertTrue(importer.takeSelection(current))
        assertTrue(!importer.takeSelection(current))
        val other = importer.beginSelection(Any(), types)
        importer.cancel()
        assertTrue(!importer.takeSelection(other))
    }

    @Test
    fun replacementDropsLateSuccessAndFailureAndKeepsNewSelection() = runBlocking {
        withTimeout(5_000) {
            for (fail in listOf(false, true)) {
                val entered = CompletableDeferred<Unit>()
                val release = CountDownLatch(1)
                val delivered = mutableListOf<String>()
                var closed = false
                coroutineScope {
                    val importer = ReaderImport(this, { it() }) { throw AssertionError(it) }
                    importer.read(false, {
                        object : ByteArrayInputStream("old".toByteArray()) {
                            override fun read(b: ByteArray, off: Int, len: Int): Int {
                                entered.complete(Unit)
                                try {
                                    release.await(3, TimeUnit.SECONDS)
                                } catch (_: InterruptedException) {
                                    // 模拟忽略线程中断、仍可能返回旧内容的文件提供方。
                                }
                                if (fail) throw IOException()
                                return super.read(b, off, len)
                            }

                            override fun close() {
                                closed = true
                                super.close()
                            }
                        }
                    }) { delivered.add(it) }
                    entered.await()
                    importer.read(false, { "new".byteInputStream() }) { delivered.add(it) }
                    release.countDown()
                }
                assertEquals(listOf("new"), delivered)
                assertTrue(closed)
            }
        }
    }

    @Test
    fun onlyActivePageReportsAnUnreadableSelection() = runBlocking {
        val failures = mutableListOf<Exception>()
        for (active in listOf(true, false)) {
            coroutineScope {
                val importer = ReaderImport(this, { show -> if (active) show() }) { failures.add(it) }
                importer.read(false, { null }) { error("Unexpected text") }
            }
        }
        assertEquals(1, failures.size)
    }

    private fun zip(vararg entries: Pair<String, String>): ByteArray {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { archive ->
            for ((name, value) in entries) {
                archive.putNextEntry(ZipEntry(name))
                archive.write(value.toByteArray())
                archive.closeEntry()
            }
        }
        return bytes.toByteArray()
    }
}
