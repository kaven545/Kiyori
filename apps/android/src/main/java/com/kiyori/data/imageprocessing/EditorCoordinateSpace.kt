package com.kiyori.data.imageprocessing

import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 统一图片编辑器坐标真源。
 *
 * 坐标空间定义：
 * 1. 源图像坐标（SourceImage）：EXIF 归一后的原始素材像素 `[0..asset.width, 0..asset.height]`。
 * 2. 文档逻辑坐标（Document / Artboard）：未裁切前的文档画布 `[0..docWidth, 0..docHeight]`；
 *    图层、画笔、文字、形状、马赛克均保存在文档逻辑坐标中，保证“先画后裁”与“先裁后画”一致不漂移。
 * 3. 输出可见画板坐标（CroppedOutput）：经过裁剪、旋转、镜像后的最终画面像素。
 * 4. 视口屏幕坐标（Viewport）：UI 画布组件像素；缩放/平移仅影响查看，从不修改文档或导出。
 */
internal data class ViewportTransform(
    val viewportWidth: Float,
    val viewportHeight: Float,
    val contentWidth: Float,
    val contentHeight: Float,
    val zoom: Float = 1f,
    val panX: Float = 0f,
    val panY: Float = 0f,
    val paddingPx: Float = 0f,
) {
    /** 内容在 zoom=1, pan=0 时适配到视口中的矩形。 */
    fun fitRect(): RectF {
        val availW = (viewportWidth - paddingPx * 2f).coerceAtLeast(1f)
        val availH = (viewportHeight - paddingPx * 2f).coerceAtLeast(1f)
        val safeW = contentWidth.coerceAtLeast(1f)
        val safeH = contentHeight.coerceAtLeast(1f)
        val scale = min(availW / safeW, availH / safeH)
        val drawW = safeW * scale
        val drawH = safeH * scale
        val left = (viewportWidth - drawW) * 0.5f
        val top = (viewportHeight - drawH) * 0.5f
        return RectF(left, top, left + drawW, top + drawH)
    }

    /** 当前缩放与平移下，内容映射到视口屏幕像素的总缩放因子。 */
    fun effectiveScale(): Float {
        val fit = fitRect()
        return (fit.width() / contentWidth.coerceAtLeast(1f)) * zoom.coerceAtLeast(0.1f)
    }

    /** 内容坐标 → 视口像素坐标。 */
    fun contentToViewport(cx: Float, cy: Float): PointNorm {
        val fit = fitRect()
        val safeW = contentWidth.coerceAtLeast(1f)
        val safeH = contentHeight.coerceAtLeast(1f)
        val baseX = fit.left + (cx / safeW) * fit.width()
        val baseY = fit.top + (cy / safeH) * fit.height()
        val centerX = viewportWidth * 0.5f
        val centerY = viewportHeight * 0.5f
        val z = zoom.coerceAtLeast(0.1f)
        return PointNorm(
            x = centerX + (baseX - centerX) * z + panX,
            y = centerY + (baseY - centerY) * z + panY,
        )
    }

    /** 视口像素坐标 → 内容坐标（正变换的精确解析逆）。 */
    fun viewportToContent(vx: Float, vy: Float): PointNorm {
        val fit = fitRect()
        val safeW = contentWidth.coerceAtLeast(1f)
        val safeH = contentHeight.coerceAtLeast(1f)
        val centerX = viewportWidth * 0.5f
        val centerY = viewportHeight * 0.5f
        val z = zoom.coerceAtLeast(0.1f)
        val baseX = (vx - panX - centerX) / z + centerX
        val baseY = (vy - panY - centerY) / z + centerY
        return PointNorm(
            x = ((baseX - fit.left) / fit.width().coerceAtLeast(1e-4f)) * safeW,
            y = ((baseY - fit.top) / fit.height().coerceAtLeast(1e-4f)) * safeH,
        )
    }

    fun clampedPan(newPanX: Float, newPanY: Float, targetZoom: Float = zoom): PointNorm {
        val z = targetZoom.coerceIn(0.5f, 12f)
        if (z <= 1f) return PointNorm(0f, 0f)
        val fit = fitRect()
        val maxPanX = max(0f, (fit.width() * z - viewportWidth) * 0.5f + fit.width() * 0.25f)
        val maxPanY = max(0f, (fit.height() * z - viewportHeight) * 0.5f + fit.height() * 0.25f)
        return PointNorm(newPanX.coerceIn(-maxPanX, maxPanX), newPanY.coerceIn(-maxPanY, maxPanY))
    }
}

