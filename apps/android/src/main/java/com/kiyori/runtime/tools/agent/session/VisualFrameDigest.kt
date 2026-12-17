package com.kiyori.runtime.tools.agent.session

import android.graphics.Bitmap
import android.graphics.Color

/**
 * 纯像素感知视觉内容摘要（零额外 Bitmap 分配）：
 * - 对 16×16 均匀采样网格计算 4-bit 量化亮度并做 64-bit FNV-1a 哈希；
 * - 彻底取代旧版对随机图片 UUID 链接求 hashCode 的做法，使相同静图换链接时保持同一摘要，
 *   真实像素变化时摘要必然变化。
 */
internal object VisualFrameDigest {

    private const val GRID_SIZE = 16
    private const val FNV64_OFFSET_BASIS = -0x340d631b7bdddcdbL
    private const val FNV64_PRIME = 0x100000001b3L

    fun computeFromBitmap(bitmap: Bitmap): String {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0) return ""
        val buckets = IntArray(GRID_SIZE * GRID_SIZE)
        var idx = 0
        for (gy in 0 until GRID_SIZE) {
            val y = (((gy + 0.5f) * h) / GRID_SIZE).toInt().coerceIn(0, h - 1)
            for (gx in 0 until GRID_SIZE) {
                val x = (((gx + 0.5f) * w) / GRID_SIZE).toInt().coerceIn(0, w - 1)
                val pixel = bitmap.getPixel(x, y)
                val r = Color.red(pixel)
                val g = Color.green(pixel)
                val b = Color.blue(pixel)
                // 0..255 近似亮度，量化至 0..15 抵抗轻微有损压缩抖动
                val luma = (r * 77 + g * 150 + b * 29) ushr 8
                buckets[idx++] = luma ushr 4
            }
        }
        return hashBuckets(w, h, buckets)
    }

    internal fun hashBuckets(width: Int, height: Int, buckets: IntArray): String {
        var h = FNV64_OFFSET_BASIS
        h = (h xor width.toLong()) * FNV64_PRIME
        h = (h xor height.toLong()) * FNV64_PRIME
        for (v in buckets) {
            h = (h xor (v and 0xFF).toLong()) * FNV64_PRIME
        }
        return "vfd:${java.lang.Long.toHexString(h)}"
    }
}
