package com.kiyori.platform.engines

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.util.Base64
import com.kiyori.capability.engines.InlineEngineImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files

/** Only staged composer images may cross the stdio boundary. Decode before admission: Codex
 * silently replaces malformed bytes with a text placeholder. JPEG re-encoding strips metadata. */
internal object CodexImageInput {
    private const val LIMIT = 12 * 1024 * 1024

    class Source(val filePath: String, val mimeType: String, val fileSize: Long)

    // Android content providers can label arbitrary bytes as image/*. Only decode image
    // containers we recognize. The decoder must still validate dimensions and pixel data.
    internal fun isImage(bytes: ByteArray): Boolean {
        if (bytes.size < 12) return false
        fun magic(offset: Int, vararg values: Int) = values.indices.all { i ->
            bytes[offset + i].toInt() and 255 == values[i]
        }
        fun tag(offset: Int, count: Int) = String(bytes, offset, count, Charsets.US_ASCII)
        return magic(0, 0xff, 0xd8, 0xff) || magic(0, 137, 80, 78, 71, 13, 10, 26, 10) ||
            tag(0, 6) in setOf("GIF87a", "GIF89a") || tag(0, 2) == "BM" ||
            tag(0, 4) == "RIFF" && tag(8, 4) == "WEBP" ||
            tag(4, 4) == "ftyp" && tag(8, 4) in setOf("heic", "heix", "mif1", "avif", "avis")
    }

    data class PreparedWorkspaceImage(
        val dataUrl: String,
        val width: Int,
        val height: Int,
        val mimeType: String,
        val encodedBytes: Int,
        val degradationNotice: String? = null,
        val detail: String = "auto",
        val originalMimeType: String? = null,
    )

    internal fun maxDimensionForDetail(detail: String?): Pair<String, Int> =
        when (detail?.trim()?.lowercase()) {
            "low" -> "low" to 768
            "high" -> "high" to 2048
            else -> "auto" to 1600
        }

    /**
     * Reads and prepares a workspace image file for read-only model vision inspection
     * (`kiyori_fs_view_image` / `kiyori_artifact_view`, Chapter 06.3 / B08-03..B08-04).
     * - Validates magic bytes, pixel dimensions, honors [detail] (`low` <= 768px, `auto` <= 1600px,
     *   `high` <= 2048px), and strips EXIF metadata.
     * - Preserves lossless transparent PNG when alpha is present and fits within frame budget;
     *   falls back to white-composited JPEG with explicit [PreparedWorkspaceImage.degradationNotice]
     *   when PNG exceeds budget.
     * - Never silently drops images when frame budget cannot be satisfied.
     */
    fun prepareWorkspaceImage(
        file: File,
        maxDataUrlBytes: Int = 2 * 1024 * 1024,
        detail: String? = null,
    ): Result<PreparedWorkspaceImage> = runCatching {
        val (normalizedDetail, maxLongestSide) = maxDimensionForDetail(detail)
        require(file.isFile && !Files.isSymbolicLink(file.toPath())) { "IMAGE_UNSUPPORTED" }
        val length = file.length()
        require(length in 1L..LIMIT.toLong()) { "IMAGE_TOO_LARGE" }
        val bytes = ByteArray(length.toInt())
        java.io.DataInputStream(Files.newInputStream(file.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS)).use {
            it.readFully(bytes)
            check(it.read() == -1)
        }
        require(isImage(bytes)) { "IMAGE_UNSUPPORTED" }
        val isPngSource = bytes.size >= 8 &&
            bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte()
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        val originalMime = options.outMimeType?.takeIf { it.isNotBlank() }
        val longest = maxOf(options.outWidth, options.outHeight)
        require(longest in 1..32768 && options.outWidth > 0 && options.outHeight > 0) { "IMAGE_UNSUPPORTED" }
        while (longest / options.inSampleSize.coerceAtLeast(1) > maxLongestSide) {
            options.inSampleSize = options.inSampleSize.coerceAtLeast(1) * 2
        }
        options.inJustDecodeBounds = false
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: error("IMAGE_UNSUPPORTED")
        val bitmap = if (maxOf(decoded.width, decoded.height) > maxLongestSide) {
            val scale = maxLongestSide.toFloat() / maxOf(decoded.width, decoded.height).toFloat()
            val targetW = (decoded.width * scale).toInt().coerceAtLeast(1)
            val targetH = (decoded.height * scale).toInt().coerceAtLeast(1)
            val scaled = Bitmap.createScaledBitmap(decoded, targetW, targetH, true)
            if (scaled !== decoded) decoded.recycle()
            scaled
        } else {
            decoded
        }
        val outWidth = bitmap.width
        val outHeight = bitmap.height
        val hasAlpha = bitmap.hasAlpha()

        try {
            // Chapter 06.3: Preserve crisp lossless PNG for PNG/alpha inputs that fit within frame budget!
            if (isPngSource || hasAlpha) {
                val pngOut = ByteArrayOutputStream()
                if (bitmap.compress(Bitmap.CompressFormat.PNG, 100, pngOut)) {
                    val pngBytes = pngOut.toByteArray()
                    val pngUrl = "data:image/png;base64," + Base64.encodeToString(pngBytes, Base64.NO_WRAP)
                    if (pngUrl.length <= maxDataUrlBytes) {
                        return@runCatching PreparedWorkspaceImage(
                            dataUrl = pngUrl,
                            width = outWidth,
                            height = outHeight,
                            mimeType = "image/png",
                            encodedBytes = pngBytes.size,
                            degradationNotice = null,
                            detail = normalizedDetail,
                            originalMimeType = originalMime,
                        )
                    }
                }
            }

            // Photo or oversized PNG -> strip metadata via white-composited JPEG with bounded quality steps
            var chosenDataUrl: String? = null
            var chosenSize = 0
            val qualities = if (normalizedDetail == "low") intArrayOf(75, 62, 50) else intArrayOf(85, 72, 58)
            for (quality in qualities) {
                val output = ByteArrayOutputStream()
                val rgb = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
                try {
                    Canvas(rgb).apply { drawColor(Color.WHITE); drawBitmap(bitmap, 0f, 0f, null) }
                    check(rgb.compress(Bitmap.CompressFormat.JPEG, quality, output)) { "IMAGE_UNSUPPORTED" }
                } finally {
                    rgb.recycle()
                }
                val encoded = output.toByteArray()
                val url = "data:image/jpeg;base64," + Base64.encodeToString(encoded, Base64.NO_WRAP)
                if (url.length <= maxDataUrlBytes) {
                    chosenDataUrl = url
                    chosenSize = encoded.size
                    break
                }
            }
            val finalUrl = chosenDataUrl ?: error("IMAGE_FRAME_BUDGET_EXCEEDED")
            PreparedWorkspaceImage(
                dataUrl = finalUrl,
                width = outWidth,
                height = outHeight,
                mimeType = "image/jpeg",
                encodedBytes = chosenSize,
                degradationNotice = when {
                    hasAlpha -> "原图含透明通道，为适应帧大小已合成白底 JPEG（原件未改）"
                    isPngSource -> "预览图已按帧预算转码为 JPEG（如需原字节 PNG 请使用 kiyori_artifact_export）"
                    else -> null
                },
                detail = normalizedDetail,
                originalMimeType = originalMime,
            )
        } finally {
            bitmap.recycle()
        }
    }

