package com.kiyori.data.imageprocessing

import kotlin.math.roundToInt

internal data class ImageSize(val width: Int, val height: Int) {
    val pixels: Long get() = width.toLong() * height
    fun checked(maxPixels: Long = 32_000_000): ImageSize = apply {
        require(width in 1..32768 && height in 1..32768 && pixels <= maxPixels) {
            "图片尺寸超出处理上限（单边 32768 像素、总计 ${maxPixels / 1_000_000} 百万像素），请减小尺寸或分批处理。"
        }
    }
}

internal enum class StitchDirection(val title: String) { VERTICAL("纵向长图"), HORIZONTAL("横向拼接") }
internal enum class ImageResizeMode(val title: String) { PIXELS("像素"), PERCENT("百分比") }
internal enum class ImageOutputFormat(val title: String, val extension: String, val mime: String) {
    JPEG("JPEG", "jpg", "image/jpeg"), WEBP("WebP", "webp", "image/webp"), PNG("PNG", "png", "image/png")
}
internal data class ImagePlacement(val x: Int, val y: Int, val size: ImageSize)
internal data class StitchPlan(val size: ImageSize, val placements: List<ImagePlacement>)

internal object ImageGeometry {
    /** 统一双向批量缩放校验（支持缩小与放大），保持每张原图各自宽高比，任一项非法立即定位序号。 */
    fun resizeBatchUnified(
        originals: List<ImageSize>,
        mode: ImageResizeMode,
        width: String,
        height: String,
        percent: String,
        locked: Boolean,
        widthChanged: Boolean,
    ): List<ImageSize> {
        require(originals.isNotEmpty()) { "请先选择图片。" }
        val targets = if (mode == ImageResizeMode.PERCENT) {
            val number = percent.toIntOrNull()
            require(number != null && number in 1..800) { "缩放比例必须是 1–800 的整数。" }
            originals.map {
                ImageSize(
                    maxOf(1, (it.width.toLong() * number / 100).toInt()),
                    maxOf(1, (it.height.toLong() * number / 100).toInt()),
                )
            }
        } else {
            val w = width.toIntOrNull()
            val h = height.toIntOrNull()
            require(w != null && h != null && w in 1..32768 && h in 1..32768) { "宽高必须是 1–32768 的整数。" }
            originals.map { if (locked) resized(it, if (widthChanged) w else h, widthChanged) else ImageSize(w, h) }
        }
        targets.forEachIndexed { index, size ->
            try { size.checked() } catch (failure: IllegalArgumentException) {
                throw IllegalArgumentException("第 ${index + 1} 张：${failure.message}", failure)
            }
        }
        return targets
    }

    /** 先核对整批目标再开始解码，避免后面的图片不合法时白做前面的处理。 */
    fun resizeBatch(originals: List<ImageSize>, mode: ImageResizeMode, width: String, height: String,
        percent: String, locked: Boolean, widthChanged: Boolean, enlarge: Boolean): List<ImageSize> {
        require(originals.isNotEmpty()) { "请先选择图片。" }
        val targets = if (mode == ImageResizeMode.PERCENT) {
            val number = percent.toIntOrNull()
            require(number != null && number in (if (enlarge) 100..800 else 1..100)) {
                if (enlarge) "放大比例必须是 100–800 的整数。" else "缩小比例必须是 1–100 的整数。"
            }
            originals.map { ImageSize(maxOf(1, (it.width.toLong() * number / 100).toInt()), maxOf(1, (it.height.toLong() * number / 100).toInt())) }
        } else {
            val w = width.toIntOrNull(); val h = height.toIntOrNull()
            require(w != null && h != null && w in 1..32768 && h in 1..32768) { "宽高必须是 1–32768 的整数。" }
            originals.map { if (locked) resized(it, if (widthChanged) w else h, widthChanged) else ImageSize(w, h) }
        }
        targets.forEachIndexed { index, size ->
            try { requireResizeDirection(originals[index], size, enlarge) }
            catch (failure: IllegalArgumentException) { throw IllegalArgumentException("第 ${index + 1} 张：${failure.message}", failure) }
        }
        return targets
    }

    fun requireResizeDirection(original: ImageSize, target: ImageSize, enlarge: Boolean) {
        target.checked()
        require(if (enlarge) target.width >= original.width && target.height >= original.height else target.width <= original.width && target.height <= original.height) {
            if (enlarge) "放大后的宽高不能小于原始像素。需要缩小请使用图片缩小。" else "缩小后的宽高不能大于原始像素。需要放大请使用图片放大。"
        }
    }
    fun resized(original: ImageSize, value: Int, widthChanged: Boolean): ImageSize {
        require(value in 1..32768) { "像素必须是 1–32768 的整数。" }
        return if (widthChanged) ImageSize(value, maxOf(1, (value.toDouble() * original.height / original.width).roundToInt()))
        else ImageSize(maxOf(1, (value.toDouble() * original.width / original.height).roundToInt()), value)
    }

    fun stitch(sizes: List<ImageSize>, direction: StitchDirection, uniform: Boolean, gap: Int, margin: Int): StitchPlan {
        require(sizes.size in 2..24) { "请选择 2–24 张图片。" }
        require(gap in 0..200 && margin in 0..200) { "间距与边距必须是 0–200 像素。" }
        sizes.forEach { it.checked(128_000_000) }
        val vertical = direction == StitchDirection.VERTICAL
        val cross = sizes.minOf { if (vertical) it.width else it.height }
        val scaled = sizes.map { if (!uniform) it else resized(it, cross, vertical) }
        val breadth = scaled.maxOf { if (vertical) it.width else it.height }.toLong() + 2L * margin
        val length = scaled.sumOf { (if (vertical) it.height else it.width).toLong() } + gap.toLong() * (sizes.size - 1) + margin * 2L
        require(breadth <= 32768 && length <= 32768) { "拼接后的单边超过 32768 像素，请减少图片或缩小图片后重试。" }
        val output = (if (vertical) ImageSize(breadth.toInt(), length.toInt()) else ImageSize(length.toInt(), breadth.toInt())).checked()
        var cursor = margin
        val placements = scaled.map { size ->
            val item = if (vertical) ImagePlacement((output.width - size.width) / 2, cursor, size)
                else ImagePlacement(cursor, (output.height - size.height) / 2, size)
            cursor += (if (vertical) size.height else size.width) + gap
            item
        }
        return StitchPlan(output, placements)
    }
}