internal data class CollageCellPlacement(
    val cellIndex: Int,
    val assetId: String,
    val rect: RectF,
    val cornerRadiusPx: Float,
)

internal data class ComputedCollagePlan(
    val canvasSize: ImageSize,
    val placements: List<CollageCellPlacement>,
)

internal object EditorCoordinateMath {
    private const val MIN_CROP_SPAN = 0.02f

    /** 钳制裁剪框在 [0, 1] 内并保持最小非退化尺寸。 */
    fun clampCrop(crop: CropSpec): CropSpec {
        val l = crop.left.coerceIn(0f, 1f - MIN_CROP_SPAN)
        val t = crop.top.coerceIn(0f, 1f - MIN_CROP_SPAN)
        val r = crop.right.coerceIn(l + MIN_CROP_SPAN, 1f)
        val b = crop.bottom.coerceIn(t + MIN_CROP_SPAN, 1f)
        return crop.copy(left = l, top = t, right = r, bottom = b)
    }

    /** 按目标宽高比（如 1:1, 16:9）居中适配当前旋转后的未裁剪参考画布（F13）。 */
    fun fitCropAspect(
        refWidth: Int,
        refHeight: Int,
        targetAspect: Float,
        presetName: String,
        customW: Float = 0f,
        customH: Float = 0f,
    ): CropSpec {
        require(refWidth > 0 && refHeight > 0 && targetAspect > 0f && targetAspect.isFinite())
        val docAspect = refWidth.toFloat() / refHeight.toFloat()
        val (wNorm, hNorm) = if (targetAspect > docAspect) {
            1f to (docAspect / targetAspect)
        } else {
            (targetAspect / docAspect) to 1f
        }
        val left = (1f - wNorm) * 0.5f
        val top = (1f - hNorm) * 0.5f
        return clampCrop(
            CropSpec(
                left = left,
                top = top,
                right = left + wNorm,
                bottom = top + hNorm,
                aspectPreset = presetName,
                customAspectWidth = if (customW > 0f) customW else targetAspect,
                customAspectHeight = if (customH > 0f) customH else 1f,
            ),
        )
    }

    /** 解析当前裁剪预设对应的锁定像素宽高比；自由比例返回 null（F13）。 */
    fun resolveLockedAspectRatio(crop: CropSpec, refWidth: Int, refHeight: Int): Float? {
        val safeRefAspect = refWidth.coerceAtLeast(1).toFloat() / refHeight.coerceAtLeast(1).toFloat()
        return when (crop.aspectPreset) {
            "FREE", "" -> null
            "ORIGINAL" -> safeRefAspect
            "1:1" -> 1f
            "4:3" -> 4f / 3f
            "3:2" -> 3f / 2f
            "16:9" -> 16f / 9f
            "9:16" -> 9f / 16f
            "CUSTOM", "SWAPPED" -> {
                if (crop.customAspectWidth > 0f && crop.customAspectHeight > 0f) {
                    crop.customAspectWidth / crop.customAspectHeight
                } else {
                    val curW = (crop.right - crop.left) * refWidth.coerceAtLeast(1)
                    val curH = (crop.bottom - crop.top) * refHeight.coerceAtLeast(1)
                    if (curW > 1e-3f && curH > 1e-3f) curW / curH else null
                }
            }
            else -> null
        }
    }

