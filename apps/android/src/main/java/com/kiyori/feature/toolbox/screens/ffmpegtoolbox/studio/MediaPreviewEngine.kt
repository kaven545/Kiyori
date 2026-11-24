package com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.util.LruCache
import androidx.compose.ui.graphics.ColorMatrix
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Filmstrip thumbnail cache and real-time ColorMatrix projection so Compose preview matches
 * FFmpeg filter/color grading output closely at 60fps.
 */
internal object MediaPreviewEngine {
    private val cache = object : LruCache<String, Bitmap>(24 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
    }

    suspend fun loadClipThumbnails(
        clip: VideoClip,
        frameCount: Int = 5,
        targetHeightPx: Int = 96,
    ): List<Bitmap> = withContext(Dispatchers.IO) {
        val count = frameCount.coerceIn(1, 12)
        if (!File(clip.sourcePath).isFile) return@withContext emptyList()
        if (clip.mediaType == MediaAssetType.IMAGE) {
            val key = "img:${clip.sourcePath}:$targetHeightPx"
            val bmp = cache.get(key) ?: decodeScaledImage(clip.sourcePath, targetHeightPx)?.also {
                cache.put(key, it)
            }
            return@withContext if (bmp != null) List(count) { bmp } else emptyList()
        }

        val span = clip.sourceSpanMs.coerceAtLeast(100L)
        val timestamps = List(count) { idx ->
            val frac = if (count == 1) 0.5 else idx.toDouble() / (count - 1).toDouble()
            (clip.trimStartMs + (span * frac).toLong()).coerceIn(0L, clip.sourceDurationMs)
        }

        val cached = timestamps.map { ts -> cache.get(thumbKey(clip.sourcePath, ts, targetHeightPx)) }
        if (cached.all { it != null }) {
            return@withContext cached.filterNotNull()
        }

        val result = mutableListOf<Bitmap>()
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(clip.sourcePath)
            timestamps.forEachIndexed { idx, ts ->
                val existing = cached[idx]
                if (existing != null) {
                    result += existing
                } else {
                    val raw = retriever.getFrameAtTime(ts * 1_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    if (raw != null) {
                        val scaled = scaleBitmapToHeight(raw, targetHeightPx)
                        if (scaled !== raw) raw.recycle()
                        cache.put(thumbKey(clip.sourcePath, ts, targetHeightPx), scaled)
                        result += scaled
                    }
                }
            }
        } catch (_: Exception) {
            // Leave partial/empty gracefully if file is unreadable
        } finally {
            runCatching { retriever.release() }
        }
        result
    }

    suspend fun loadSingleThumbnail(path: String, mediaType: MediaAssetType, targetHeightPx: Int = 180): Bitmap? =
        withContext(Dispatchers.IO) {
            if (!File(path).isFile) return@withContext null
            val key = "cover:$path:$targetHeightPx"
            cache.get(key)?.let { return@withContext it }
            val bmp = if (mediaType == MediaAssetType.IMAGE) {
                decodeScaledImage(path, targetHeightPx)
            } else {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(path)
                    retriever.getFrameAtTime(500_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.let { raw ->
                        scaleBitmapToHeight(raw, targetHeightPx).also { if (it !== raw) raw.recycle() }
                    }
                } catch (_: Exception) {
                    null
                } finally {
                    runCatching { retriever.release() }
                }
            }
            if (bmp != null) cache.put(key, bmp)
            bmp
        }

