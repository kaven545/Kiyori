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
 * 子智能体编队专属矢量图标：
 * 采用“顶部主控菱核 + 下方双协同节点 + 轻弧拓扑连线”的星簇编队造型，
 * 视觉上彻底区别于左抽屉“工作流”使用的 `Icons.Outlined.AccountTree`，
 * 并与 Material Outlined 1.75dp 圆角描边体系保持一致。
 */
object KiyoriSubagentIcons {
    val SubagentSquad: ImageVector
        get() = _subagentSquad ?: buildSubagentSquad().also { _subagentSquad = it }

    private var _subagentSquad: ImageVector? = null

    private fun buildSubagentSquad(): ImageVector {
        val stroke = SolidColor(Color.Black)
        return ImageVector.Builder(
            name = "Kiyori.SubagentSquad",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            // 顶部主控核心节点（圆角菱形）
            path(
                fill = null,
                stroke = stroke,
                strokeLineWidth = 1.75f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
                pathFillType = PathFillType.NonZero,
            ) {
                moveTo(12f, 2.75f)
                lineTo(15.75f, 6.5f)
                lineTo(12f, 10.25f)
                lineTo(8.25f, 6.5f)
                close()
            }
            // 主控核心微亮点
            path(
                fill = stroke,
                pathFillType = PathFillType.NonZero,
            ) {
                moveTo(12f, 5.4f)
                arcToRelative(1.1f, 1.1f, 0f, true, true, 0f, 2.2f)
                arcToRelative(1.1f, 1.1f, 0f, true, true, 0f, -2.2f)
                close()
            }
            // 主控向下分叉至左右协同节点的连线
            path(
                fill = null,
                stroke = stroke,
                strokeLineWidth = 1.65f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(12f, 10.25f)
                lineTo(12f, 12.6f)
                moveTo(12f, 12.6f)
                curveTo(12f, 13.5f, 11.2f, 14f, 10.2f, 14f)
                lineTo(7.4f, 14f)
                curveTo(6.6f, 14f, 6f, 14.6f, 6f, 15.4f)
                moveTo(12f, 12.6f)
                curveTo(12f, 13.5f, 12.8f, 14f, 13.8f, 14f)
                lineTo(16.6f, 14f)
                curveTo(17.4f, 14f, 18f, 14.6f, 18f, 15.4f)
            }
            // 左下子智能体圆形节点
            path(
                fill = null,
                stroke = stroke,
                strokeLineWidth = 1.75f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(6f, 15.5f)
                arcToRelative(2.75f, 2.75f, 0f, true, true, 0f, 5.5f)
                arcToRelative(2.75f, 2.75f, 0f, true, true, 0f, -5.5f)
                close()
            }
            // 右下子智能体圆形节点
            path(
                fill = null,
                stroke = stroke,
                strokeLineWidth = 1.75f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(18f, 15.5f)
                arcToRelative(2.75f, 2.75f, 0f, true, true, 0f, 5.5f)
                arcToRelative(2.75f, 2.75f, 0f, true, true, 0f, -5.5f)
                close()
            }
            // 下方节点间水平协作连线
            path(
                fill = null,
                stroke = stroke,
                strokeLineWidth = 1.4f,
                strokeLineCap = StrokeCap.Round,
                strokeAlpha = 0.72f,
            ) {
                moveTo(10.35f, 18.25f)
                lineTo(13.65f, 18.25f)
            }
        }.build()
    }
}
