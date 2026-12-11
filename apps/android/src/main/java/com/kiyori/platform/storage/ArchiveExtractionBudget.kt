package com.kiyori.platform.storage

import java.io.FilterInputStream
import java.io.FilterOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipInputStream

/**
 * OutputStream wrapper that flushes on [close] without closing the underlying stream.
 *
 * Used so ZipOutputStream / BufferedOutputStream can execute `finish()`, flush buffers,
 * and release native Deflater resources while keeping the underlying FileOutputStream
 * open for `fos.flush(); fos.fd.sync()` before the outer `.use` closes the descriptor.
 */
internal class NonClosingOutputStream(out: OutputStream) : FilterOutputStream(out) {
    override fun write(b: ByteArray, off: Int, len: Int) {
        out.write(b, off, len)
    }

    override fun close() {
        out.flush()
    }
}

/**
 * InputStream wrapper that tracks total bytes read from the underlying compressed stream,
 * enabling real-time compression ratio enforcement even for streaming ZIP entries whose
 * `ZipEntry.compressedSize` is `-1` until after the data descriptor is read.
 */
class CountingInputStream(input: InputStream) : FilterInputStream(input) {
    @Volatile
    var bytesRead: Long = 0L
        private set

    override fun read(): Int {
        val value = super.read()
        if (value >= 0) {
            bytesRead++
        }
        return value
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        val count = super.read(b, off, len)
        if (count > 0) {
            bytesRead += count.toLong()
        }
        return count
    }

    override fun skip(n: Long): Long {
        val skipped = super.skip(n)
        if (skipped > 0) {
            bytesRead += skipped
        }
        return skipped
    }
}

/**
 * Enforces bounded resource budgets during archive extraction to defend against
 * zip bombs, extreme compression ratios (including streaming data-descriptor entries
 * where `ZipEntry.compressedSize == -1` before EOF), excessive file counts, and
 * unbounded skipped entries.
 *
 * All limits are enforced against actual streamed bytes (never trusting ZIP header metadata alone).
 */
