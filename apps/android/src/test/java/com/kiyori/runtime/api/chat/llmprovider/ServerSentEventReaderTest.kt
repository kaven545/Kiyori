package com.kiyori.runtime.api.chat.llmprovider

import java.io.BufferedReader
import java.io.ByteArrayInputStream
import java.io.EOFException
import java.io.StringReader
import java.nio.charset.CharacterCodingException
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test

class ServerSentEventReaderTest {
    @Test fun corruptedUtf8NeverRewritesACommittedToolOrReleasesItsPrefix() {
        val prefix = "\uFEFFdata: 中文🙂\uFFFD\n\ndata: {\"arguments\":\""
        val suffix = "\"}\n\ndata: later\n\n"
        val malformed = listOf(
            byteArrayOf(0xff.toByte()),
            byteArrayOf(0xc0.toByte(), 0xaf.toByte()),
            byteArrayOf(0xed.toByte(), 0xa0.toByte(), 0x80.toByte()),
            byteArrayOf(0xf0.toByte(), 0x9f.toByte()),
        )
        for (bad in malformed) {
            for (tail in listOf(suffix, "")) {
                val bytes = prefix.toByteArray() + bad + tail.toByteArray()
                bytes.toResponseBody().use { body ->
                    val reader = ServerSentEventReader(ServerSentEventReader.strictUtf8(body.byteStream()), 4096)
                    assertEquals("中文🙂\uFFFD", reader.readData())
                    val error = assertThrows(CharacterCodingException::class.java) { reader.readData() }
                    assertSame(error, runCatching { reader.readData() }.exceptionOrNull())
                }
            }
        }
    }

    @Test fun strictUtf8SurvivesEveryByteBoundaryAndPreservesClosedFramesBeforeErrors() {
        val first = "中🙂".repeat(2048)
        val bytes = ("\uFEFFdata: $first\r\n\r\ndata: {\"type\":\"response.completed\"}").toByteArray() +
            byteArrayOf(0xff.toByte())
        for (chunk in listOf(1, 2, 3, 5, 8191, 8192)) {
            val stream = object : ByteArrayInputStream(bytes) {
                override fun read(b: ByteArray, off: Int, len: Int) = super.read(b, off, minOf(len, chunk))
            }
            ServerSentEventReader.strictUtf8(stream).use { reader ->
                val events = ServerSentEventReader(reader)
                assertEquals(first, events.readData())
                assertThrows(CharacterCodingException::class.java) { events.readData() }
            }
        }
    }

    @Test fun budgetIsPerEventAndCountsOnlyJoinedUtf8Data() {
        val value = "Aé中😀\n "
        val limit = value.toByteArray(Charsets.UTF_8).size
        val frame = ": long heartbeat\r\nignored: unrelated\ndata: Aé中😀\r\ndata:  \r\n\r\n"
        val exact = ServerSentEventReader((frame + frame).reader().buffered(1), limit)
        assertEquals(value, exact.readData())
        assertEquals(value, exact.readData())
        assertNull(exact.readData())
        for (budget in 0 until limit) {
            val small = ServerSentEventReader(frame.reader().buffered(1), budget)
            val error = assertThrows(ServerSentEventLimitException::class.java) { small.readData() }
            assertSame(error, runCatching { small.readData() }.exceptionOrNull())
            assertNull(small.pendingReadFailure)
        }
        assertEquals("", ServerSentEventReader("data\n\n".reader().buffered(), 0).readData())
        assertThrows(ServerSentEventLimitException::class.java) {
            ServerSentEventReader("data: x\ndata".reader().buffered(), 1).readData()
        }
    }

    @Test fun strictUtf8PreservesCleanTailAndNormalEof() {
        val text = "🙂中文".repeat(8192)
        ServerSentEventReader.strictUtf8("data: $text".byteInputStream()).use { reader ->
            val events = ServerSentEventReader(reader)
            assertEquals(text, events.readData())
            assertNull(events.readData())
            assertNull(events.readData())
        }
    }

    @Test fun interruptedCodePointCannotTurnThePreviousByteIntoAnEventBoundary() {
        val terminal = """{"type":"response.completed"}"""
        val emoji = "🙂".toByteArray()
        for (size in 0..emoji.size) {
            val bytes = "data: prior\n\ndata: $terminal".toByteArray() + emoji.copyOf(size)
            val failure = EOFException("transport failure")
            val stream = object : ByteArrayInputStream(bytes) {
                override fun read(b: ByteArray, off: Int, len: Int): Int =
                    super.read(b, off, len).also { if (it < 0) throw failure }
            }
            ServerSentEventReader.strictUtf8(stream).use { reader ->
                val events = ServerSentEventReader(reader)
                assertEquals("prior", events.readData())
                if (size == 0) assertEquals(terminal, events.readData())
                if (size == emoji.size) assertEquals("$terminal🙂", events.readData())
                assertSame("cut $size", failure, runCatching { events.readData() }.exceptionOrNull())
                assertSame(failure, events.pendingReadFailure)
                assertSame(failure, runCatching { events.readData() }.exceptionOrNull())
            }
        }
    }

