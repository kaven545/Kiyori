package com.kiyori.design.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * AI 对话顶栏第二行专属精细线框矢量图标集：
 * 严格遵循 Material Outlined 1.75dp 圆角描边视觉权重，与 `Icons.Outlined.History`、
 * `Icons.Outlined.PictureInPictureAlt` 保持完全一致的线条轻重与留白比例。
 */
object KiyoriSubagentIcons {
    val SubagentSquad: ImageVector
        get() = _subagentSquad ?: buildSubagentSquad().also { _subagentSquad = it }

    val ScreenControl: ImageVector
        get() = _screenControl ?: buildScreenControl().also { _screenControl = it }

    private var _subagentSquad: ImageVector? = null
    private var _screenControl: ImageVector? = null

    /**
     * 子智能体协同星群图标：
     * 柔润四芒主星（主智能体）+ 右上伴生微星 + 下方对称圆润双协作轨道弧，
     * 简洁通透、自带 AI 多智能体协同识别度，在 18dp 尺寸下清晰不糊。
     */
    private fun buildSubagentSquad(): ImageVector {
        val stroke = SolidColor(Color.Black)
        return ImageVector.Builder(
            name = "Kiyori.SubagentSquad",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            // 中央柔润四芒主星（主智能体核心）
            path(
                fill = null,
                stroke = stroke,
                strokeLineWidth = 1.75f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
                pathFillType = PathFillType.NonZero,
            ) {
                moveTo(10.5f, 3.25f)
                quadTo(10.5f, 8.15f, 15.4f, 8.15f)
                quadTo(10.5f, 8.15f, 10.5f, 13.05f)
                quadTo(10.5f, 8.15f, 5.6f, 8.15f)
                quadTo(10.5f, 8.15f, 10.5f, 3.25f)
                close()
            }
            // 右上伴生微星（并行分身暗示）
            path(
                fill = stroke,
                pathFillType = PathFillType.NonZero,
            ) {
                moveTo(18.6f, 3.4f)
                quadTo(18.6f, 5.45f, 20.65f, 5.45f)
                quadTo(18.6f, 5.45f, 18.6f, 7.5f)
                quadTo(18.6f, 5.45f, 16.55f, 5.45f)
                quadTo(18.6f, 5.45f, 18.6f, 3.4f)
                close()
            }
            // 左下子智能体圆节点
            path(
                fill = null,
                stroke = stroke,
                strokeLineWidth = 1.75f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(6.5f, 15.25f)
                arcToRelative(2.4f, 2.4f, 0f, true, true, 0f, 4.8f)
                arcToRelative(2.4f, 2.4f, 0f, true, true, 0f, -4.8f)
                close()
            }
            // 右下子智能体圆节点
            path(
                fill = null,
                stroke = stroke,
                strokeLineWidth = 1.75f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(17.5f, 15.25f)
                arcToRelative(2.4f, 2.4f, 0f, true, true, 0f, 4.8f)
                arcToRelative(2.4f, 2.4f, 0f, true, true, 0f, -4.8f)
                close()
            }
            // 底部协作柔弧连线
            path(
                fill = null,
                stroke = stroke,
                strokeLineWidth = 1.65f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(9.1f, 17.65f)
                quadTo(12f, 16.15f, 14.9f, 17.65f)
            }
        }.build()
    }

    /**
     * AI 控屏（手机小窗接管）专属矢量图标：
     * 纤细手机轮廓 + 右下角嵌入式小窗卡片 + 顶部微听筒与灵动 AI 星点，
     * 直观区别于左侧 Kiyori 悬浮球 (`PictureInPictureAlt`) 与多设备图标 (`Devices`)。
     */
    private fun buildScreenControl(): ImageVector {
        val stroke = SolidColor(Color.Black)
        return ImageVector.Builder(
            name = "Kiyori.ScreenControl",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            // 手机主轮廓（右下让出独立小窗呼吸位）
            path(
                fill = null,
                stroke = stroke,
                strokeLineWidth = 1.75f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(11f, 20.75f)
                lineTo(7.4f, 20.75f)
                curveTo(6.0f, 20.75f, 5.0f, 19.75f, 5.0f, 18.35f)
                lineTo(5.0f, 5.65f)
                curveTo(5.0f, 4.25f, 6.0f, 3.25f, 7.4f, 3.25f)
                lineTo(14.6f, 3.25f)
                curveTo(16.0f, 3.25f, 17.0f, 4.25f, 17.0f, 5.65f)
                lineTo(17.0f, 8.75f)
            }
            // 手机顶部居中细微听筒条
            path(
                fill = null,
                stroke = stroke,
                strokeLineWidth = 1.6f,
                strokeLineCap = StrokeCap.Round,
            ) {
                moveTo(9.6f, 6.2f)
                lineTo(12.4f, 6.2f)
            }
            // 右下角叠层独立小窗卡片（带圆角）
            path(
                fill = null,
                stroke = stroke,
                strokeLineWidth = 1.75f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(14.6f, 11.25f)
                lineTo(18.6f, 11.25f)
                curveTo(19.65f, 11.25f, 20.4f, 12.0f, 20.4f, 13.05f)
                lineTo(20.4f, 19.05f)
                curveTo(20.4f, 20.1f, 19.65f, 20.85f, 18.6f, 20.85f)
                lineTo(14.6f, 20.85f)
                curveTo(13.55f, 20.85f, 12.8f, 20.1f, 12.8f, 19.05f)
                lineTo(12.8f, 13.05f)
                curveTo(12.8f, 12.0f, 13.55f, 11.25f, 14.6f, 11.25f)
                close()
            }
            // 小窗顶部细拖拽条
            path(
                fill = null,
                stroke = stroke,
                strokeLineWidth = 1.5f,
                strokeLineCap = StrokeCap.Round,
            ) {
                moveTo(15.55f, 13.75f)
                lineTo(17.65f, 13.75f)
            }
            // 左中 AI 触控星芒点
            path(
                fill = stroke,
                pathFillType = PathFillType.NonZero,
            ) {
                moveTo(9.1f, 10.6f)
                quadTo(9.1f, 12.45f, 10.95f, 12.45f)
                quadTo(9.1f, 12.45f, 9.1f, 14.3f)
                quadTo(9.1f, 12.45f, 7.25f, 12.45f)
                quadTo(9.1f, 12.45f, 9.1f, 10.6f)
                close()
            }
        }.build()
    }
}