    suspend fun loadVideoFrameAt(path: String, positionMs: Long, targetHeightPx: Int = 240): Bitmap? =
        withContext(Dispatchers.IO) {
            if (!File(path).isFile) return@withContext null
            val bucketMs = (positionMs.coerceAtLeast(0L) / 250L) * 250L
            val key = "frame:$path:$bucketMs:$targetHeightPx"
            cache.get(key)?.let { return@withContext it }
            val retriever = MediaMetadataRetriever()
            val bmp = try {
                retriever.setDataSource(path)
                retriever.getFrameAtTime(positionMs.coerceAtLeast(0L) * 1_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.let { raw ->
                    scaleBitmapToHeight(raw, targetHeightPx).also { if (it !== raw) raw.recycle() }
                }
            } catch (_: Exception) {
                null
            } finally {
                runCatching { retriever.release() }
            }
            if (bmp != null) cache.put(key, bmp)
            bmp
        }

    private fun thumbKey(path: String, tsMs: Long, height: Int): String =
        "vid:$path:${tsMs / 250L}:$height"

    private fun decodeScaledImage(path: String, targetHeightPx: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val sample = (bounds.outHeight / targetHeightPx.coerceAtLeast(32)).coerceAtLeast(1)
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val decoded = BitmapFactory.decodeFile(path, opts) ?: return null
        val scaled = scaleBitmapToHeight(decoded, targetHeightPx)
        if (scaled !== decoded) decoded.recycle()
        return scaled
    }

    private fun scaleBitmapToHeight(source: Bitmap, targetHeightPx: Int): Bitmap {
        if (source.height <= targetHeightPx) return source
        val ratio = targetHeightPx.toFloat() / source.height.toFloat()
        val w = (source.width * ratio).toInt().coerceAtLeast(16)
        return Bitmap.createScaledBitmap(source, w, targetHeightPx, true)
    }

    /**
     * Computes a Compose [ColorMatrix] matching [MediaProjectCompiler.buildColorAndFilterFragments]
     * for instant preview feedback.
     */
    fun buildPreviewColorMatrix(
        grade: ColorGrade,
        preset: FilterPreset,
        intensity: Float,
    ): ColorMatrix {
        val t = intensity.coerceIn(0f, 1f)
        var brightness = grade.brightness + grade.exposure * 0.6f
        var contrast = grade.contrast
        var saturation = grade.saturation
        var temp = grade.temperature
        var rScale = 1f
        var gScale = 1f
        var bScale = 1f

        when (preset) {
            FilterPreset.NONE -> Unit
            FilterPreset.CINEMATIC -> {
                contrast += 0.14f * t
                saturation -= 0.12f * t
                rScale += 0.06f * t
                bScale -= 0.04f * t
            }
            FilterPreset.WARM_SUNSET -> {
                brightness += 0.03f * t
                saturation += 0.22f * t
                temp += 0.45f * t
            }
            FilterPreset.COOL_CYBER -> {
                contrast += 0.16f * t
                saturation += 0.15f * t
                temp -= 0.55f * t
            }
            FilterPreset.VINTAGE_FILM -> {
                contrast -= 0.08f * t
                saturation -= 0.25f * t
                rScale += 0.07f * t
                gScale += 0.02f * t
                bScale -= 0.16f * t
            }
            FilterPreset.BW_NOIR -> {
                saturation = (saturation * (1f - t)).coerceAtLeast(0f)
                contrast += 0.22f * t
            }
            FilterPreset.FRESH_VLOG -> {
                brightness += 0.05f * t
                contrast += 0.06f * t
                saturation += 0.18f * t
            }
            FilterPreset.VIVID_HDR -> {
                contrast += 0.24f * t
                saturation += 0.38f * t
            }
            FilterPreset.JAPANESE_SOFT -> {
                brightness += 0.06f * t
                contrast -= 0.12f * t
                saturation -= 0.15f * t
                temp -= 0.12f * t
            }
            FilterPreset.MOODY_DARK -> {
                brightness -= 0.08f * t
                contrast += 0.20f * t
                saturation -= 0.20f * t
            }
            FilterPreset.BLACK_GOLD -> {
                brightness -= 0.05f * t
                contrast += 0.28f * t
                saturation -= 0.30f * t
                rScale += 0.14f * t
                gScale += 0.06f * t
                bScale -= 0.18f * t
            }
            FilterPreset.TEAL_FILM -> {
                contrast += 0.12f * t
                saturation += 0.08f * t
                rScale -= 0.05f * t
                gScale += 0.07f * t
                bScale += 0.11f * t
            }
        }

        val clampedTemp = temp.coerceIn(-1f, 1f)
        rScale *= (1f + clampedTemp * 0.14f).coerceIn(0.75f, 1.25f)
        bScale *= (1f - clampedTemp * 0.14f).coerceIn(0.75f, 1.25f)

        val satMatrix = ColorMatrix().apply { setToSaturation(saturation.coerceIn(0f, 3f)) }
        val c = contrast.coerceIn(0.2f, 2.5f)
        val bOffset = (brightness.coerceIn(-0.6f, 0.6f) * 255f) + (1f - c) * 128f
        val toneMatrix = ColorMatrix(
            floatArrayOf(
                c * rScale, 0f, 0f, 0f, bOffset,
                0f, c * gScale, 0f, 0f, bOffset,
                0f, 0f, c * bScale, 0f, bOffset,
                0f, 0f, 0f, 1f, 0f,
            ),
        )
        toneMatrix.timesAssign(satMatrix)
        return toneMatrix
    }

    /** Converts a Compose [ColorMatrix] to Android framework [android.graphics.ColorMatrix] for API 31+ RenderEffect. */
    fun toAndroidColorMatrix(matrix: ColorMatrix): android.graphics.ColorMatrix =
        android.graphics.ColorMatrix(matrix.values)
}