class ArchiveExtractionBudget(
    val maxEntries: Int = DEFAULT_MAX_ENTRIES,
    val maxSingleFileBytes: Long = DEFAULT_MAX_SINGLE_FILE_BYTES,
    val maxTotalBytes: Long = DEFAULT_MAX_TOTAL_BYTES,
    val maxCompressionRatio: Double = DEFAULT_MAX_COMPRESSION_RATIO,
    val ratioCheckMinBytes: Long = DEFAULT_RATIO_CHECK_MIN_BYTES,
    val maxCompressedInputBytes: Long = DEFAULT_MAX_COMPRESSED_INPUT_BYTES
) {
    private var entryCount: Int = 0
    private var totalUncompressedBytes: Long = 0L

    fun validateCompressedInputSize(compressedBytes: Long) {
        if (compressedBytes > maxCompressedInputBytes) {
            throw IllegalArgumentException(
                "Archive compressed input exceeds maximum size ($maxCompressedInputBytes bytes)"
            )
        }
    }

    fun onEntry(entryName: String, declaredSize: Long) {
        entryCount++
        if (entryCount > maxEntries) {
            throw IllegalArgumentException(
                "Archive exceeds maximum entry count ($maxEntries)"
            )
        }
        if (declaredSize > maxSingleFileBytes) {
            throw IllegalArgumentException(
                "Archive entry '$entryName' exceeds maximum file size ($maxSingleFileBytes bytes)"
            )
        }
    }

    fun onBytesWritten(
        entryName: String,
        entryBytesSoFar: Long,
        deltaBytes: Int,
        compressedSize: Long,
        observedCompressedDeltaBytes: Long = -1L
    ) {
        if (deltaBytes <= 0) return
        if (entryBytesSoFar > maxSingleFileBytes) {
            throw IllegalArgumentException(
                "Archive entry '$entryName' exceeds maximum file size ($maxSingleFileBytes bytes)"
            )
        }
        totalUncompressedBytes += deltaBytes.toLong()
        if (totalUncompressedBytes > maxTotalBytes) {
            throw IllegalArgumentException(
                "Archive exceeds maximum total uncompressed size ($maxTotalBytes bytes)"
            )
        }
        checkCompressionRatio(
            entryName = entryName,
            uncompressedBytes = entryBytesSoFar,
            compressedSize = compressedSize,
            observedCompressedBytes = observedCompressedDeltaBytes
        )
    }

    /**
     * Must be called after an entry reaches EOF (`ZipInputStream.read() < 0`) so streaming ZIPs
     * with data descriptors (whose `entry.compressedSize` was `-1` before EOF) still have their
     * final compression ratio enforced before the entry is accepted.
     */
    fun onEntryFinished(
        entryName: String,
        entryBytesWritten: Long,
        finalCompressedSize: Long,
        observedCompressedBytes: Long = -1L
    ) {
        checkCompressionRatio(
            entryName = entryName,
            uncompressedBytes = entryBytesWritten,
            compressedSize = finalCompressedSize,
            observedCompressedBytes = observedCompressedBytes
        )
    }

    private fun checkCompressionRatio(
        entryName: String,
        uncompressedBytes: Long,
        compressedSize: Long,
        observedCompressedBytes: Long
    ) {
        if (uncompressedBytes < ratioCheckMinBytes) return
        val effectiveCompressed = when {
            compressedSize > 0L -> compressedSize
            observedCompressedBytes > 0L -> observedCompressedBytes
            else -> return
        }
        val ratio = uncompressedBytes.toDouble() / effectiveCompressed.toDouble()
        if (ratio > maxCompressionRatio) {
            throw IllegalArgumentException(
                "Archive entry '$entryName' exceeds maximum compression ratio ($maxCompressionRatio)"
            )
        }
    }

    companion object {
        const val DEFAULT_MAX_ENTRIES: Int = 10_000
        const val DEFAULT_MAX_SINGLE_FILE_BYTES: Long = 64L * 1024L * 1024L // 64 MiB
        const val DEFAULT_MAX_TOTAL_BYTES: Long = 256L * 1024L * 1024L // 256 MiB
        const val DEFAULT_MAX_COMPRESSION_RATIO: Double = 100.0
        const val DEFAULT_RATIO_CHECK_MIN_BYTES: Long = 1L * 1024L * 1024L // 1 MiB
        const val DEFAULT_MAX_COMPRESSED_INPUT_BYTES: Long = 2L * 1024L * 1024L * 1024L // 2 GiB

        /**
         * Copies an input stream to an output stream with an explicit hard byte cap,
         * preventing unbounded disk exhaustion while caching external ContentResolver URIs.
         */
        fun copyStreamWithLimit(
            input: InputStream,
            output: OutputStream,
            maxBytes: Long,
            bufferSize: Int = 64 * 1024
        ): Long {
            val buffer = ByteArray(bufferSize)
            var total = 0L
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                if (read == 0) continue
                total += read.toLong()
                if (total > maxBytes) {
                    throw IllegalArgumentException(
                        "Input stream exceeds maximum allowed size ($maxBytes bytes)"
                    )
                }
                output.write(buffer, 0, read)
            }
            return total
        }

        /**
         * Drains an ignored/skipped ZIP entry through the extraction budget so attackers cannot
         * trigger unbounded CPU decompression via `ZipInputStream.closeEntry()` on ignored entries.
         */
        fun drainSkippedEntry(
            zis: ZipInputStream,
            entryName: String,
            declaredCompressedSize: Long,
            budget: ArchiveExtractionBudget,
            compressedCounter: CountingInputStream? = null,
            compressedStartOffset: Long = compressedCounter?.bytesRead ?: 0L
        ) {
            val discardBuffer = ByteArray(32 * 1024)
            var skippedUncompressed = 0L
            while (true) {
                val read = zis.read(discardBuffer)
                if (read < 0) break
                if (read == 0) continue
                skippedUncompressed += read.toLong()
                val observedCompressed = compressedCounter?.let {
                    (it.bytesRead - compressedStartOffset).coerceAtLeast(1L)
                } ?: -1L
                budget.onBytesWritten(
                    entryName = entryName,
                    entryBytesSoFar = skippedUncompressed,
                    deltaBytes = read,
                    compressedSize = declaredCompressedSize,
                    observedCompressedDeltaBytes = observedCompressed
                )
            }
            val finalObservedCompressed = compressedCounter?.let {
                (it.bytesRead - compressedStartOffset).coerceAtLeast(1L)
            } ?: -1L
            budget.onEntryFinished(
                entryName = entryName,
                entryBytesWritten = skippedUncompressed,
                finalCompressedSize = declaredCompressedSize,
                observedCompressedBytes = finalObservedCompressed
            )
        }
    }
}
