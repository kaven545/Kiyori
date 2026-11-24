package com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.util.LruCache
import androidx.compose.ui.graphics.ColorMatrix
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * Resource-budgeted filmstrip/frame cache and unified ColorMatrix projection.
 * Uses [MediaRenderPlan.resolveColor] so preview color grading matches [MediaProjectCompiler]
 * (including combined preset RGB mixers + user temperature, F11) and enforces bounded decoder concurrency (F27).
 */
internal object MediaPreviewEngine {
    // 24 MB bitmap LRU cache
    private val cache = object : LruCache<String, Bitmap>(24 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
    }

    // Bound concurrent native MediaMetadataRetriever decodes to avoid memory/CPU spikes on 4K assets
    private val decodeSemaphore = Semaphore(permits = 2)

    fun clearCache() {
        cache.evictAll()
    }

    suspend fun loadClipThumbnails(
        clip: VideoClip,
        frameCount: Int = 5,
        targetHeightPx: Int = 96,
    ): List<Bitmap> = withContext(Dispatchers.IO) {
        val count = frameCount.coerceIn(1, 10)
        val file = File(clip.sourcePath)
        if (!file.isFile) return@withContext emptyList()
        val fingerprint = "${file.length()}_${file.lastModified()}"

        if (clip.mediaType == MediaAssetType.IMAGE) {
            val key = "img:$fingerprint:$targetHeightPx"
            val bmp = cache.get(key) ?: decodeSemaphore.withPermit {
                cache.get(key) ?: decodeScaledImage(clip.sourcePath, targetHeightPx)?.also {
                    cache.put(key, it)
                }
            }
            return@withContext if (bmp != null) List(count) { bmp } else emptyList()
        }

        val span = clip.sourceSpanMs.coerceAtLeast(100L)
        val timestamps = List(count) { idx ->
            val frac = if (count == 1) 0.5 else idx.toDouble() / (count - 1).toDouble()
            val mappedFrac = if (clip.reverse) 1.0 - frac else frac
            (clip.trimStartMs + (span * mappedFrac).toLong()).coerceIn(0L, clip.sourceDurationMs)
        }

        val cached = timestamps.map { ts -> cache.get(thumbKey(fingerprint, ts, targetHeightPx)) }
        if (cached.all { it != null }) {
            return@withContext cached.filterNotNull()
        }

        decodeSemaphore.withPermit {
            val result = mutableListOf<Bitmap>()
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(clip.sourcePath)
                timestamps.forEachIndexed { idx, ts ->
                    ensureActive()
                    val existing = cached[idx] ?: cache.get(thumbKey(fingerprint, ts, targetHeightPx))
                    if (existing != null) {
                        result += existing
                    } else {
                        val raw = retriever.getFrameAtTime(ts * 1_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        if (raw != null) {
                            val scaled = scaleBitmapToHeight(raw, targetHeightPx)
                            if (scaled !== raw) raw.recycle()
                            cache.put(thumbKey(fingerprint, ts, targetHeightPx), scaled)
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
    }

    suspend fun loadSingleThumbnail(path: String, mediaType: MediaAssetType, targetHeightPx: Int = 180): Bitmap? =
        withContext(Dispatchers.IO) {
            val file = File(path)
            if (!file.isFile) return@withContext null
            val fingerprint = "${file.length()}_${file.lastModified()}"
            val key = "cover:$fingerprint:$targetHeightPx"
            cache.get(key)?.let { return@withContext it }
            decodeSemaphore.withPermit {
                cache.get(key)?.let { return@withPermit it }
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
        }

    /**
     * Loads a frame near [positionMs] for reverse playback stepping or scrubbing preview.
     * Uses finer 80ms buckets and OPTION_CLOSEST for smooth reverse playback (F08).
     */
    suspend fun loadVideoFrameAt(
        path: String,
        positionMs: Long,
        targetHeightPx: Int = 360,
        exactFrame: Boolean = false,
    ): Bitmap? = withContext(Dispatchers.IO) {
        val file = File(path)
        if (!file.isFile) return@withContext null
        val bucketStep = if (exactFrame) 80L else 200L
        val bucketMs = (positionMs.coerceAtLeast(0L) / bucketStep) * bucketStep
        val key = "frame:${file.length()}_${file.lastModified()}:$bucketMs:$targetHeightPx:$exactFrame"
        cache.get(key)?.let { return@withContext it }
        decodeSemaphore.withPermit {
            cache.get(key)?.let { return@withPermit it }
            ensureActive()
            val retriever = MediaMetadataRetriever()
            val bmp = try {
                retriever.setDataSource(path)
                val opt = if (exactFrame) MediaMetadataRetriever.OPTION_CLOSEST else MediaMetadataRetriever.OPTION_CLOSEST_SYNC
                val raw = retriever.getFrameAtTime(positionMs.coerceAtLeast(0L) * 1_000L, opt)
                    ?: retriever.getFrameAtTime(positionMs.coerceAtLeast(0L) * 1_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                raw?.let { frame ->
                    scaleBitmapToHeight(frame, targetHeightPx).also { if (it !== frame) frame.recycle() }
                }
            } catch (_: Exception) {
                null
            } finally {
                runCatching { retriever.release() }
            }
            if (bmp != null) cache.put(key, bmp)
            bmp
        }
    }

    private fun thumbKey(fingerprint: String, tsMs: Long, height: Int): String =
        "vid:$fingerprint:${tsMs / 250L}:$height"

    private fun decodeScaledImage(path: String, targetHeightPx: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outHeight / (sample * 2) >= targetHeightPx.coerceAtLeast(32)) {
            sample *= 2
        }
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
     * Computes a Compose [ColorMatrix] from [MediaRenderPlan.resolveColor] so preset RGB channel
     * mixing and user temperature ALWAYS combine identically to FFmpeg export (fixes F11!).
     */
    fun buildPreviewColorMatrix(
        grade: ColorGrade,
        preset: FilterPreset,
        intensity: Float,
    ): ColorMatrix {
        val p = MediaRenderPlan.resolveColor(grade, preset, intensity)
        val satMatrix = ColorMatrix().apply { setToSaturation(p.saturation) }
        val c = p.contrast
        val bOffset = (p.brightness * 255f) + (1f - c) * 128f
        val toneMatrix = ColorMatrix(
            floatArrayOf(
                c * p.rr, c * p.rg, c * p.rb, 0f, bOffset,
                c * p.gr, c * p.gg, c * p.gb, 0f, bOffset,
                c * p.br, c * p.bg, c * p.bb, 0f, bOffset,
                0f, 0f, 0f, 1f, 0f,
            ),
        )
        toneMatrix.timesAssign(satMatrix)
        return toneMatrix
    }

    fun toAndroidColorMatrix(matrix: ColorMatrix): android.graphics.ColorMatrix =
        android.graphics.ColorMatrix(matrix.values)
}