    /**
     * 拖动裁剪手柄或平移裁剪框：
     * - 自由比例独立调整对应边；
     * - 锁定比例（1:1 / 16:9 / 原比例 / 自定义）在任意角点拖动时严格保持目标像素比例并钳制在 [0, 1] 内（F13）。
     */
    fun dragCropHandle(
        crop: CropSpec,
        handle: String,
        dxNorm: Float,
        dyNorm: Float,
        refWidth: Int,
        refHeight: Int,
    ): CropSpec {
        if (handle == "crop:move") {
            val w = (crop.right - crop.left).coerceAtLeast(MIN_CROP_SPAN)
            val h = (crop.bottom - crop.top).coerceAtLeast(MIN_CROP_SPAN)
            val nl = (crop.left + dxNorm).coerceIn(0f, 1f - w)
            val nt = (crop.top + dyNorm).coerceIn(0f, 1f - h)
            return crop.copy(left = nl, top = nt, right = nl + w, bottom = nt + h)
        }
        val lockedAspect = resolveLockedAspectRatio(crop, refWidth, refHeight)
        if (lockedAspect == null) {
            val next = when (handle) {
                "crop:tl" -> crop.copy(left = crop.left + dxNorm, top = crop.top + dyNorm)
                "crop:tr" -> crop.copy(right = crop.right + dxNorm, top = crop.top + dyNorm)
                "crop:bl" -> crop.copy(left = crop.left + dxNorm, bottom = crop.bottom + dyNorm)
                "crop:br" -> crop.copy(right = crop.right + dxNorm, bottom = crop.bottom + dyNorm)
                "crop:l" -> crop.copy(left = crop.left + dxNorm)
                "crop:r" -> crop.copy(right = crop.right + dxNorm)
                "crop:t" -> crop.copy(top = crop.top + dyNorm)
                "crop:b" -> crop.copy(bottom = crop.bottom + dyNorm)
                else -> crop
            }
            return clampCrop(next)
        }

        // 锁定比例：wNorm / hNorm = lockedAspect / refAspect
        val refAspect = refWidth.coerceAtLeast(1).toFloat() / refHeight.coerceAtLeast(1).toFloat()
        val normRatio = (lockedAspect / refAspect).coerceIn(0.02f, 50f)

        // 支持锁定比例下的四边中点拖拽（沿另一轴居中伸缩）
        if (handle == "crop:l" || handle == "crop:r" || handle == "crop:t" || handle == "crop:b") {
            val minW = max(MIN_CROP_SPAN, MIN_CROP_SPAN * normRatio)
            val minH = max(MIN_CROP_SPAN, MIN_CROP_SPAN / normRatio)
            val cx = (crop.left + crop.right) * 0.5f
            val cy = (crop.top + crop.bottom) * 0.5f
            return when (handle) {
                "crop:l", "crop:r" -> {
                    val anchorX = if (handle == "crop:l") crop.right else crop.left
                    val maxW = if (handle == "crop:l") anchorX else 1f - anchorX
                    val maxH = min(cy, 1f - cy) * 2f
                    val upperW = min(maxW, maxH * normRatio)
                    if (upperW < minW || maxH < minH) return crop
                    val rawW = if (handle == "crop:l") anchorX - (crop.left + dxNorm) else (crop.right + dxNorm) - anchorX
                    val finalW = rawW.coerceIn(minW, upperW)
                    val finalH = (finalW / normRatio).coerceIn(minH, maxH)
                    val left = if (handle == "crop:l") anchorX - finalW else anchorX
                    val right = if (handle == "crop:l") anchorX else anchorX + finalW
                    crop.copy(
                        left = left.coerceIn(0f, 1f),
                        right = right.coerceIn(0f, 1f),
                        top = (cy - finalH * 0.5f).coerceIn(0f, 1f),
                        bottom = (cy + finalH * 0.5f).coerceIn(0f, 1f),
                    )
                }
                else -> {
                    val anchorY = if (handle == "crop:t") crop.bottom else crop.top
                    val maxH = if (handle == "crop:t") anchorY else 1f - anchorY
                    val maxW = min(cx, 1f - cx) * 2f
                    val upperH = min(maxH, maxW / normRatio)
                    if (upperH < minH || maxW < minW) return crop
                    val rawH = if (handle == "crop:t") anchorY - (crop.top + dyNorm) else (crop.bottom + dyNorm) - anchorY
                    val finalH = rawH.coerceIn(minH, upperH)
                    val finalW = (finalH * normRatio).coerceIn(minW, maxW)
                    val top = if (handle == "crop:t") anchorY - finalH else anchorY
                    val bottom = if (handle == "crop:t") anchorY else anchorY + finalH
                    crop.copy(
                        left = (cx - finalW * 0.5f).coerceIn(0f, 1f),
                        right = (cx + finalW * 0.5f).coerceIn(0f, 1f),
                        top = top.coerceIn(0f, 1f),
                        bottom = bottom.coerceIn(0f, 1f),
                    )
                }
            }
        }

        val anchorX = when (handle) {
            "crop:tl", "crop:bl" -> crop.right
            "crop:tr", "crop:br" -> crop.left
            else -> return crop
        }
        val anchorY = when (handle) {
            "crop:tl", "crop:tr" -> crop.bottom
            "crop:bl", "crop:br" -> crop.top
            else -> return crop
        }
        val signX = if (handle == "crop:tl" || handle == "crop:bl") -1f else 1f
        val signY = if (handle == "crop:tl" || handle == "crop:tr") -1f else 1f

        val rawW = if (signX < 0f) anchorX - (crop.left + dxNorm) else (crop.right + dxNorm) - anchorX
        val rawH = if (signY < 0f) anchorY - (crop.top + dyNorm) else (crop.bottom + dyNorm) - anchorY
        val maxW = if (signX < 0f) anchorX else 1f - anchorX
        val maxH = if (signY < 0f) anchorY else 1f - anchorY

        // 按主导轴驱动另一轴，同时满足两轴边界与最小跨度约束
        val minW = max(MIN_CROP_SPAN, MIN_CROP_SPAN * normRatio)
        val minH = max(MIN_CROP_SPAN, MIN_CROP_SPAN / normRatio)
        val maxWByH = maxH * normRatio
        val upperW = min(maxW, maxWByH)
        if (upperW < minW || maxH < minH) return crop

        val candidateW = if (abs(dxNorm) >= abs(dyNorm)) rawW else rawH * normRatio
        val finalW = candidateW.coerceIn(minW, upperW)
        val finalH = (finalW / normRatio).coerceIn(minH, maxH)

        val left = if (signX < 0f) anchorX - finalW else anchorX
        val right = if (signX < 0f) anchorX else anchorX + finalW
        val top = if (signY < 0f) anchorY - finalH else anchorY
        val bottom = if (signY < 0f) anchorY else anchorY + finalH
        return crop.copy(
            left = left.coerceIn(0f, 1f),
            top = top.coerceIn(0f, 1f),
            right = right.coerceIn(0f, 1f),
            bottom = bottom.coerceIn(0f, 1f),
        )
    }