    fun prepare(files: List<Source>, root: File): List<InlineEngineImage> {
        require(files.size in 1..4) { "IMAGE_LIMIT" }
        var remaining = 3 * 1024 * 1024
        return files.map { file ->
            require(file.mimeType.startsWith("image/")) { "IMAGE_UNSUPPORTED" }
            val src = File(file.filePath)
            require(src.name.startsWith("attachment_") && src.isFile && !Files.isSymbolicLink(src.toPath()) &&
                src.canonicalFile.parentFile == root.canonicalFile) { "IMAGE_UNSUPPORTED" }
            val length = src.length()
            require(length in 1L..LIMIT.toLong() && file.fileSize == length) { "IMAGE_LIMIT" }
            val bytes = ByteArray(length.toInt())
            java.io.DataInputStream(src.inputStream()).use { it.readFully(bytes) }
            require(isImage(bytes)) { "IMAGE_UNSUPPORTED" }
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            val longest = maxOf(options.outWidth, options.outHeight)
            require(longest in 1..32768 && options.outWidth > 0 && options.outHeight > 0) { "IMAGE_UNSUPPORTED" }
            while (longest / options.inSampleSize.coerceAtLeast(1) > 1600) {
                options.inSampleSize = options.inSampleSize.coerceAtLeast(1) * 2
            }
            options.inJustDecodeBounds = false
            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: error("IMAGE_UNSUPPORTED")
            val output = ByteArrayOutputStream()
            try {
                val rgb = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
                try {
                    Canvas(rgb).apply { drawColor(Color.WHITE); drawBitmap(bitmap, 0f, 0f, null) }
                    check(rgb.compress(Bitmap.CompressFormat.JPEG, 88, output)) { "IMAGE_UNSUPPORTED" }
                } finally { rgb.recycle() }
            } finally { bitmap.recycle() }
            val url = "data:image/jpeg;base64," + Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP)
            remaining -= url.length
            require(remaining >= 0) { "IMAGE_LIMIT" }
            InlineEngineImage(url)
        }
    }
}
