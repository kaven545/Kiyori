package com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.models

import kotlin.math.roundToInt

internal const val FILE_MANAGER_VIDEO_FRAME_US = 0L

internal fun fileManagerThumbnailKey(file: FileItem, path: String, pixels: Int): String =
    "file-preview-v1:${path.length}:$path:${file.lastModified}:${file.size}:${pixels.coerceIn(32, 512)}:${fileManagerFileKind(file)}"

/** 小边覆盖正方形槽位，限制长边，避免超宽视频在小图标里分配大位图。 */
internal fun fileManagerVideoDecodeSize(width: Int, height: Int, rotation: Int, pixels: Int): Pair<Int, Int> {
    val target = pixels.coerceIn(32, 512)
    if (width <= 0 || height <= 0) return target to target
    val (w, h) = if (rotation % 180 != 0) height to width else width to height
    val ratio = minOf(target.toDouble() / minOf(w, h), 1024.0 / maxOf(w, h), 1.0)
    return (w * ratio).roundToInt().coerceAtLeast(1) to (h * ratio).roundToInt().coerceAtLeast(1)
}
