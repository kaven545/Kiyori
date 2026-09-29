package com.ai.assistance.operit.core.player

import org.json.JSONObject
import kotlin.math.roundToInt

/** 原音乐偏好的只读投影；位置按窗口剩余空间归一化，旋转和字号改变后仍在屏内。 */
internal data class MusicDesktopLyricStyle(
    val enabled: Boolean, val locked: Boolean, val size: Float, val bold: Boolean,
    val font: String, val color: Int, val opacity: Float, val backgroundOpacity: Float,
    val shadow: Boolean, val width: Float, val x: Float, val y: Float,
    val align: String, val maxLines: Int, val translation: Boolean, val offset: Double,
) {
    companion object {
        fun read(settings: JSONObject): MusicDesktopLyricStyle {
            fun number(key: String, default: Double, min: Double, max: Double) =
                settings.optDouble("desktopLyric.$key", default).takeIf { it.isFinite() }?.coerceIn(min, max) ?: default
            val rawColor = settings.optString("desktopLyric.color", "FFFFFF")
            val color = rawColor.takeIf { it.matches(Regex("[0-9A-Fa-f]{6}")) }?.toLong(16)?.toInt() ?: 0xFFFFFF
            return MusicDesktopLyricStyle(
                settings.optBoolean("desktopLyric.enabled", false), settings.optBoolean("desktopLyric.locked", false),
                number("size", 18.0, 10.0, 48.0).toFloat(), settings.optBoolean("desktopLyric.bold", false),
                settings.optString("desktopLyric.font", "sans-serif").takeIf { it in setOf("sans-serif", "serif", "monospace") } ?: "sans-serif",
                color or 0xFF000000.toInt(), number("opacity", 1.0, 0.2, 1.0).toFloat(),
                number("backgroundOpacity", 0.4, 0.0, 1.0).toFloat(), settings.optBoolean("desktopLyric.shadow", true),
                number("width", 0.9, 0.3, 1.0).toFloat(), number("x", 0.5, 0.0, 1.0).toFloat(),
                number("y", 0.15, 0.0, 1.0).toFloat(),
                settings.optString("desktopLyric.align", "center").takeIf { it in setOf("left", "center", "right") } ?: "center",
                number("maxLines", 2.0, 1.0, 6.0).roundToInt(), settings.optBoolean("desktopLyric.translation", true),
                settings.optDouble("lyric.offset", 0.0).takeIf { it.isFinite() } ?: 0.0,
            )
        }
    }
}

internal fun desktopLyricPosition(fraction: Float, available: Int): Int =
    (fraction.coerceIn(0f, 1f) * available.coerceAtLeast(0)).roundToInt()

internal fun desktopLyricFraction(position: Int, available: Int): Double =
    if (available <= 0) 0.5 else (position.toDouble() / available).coerceIn(0.0, 1.0)
