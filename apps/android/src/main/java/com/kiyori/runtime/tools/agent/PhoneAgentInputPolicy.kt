package com.kiyori.runtime.tools.agent

import kotlin.math.min
import kotlin.math.roundToInt

/** 与提示词一致：归一化端点1000代表最后一个像素，不依赖设备密度或图片缩放比例。 */
internal fun normalizedPhonePoint(raw: String, width: Int, height: Int): Pair<Int, Int>? {
    if (width <= 0 || height <= 0) return null
    val parts = raw.trim().removeSurrounding("[", "]").split(',').map { it.trim().toIntOrNull() }
    if (parts.size != 2) return null
    val x = parts[0]?.takeIf { it in 0..1000 } ?: return null
    val y = parts[1]?.takeIf { it in 0..1000 } ?: return null
    return (x.toLong() * width / 1000).toInt().coerceAtMost(width - 1) to
        (y.toLong() * height / 1000).toInt().coerceAtMost(height - 1)
}

internal fun blocksHostChatInput(action: String, target: String?, observed: String?, host: String): Boolean =
    target != null && target != host && observed == host &&
        action in setOf("Tap", "Long Press", "Swipe", "Type", "ClickNode", "LongClickNode", "SetNodeText", "ScrollNode")

/** 模型参数不能让任务挂起数天；长等待应重新观察并由用户决定是否继续。 */
internal fun phoneAgentWaitMillis(raw: String?): Long? {
    if (raw == null) return 1_000L
    val seconds = raw.trim().removeSuffix("seconds").removeSuffix("second").trim().toDoubleOrNull() ?: return null
    if (!seconds.isFinite() || seconds !in 0.0..10.0) return null
    return (seconds * 1_000).toLong()
}

internal data class VirtualDisplaySpec(
    val width: Int,
    val height: Int,
    val dpi: Int,
)

/**
 * 为虚拟屏小窗计算硬件编码器安全且保持原始逻辑 dp 比例的分辨率与 DPI：
 * 2K/QHD 机型（如 1440x3104）直接按原分辨率开 H.264 编码器常触发高通/麒麟 2048px 限制或显存暴涨；
 * 按短边 <= 720、长边 <= 1920 等比缩放并 16 像素对齐，同时同比例缩放 DPI，保证应用排版与真机完全一致。
 */
internal fun computeVirtualDisplaySpec(
    physicalWidth: Int,
    physicalHeight: Int,
    physicalDpi: Int,
    maxShortEdge: Int = 720,
    maxLongEdge: Int = 1920,
): VirtualDisplaySpec {
    val safeW = physicalWidth.coerceAtLeast(320)
    val safeH = physicalHeight.coerceAtLeast(320)
    val safeDpi = physicalDpi.coerceIn(120, 960)
    val shortEdge = minOf(safeW, safeH)
    val longEdge = maxOf(safeW, safeH)
    val scale = min(
        1.0,
        min(
            maxShortEdge.toDouble() / shortEdge.toDouble(),
            maxLongEdge.toDouble() / longEdge.toDouble(),
        ),
    )
    fun align16(value: Int): Int = (((value.coerceAtLeast(160) + 8) / 16) * 16).coerceAtLeast(160)
    val targetW = align16((safeW * scale).roundToInt())
    val targetH = align16((safeH * scale).roundToInt())
    val targetDpi = (safeDpi * scale).roundToInt().coerceIn(160, 640)
    return VirtualDisplaySpec(width = targetW, height = targetH, dpi = targetDpi)
}

/**
 * 类系统自由小窗（MagicOS / OriginOS 小窗）黄金比例规格：
 * 将长宽比收束在 ~1:1.55（如 720x1120@300dpi，逻辑 dp 约 384x597dp），
 * 既让所有 Android 应用保持完整手机排版，又避免 9:20 细长小窗从屏幕顶垂到屏幕底遮挡主界面。
 */
internal fun computeFreeformVirtualDisplaySpec(
    physicalWidth: Int,
    physicalHeight: Int,
    physicalDpi: Int,
    maxShortEdge: Int = 720,
    targetAspectRatio: Double = 1.556,
): VirtualDisplaySpec {
    val base = computeVirtualDisplaySpec(
        physicalWidth = physicalWidth,
        physicalHeight = physicalHeight,
        physicalDpi = physicalDpi,
        maxShortEdge = maxShortEdge,
    )
    fun align16(value: Int): Int = (((value.coerceAtLeast(320) + 8) / 16) * 16).coerceAtLeast(320)
    val shortEdge = minOf(base.width, base.height)
    val cappedLongEdge = minOf(maxOf(base.width, base.height), (shortEdge * targetAspectRatio).roundToInt())
    val isLandscape = base.width > base.height
    val targetW = align16(if (isLandscape) cappedLongEdge else shortEdge)
    val targetH = align16(if (isLandscape) shortEdge else cappedLongEdge)
    val targetDpi = base.dpi.coerceIn(260, 340)
    return VirtualDisplaySpec(width = targetW, height = targetH, dpi = targetDpi)
}
