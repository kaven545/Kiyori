package com.ai.assistance.operit.ui.features.documents

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.CompletableDeferred

internal class DocumentReadingPageDrag(val direction: Int, val width: Int) {
    var distance by mutableFloatStateOf(0f)
    var settling by mutableStateOf(false)
    val released = CompletableDeferred<Boolean>()
    val fraction: Float get() = (-direction * distance / width.coerceAtLeast(1)).coerceIn(0f, 1f)
}

/** 短促甩动使用释放速度，慢拖使用距离；反向收手不应被之前的速度强行提交。 */
internal fun documentReadingCompletesDrag(distance: Float, width: Int, threshold: Int, velocity: Float,
    minimumFlingVelocity: Float, minimumFlingDistance: Float): Boolean =
    kotlin.math.abs(distance) > width * threshold / 100f ||
        (kotlin.math.abs(distance) >= minimumFlingDistance && kotlin.math.abs(velocity) >= minimumFlingVelocity && distance * velocity > 0f)

/**
 * 保存翻动前的画面，正文只滚动一次。进度仅在绘制阶段读取，不逐帧测量整本书。
 * 覆盖/滑动分别保留两页；仿真用曲线裁切、折页背面和阴影，避免旋转整块正文时露出空屏。
 */
internal fun Modifier.documentPageTurn(
    outgoing: GraphicsLayer,
    snapshot: ImageBitmap?,
    incoming: ImageBitmap?,
    drag: DocumentReadingPageDrag?,
    progress: Animatable<Float, AnimationVector1D>,
    turning: Boolean,
    mode: Int,
    direction: Int,
    paper: Color,
): Modifier = drawWithContent {
    // 始终只录制正文，准备目标页时也不能把动画本身录入下一次快照。
    if (!turning || incoming == null) outgoing.record { drawRect(paper); this@drawWithContent.drawContent() }
    if (!turning || mode == 3) {
        drawLayer(outgoing)
    } else {
        val p = if (drag != null && !drag.settling) drag.fraction else progress.value.coerceIn(0f, 1f)
        val width = size.width
        // 位图冻结嵌套 Lazy 项的图层；仅录制父层无法阻止子层在滚动后更新为下一屏。
        val previous = checkNotNull(snapshot)
        if (incoming == null) {
            drawImage(previous)
            return@drawWithContent
        }
        fun drawNext() { drawImage(incoming) }
        fun drawPrevious() {
            // 冻结的页图已含完整行边界及不透明纸色，直接复用静止画面。
            drawImage(previous)
        }
        when (mode) {
            0 -> if (direction > 0) {
                drawNext()
                translate(left = -p * width) { drawPrevious() }
            } else {
                drawPrevious()
                translate(left = -(1f - p) * width) { drawNext() }
            }
            1 -> {
                translate(left = direction * (1f - p) * width) { drawNext() }
                translate(left = -direction * p * width) { drawPrevious() }
            }
            else -> {
                drawNext()
                val edge = if (direction > 0) width * (1f - p) else width * p
                val bend = width * .12f * kotlin.math.sin(p * Math.PI).toFloat()
                val curve = Path().apply {
                    if (direction > 0) {
                        moveTo(0f, 0f); lineTo(edge, 0f)
                        quadraticTo(edge - bend, size.height * .5f, edge, size.height)
                        lineTo(0f, size.height)
                    } else {
                        moveTo(width, 0f); lineTo(edge, 0f)
                        quadraticTo(edge + bend, size.height * .5f, edge, size.height)
                        lineTo(width, size.height)
                    }
                    close()
                }
                clipPath(curve) { drawPrevious() }
                if (bend > .1f) {
                    val fold = Path().apply {
                        moveTo(edge, 0f)
                        quadraticTo(edge - direction * bend, size.height * .5f, edge, size.height)
                        quadraticTo(edge + direction * bend, size.height * .5f, edge, 0f)
                        close()
                    }
                    drawPath(fold, Brush.linearGradient(
                        listOf(paper.copy(alpha = .96f), paper, Color.Black.copy(alpha = .18f)),
                        Offset(edge - bend, 0f), Offset(edge + bend, 0f)))
                }
            }
        }
    }
}
