package com.kiyori.platform.storage

/**
 * Enforces bounded resource budgets during archive extraction to defend against
 * zip bombs, extreme compression ratios, and excessive file counts.
 *
 * All limits are enforced against actual streamed bytes (never trusting ZIP header metadata alone).
 */
class ArchiveExtractionBudget(
    val maxEntries: Int = DEFAULT_MAX_ENTRIES,
    val maxSingleFileBytes: Long = DEFAULT_MAX_SINGLE_FILE_BYTES,
    val maxTotalBytes: Long = DEFAULT_MAX_TOTAL_BYTES,
    val maxCompressionRatio: Double = DEFAULT_MAX_COMPRESSION_RATIO,
    val ratioCheckMinBytes: Long = DEFAULT_RATIO_CHECK_MIN_BYTES
) {
    private var entryCount: Int = 0
    private var totalUncompressedBytes: Long = 0L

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
        compressedSize: Long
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
        if (compressedSize > 0L && entryBytesSoFar >= ratioCheckMinBytes) {
            val ratio = entryBytesSoFar.toDouble() / compressedSize.toDouble()
            if (ratio > maxCompressionRatio) {
                throw IllegalArgumentException(
                    "Archive entry '$entryName' exceeds maximum compression ratio ($maxCompressionRatio)"
                )
            }
        }
    }

    companion object {
        const val DEFAULT_MAX_ENTRIES: Int = 10_000
        const val DEFAULT_MAX_SINGLE_FILE_BYTES: Long = 64L * 1024L * 1024L // 64 MiB
        const val DEFAULT_MAX_TOTAL_BYTES: Long = 256L * 1024L * 1024L // 256 MiB
        const val DEFAULT_MAX_COMPRESSION_RATIO: Double = 100.0
        const val DEFAULT_RATIO_CHECK_MIN_BYTES: Long = 1L * 1024L * 1024L // 1 MiB
    }
}