    /** 计算旋转后的包围盒像素尺寸（支持 90° 倍数、任意拉直角及奇数尺寸）。 */
    fun rotatedBoundingSize(width: Int, height: Int, degrees: Float): ImageSize {
        require(width > 0 && height > 0 && degrees.isFinite())
        val normalized = ((degrees % 360f) + 360f) % 360f
        if (abs(normalized) < 1e-4f || abs(normalized - 180f) < 1e-4f) {
            return ImageSize(width, height)
        }
        if (abs(normalized - 90f) < 1e-4f || abs(normalized - 270f) < 1e-4f) {
            return ImageSize(height, width)
        }
        val rad = Math.toRadians(normalized.toDouble())
        val c = abs(cos(rad))
        val s = abs(sin(rad))
        val newW = max(1, (width * c + height * s).roundToInt())
        val newH = max(1, (width * s + height * c).roundToInt())
        return ImageSize(newW, newH)
    }

    /** 计算文档经过 90° 旋转和可选拉直扩展后的未裁剪参考尺寸（裁剪编辑空间的稳定参照，F12/F13）。 */
    fun rotatedUncroppedSize(canvas: EditorCanvas): ImageSize {
        val quarterSwapped = ((canvas.rotationQuarterTurns % 4 + 4) % 4) % 2 == 1
        val baseW = if (quarterSwapped) canvas.height.coerceAtLeast(1) else canvas.width.coerceAtLeast(1)
        val baseH = if (quarterSwapped) canvas.width.coerceAtLeast(1) else canvas.height.coerceAtLeast(1)
        return if (canvas.expandOnRotate && abs(canvas.straightenDegrees) > 1e-3f) {
            rotatedBoundingSize(baseW, baseH, canvas.straightenDegrees)
        } else {
            ImageSize(baseW, baseH)
        }
    }

