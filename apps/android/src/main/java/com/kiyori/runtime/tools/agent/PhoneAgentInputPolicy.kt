package com.kiyori.runtime.tools.agent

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