    @Test fun rejectsOversizedLineBeforeReadingItsTailOrAnotherEvent() {
        var reads = 0
        val input = object : BufferedReader(StringReader("data: abcdef\n\ndata: ok\n\n")) {
            override fun read(): Int {
                reads++
                return super.read()
            }
        }
        val limited = ServerSentEventReader(input, 3)
        assertThrows(ServerSentEventLimitException::class.java) { limited.readData() }
        assertThrows(ServerSentEventLimitException::class.java) { limited.readData() }
        assertEquals("data: abcd".length, reads)
    }

    @Test fun everyCutPreservesFieldBoundariesAndOriginalFailure() {
        val wire = "\uFEFFdata: 中😀\r\ndata:  x:y\r:\ndata\r\n\r\nevent: no\n" +
            "datax: bad\rData: bad\ndata : bad\ndata:\n\ndata:\t\uFEFFz\n\rdata: tail"
        for (offset in 0..wire.length) {
            val prefix = wire.take(offset)
            val expected = mutableListOf<String>()
            val lines = mutableListOf<String>()
            for (line in prefix.removePrefix("\uFEFF").lines()) {
                when {
                    line.isEmpty() && lines.isNotEmpty() -> {
                        expected.add(lines.joinToString("\n"))
                        lines.clear()
                    }
                    line == "data" -> lines.add("")
                    line.startsWith("data:") -> lines.add(line.substring(5).removePrefix(" "))
                }
            }
            if (lines.isNotEmpty()) expected.add(lines.joinToString("\n"))
            val clean = ServerSentEventReader(prefix.reader().buffered(1))
            assertEquals("EOF $offset", expected, generateSequence { clean.readData() }.toList())
            val failure = EOFException("cut $offset")
            val interrupted = ServerSentEventReader(object : BufferedReader(StringReader(prefix), 1) {
                override fun read(): Int = super.read().also { if (it < 0) throw failure }
            })
            for (value in expected) assertEquals("IO $offset", value, interrupted.readData())
            assertSame(failure, runCatching { interrupted.readData() }.exceptionOrNull())
            assertSame(failure, runCatching { interrupted.readData() }.exceptionOrNull())
        }
    }

    @Test fun ignoredFieldsCannotLeakIntoDataOnLongLines() {
        val ignored = "x".repeat(2 * 1024 * 1024)
        val input = "data: a\n:$ignored\ndata$ignored: b\nid: $ignored\ndata: c\n\n"
        val reader = ServerSentEventReader(input.reader().buffered(71))
        assertEquals("a\nc", reader.readData())
        assertNull(reader.readData())
    }

    @Test fun largeUnicodeTailAndMultilineDataSurviveAllLineEndings() {
        for (separator in listOf("\n", "\r", "\r\n")) {
            val text = "中文🙂".repeat(4096)
            val raw = "data: {${separator}data: \"text\":\"$text\"$separator" + "data: }"
            val failure = EOFException("truncated framing")
            val transport = object : BufferedReader(StringReader(raw), 17) {
                override fun read(): Int {
                    val next = super.read()
                    if (next < 0) throw failure
                    return next
                }
            }
            val reader = ServerSentEventReader(transport)
            assertEquals("{\n\"text\":\"$text\"\n}", reader.readData())
            assertSame(failure, runCatching { reader.readData() }.exceptionOrNull())
        }
    }

    @Test fun interruptedTransportDeliversBufferedDataThenTheOriginalFailure() {
        val failure = EOFException("missing HTTP chunk terminator")
        val transport = object : BufferedReader(StringReader("")) {
            private val text = "data: {\"type\":\"response.output_text.delta\",\"delta\":\"last text\"}\n"
            private var offset = 0
            override fun read(): Int {
                if (offset < text.length) return text[offset++].code
                throw failure
            }
        }
        val reader = ServerSentEventReader(transport)
        assertEquals("{\"type\":\"response.output_text.delta\",\"delta\":\"last text\"}", reader.readData())
        assertSame(failure, runCatching { reader.readData() }.exceptionOrNull())
        assertSame(failure, runCatching { reader.readData() }.exceptionOrNull())
    }

    @Test fun joinsDataLinesAndIgnoresTransportFields() {
        val reader = ServerSentEventReader(("\uFEFF: heartbeat\r\nevent: response.completed\r\nid: 3\r\n" +
            "data: {\r\ndata:   \"type\": \"response.completed\"\r\ndata: }\r\n\r\n" +
            ": ping\n\ndata: [DONE]\n\n").reader().buffered())
        assertEquals("{\n  \"type\": \"response.completed\"\n}", reader.readData())
        assertEquals("[DONE]", reader.readData())
        assertNull(reader.readData())
    }

    @Test fun eofDoesNotInventATerminalEvent() {
        val reader = ServerSentEventReader("data: partial".reader().buffered())
        assertEquals("partial", reader.readData())
        assertNull(reader.readData())
    }

    @Test fun emptyDataAndCommentsAreDistinctFromEof() {
        val reader = ServerSentEventReader(": ping\n\ndata\n\ndata: next\n\n".reader().buffered())
        assertEquals("", reader.readData())
        assertEquals("next", reader.readData())
        assertNull(reader.readData())
    }
}