    /**
     * 计算文档画布经过旋转/拉直/裁剪后的有效像素尺寸（不含最终 ExportSettings 缩放）。
     */
    fun effectiveDocumentSize(canvas: EditorCanvas, ignoreCrop: Boolean = false): ImageSize {
        val rotated = rotatedUncroppedSize(canvas)
        if (ignoreCrop) return rotated
        val crop = clampCrop(canvas.crop)
        val outW = max(1, (rotated.width * (crop.right - crop.left)).roundToInt())
        val outH = max(1, (rotated.height * (crop.bottom - crop.top)).roundToInt())
        return ImageSize(outW, outH)
    }

    /**
     * 构造从“文档逻辑坐标”到“输出像素坐标（目标 width x height）”的统一变换矩阵（含透视单应、镜像、旋转、裁剪、缩放，F11）。
     * 渲染引擎与画布触控反算、对象命中、选中框和实时笔画预览共用这同一矩阵，彻底消除透视/裁剪漂移。
     */
    fun buildDocumentToOutputMatrix(
        canvas: EditorCanvas,
        outputWidth: Int,
        outputHeight: Int,
        ignoreCrop: Boolean = false,
    ): Matrix {
        val docW = canvas.width.coerceAtLeast(1).toFloat()
        val docH = canvas.height.coerceAtLeast(1).toFloat()
        val quarterTurns = ((canvas.rotationQuarterTurns % 4) + 4) % 4
        val postRotSize = rotatedUncroppedSize(canvas)
        val crop = if (ignoreCrop) CropSpec() else clampCrop(canvas.crop)
        val cropLeft = crop.left * postRotSize.width
        val cropTop = crop.top * postRotSize.height
        val cropW = (crop.right - crop.left) * postRotSize.width
        val cropH = (crop.bottom - crop.top) * postRotSize.height

        return Matrix().apply {
            // 0. 透视四角矫正（单应矩阵，在文档坐标空间最先作用，F11）
            if (!canvas.perspective.isIdentity()) {
                val persp = buildPerspectiveMatrix(canvas.perspective, docW, docH)
                if (persp != null) {
                    set(persp)
                }
            }
            // 1. 移到文档中心
            postTranslate(-docW * 0.5f, -docH * 0.5f)
            // 2. 镜像
            val sx = if (canvas.flipHorizontal) -1f else 1f
            val sy = if (canvas.flipVertical) -1f else 1f
            if (sx != 1f || sy != 1f) postScale(sx, sy)
            // 3. 旋转（90° 倍数 + 连续拉直）
            val totalDeg = quarterTurns * 90f + canvas.straightenDegrees
            if (abs(totalDeg) > 1e-4f) postRotate(totalDeg)
            // 4. 移到旋转后包围盒左上角
            postTranslate(postRotSize.width * 0.5f, postRotSize.height * 0.5f)
            // 5. 裁剪偏移
            if (!ignoreCrop) {
                postTranslate(-cropLeft, -cropTop)
            }
            // 6. 缩放到输出尺寸
            postScale(
                outputWidth.toFloat() / cropW.coerceAtLeast(1e-4f),
                outputHeight.toFloat() / cropH.coerceAtLeast(1e-4f),
            )
        }
    }

