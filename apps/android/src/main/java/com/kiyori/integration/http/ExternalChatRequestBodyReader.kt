package com.kiyori.integration.http

import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.InputStream
import java.nio.charset.Charset

/**
 * Thrown when a client sends a malformed or negative Content-Length header.
 */
class InvalidContentLengthException(message: String) : IllegalArgumentException(message)

/**
 * Thrown when a request body exceeds the configured byte budget.
 */
class PayloadTooLargeException(
    val declaredBytes: Long,
    val maxBytes: Long
) : IllegalArgumentException("Request body size $declaredBytes exceeds limit of $maxBytes bytes")

/**
 * Reads an HTTP request body from a NanoHTTPD stream with strict byte budgeting.
 *
 * NanoHTTPD keeps the request body on the same buffered stream as the headers and only forwards
 * what is left after the header terminator. Reading a fixed byte count is essential: a
 * character-based reader would stop early on multi-byte payloads and a single `read` call would
 * return whatever happened to arrive first.
 *
 * To prevent memory amplification (e.g. a client declaring a huge Content-Length and closing
 * immediately), bytes are accumulated incrementally in fixed-size chunks instead of pre-allocating
 * the full declared buffer upfront.
 */
object ExternalChatRequestBodyReader {

    const val DEFAULT_MAX_JSON_BODY_BYTES: Int = 4 * 1024 * 1024 // 4 MiB
    const val DEFAULT_MAX_PROXY_BODY_BYTES: Int = 16 * 1024 * 1024 // 16 MiB
    private const val CHUNK_SIZE_BYTES: Int = 8 * 1024

    fun parseContentLengthHeader(rawHeader: String?): Long? {
        val trimmed = rawHeader?.trim()
        if (trimmed.isNullOrEmpty()) return null
        val parsed = trimmed.toLongOrNull()
            ?: throw InvalidContentLengthException("Invalid Content-Length header")
        if (parsed < 0L) {
            throw InvalidContentLengthException("Negative Content-Length header: $parsed")
        }
        return parsed
    }

    fun readBytes(
        inputStream: InputStream,
        contentLength: Long,
        maxBytes: Int = DEFAULT_MAX_JSON_BODY_BYTES
    ): ByteArray {
        require(maxBytes >= 0) { "maxBytes must be non-negative" }
        if (contentLength < 0L) {
            throw InvalidContentLengthException("Unsupported Content-Length: $contentLength")
        }
        if (contentLength > maxBytes.toLong()) {
            throw PayloadTooLargeException(contentLength, maxBytes.toLong())
        }
        if (contentLength == 0L) {
            return ByteArray(0)
        }

        val expected = contentLength.toInt()
        val initialCapacity = minOf(expected, CHUNK_SIZE_BYTES)
        val output = ByteArrayOutputStream(initialCapacity)
        val chunk = ByteArray(minOf(expected, CHUNK_SIZE_BYTES))
        var remaining = expected

        while (remaining > 0) {
            val toRead = minOf(remaining, chunk.size)
            val read = inputStream.read(chunk, 0, toRead)
            if (read < 0) {
                throw EOFException("Unexpected end of stream while reading request body")
            }
            if (read > 0) {
                output.write(chunk, 0, read)
                remaining -= read
            }
        }
        return output.toByteArray()
    }

    fun read(
        inputStream: InputStream,
        contentLength: Long,
        charset: Charset,
        maxBytes: Int = DEFAULT_MAX_JSON_BODY_BYTES
    ): String {
        val bytes = readBytes(inputStream, contentLength, maxBytes)
        if (bytes.isEmpty()) return ""
        return String(bytes, charset)
    }
}
