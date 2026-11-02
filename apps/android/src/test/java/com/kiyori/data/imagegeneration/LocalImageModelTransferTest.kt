package com.kiyori.data.imagegeneration

import java.io.ByteArrayInputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CancellationException
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LocalImageModelTransferTest {
    @get:Rule val folder = TemporaryFolder()
    private val url = "https://models.example.test/pinned.zip"
    private class Response(private val status: Int, private val headers: Map<String, String>, val bytes: ByteArray) :
        HttpURLConnection(URL("https://models.example.test/pinned.zip")) {
        var disconnected = false
        override fun connect() = Unit
        override fun disconnect() { disconnected = true }
        override fun usingProxy() = false
        override fun getResponseCode() = status
        override fun getHeaderField(name: String) = headers[name]
        override fun getInputStream() = ByteArrayInputStream(bytes)
    }
    private fun response(offset: Int = 0, body: ByteArray = ByteArray(10 - offset) { (it + offset).toByte() },
        status: Int = 206, range: String = "bytes $offset-9/10", encoding: String = "identity", length: String = (10 - offset).toString()) =
        Response(status, mapOf("Content-Range" to range, "Content-Encoding" to encoding, "Content-Length" to length), body)
    private fun receive(output: File, reply: Response, cancelled: () -> Boolean = { false }, update: (Long) -> Unit = {}) =
        LocalImageModelTransfer.receive(url, output, output.length(), 10, cancelled, update) { reply }

    @Test fun fullTransferAndResumeSendExactRangeAndAppendWithoutDuplicatingPrefix() {
        listOf(0, 3).forEach { offset ->
            val output = folder.newFile().apply { writeBytes(ByteArray(offset) { it.toByte() }) }
            val reply = response(offset); val progress = mutableListOf<Long>()
            receive(output, reply, update = progress::add)
            assertArrayEquals(ByteArray(10) { it.toByte() }, output.readBytes())
            assertEquals("bytes=$offset-9", reply.getRequestProperty("Range"))
            assertEquals("identity", reply.getRequestProperty("Accept-Encoding"))
            assertEquals(listOf(10L), progress); assertTrue(reply.disconnected)
        }
    }

    @Test fun ignoredRangeWrongTotalEncodingAndLengthCannotAlterExistingPrefix() {
        listOf(response(3, status = 200), response(3, status = 403), response(3, range = "bytes 3-9/11"),
            response(3, range = "bytes 0-6/10"), response(3, encoding = "gzip"), response(3, length = "8")).forEach { reply ->
            val output = folder.newFile().apply { writeBytes(byteArrayOf(0, 1, 2)) }
            assertThrows(RuntimeException::class.java) { receive(output, reply) }
            assertArrayEquals(byteArrayOf(0, 1, 2), output.readBytes()); assertTrue(reply.disconnected)
        }
    }

    @Test fun shortBodyKeepsRealPrefixForUserRetryAndLongBodyCannotOverrun() {
        val output = folder.newFile()
        val short = response(body = byteArrayOf(0, 1, 2))
        assertEquals("ANIMA_LOCAL_DOWNLOAD_IO_FAILED", assertThrows(IllegalStateException::class.java) { receive(output, short) }.message)
        assertArrayEquals(byteArrayOf(0, 1, 2), output.readBytes()); assertTrue(short.disconnected)
        receive(output, response(3)); assertArrayEquals(ByteArray(10) { it.toByte() }, output.readBytes())
        val empty = folder.newFile(); val long = response(body = ByteArray(11))
        assertEquals("ANIMA_LOCAL_DOWNLOAD_SIZE_INVALID", assertThrows(IllegalArgumentException::class.java) { receive(empty, long) }.message)
        assertEquals(0, empty.length()); assertTrue(long.disconnected)
    }

    @Test fun cancellationBeforeConnectDoesNotSendRequestAndDuringTransferPreservesPrefix() {
        val output = folder.newFile()
        assertThrows(CancellationException::class.java) {
            LocalImageModelTransfer.receive(url, output, 0, 10, { true }, {}) { fail("Cancelled before connection"); error("unreachable") }
        }
        var cancel = false; val reply = response()
        assertThrows(CancellationException::class.java) { receive(output, reply, { cancel }) { cancel = true } }
        assertEquals(10, output.length()); assertTrue(reply.disconnected)
        // 即使网络恰好传完才取消，也要由调用方重新完整校验，不能把进度满格当安装成功。
    }

    @Test fun invalidOffsetAndPlainHttpAreRejectedBeforeOpeningConnection() {
        val output = folder.newFile().apply { writeText("prefix") }
        assertThrows(IllegalArgumentException::class.java) {
            LocalImageModelTransfer.receive(url, output, 0, 10, { false }, {}) { fail("Invalid offset"); error("unreachable") }
        }
        assertThrows(IllegalArgumentException::class.java) {
            LocalImageModelTransfer.receive("http://models.example.test/archive", output, output.length(), 10, { false }, {}) { fail("HTTP"); error("unreachable") }
        }
        assertEquals("prefix", output.readText())
    }

    @Test fun smallNonLfsFileAcceptsFullResponseAndVerifiesResumePrefixBeforeAppending() {
        for (offset in listOf(0, 3)) {
            val output = folder.newFile().apply { writeBytes(ByteArray(offset) { it.toByte() }) }
            val response = Response(200, mapOf("Content-Length" to "10"), ByteArray(10) { it.toByte() })
            LocalImageModelTransfer.receive(url, output, offset.toLong(), 10, { false }, {}, allowSmallFullResponse = true) { response }
            assertArrayEquals(ByteArray(10) { it.toByte() }, output.readBytes())
        }
        val output = folder.newFile().apply { writeBytes(byteArrayOf(9, 9, 9)) }
        assertThrows(IllegalArgumentException::class.java) {
            LocalImageModelTransfer.receive(url, output, 3, 10, { false }, {}, allowSmallFullResponse = true) {
                Response(200, mapOf("Content-Length" to "10"), ByteArray(10) { it.toByte() })
            }
        }
        assertArrayEquals(byteArrayOf(9, 9, 9), output.readBytes())
    }
}