    /** 使用与渲染引擎一致的 StaticLayout 真实测量文字图层宽高（文档逻辑单位），替代字符数粗估。 */
    fun measureTextLayerDocBounds(layer: EditorLayer.TextLayer): Pair<Float, Float> {
        if (layer.text.isEmpty()) return 40f to max(24f, layer.fontSizeDocUnits)
        return try {
            val typefaceStyle = when {
                layer.bold && layer.italic -> Typeface.BOLD_ITALIC
                layer.bold -> Typeface.BOLD
                layer.italic -> Typeface.ITALIC
                else -> Typeface.NORMAL
            }
            val baseTypeface = when (layer.fontFamilyName) {
                "serif" -> Typeface.SERIF
                "monospace" -> Typeface.MONOSPACE
                else -> Typeface.SANS_SERIF
            }
            val paint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
                textSize = max(4f, layer.fontSizeDocUnits)
                typeface = Typeface.create(baseTypeface, typefaceStyle)
            }
            val maxW = max(paint.textSize * 2f, layer.maxWidthDocUnits).roundToInt()
            val align = when (layer.alignment) {
                TextAlignKind.LEFT -> Layout.Alignment.ALIGN_NORMAL
                TextAlignKind.CENTER -> Layout.Alignment.ALIGN_CENTER
                TextAlignKind.RIGHT -> Layout.Alignment.ALIGN_OPPOSITE
            }
            val layout = StaticLayout.Builder.obtain(layer.text, 0, layer.text.length, paint, maxW)
                .setAlignment(align)
                .setLineSpacing(0f, layer.lineSpacingMultiplier.coerceIn(0.8f, 2.5f))
                .setIncludePad(false)
                .build()
            var actualWidth = 0f
            for (i in 0 until layout.lineCount) {
                actualWidth = max(actualWidth, layout.getLineWidth(i))
            }
            val pad = paint.textSize * 0.28f
            max(actualWidth + pad * 2f, 24f) to max(layout.height.toFloat() + pad * 1.4f, 24f)
        } catch (_: Throwable) {
            val approxW = min(layer.maxWidthDocUnits, max(layer.fontSizeDocUnits * 2f, layer.text.length * layer.fontSizeDocUnits * 0.65f))
            val approxH = max(layer.fontSizeDocUnits * 1.4f, layer.text.lines().size * layer.fontSizeDocUnits * layer.lineSpacingMultiplier)
            approxW to approxH
        }
    }

    fun isCollageTemplateCompatible(template: CollageGridTemplate, imageCount: Int): Boolean =
        imageCount in template.minImages..template.maxImages

    /** 安全的矩阵求逆；遇到不可逆奇异矩阵返回 null，避免 NaN/Infinity 扩散。 */
    fun invertSafe(matrix: Matrix): Matrix? {
        val inv = Matrix()
        if (!matrix.invert(inv)) return null
        val values = FloatArray(9)
        inv.getValues(values)
        if (values.any { !it.isFinite() }) return null
        return inv
    }

    fun mapPoint(matrix: Matrix, x: Float, y: Float): PointNorm {
        val pts = floatArrayOf(x, y)
        matrix.mapPoints(pts)
        return PointNorm(pts[0], pts[1])
    }

    /** 构造图层的局部坐标（以中心为原点）→ 文档坐标矩阵。 */
    fun buildLayerLocalToDocMatrix(transform: LayerTransform): Matrix = Matrix().apply {
        val sx = transform.scaleX.let { if (abs(it) < 1e-4f) 1e-4f else it }
        val sy = transform.scaleY.let { if (abs(it) < 1e-4f) 1e-4f else it }
        postScale(sx, sy)
        if (abs(transform.rotationDegrees) > 1e-4f) postRotate(transform.rotationDegrees)
        postTranslate(transform.x, transform.y)
    }

    /** 使用逆变换精确命中测试文档坐标点是否落在对象边界（含可触达 slop）内。 */
    fun hitTestCenteredRect(
        docX: Float,
        docY: Float,
        transform: LayerTransform,
        halfWidth: Float,
        halfHeight: Float,
        slopDocUnits: Float = 16f,
    ): Boolean {
        val inv = invertSafe(buildLayerLocalToDocMatrix(transform)) ?: return false
        val local = mapPoint(inv, docX, docY)
        return abs(local.x) <= halfWidth + slopDocUnits && abs(local.y) <= halfHeight + slopDocUnits
    }

    /**
     * 透视四角验证：必须有限、严格凸四边形（无自交、无共线退化）、面积 >= 0.01。
     */
    fun isValidPerspectiveQuad(quad: PerspectiveQuad): Boolean {
        val pts = listOf(quad.topLeft, quad.topRight, quad.bottomRight, quad.bottomLeft)
        if (pts.any { !it.x.isFinite() || !it.y.isFinite() || it.x !in -0.25f..1.25f || it.y !in -0.25f..1.25f }) {
            return false
        }
        var sign = 0
        for (i in 0 until 4) {
            val a = pts[i]
            val b = pts[(i + 1) % 4]
            val c = pts[(i + 2) % 4]
            val cross = (b.x - a.x) * (c.y - b.y) - (b.y - a.y) * (c.x - b.x)
            if (abs(cross) < 1e-4f) return false
            val s = if (cross > 0f) 1 else -1
            if (sign == 0) sign = s else if (sign != s) return false
        }
        // Shoelace area
        var area2 = 0f
        for (i in 0 until 4) {
            val a = pts[i]
            val b = pts[(i + 1) % 4]
            area2 += a.x * b.y - b.x * a.y
        }
        return abs(area2) * 0.5f >= 0.01f
    }

    /** 为透视矫正构造经过验证的源四边形 → 目标矩形单应矩阵。 */
    fun buildPerspectiveMatrix(quad: PerspectiveQuad, width: Float, height: Float): Matrix? {
        if (!isValidPerspectiveQuad(quad) || width <= 0f || height <= 0f) return null
        val src = floatArrayOf(
            quad.topLeft.x * width, quad.topLeft.y * height,
            quad.topRight.x * width, quad.topRight.y * height,
            quad.bottomRight.x * width, quad.bottomRight.y * height,
            quad.bottomLeft.x * width, quad.bottomLeft.y * height,
        )
        val dst = floatArrayOf(
            0f, 0f,
            width, 0f,
            width, height,
            0f, height,
        )
        val matrix = Matrix()
        if (!matrix.setPolyToPoly(src, 0, dst, 0, 4)) return null
        val values = FloatArray(9)
        matrix.getValues(values)
        if (values.any { !it.isFinite() }) return null
        return matrix
    }

    /**
     * 拼图/长图几何计算：
     * - LONG_VERTICAL / LONG_HORIZONTAL 完整复用既有 ImageGeometry.stitch，保证与旧拼接合同逐像素一致。
     * - GRID 按所选模板、画布比例、边距、间距和圆角计算精确单元矩形。
     */
    fun computeCollagePlan(
        spec: CollageSpec,
        assetSizes: Map<String, ImageSize>,
        gridBaseLongEdge: Int = 1600,
    ): ComputedCollagePlan {
        require(spec.mode != CollageMode.NONE) { "当前不是拼图模式。" }
        require(spec.cells.size in 2..24) { "拼图需要 2–24 张图片。" }
        require(spec.gapPx in 0..200 && spec.marginPx in 0..200) { "间距与边距必须是 0–200 像素。" }
        val sizes = spec.cells.map { cell ->
            requireNotNull(assetSizes[cell.assetId]) { "拼图素材缺失：${cell.assetId}" }
        }
        return when (spec.mode) {
            CollageMode.LONG_VERTICAL, CollageMode.LONG_HORIZONTAL -> {
                val direction = if (spec.mode == CollageMode.LONG_VERTICAL) StitchDirection.VERTICAL else StitchDirection.HORIZONTAL
                val plan = ImageGeometry.stitch(sizes, direction, spec.uniformEdge, spec.gapPx, spec.marginPx)
                val placements = plan.placements.mapIndexed { index, p ->
                    CollageCellPlacement(
                        cellIndex = index,
                        assetId = spec.cells[index].assetId,
                        rect = RectF(p.x.toFloat(), p.y.toFloat(), (p.x + p.size.width).toFloat(), (p.y + p.size.height).toFloat()),
                        cornerRadiusPx = spec.cornerRadiusPx.toFloat().coerceAtLeast(0f),
                    )
                }
                ComputedCollagePlan(plan.size, placements)
            }
            CollageMode.GRID -> {
                val aw = spec.aspectWidth.coerceAtLeast(1)
                val ah = spec.aspectHeight.coerceAtLeast(1)
                val canvasW: Int
                val canvasH: Int
                if (aw >= ah) {
                    canvasW = gridBaseLongEdge.coerceIn(256, 4096)
                    canvasH = max(1, (canvasW.toDouble() * ah / aw).roundToInt())
                } else {
                    canvasH = gridBaseLongEdge.coerceIn(256, 4096)
                    canvasW = max(1, (canvasH.toDouble() * aw / ah).roundToInt())
                }
                val canvasSize = ImageSize(canvasW, canvasH).checked()
                val m = spec.marginPx.toFloat()
                val g = spec.gapPx.toFloat()
                val innerW = (canvasW - 2f * m).coerceAtLeast(16f)
                val innerH = (canvasH - 2f * m).coerceAtLeast(16f)
                val normalizedSlots = gridNormalizedSlots(spec.template, spec.cells.size)
                val placements = normalizedSlots.mapIndexed { idx, slot ->
                    val cell = spec.cells[idx]
                    val left = m + slot.left * innerW + if (slot.left > 0.001f) g * 0.5f else 0f
                    val top = m + slot.top * innerH + if (slot.top > 0.001f) g * 0.5f else 0f
                    val right = m + slot.right * innerW - if (slot.right < 0.999f) g * 0.5f else 0f
                    val bottom = m + slot.bottom * innerH - if (slot.bottom < 0.999f) g * 0.5f else 0f
                    CollageCellPlacement(
                        cellIndex = idx,
                        assetId = cell.assetId,
                        rect = RectF(left, top, max(left + 1f, right), max(top + 1f, bottom)),
                        cornerRadiusPx = spec.cornerRadiusPx.toFloat().coerceAtLeast(0f),
                    )
                }
                ComputedCollagePlan(canvasSize, placements)
            }
            CollageMode.NONE -> error("Unreachable")
        }
    }

    private fun gridNormalizedSlots(template: CollageGridTemplate, count: Int): List<RectF> {
        val raw = when (template) {
            CollageGridTemplate.GRID_1X2 -> listOf(RectF(0f, 0f, 0.5f, 1f), RectF(0.5f, 0f, 1f, 1f))
            CollageGridTemplate.GRID_2X1 -> listOf(RectF(0f, 0f, 1f, 0.5f), RectF(0f, 0.5f, 1f, 1f))
            CollageGridTemplate.GRID_1_2 -> listOf(RectF(0f, 0f, 0.5f, 1f), RectF(0.5f, 0f, 1f, 0.5f), RectF(0.5f, 0.5f, 1f, 1f))
            CollageGridTemplate.GRID_2_1 -> listOf(RectF(0f, 0f, 0.5f, 0.5f), RectF(0.5f, 0f, 1f, 0.5f), RectF(0f, 0.5f, 1f, 1f))
            CollageGridTemplate.GRID_2X2 -> uniformGrid(2, 2)
            CollageGridTemplate.GRID_3X1 -> uniformGrid(3, 1)
            CollageGridTemplate.GRID_1X3 -> uniformGrid(1, 3)
            CollageGridTemplate.GRID_3X2 -> uniformGrid(3, 2)
            CollageGridTemplate.GRID_3X3 -> uniformGrid(3, 3)
        }
        return if (count <= raw.size) raw.take(count) else {
            val cols = kotlin.math.ceil(kotlin.math.sqrt(count.toDouble())).toInt().coerceAtLeast(2)
            val rows = kotlin.math.ceil(count.toDouble() / cols).toInt().coerceAtLeast(1)
            uniformGrid(cols, rows).take(count)
        }
    }

    private fun uniformGrid(cols: Int, rows: Int): List<RectF> = buildList {
        for (r in 0 until rows) {
            for (c in 0 until cols) {
                add(RectF(c.toFloat() / cols, r.toFloat() / rows, (c + 1f) / cols, (r + 1f) / rows))
            }
        }
    }
}
