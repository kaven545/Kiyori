package com.kiyori.data.imageprocessing

import android.graphics.*
import android.os.Build
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import java.io.File
import java.util.concurrent.CancellationException
import kotlin.math.*

/**
 * 统一 CPU 参考渲染引擎（API 26+ 全覆盖，确定性像素语义）。
 * 预览、缩略图、对比、批量与最终导出全部执行同一渲染计划，不截屏 View，不用单个 ColorMatrix 伪装非线性调节。
 */
internal object ImageRenderEngine {

    fun render(
        plan: ImageRenderPlan,
        assetFileProvider: (EditorAsset) -> File,
        decodeAsset: (File, ImageSize) -> Bitmap,
        checkMemory: (Long) -> Unit,
        cancelled: () -> Boolean,
        decodeRegion: ((File, Rect, ImageSize) -> Bitmap?)? = null,
    ): Bitmap {
        fun ensureActive() {
            if (cancelled() || Thread.currentThread().isInterrupted) throw CancellationException("渲染已取消")
        }

        ensureActive()
        checkMemory(plan.estimatedPeakMemoryBytes)

        val workW = plan.workSize.width.coerceAtLeast(1)
        val workH = plan.workSize.height.coerceAtLeast(1)
        val regionCrop = plan.sourceCropRegion
        val workBitmap = Bitmap.createBitmap(workW, workH, Bitmap.Config.ARGB_8888)
        var currentBitmap: Bitmap = workBitmap
        try {
            val workCanvas = Canvas(workBitmap)
            val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

            // 阶段 1：背景 + 底图 / 拼图合成（F09 区域原像素解码、F10 画板扩展不拉伸底图、F29 缺失素材校验）
            if (plan.collagePlan != null) {
                workCanvas.drawColor(plan.collageBackgroundColor)
                renderCollageBase(workCanvas, plan, assetFileProvider, decodeAsset, bitmapPaint, ::ensureActive)
            } else {
                workCanvas.drawColor(plan.canvas.backgroundColorArgb)
                val baseLayer = plan.visibleLayers.firstOrNull { it is EditorLayer.BaseImageLayer } as? EditorLayer.BaseImageLayer
                if (baseLayer != null) {
                    val asset = plan.assets[baseLayer.assetId]
                    val file = asset?.let(assetFileProvider)
                    if (asset == null || file == null || !file.isFile || file.length() <= 0L) {
                        if (plan.purpose == RenderPurpose.EXPORT) {
                            throw IllegalStateException("底图素材缺失（${asset?.displayName ?: baseLayer.assetId}），无法导出。请替换底图后再试。")
                        }
                        drawMissingAssetPlaceholder(workCanvas, RectF(0f, 0f, workW.toFloat(), workH.toFloat()), "底图素材缺失")
                    } else if (regionCrop != null) {
                        val regionBmp = decodeRegion?.invoke(file, regionCrop, plan.workSize)
                        val usedRegionDecoder = regionBmp != null
                        val decoded = regionBmp ?: run {
                            // 若 EXIF 旋转或格式不支持 RegionDecoder，按受限全图尺寸解码，
                            // 下方按 regionCrop 等比换算 srcRect 裁切，绝不将整张未裁切原图直接压扁塞进裁切框。
                            val docW = plan.documentSize.width.coerceAtLeast(1)
                            val docH = plan.documentSize.height.coerceAtLeast(1)
                            val maxPixels = 32_000_000.0
                            val fullPixels = docW.toDouble() * docH.toDouble()
                            val scale = if (fullPixels > maxPixels) sqrt(maxPixels / fullPixels) else 1.0
                            val boundedTarget = ImageSize(
                                max(1, (docW * scale).roundToInt()),
                                max(1, (docH * scale).roundToInt()),
                            )
                            decodeAsset(file, boundedTarget)
                        }
                        try {
                            val p = Paint(bitmapPaint).apply {
                                alpha = (baseLayer.opacity * 255f).roundToInt().coerceIn(0, 255)
                            }
                            val srcRect = if (usedRegionDecoder) {
                                null
                            } else {
                                val sx = decoded.width.toFloat() / plan.documentSize.width.coerceAtLeast(1).toFloat()
                                val sy = decoded.height.toFloat() / plan.documentSize.height.coerceAtLeast(1).toFloat()
                                val left = (regionCrop.left * sx).roundToInt().coerceIn(0, (decoded.width - 1).coerceAtLeast(0))
                                val top = (regionCrop.top * sy).roundToInt().coerceIn(0, (decoded.height - 1).coerceAtLeast(0))
                                val right = (regionCrop.right * sx).roundToInt().coerceIn(left + 1, decoded.width.coerceAtLeast(left + 1))
                                val bottom = (regionCrop.bottom * sy).roundToInt().coerceIn(top + 1, decoded.height.coerceAtLeast(top + 1))
                                Rect(left, top, right, bottom)
                            }
                            workCanvas.drawBitmap(decoded, srcRect, RectF(0f, 0f, workW.toFloat(), workH.toFloat()), p)
                        } finally {
                            decoded.recycle()
                        }
                    } else {
                        val contentWDoc = if (baseLayer.contentWidthDocUnits > 0f) baseLayer.contentWidthDocUnits else plan.documentSize.width.toFloat()
                        val contentHDoc = if (baseLayer.contentHeightDocUnits > 0f) baseLayer.contentHeightDocUnits else plan.documentSize.height.toFloat()
                        val destLeft = baseLayer.offsetXDocUnits * plan.workScale
                        val destTop = baseLayer.offsetYDocUnits * plan.workScale
                        val destW = max(1f, contentWDoc * plan.workScale)
                        val destH = max(1f, contentHDoc * plan.workScale)
                        val decodeTarget = ImageSize(
                            max(1, destW.roundToInt()).coerceAtMost(asset.width.coerceAtLeast(1)),
                            max(1, destH.roundToInt()).coerceAtMost(asset.height.coerceAtLeast(1)),
                        )
                        val decoded = decodeAsset(file, decodeTarget)
                        try {
                            val p = Paint(bitmapPaint).apply {
                                alpha = (baseLayer.opacity * 255f).roundToInt().coerceIn(0, 255)
                            }
                            workCanvas.drawBitmap(decoded, null, RectF(destLeft, destTop, destLeft + destW, destTop + destH), p)
                        } finally {
                            decoded.recycle()
                        }
                    }
                }
            }

            ensureActive()

            // 阶段 2：全局非线性调色、曲线 LUT、HSL 分色、滤镜预设
            val needsColorPass = plan.adjustments.hasPointOperations() ||
                plan.curveLuts != null ||
                !plan.hsl.isNeutral() ||
                !plan.filter.isNeutral()
            if (needsColorPass) {
                applyGlobalColorPipeline(workBitmap, plan.adjustments, plan.curveLuts, plan.hsl, plan.filter, ::ensureActive)
            }

            ensureActive()

            // 阶段 3：空间滤波（双边降噪、清晰度局部对比、预乘反差蒙版锐化、景深虚化、暗角）
            if (plan.adjustments.denoise > 0.001f) {
                applyEdgePreservingDenoise(workBitmap, plan.adjustments.denoise, ::ensureActive)
            }
            if (abs(plan.adjustments.clarity) > 0.001f) {
                applyClarity(workBitmap, plan.adjustments.clarity, plan.workScale, ::ensureActive)
            }
            if (plan.adjustments.sharpen > 0.001f) {
                applyUnsharpMask(workBitmap, plan.adjustments.sharpen, plan.workScale, ::ensureActive)
            }
            if (!plan.depthBlur.isNeutral()) {
                applyDepthBlur(workBitmap, plan.depthBlur, plan.workScale, ::ensureActive)
            }
            if (abs(plan.adjustments.vignette) > 0.001f) {
                applyVignette(workBitmap, plan.adjustments.vignette, ::ensureActive)
            }

            ensureActive()

            // 阶段 4：有序图层栈合成（若启用区域解码窗口，将画布平移到区域原点以对齐文档坐标）
            if (regionCrop != null) {
                workCanvas.save()
                workCanvas.translate(-regionCrop.left.toFloat(), -regionCrop.top.toFloat())
            }
            try {
                for (layer in plan.visibleLayers) {
                    ensureActive()
                    if (layer is EditorLayer.BaseImageLayer) continue
                    when (layer) {
                        is EditorLayer.ImageOverlayLayer -> renderImageOverlay(
                            workCanvas, layer, plan, assetFileProvider, decodeAsset, bitmapPaint, ::ensureActive,
                        )
                        is EditorLayer.PrivacyEffectLayer -> renderPrivacyEffect(
                            workBitmap, layer, plan.workScale, regionCrop, ::ensureActive,
                        )
                        is EditorLayer.LocalAdjustmentLayer -> renderLocalAdjustment(
                            workBitmap, layer, plan.workScale, regionCrop, plan.documentSize, ::ensureActive,
                        )
                        is EditorLayer.DrawLayer -> renderDrawLayer(
                            workCanvas, workW, workH, layer, plan.workScale, regionCrop,
                        )
                        is EditorLayer.ShapeLayer -> renderShapeLayer(
                            workCanvas, layer, plan.workScale,
                        )
                        is EditorLayer.TextLayer -> renderTextLayer(
                            workCanvas, layer, plan.workScale,
                        )
                        is EditorLayer.BaseImageLayer -> Unit
                    }
                }
            } finally {
                if (regionCrop != null) workCanvas.restore()
            }

            ensureActive()

            // 阶段 5：统一几何变换（透视单应 + 镜像 + 旋转/拉直 + 裁剪 + 输出缩放，F11 单次无二次模糊）
            val geometryInput = currentBitmap
            val outW = plan.finalOutputSize.width.coerceAtLeast(1)
            val outH = plan.finalOutputSize.height.coerceAtLeast(1)
            val needsGeomTransform = if (regionCrop != null) {
                geometryInput.width != outW || geometryInput.height != outH
            } else {
                !plan.canvas.perspective.isIdentity() ||
                    (!plan.ignoreCrop && !plan.canvas.crop.isFullFrame()) ||
                    plan.canvas.rotationQuarterTurns % 4 != 0 ||
                    abs(plan.canvas.straightenDegrees) > 1e-4f ||
                    plan.canvas.flipHorizontal ||
                    plan.canvas.flipVertical ||
                    geometryInput.width != outW ||
                    geometryInput.height != outH
            }

            val finalBitmap = if (needsGeomTransform) {
                val dest = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
                val dc = Canvas(dest)
                dc.drawColor(plan.canvas.backgroundColorArgb)
                if (regionCrop != null) {
                    dc.drawBitmap(geometryInput, null, RectF(0f, 0f, outW.toFloat(), outH.toFloat()), bitmapPaint)
                } else {
                    // 统一矩阵：work -> doc -> (perspective -> mirror -> rotate -> crop -> output)，与触控反算 100% 同源！
                    val docToOut = EditorCoordinateMath.buildDocumentToOutputMatrix(
                        canvas = plan.canvas,
                        outputWidth = outW,
                        outputHeight = outH,
                        ignoreCrop = plan.ignoreCrop,
                    )
                    val workToDoc = Matrix().apply {
                        setScale(
                            plan.documentSize.width.toFloat() / workW.toFloat(),
                            plan.documentSize.height.toFloat() / workH.toFloat(),
                        )
                    }
                    val combined = Matrix(workToDoc).apply { postConcat(docToOut) }
                    dc.drawBitmap(geometryInput, combined, bitmapPaint)
                }
                geometryInput.recycle()
                currentBitmap = dest
                dest
            } else {
                geometryInput
            }

            ensureActive()

            // 阶段 6：水印（应用在裁剪旋转后的最终画面上）
            if (plan.watermark.enabled) {
                renderWatermark(finalBitmap, plan, assetFileProvider, decodeAsset, bitmapPaint)
            }

            return finalBitmap
        } catch (failure: Throwable) {
            if (!currentBitmap.isRecycled) currentBitmap.recycle()
            throw failure
        }
    }

    private fun drawMissingAssetPlaceholder(canvas: Canvas, rect: RectF, label: String) {
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(220, 66, 36, 36)
            style = Paint.Style.FILL
        }
        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(230, 239, 83, 80)
            style = Paint.Style.STROKE
            strokeWidth = max(2f, min(rect.width(), rect.height()) * 0.015f)
        }
        canvas.drawRect(rect, bgPaint)
        canvas.drawRect(rect, linePaint)
        canvas.drawLine(rect.left, rect.top, rect.right, rect.bottom, linePaint)
        canvas.drawLine(rect.right, rect.top, rect.left, rect.bottom, linePaint)
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = (min(rect.width(), rect.height()) * 0.09f).coerceIn(12f, 36f)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(label, rect.centerX(), rect.centerY(), tp)
    }

    private fun renderCollageBase(
        canvas: Canvas,
        plan: ImageRenderPlan,
        assetFileProvider: (EditorAsset) -> File,
        decodeAsset: (File, ImageSize) -> Bitmap,
        paint: Paint,
        ensureActive: () -> Unit,
    ) {
        val collage = plan.collagePlan ?: return
        val s = plan.workScale
        collage.placements.forEachIndexed { idx, placement ->
            ensureActive()
            val asset = plan.assets[placement.assetId]
            val file = asset?.let(assetFileProvider)
            val cell = plan.collageCells.getOrNull(idx) ?: CollageCell(placement.assetId)
            val destRect = RectF(
                placement.rect.left * s,
                placement.rect.top * s,
                placement.rect.right * s,
                placement.rect.bottom * s,
            )
            if (asset == null || file == null || !file.isFile || file.length() <= 0L) {
                if (plan.purpose == RenderPurpose.EXPORT) {
                    throw IllegalStateException("拼图第 ${idx + 1} 张素材缺失，无法导出。请替换或移除后再试。")
                }
                drawMissingAssetPlaceholder(canvas, destRect, "拼图素材缺失")
                return@forEachIndexed
            }
            val targetW = max(1, destRect.width().roundToInt())
            val targetH = max(1, destRect.height().roundToInt())
            val zoom = cell.zoom.coerceIn(1f, 4f)
            val decodeW = max(1, (targetW * zoom).roundToInt()).coerceAtMost(asset.width)
            val decodeH = max(1, (targetH * zoom).roundToInt()).coerceAtMost(asset.height)
            // Center-crop ratio preserving decode
            val scaleX = decodeW.toFloat() / asset.width
            val scaleY = decodeH.toFloat() / asset.height
            val coverScale = max(scaleX, scaleY).coerceAtMost(1f)
            val reqSize = ImageSize(
                max(1, (asset.width * coverScale).roundToInt()),
                max(1, (asset.height * coverScale).roundToInt()),
            )
            val bmp = decodeAsset(file, reqSize)
            try {
                canvas.save()
                val radius = placement.cornerRadiusPx * s
                if (radius > 0.5f) {
                    val clipPath = Path().apply { addRoundRect(destRect, radius, radius, Path.Direction.CW) }
                    canvas.clipPath(clipPath)
                } else {
                    canvas.clipRect(destRect)
                }
                val baseFit = max(destRect.width() / bmp.width, destRect.height() / bmp.height) * zoom
                val drawW = bmp.width * baseFit
                val drawH = bmp.height * baseFit
                val maxShiftX = max(0f, (drawW - destRect.width()) * 0.5f)
                val maxShiftY = max(0f, (drawH - destRect.height()) * 0.5f)
                val cx = destRect.centerX() + cell.panX.coerceIn(-1f, 1f) * maxShiftX
                val cy = destRect.centerY() + cell.panY.coerceIn(-1f, 1f) * maxShiftY
                val m = Matrix().apply {
                    postTranslate(-bmp.width * 0.5f, -bmp.height * 0.5f)
                    postScale(baseFit, baseFit)
                    if (abs(cell.rotationDegrees) > 1e-3f) postRotate(cell.rotationDegrees)
                    postTranslate(cx, cy)
                }
                canvas.drawBitmap(bmp, m, paint)
                canvas.restore()
            } finally {
                bmp.recycle()
            }
        }
    }

    /** 阶段 2：全套非线性像素调节 + 曲线 LUT + HSL 分色 + 10 套滤镜预设。 */
    private fun applyGlobalColorPipeline(
        bitmap: Bitmap,
        adj: ImageAdjustments,
        luts: CompiledCurveLuts?,
        hsl: HslAdjustmentSpec,
        filterSpec: FilterPresetSpec,
        ensureActive: () -> Unit,
    ) {
        val w = bitmap.width
        val h = bitmap.height
        val row = IntArray(w)
        val rgbScratch = FloatArray(3)
        val expGain = if (adj.exposure != 0f) 2f.pow(adj.exposure) else 1f
        val contrastFactor = if (adj.contrast != 0f) (1f + adj.contrast * 0.85f).coerceIn(0.15f, 2.2f) else 1f
        val hasHsl = !hsl.isNeutral()
        val filterPreset = BuiltInFilterPreset.byId(filterSpec.presetId)
        val filterStrength = if (filterPreset == BuiltInFilterPreset.ORIGINAL) 0f else filterSpec.intensity.coerceIn(0f, 1f)

        for (y in 0 until h) {
            if (y and 31 == 0) ensureActive()
            bitmap.getPixels(row, 0, w, 0, y, w, 1)
            for (x in 0 until w) {
                val px = row[x]
                val a = (px ushr 24) and 0xFF
                if (a == 0) continue
                var r = ((px ushr 16) and 0xFF) / 255f
                var g = ((px ushr 8) and 0xFF) / 255f
                var b = (px and 0xFF) / 255f

                // 1. 曝光（EV 倍乘）
                if (expGain != 1f) {
                    r *= expGain; g *= expGain; b *= expGain
                }

                // 2. 色温 & 色调（白平衡通道微调）
                if (adj.temperature != 0f || adj.tint != 0f) {
                    val t = adj.temperature * 0.18f
                    val ti = adj.tint * 0.14f
                    r *= (1f + t + ti * 0.4f)
                    g *= (1f - ti * 0.6f)
                    b *= (1f - t + ti * 0.4f)
                }

                r = r.coerceIn(0f, 1f); g = g.coerceIn(0f, 1f); b = b.coerceIn(0f, 1f)

                // 3. 亮度（柔和中调抬升，不与曝光等效）
                if (adj.brightness != 0f) {
                    val lift = adj.brightness * 0.30f
                    r = (r + lift * (0.4f + 0.6f * (1f - (2f * r - 1f).let { it * it }))).coerceIn(0f, 1f)
                    g = (g + lift * (0.4f + 0.6f * (1f - (2f * g - 1f).let { it * it }))).coerceIn(0f, 1f)
                    b = (b + lift * (0.4f + 0.6f * (1f - (2f * b - 1f).let { it * it }))).coerceIn(0f, 1f)
                }

                // 4. 高光、阴影、白场、黑场（基于亮度平滑加权，防断层）
                if (adj.highlights != 0f || adj.shadows != 0f || adj.whites != 0f || adj.blacks != 0f) {
                    val luma = 0.2126f * r + 0.7152f * g + 0.0722f * b
                    var delta = 0f
                    if (adj.highlights != 0f) {
                        val wH = smoothstep(0.45f, 0.96f, luma)
                        delta += adj.highlights * 0.35f * wH
                    }
                    if (adj.shadows != 0f) {
                        val wS = 1f - smoothstep(0.04f, 0.55f, luma)
                        delta += adj.shadows * 0.35f * wS
                    }
                    if (adj.whites != 0f) {
                        val wW = smoothstep(0.72f, 1.0f, luma)
                        delta += adj.whites * 0.25f * wW
                    }
                    if (adj.blacks != 0f) {
                        val wB = 1f - smoothstep(0.0f, 0.28f, luma)
                        delta += adj.blacks * 0.25f * wB
                    }
                    if (delta != 0f) {
                        r = (r + delta).coerceIn(0f, 1f)
                        g = (g + delta).coerceIn(0f, 1f)
                        b = (b + delta).coerceIn(0f, 1f)
                    }
                }

                // 5. 对比度（中点 0.5 柔和对比）
                if (contrastFactor != 1f) {
                    r = ((r - 0.5f) * contrastFactor + 0.5f).coerceIn(0f, 1f)
                    g = ((g - 0.5f) * contrastFactor + 0.5f).coerceIn(0f, 1f)
                    b = ((b - 0.5f) * contrastFactor + 0.5f).coerceIn(0f, 1f)
                }

                // 6. 饱和度 & 自然饱和度（Vibrance 保护高饱和区域防溢色）
                if (adj.saturation != 0f || adj.vibrance != 0f) {
                    val luma = 0.2126f * r + 0.7152f * g + 0.0722f * b
                    val maxC = max(r, max(g, b))
                    val minC = min(r, min(g, b))
                    val satNow = if (maxC > 1e-4f) (maxC - minC) / maxC else 0f
                    val vibGain = adj.vibrance * (1f - satNow) * (1f - satNow * 0.5f)
                    val totalSat = (1f + adj.saturation + vibGain).coerceIn(0f, 2.5f)
                    r = (luma + (r - luma) * totalSat).coerceIn(0f, 1f)
                    g = (luma + (g - luma) * totalSat).coerceIn(0f, 1f)
                    b = (luma + (b - luma) * totalSat).coerceIn(0f, 1f)
                }

                // 7. 曲线 LUT（先分通道，再 RGB 总曲线）
                if (luts != null) {
                    val ri = (r * 255f).roundToInt().coerceIn(0, 255)
                    val gi = (g * 255f).roundToInt().coerceIn(0, 255)
                    val bi = (b * 255f).roundToInt().coerceIn(0, 255)
                    r = luts.master[luts.red[ri]] / 255f
                    g = luts.master[luts.green[gi]] / 255f
                    b = luts.master[luts.blue[bi]] / 255f
                }

                // 8. HSL 6 分色调节（零每像素对象分配）
                if (hasHsl) {
                    applyHslPixelInPlace(r, g, b, hsl, rgbScratch)
                    r = rgbScratch[0]; g = rgbScratch[1]; b = rgbScratch[2]
                }

                // 9. 内置滤镜预设（与手动调节可叠加；intensity=0 时严格保持原样，零每像素对象分配）
                if (filterStrength > 0f) {
                    evaluateFilterPresetInPlace(r, g, b, filterPreset, rgbScratch)
                    r += (rgbScratch[0] - r) * filterStrength
                    g += (rgbScratch[1] - g) * filterStrength
                    b += (rgbScratch[2] - b) * filterStrength
                }

                val ir = (r * 255f).roundToInt().coerceIn(0, 255)
                val ig = (g * 255f).roundToInt().coerceIn(0, 255)
                val ib = (b * 255f).roundToInt().coerceIn(0, 255)
                row[x] = (a shl 24) or (ir shl 16) or (ig shl 8) or ib
            }
            bitmap.setPixels(row, 0, w, 0, y, w, 1)
        }
    }

    private fun evaluateFilterPresetInPlace(r: Float, g: Float, b: Float, preset: BuiltInFilterPreset, out: FloatArray) {
        val luma = 0.2126f * r + 0.7152f * g + 0.0722f * b
        when (preset) {
            BuiltInFilterPreset.ORIGINAL -> { out[0] = r; out[1] = g; out[2] = b }
            BuiltInFilterPreset.NATURAL -> {
                val sat = 1.12f
                out[0] = sCurve((luma + (r - luma) * sat) * 1.02f, 0.06f)
                out[1] = sCurve((luma + (g - luma) * sat) * 1.01f, 0.06f)
                out[2] = sCurve((luma + (b - luma) * sat) * 0.98f, 0.06f)
            }
            BuiltInFilterPreset.VIVID -> {
                val sat = 1.38f
                out[0] = sCurve(luma + (r - luma) * sat, 0.16f)
                out[1] = sCurve(luma + (g - luma) * sat, 0.16f)
                out[2] = sCurve(luma + (b - luma) * sat, 0.16f)
            }
            BuiltInFilterPreset.SOFT -> {
                val lift = 0.06f
                val sat = 0.85f
                out[0] = (lift + (luma + (r - luma) * sat) * 0.90f + 0.02f).coerceIn(0f, 1f)
                out[1] = (lift + (luma + (g - luma) * sat) * 0.90f + 0.01f).coerceIn(0f, 1f)
                out[2] = (lift + (luma + (b - luma) * sat) * 0.90f).coerceIn(0f, 1f)
            }
            BuiltInFilterPreset.WARM -> {
                out[0] = (r * 1.12f + 0.02f).coerceIn(0f, 1f)
                out[1] = (g * 1.03f).coerceIn(0f, 1f)
                out[2] = (b * 0.86f).coerceIn(0f, 1f)
            }
            BuiltInFilterPreset.COOL -> {
                out[0] = (r * 0.88f).coerceIn(0f, 1f)
                out[1] = (g * 1.01f).coerceIn(0f, 1f)
                out[2] = (b * 1.14f + 0.02f).coerceIn(0f, 1f)
            }
            BuiltInFilterPreset.VINTAGE -> {
                val dr = luma + (r - luma) * 0.65f
                val dg = luma + (g - luma) * 0.65f
                val db = luma + (b - luma) * 0.65f
                out[0] = (0.08f + dr * 0.88f + 0.05f).coerceIn(0f, 1f)
                out[1] = (0.06f + dg * 0.86f + 0.02f).coerceIn(0f, 1f)
                out[2] = (0.04f + db * 0.78f).coerceIn(0f, 1f)
            }
            BuiltInFilterPreset.FILM -> {
                val shadowW = 1f - smoothstep(0.1f, 0.55f, luma)
                val highW = smoothstep(0.45f, 0.95f, luma)
                out[0] = sCurve((r - 0.03f * shadowW + 0.06f * highW).coerceIn(0f, 1f), 0.14f)
                out[1] = sCurve((g + 0.02f * shadowW + 0.02f * highW).coerceIn(0f, 1f), 0.14f)
                out[2] = sCurve((b + 0.05f * shadowW - 0.05f * highW).coerceIn(0f, 1f), 0.14f)
            }
            BuiltInFilterPreset.BW -> {
                val bw = sCurve(luma, 0.14f)
                out[0] = bw; out[1] = bw; out[2] = bw
            }
            BuiltInFilterPreset.HIGH_CONTRAST -> {
                val sat = 1.18f
                out[0] = sCurve(luma + (r - luma) * sat, 0.35f)
                out[1] = sCurve(luma + (g - luma) * sat, 0.35f)
                out[2] = sCurve(luma + (b - luma) * sat, 0.35f)
            }
        }
    }

    private fun sCurve(v: Float, amount: Float): Float {
        val c = v.coerceIn(0f, 1f)
        val s = c * c * (3f - 2f * c)
        return (c + (s - c) * amount * 2f).coerceIn(0f, 1f)
    }

    private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        val t = ((x - edge0) / (edge1 - edge0).coerceAtLeast(1e-5f)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun applyHslPixelInPlace(r: Float, g: Float, b: Float, spec: HslAdjustmentSpec, out: FloatArray) {
        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        val delta = maxC - minC
        var l = (maxC + minC) * 0.5f
        if (delta < 1e-4f) { out[0] = r; out[1] = g; out[2] = b; return }
        var s = if (l < 0.5f) delta / (maxC + minC) else delta / (2f - maxC - minC)
        var h = when (maxC) {
            r -> 60f * (((g - b) / delta) % 6f)
            g -> 60f * (((b - r) / delta) + 2f)
            else -> 60f * (((r - g) / delta) + 4f)
        }
        if (h < 0f) h += 360f

        var dh = 0f; var ds = 0f; var dl = 0f
        fun accum(band: HslBand, center: Float, halfWidth: Float) {
            if (band.isNeutral()) return
            var d = abs(h - center)
            if (d > 180f) d = 360f - d
            val w = (1f - d / halfWidth).coerceIn(0f, 1f)
            if (w > 0f) {
                dh += band.hueShiftDegrees * w
                ds += band.saturationDelta * w
                dl += band.luminanceDelta * w
            }
        }
        accum(spec.red, 0f, 35f)
        accum(spec.orange, 30f, 30f)
        accum(spec.yellow, 60f, 35f)
        accum(spec.green, 120f, 55f)
        accum(spec.blue, 220f, 55f)
        accum(spec.purple, 290f, 50f)

        if (dh == 0f && ds == 0f && dl == 0f) { out[0] = r; out[1] = g; out[2] = b; return }

        h = ((h + dh) % 360f + 360f) % 360f
        s = (s * (1f + ds)).coerceIn(0f, 1f)
        l = (l + dl * 0.35f).coerceIn(0f, 1f)
        hslToRgbInPlace(h, s, l, out)
    }

    private fun hslToRgbInPlace(h: Float, s: Float, l: Float, out: FloatArray) {
        val c = (1f - abs(2f * l - 1f)) * s
        val x = c * (1f - abs((h / 60f) % 2f - 1f))
        val m = l - c * 0.5f
        val r1: Float; val g1: Float; val b1: Float
        when {
            h < 60f -> { r1 = c; g1 = x; b1 = 0f }
            h < 120f -> { r1 = x; g1 = c; b1 = 0f }
            h < 180f -> { r1 = 0f; g1 = c; b1 = x }
            h < 240f -> { r1 = 0f; g1 = x; b1 = c }
            h < 300f -> { r1 = x; g1 = 0f; b1 = c }
            else -> { r1 = c; g1 = 0f; b1 = x }
        }
        out[0] = (r1 + m).coerceIn(0f, 1f)
        out[1] = (g1 + m).coerceIn(0f, 1f)
        out[2] = (b1 + m).coerceIn(0f, 1f)
    }

    /**
     * 边缘保护双边降噪（3×3 空间 + 颜色相似性加权），与简单模糊有真实区别。
     * 采用 64 行条带滑窗 + 原始上边界行缓存与精确指数查表：
     * 像素结果与整图双数组算法等价，但 32 MP 图峰值缓冲从 ~244 MiB 降至 ~3 MiB 且避免亿级 exp() 调用。
     */
    private fun applyEdgePreservingDenoise(bitmap: Bitmap, strength: Float, ensureActive: () -> Unit) {
        val w = bitmap.width
        val h = bitmap.height
        if (w < 3 || h < 3) return
        val sigmaColor = (14f + strength * 42f)
        val invTwoSigmaSq = 1f / (2f * sigmaColor * sigmaColor)
        val blend = strength.coerceIn(0f, 1f)

        // colorDistSq 为整数 [0, 195075]；超过 exp(-14) 截断阈值后权重 < 8.3e-7，预建精确查表消除逐像素 exp()。
        val maxLutDistSq = minOf(195_075, kotlin.math.ceil(14.0 * 2.0 * sigmaColor * sigmaColor).toInt())
        val expLut = FloatArray(maxLutDistSq + 1) { distSq -> exp(-distSq.toFloat() * invTwoSigmaSq) }
        val alphaLut = FloatArray(256) { it / 255f }

        val stripHeight = 64
        val srcStrip = IntArray((stripHeight + 2) * w)
        val dstStrip = IntArray(stripHeight * w)
        val prevBottomOrigRow = IntArray(w)

        var stripY = 0
        while (stripY < h) {
            ensureActive()
            val rows = minOf(stripHeight, h - stripY)
            val hasTopHalo = stripY > 0
            val hasBottomHalo = stripY + rows < h
            val topHaloRows = if (hasTopHalo) 1 else 0
            val bottomHaloRows = if (hasBottomHalo) 1 else 0
            val readRows = rows + bottomHaloRows
            val srcTotalRows = topHaloRows + readRows

            if (hasTopHalo) {
                System.arraycopy(prevBottomOrigRow, 0, srcStrip, 0, w)
            }
            bitmap.getPixels(srcStrip, topHaloRows * w, w, 0, stripY, w, readRows)

            // 写回本条带前保存最后一行原始像素，供下一条带作为未降噪的上边界 halo 行。
            if (hasBottomHalo) {
                System.arraycopy(srcStrip, (topHaloRows + rows - 1) * w, prevBottomOrigRow, 0, w)
            }

            for (localY in 0 until rows) {
                if ((localY and 15) == 0) ensureActive()
                val srcY = localY + topHaloRows
                val rowOff = srcY * w
                val dstRowOff = localY * w
                val nyPrev = (srcY - 1).coerceAtLeast(0) * w
                val nyCurr = rowOff
                val nyNext = (srcY + 1).coerceAtMost(srcTotalRows - 1) * w

                for (x in 0 until w) {
                    val center = srcStrip[rowOff + x]
                    val ca = (center ushr 24) and 0xFF
                    if (ca == 0) {
                        dstStrip[dstRowOff + x] = center
                        continue
                    }
                    val cr = (center ushr 16) and 0xFF
                    val cg = (center ushr 8) and 0xFF
                    val cb = center and 0xFF
                    val xLeft = if (x > 0) x - 1 else 0
                    val xRight = if (x + 1 < w) x + 1 else w - 1

                    var sumR = 0f
                    var sumG = 0f
                    var sumB = 0f
                    var sumW = 0f

                    for (dy in -1..1) {
                        val ny = when (dy) {
                            -1 -> nyPrev
                            0 -> nyCurr
                            else -> nyNext
                        }
                        for (dx in -1..1) {
                            val nx = when (dx) {
                                -1 -> xLeft
                                0 -> x
                                else -> xRight
                            }
                            val p = srcStrip[ny + nx]
                            val pa = (p ushr 24) and 0xFF
                            if (pa == 0) continue
                            val pr = (p ushr 16) and 0xFF
                            val pg = (p ushr 8) and 0xFF
                            val pb = p and 0xFF
                            val dr = pr - cr
                            val dg = pg - cg
                            val db = pb - cb
                            val colorDistSq = dr * dr + dg * dg + db * db
                            val colorW = if (colorDistSq <= maxLutDistSq) expLut[colorDistSq] else 0f
                            if (colorW == 0f) continue
                            val spatialW = if (dx == 0 && dy == 0) 2.0f else if (dx == 0 || dy == 0) 1.0f else 0.7f
                            val weight = spatialW * colorW * alphaLut[pa]
                            sumR += pr * weight
                            sumG += pg * weight
                            sumB += pb * weight
                            sumW += weight
                        }
                    }
                    val outR = if (sumW > 0f) (cr + ((sumR / sumW) - cr) * blend).roundToInt().coerceIn(0, 255) else cr
                    val outG = if (sumW > 0f) (cg + ((sumG / sumW) - cg) * blend).roundToInt().coerceIn(0, 255) else cg
                    val outB = if (sumW > 0f) (cb + ((sumB / sumW) - cb) * blend).roundToInt().coerceIn(0, 255) else cb
                    dstStrip[dstRowOff + x] = (ca shl 24) or (outR shl 16) or (outG shl 8) or outB
                }
            }
            bitmap.setPixels(dstStrip, 0, w, 0, stripY, w, rows)
            stripY += rows
        }
    }

    /** 清晰度：基于较大半径模糊的高频中调局部对比增强（预乘 alpha 安全）。 */
    private fun applyClarity(bitmap: Bitmap, clarity: Float, workScale: Float, ensureActive: () -> Unit) {
        val w = bitmap.width; val h = bitmap.height
        val orig = IntArray(w * h)
        bitmap.getPixels(orig, 0, w, 0, 0, w, h)
        val radius = max(2, (10f * workScale).roundToInt().coerceAtMost(24))
        val blurred = premultipliedBoxBlur(orig, w, h, radius, passes = 2, ensureActive)
        val amount = clarity * 0.85f
        for (i in orig.indices) {
            if (i and 8191 == 0) ensureActive()
            val o = orig[i]
            val a = (o ushr 24) and 0xFF
            if (a == 0) continue
            val b = blurred[i]
            val or = (o ushr 16) and 0xFF; val og = (o ushr 8) and 0xFF; val ob = o and 0xFF
            val br = (b ushr 16) and 0xFF; val bg = (b ushr 8) and 0xFF; val bb = b and 0xFF
            val luma = (0.2126f * or + 0.7152f * og + 0.0722f * ob) / 255f
            val midW = (1f - (2f * luma - 1f).let { it * it }).coerceIn(0.25f, 1f)
            val nr = (or + (or - br) * amount * midW).roundToInt().coerceIn(0, 255)
            val ng = (og + (og - bg) * amount * midW).roundToInt().coerceIn(0, 255)
            val nb = (ob + (ob - bb) * amount * midW).roundToInt().coerceIn(0, 255)
            orig[i] = (a shl 24) or (nr shl 16) or (ng shl 8) or nb
        }
        bitmap.setPixels(orig, 0, w, 0, 0, w, h)
    }

    /** 反差蒙版锐化（Unsharp Mask）：预乘 alpha 安全、边缘夹取无黑边，强度 0 保持原样。 */
    private fun applyUnsharpMask(bitmap: Bitmap, sharpen: Float, workScale: Float, ensureActive: () -> Unit) {
        val w = bitmap.width; val h = bitmap.height
        val orig = IntArray(w * h)
        bitmap.getPixels(orig, 0, w, 0, 0, w, h)
        val radius = max(1, (2.2f * workScale).roundToInt().coerceAtMost(6))
        val blurred = premultipliedBoxBlur(orig, w, h, radius, passes = 2, ensureActive)
        val amount = sharpen * 1.6f
        for (i in orig.indices) {
            if (i and 8191 == 0) ensureActive()
            val o = orig[i]
            val a = (o ushr 24) and 0xFF
            if (a == 0) continue
            val b = blurred[i]
            val or = (o ushr 16) and 0xFF; val og = (o ushr 8) and 0xFF; val ob = o and 0xFF
            val br = (b ushr 16) and 0xFF; val bg = (b ushr 8) and 0xFF; val bb = b and 0xFF
            val nr = (or + (or - br) * amount).roundToInt().coerceIn(0, 255)
            val ng = (og + (og - bg) * amount).roundToInt().coerceIn(0, 255)
            val nb = (ob + (ob - bb) * amount).roundToInt().coerceIn(0, 255)
            orig[i] = (a shl 24) or (nr shl 16) or (ng shl 8) or nb
        }
        bitmap.setPixels(orig, 0, w, 0, 0, w, h)
    }

    /** 景深/全局虚化：分块 halo + 预乘 alpha 三次盒模糊近似高斯，无接缝无黑边。 */
    private fun applyDepthBlur(bitmap: Bitmap, spec: DepthBlurSpec, workScale: Float, ensureActive: () -> Unit) {
        val w = bitmap.width; val h = bitmap.height
        val radius = max(1, (spec.radiusDocUnits * workScale).roundToInt().coerceAtMost(64))
        val orig = IntArray(w * h)
        bitmap.getPixels(orig, 0, w, 0, 0, w, h)
        val blurred = tiledPremultipliedGaussianBlur(orig, w, h, radius, ensureActive)
        if (spec.mode == DepthBlurMode.GLOBAL && !spec.inverted) {
            bitmap.setPixels(blurred, 0, w, 0, 0, w, h)
            return
        }
        val rad = Math.toRadians(spec.angleDegrees.toDouble())
        val nx = cos(rad).toFloat()
        val ny = sin(rad).toFloat()
        val inner = spec.innerRadius.coerceIn(0.01f, 0.95f)
        val outer = max(inner + 0.02f, spec.outerRadius.coerceIn(0.02f, 1.5f))

        for (y in 0 until h) {
            if (y and 31 == 0) ensureActive()
            val yn = y.toFloat() / max(1, h - 1)
            val rowOff = y * w
            for (x in 0 until w) {
                val xn = x.toFloat() / max(1, w - 1)
                val dx = xn - spec.centerX
                val dy = yn - spec.centerY
                val dist = when (spec.mode) {
                    DepthBlurMode.RADIAL -> hypot(dx, dy)
                    DepthBlurMode.LINEAR -> abs(dx * nx + dy * ny)
                    else -> 1f
                }
                var weight = smoothstep(inner, outer, dist)
                if (spec.inverted) weight = 1f - weight
                if (weight <= 0.001f) continue
                val o = orig[rowOff + x]
                val b = blurred[rowOff + x]
                orig[rowOff + x] = lerpArgbPremul(o, b, weight)
            }
        }
        bitmap.setPixels(orig, 0, w, 0, 0, w, h)
    }

    private fun applyVignette(bitmap: Bitmap, strength: Float, ensureActive: () -> Unit) {
        val w = bitmap.width; val h = bitmap.height
        val row = IntArray(w)
        val cx = (w - 1) * 0.5f; val cy = (h - 1) * 0.5f
        val invRx = 1f / max(1f, cx); val invRy = 1f / max(1f, cy)
        for (y in 0 until h) {
            if (y and 31 == 0) ensureActive()
            bitmap.getPixels(row, 0, w, 0, y, w, 1)
            val dy = (y - cy) * invRy
            val dy2 = dy * dy
            for (x in 0 until w) {
                val px = row[x]
                val a = (px ushr 24) and 0xFF
                if (a == 0) continue
                val dx = (x - cx) * invRx
                val dist = sqrt(dx * dx + dy2)
                val falloff = smoothstep(0.45f, 1.38f, dist)
                val factor = (1f - strength * 0.75f * falloff).coerceIn(0.05f, 1.8f)
                val r = (((px ushr 16) and 0xFF) * factor).roundToInt().coerceIn(0, 255)
                val g = (((px ushr 8) and 0xFF) * factor).roundToInt().coerceIn(0, 255)
                val b = ((px and 0xFF) * factor).roundToInt().coerceIn(0, 255)
                row[x] = (a shl 24) or (r shl 16) or (g shl 8) or b
            }
            bitmap.setPixels(row, 0, w, 0, y, w, 1)
        }
    }

    /**
     * 分块带 halo 邻域的预乘 alpha 近似高斯模糊：
     * 避免超大图整图同时多份中间数组，并保证跨块边界与透明边缘完全无接缝、无黑边。
     */
    internal fun tiledPremultipliedGaussianBlur(
        src: IntArray,
        w: Int,
        h: Int,
        radius: Int,
        ensureActive: () -> Unit,
        tileSize: Int = 512,
    ): IntArray {
        val r = radius.coerceIn(1, 64)
        if (w <= tileSize && h <= tileSize) {
            return premultipliedBoxBlur(src, w, h, r, passes = 3, ensureActive)
        }
        val halo = r * 3 + 2
        val out = IntArray(w * h)
        var ty = 0
        while (ty < h) {
            val th = min(tileSize, h - ty)
            val y0 = max(0, ty - halo)
            val y1 = min(h, ty + th + halo)
            val patchH = y1 - y0
            var tx = 0
            while (tx < w) {
                ensureActive()
                val tw = min(tileSize, w - tx)
                val x0 = max(0, tx - halo)
                val x1 = min(w, tx + tw + halo)
                val patchW = x1 - x0
                val patch = IntArray(patchW * patchH)
                for (py in 0 until patchH) {
                    System.arraycopy(src, (y0 + py) * w + x0, patch, py * patchW, patchW)
                }
                val blurredPatch = premultipliedBoxBlur(patch, patchW, patchH, r, passes = 3, ensureActive)
                val copyOffX = tx - x0
                val copyOffY = ty - y0
                for (row in 0 until th) {
                    System.arraycopy(blurredPatch, (copyOffY + row) * patchW + copyOffX, out, (ty + row) * w + tx, tw)
                }
                tx += tileSize
            }
            ty += tileSize
        }
        return out
    }

    /** 预乘 alpha 可分离盒式模糊（O(W*H) 滑动窗口，不受半径平方影响）。 */
    internal fun premultipliedBoxBlur(
        src: IntArray,
        w: Int,
        h: Int,
        radius: Int,
        passes: Int,
        ensureActive: () -> Unit,
    ): IntArray {
        if (radius <= 0 || w <= 1 || h <= 1) return src.copyOf()
        val n = w * h
        var pa = FloatArray(n)
        var pr = FloatArray(n)
        var pg = FloatArray(n)
        var pb = FloatArray(n)
        for (i in 0 until n) {
            val px = src[i]
            val a = ((px ushr 24) and 0xFF) / 255f
            pa[i] = a
            pr[i] = ((px ushr 16) and 0xFF) * a
            pg[i] = ((px ushr 8) and 0xFF) * a
            pb[i] = (px and 0xFF) * a
        }
        var ta = FloatArray(n)
        var tr = FloatArray(n)
        var tg = FloatArray(n)
        var tb = FloatArray(n)
        val invWin = 1f / (2 * radius + 1)

        repeat(passes) {
            ensureActive()
            // 水平滑动窗口
            for (y in 0 until h) {
                val row = y * w
                var sa = pa[row] * (radius + 1)
                var sr = pr[row] * (radius + 1)
                var sg = pg[row] * (radius + 1)
                var sb = pb[row] * (radius + 1)
                for (i in 1..radius) {
                    val idx = row + min(i, w - 1)
                    sa += pa[idx]; sr += pr[idx]; sg += pg[idx]; sb += pb[idx]
                }
                for (x in 0 until w) {
                    ta[row + x] = sa * invWin
                    tr[row + x] = sr * invWin
                    tg[row + x] = sg * invWin
                    tb[row + x] = sb * invWin
                    val addIdx = row + min(x + radius + 1, w - 1)
                    val subIdx = row + max(x - radius, 0)
                    sa += pa[addIdx] - pa[subIdx]
                    sr += pr[addIdx] - pr[subIdx]
                    sg += pg[addIdx] - pg[subIdx]
                    sb += pb[addIdx] - pb[subIdx]
                }
            }
            ensureActive()
            // 垂直滑动窗口
            for (x in 0 until w) {
                var sa = ta[x] * (radius + 1)
                var sr = tr[x] * (radius + 1)
                var sg = tg[x] * (radius + 1)
                var sb = tb[x] * (radius + 1)
                for (i in 1..radius) {
                    val idx = min(i, h - 1) * w + x
                    sa += ta[idx]; sr += tr[idx]; sg += tg[idx]; sb += tb[idx]
                }
                for (y in 0 until h) {
                    val dstIdx = y * w + x
                    pa[dstIdx] = sa * invWin
                    pr[dstIdx] = sr * invWin
                    pg[dstIdx] = sg * invWin
                    pb[dstIdx] = sb * invWin
                    val addIdx = min(y + radius + 1, h - 1) * w + x
                    val subIdx = max(y - radius, 0) * w + x
                    sa += ta[addIdx] - ta[subIdx]
                    sr += tr[addIdx] - tr[subIdx]
                    sg += tg[addIdx] - tg[subIdx]
                    sb += tb[addIdx] - tb[subIdx]
                }
            }
        }

        val out = IntArray(n)
        for (i in 0 until n) {
            val a = pa[i].coerceIn(0f, 1f)
            val ia = (a * 255f).roundToInt().coerceIn(0, 255)
            if (ia == 0) {
                out[i] = 0
            } else {
                val invA = 1f / a
                val ir = (pr[i] * invA).roundToInt().coerceIn(0, 255)
                val ig = (pg[i] * invA).roundToInt().coerceIn(0, 255)
                val ib = (pb[i] * invA).roundToInt().coerceIn(0, 255)
                out[i] = (ia shl 24) or (ir shl 16) or (ig shl 8) or ib
            }
        }
        return out
    }

    private fun renderImageOverlay(
        canvas: Canvas,
        layer: EditorLayer.ImageOverlayLayer,
        plan: ImageRenderPlan,
        assetFileProvider: (EditorAsset) -> File,
        decodeAsset: (File, ImageSize) -> Bitmap,
        basePaint: Paint,
        ensureActive: () -> Unit,
    ) {
        val asset = plan.assets[layer.assetId]
        val file = asset?.let(assetFileProvider)
        val s = plan.workScale
        if (asset == null || file == null || !file.isFile || file.length() <= 0L) {
            if (plan.purpose == RenderPurpose.EXPORT) {
                throw IllegalStateException("贴图图层“${layer.name}”素材缺失，无法导出。请替换或删除该图层后再试。")
            }
            val halfW = layer.widthDocUnits * 0.5f * s
            val halfH = layer.heightDocUnits * 0.5f * s
            canvas.save()
            val m = Matrix().apply {
                postScale(layer.transform.scaleX, layer.transform.scaleY)
                if (abs(layer.transform.rotationDegrees) > 1e-3f) postRotate(layer.transform.rotationDegrees)
                postTranslate(layer.transform.x * s, layer.transform.y * s)
            }
            canvas.concat(m)
            drawMissingAssetPlaceholder(canvas, RectF(-halfW, -halfH, halfW, halfH), "贴图缺失")
            canvas.restore()
            return
        }
        val targetW = max(1, (layer.widthDocUnits * abs(layer.transform.scaleX) * s).roundToInt()).coerceAtMost(asset.width)
        val targetH = max(1, (layer.heightDocUnits * abs(layer.transform.scaleY) * s).roundToInt()).coerceAtMost(asset.height)
        val bmp = decodeAsset(file, ImageSize(targetW, targetH))
        try {
            ensureActive()
            val halfW = layer.widthDocUnits * 0.5f * s
            val halfH = layer.heightDocUnits * 0.5f * s
            val rect = RectF(-halfW, -halfH, halfW, halfH)
            canvas.save()
            val m = Matrix().apply {
                postScale(layer.transform.scaleX, layer.transform.scaleY)
                if (abs(layer.transform.rotationDegrees) > 1e-3f) postRotate(layer.transform.rotationDegrees)
                postTranslate(layer.transform.x * s, layer.transform.y * s)
            }
            canvas.concat(m)
            val radius = layer.cornerRadiusDocUnits * s
            if (radius > 0.5f) {
                canvas.clipPath(Path().apply { addRoundRect(rect, radius, radius, Path.Direction.CW) })
            }
            val p = Paint(basePaint).apply {
                alpha = (layer.opacity * 255f).roundToInt().coerceIn(0, 255)
                applyBlendMode(this, layer.blendMode)
            }
            canvas.drawBitmap(bmp, null, rect, p)
            canvas.restore()
        } finally {
            bmp.recycle()
        }
    }

    /** 马赛克 / 局部虚化 / 纯色遮挡：直接采样下方已合成画面，应用图层变换并真实烤入栅格，预览与导出完全一致（F30）。 */
    private fun renderPrivacyEffect(
        targetBitmap: Bitmap,
        layer: EditorLayer.PrivacyEffectLayer,
        workScale: Float,
        regionCrop: Rect?,
        ensureActive: () -> Unit,
    ) {
        if (layer.regions.isEmpty() && !layer.inverted) return
        val w = targetBitmap.width
        val h = targetBitmap.height
        val maskBitmap = buildMaskBitmap(w, h, layer.regions, layer.inverted, workScale, layer.transform, regionCrop)
        try {
            val maskPixels = IntArray(w * h)
            maskBitmap.getPixels(maskPixels, 0, w, 0, 0, w, h)
            val basePixels = IntArray(w * h)
            targetBitmap.getPixels(basePixels, 0, w, 0, 0, w, h)

            val effectPixels: IntArray = when (layer.mode) {
                PrivacyEffectMode.SOLID_REDACT -> {
                    val solid = layer.solidColorArgb or 0xFF000000.toInt()
                    IntArray(w * h) { solid }
                }
                PrivacyEffectMode.MOSAIC -> {
                    val block = max(2, (layer.blockSizeDocUnits * workScale).roundToInt())
                    pixelateMosaic(basePixels, w, h, block, ensureActive)
                }
                PrivacyEffectMode.BLUR -> {
                    val radius = max(1, (layer.blurRadiusDocUnits * workScale).roundToInt().coerceAtMost(64))
                    tiledPremultipliedGaussianBlur(basePixels, w, h, radius, ensureActive)
                }
            }

            val layerOpacity = layer.opacity.coerceIn(0f, 1f)
            for (i in basePixels.indices) {
                val maskAlpha = ((maskPixels[i] ushr 24) and 0xFF) / 255f * layerOpacity
                if (maskAlpha <= 0.001f) continue
                basePixels[i] = lerpArgbPremul(basePixels[i], effectPixels[i], maskAlpha)
            }
            targetBitmap.setPixels(basePixels, 0, w, 0, 0, w, h)
        } finally {
            maskBitmap.recycle()
        }
    }

    internal fun pixelateMosaic(src: IntArray, w: Int, h: Int, block: Int, ensureActive: () -> Unit): IntArray {
        val out = IntArray(w * h)
        var by = 0
        while (by < h) {
            ensureActive()
            val yEnd = min(h, by + block)
            var bx = 0
            while (bx < w) {
                val xEnd = min(w, bx + block)
                var sumA = 0L; var sumR = 0L; var sumG = 0L; var sumB = 0L; var count = 0L
                for (y in by until yEnd) {
                    val row = y * w
                    for (x in bx until xEnd) {
                        val px = src[row + x]
                        val a = (px ushr 24) and 0xFF
                        sumA += a
                        sumR += ((px ushr 16) and 0xFF) * a
                        sumG += ((px ushr 8) and 0xFF) * a
                        sumB += (px and 0xFF) * a
                        count++
                    }
                }
                val avgA = (sumA / max(1L, count)).toInt().coerceIn(0, 255)
                val color = if (sumA == 0L) 0 else {
                    val avgR = (sumR / sumA).toInt().coerceIn(0, 255)
                    val avgG = (sumG / sumA).toInt().coerceIn(0, 255)
                    val avgB = (sumB / sumA).toInt().coerceIn(0, 255)
                    (avgA shl 24) or (avgR shl 16) or (avgG shl 8) or avgB
                }
                for (y in by until yEnd) {
                    val row = y * w
                    for (x in bx until xEnd) out[row + x] = color
                }
                bx += block
            }
            by += block
        }
        return out
    }

    private fun renderLocalAdjustment(
        targetBitmap: Bitmap,
        layer: EditorLayer.LocalAdjustmentLayer,
        workScale: Float,
        regionCrop: Rect?,
        docSize: ImageSize,
        ensureActive: () -> Unit,
    ) {
        if (layer.exposure == 0f && layer.brightness == 0f && layer.contrast == 0f &&
            layer.saturation == 0f && layer.temperature == 0f
        ) return
        val w = targetBitmap.width
        val h = targetBitmap.height
        val pixels = IntArray(w * h)
        targetBitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        val brushMask = if (layer.maskKind == LocalMaskKind.BRUSH) {
            buildMaskBitmap(w, h, layer.brushRegions, layer.inverted, workScale, layer.transform, regionCrop)
        } else null
        val brushPixels = brushMask?.let { bmp ->
            IntArray(w * h).also { bmp.getPixels(it, 0, w, 0, 0, w, h) }
        }
        try {
            val expGain = 2f.pow(layer.exposure)
            val contrastFactor = (1f + layer.contrast * 0.85f).coerceIn(0.15f, 2.2f)
            val feather = layer.feather.coerceIn(0.05f, 0.95f)
            val rx = layer.radiusX.coerceAtLeast(0.02f)
            val ry = layer.radiusY.coerceAtLeast(0.02f)
            val normDenomX = if (regionCrop != null) max(1, docSize.width - 1).toFloat() else max(1, w - 1).toFloat()
            val normDenomY = if (regionCrop != null) max(1, docSize.height - 1).toFloat() else max(1, h - 1).toFloat()
            val offX = regionCrop?.left ?: 0
            val offY = regionCrop?.top ?: 0

            for (y in 0 until h) {
                if (y and 31 == 0) ensureActive()
                val yn = (y + offY).toFloat() / normDenomY
                val row = y * w
                for (x in 0 until w) {
                    val px = pixels[row + x]
                    val a = (px ushr 24) and 0xFF
                    if (a == 0) continue
                    var m = when (layer.maskKind) {
                        LocalMaskKind.BRUSH -> ((brushPixels?.get(row + x) ?: 0) ushr 24 and 0xFF) / 255f
                        LocalMaskKind.RADIAL -> {
                            val xn = (x + offX).toFloat() / normDenomX
                            val d = hypot((xn - layer.centerX) / rx, (yn - layer.centerY) / ry)
                            val inside = 1f - smoothstep(1f - feather, 1f + feather * 0.5f, d)
                            if (layer.inverted) 1f - inside else inside
                        }
                        LocalMaskKind.LINEAR -> {
                            val inside = 1f - smoothstep(layer.centerY - feather * 0.5f, layer.centerY + feather * 0.5f, yn)
                            if (layer.inverted) 1f - inside else inside
                        }
                    } * layer.opacity.coerceIn(0f, 1f)
                    if (m <= 0.001f) continue

                    val r0 = ((px ushr 16) and 0xFF) / 255f
                    val g0 = ((px ushr 8) and 0xFF) / 255f
                    val b0 = (px and 0xFF) / 255f

                    var r = (r0 * expGain * (1f + layer.temperature * 0.16f)).coerceIn(0f, 1f)
                    var g = (g0 * expGain).coerceIn(0f, 1f)
                    var b = (b0 * expGain * (1f - layer.temperature * 0.16f)).coerceIn(0f, 1f)
                    r = (r + layer.brightness * 0.25f).coerceIn(0f, 1f)
                    g = (g + layer.brightness * 0.25f).coerceIn(0f, 1f)
                    b = (b + layer.brightness * 0.25f).coerceIn(0f, 1f)
                    r = ((r - 0.5f) * contrastFactor + 0.5f).coerceIn(0f, 1f)
                    g = ((g - 0.5f) * contrastFactor + 0.5f).coerceIn(0f, 1f)
                    b = ((b - 0.5f) * contrastFactor + 0.5f).coerceIn(0f, 1f)
                    if (layer.saturation != 0f) {
                        val luma = 0.2126f * r + 0.7152f * g + 0.0722f * b
                        val sat = (1f + layer.saturation).coerceIn(0f, 2.5f)
                        r = (luma + (r - luma) * sat).coerceIn(0f, 1f)
                        g = (luma + (g - luma) * sat).coerceIn(0f, 1f)
                        b = (luma + (b - luma) * sat).coerceIn(0f, 1f)
                    }
                    val nr = ((r0 + (r - r0) * m) * 255f).roundToInt().coerceIn(0, 255)
                    val ng = ((g0 + (g - g0) * m) * 255f).roundToInt().coerceIn(0, 255)
                    val nb = ((b0 + (b - b0) * m) * 255f).roundToInt().coerceIn(0, 255)
                    pixels[row + x] = (a shl 24) or (nr shl 16) or (ng shl 8) or nb
                }
            }
            targetBitmap.setPixels(pixels, 0, w, 0, 0, w, h)
        } finally {
            brushMask?.recycle()
        }
    }

    private fun buildMaskBitmap(
        w: Int,
        h: Int,
        regions: List<PrivacyMaskRegion>,
        inverted: Boolean,
        workScale: Float,
        transform: LayerTransform = LayerTransform(),
        regionCrop: Rect? = null,
    ): Bitmap {
        val mask = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(mask)
        if (inverted) c.drawColor(Color.WHITE)
        c.save()
        if (regionCrop != null) {
            c.translate(-regionCrop.left.toFloat(), -regionCrop.top.toFloat())
        }
        if (transform != LayerTransform()) {
            val m = Matrix().apply {
                postScale(transform.scaleX, transform.scaleY)
                if (abs(transform.rotationDegrees) > 1e-3f) postRotate(transform.rotationDegrees)
                postTranslate(transform.x * workScale, transform.y * workScale)
            }
            c.concat(m)
        }
        val addPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val erasePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        for (region in regions) {
            if (region.points.isEmpty()) continue
            val paint = if (region.erase xor inverted) erasePaint else addPaint
            when (region.kind) {
                PrivacyMaskShapeKind.BRUSH -> {
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = max(2f, region.brushWidthDocUnits * workScale)
                    if (region.points.size == 1) {
                        paint.style = Paint.Style.FILL
                        c.drawCircle(region.points[0].x * workScale, region.points[0].y * workScale, paint.strokeWidth * 0.5f, paint)
                    } else {
                        c.drawPath(buildSmoothPath(region.points, workScale), paint)
                    }
                }
                PrivacyMaskShapeKind.RECT -> {
                    if (region.points.size >= 2) {
                        paint.style = Paint.Style.FILL
                        val p0 = region.points.first()
                        val p1 = region.points.last()
                        c.drawRect(
                            min(p0.x, p1.x) * workScale, min(p0.y, p1.y) * workScale,
                            max(p0.x, p1.x) * workScale, max(p0.y, p1.y) * workScale,
                            paint,
                        )
                    }
                }
                PrivacyMaskShapeKind.OVAL -> {
                    if (region.points.size >= 2) {
                        paint.style = Paint.Style.FILL
                        val p0 = region.points.first()
                        val p1 = region.points.last()
                        c.drawOval(
                            RectF(
                                min(p0.x, p1.x) * workScale, min(p0.y, p1.y) * workScale,
                                max(p0.x, p1.x) * workScale, max(p0.y, p1.y) * workScale,
                            ),
                            paint,
                        )
                    }
                }
            }
        }
        c.restore()
        return mask
    }

    /** 涂鸦离屏渲染：橡皮只擦当前绘制层，绝不破坏底图。 */
    private fun renderDrawLayer(
        canvas: Canvas,
        w: Int,
        h: Int,
        layer: EditorLayer.DrawLayer,
        workScale: Float,
        regionCrop: Rect? = null,
    ) {
        if (layer.strokes.isEmpty()) return
        val offscreen = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        try {
            val oc = Canvas(offscreen)
            if (regionCrop != null) {
                oc.translate(-regionCrop.left.toFloat(), -regionCrop.top.toFloat())
            }
            for (stroke in layer.strokes) {
                if (stroke.points.isEmpty()) continue
                val strokePx = max(1f, stroke.widthDocUnits * workScale)
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    strokeWidth = strokePx
                    strokeCap = if (stroke.kind == BrushKind.HIGHLIGHTER) Paint.Cap.SQUARE else Paint.Cap.ROUND
                    strokeJoin = Paint.Join.ROUND
                    if (stroke.kind == BrushKind.ERASER) {
                        xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
                    } else {
                        val baseAlpha = (Color.alpha(stroke.colorArgb) / 255f) * stroke.opacity.coerceIn(0f, 1f) *
                            if (stroke.kind == BrushKind.HIGHLIGHTER) 0.42f else 1f
                        color = (stroke.colorArgb and 0x00FFFFFF) or (((baseAlpha * 255f).roundToInt().coerceIn(0, 255)) shl 24)
                        if (stroke.hardness < 0.95f && strokePx >= 4f && stroke.kind == BrushKind.FREEHAND) {
                            val blurR = max(0.5f, strokePx * (1f - stroke.hardness) * 0.45f)
                            maskFilter = BlurMaskFilter(blurR, BlurMaskFilter.Blur.NORMAL)
                        }
                    }
                }
                when (stroke.kind) {
                    BrushKind.FREEHAND, BrushKind.HIGHLIGHTER, BrushKind.ERASER -> {
                        if (stroke.points.size == 1) {
                            paint.style = Paint.Style.FILL
                            oc.drawCircle(stroke.points[0].x * workScale, stroke.points[0].y * workScale, strokePx * 0.5f, paint)
                        } else {
                            paint.style = Paint.Style.STROKE
                            oc.drawPath(buildSmoothPath(stroke.points, workScale), paint)
                        }
                    }
                    BrushKind.LINE -> if (stroke.points.size >= 2) {
                        paint.style = Paint.Style.STROKE
                        val p0 = stroke.points.first(); val p1 = stroke.points.last()
                        oc.drawLine(p0.x * workScale, p0.y * workScale, p1.x * workScale, p1.y * workScale, paint)
                    }
                    BrushKind.ARROW -> if (stroke.points.size >= 2) {
                        paint.style = Paint.Style.STROKE
                        val p0 = stroke.points.first(); val p1 = stroke.points.last()
                        drawArrow(oc, p0.x * workScale, p0.y * workScale, p1.x * workScale, p1.y * workScale, strokePx, paint)
                    }
                    BrushKind.RECT -> if (stroke.points.size >= 2) {
                        paint.style = if (stroke.filled) Paint.Style.FILL else Paint.Style.STROKE
                        val p0 = stroke.points.first(); val p1 = stroke.points.last()
                        oc.drawRect(
                            min(p0.x, p1.x) * workScale, min(p0.y, p1.y) * workScale,
                            max(p0.x, p1.x) * workScale, max(p0.y, p1.y) * workScale,
                            paint,
                        )
                    }
                    BrushKind.OVAL -> if (stroke.points.size >= 2) {
                        paint.style = if (stroke.filled) Paint.Style.FILL else Paint.Style.STROKE
                        val p0 = stroke.points.first(); val p1 = stroke.points.last()
                        oc.drawOval(
                            RectF(
                                min(p0.x, p1.x) * workScale, min(p0.y, p1.y) * workScale,
                                max(p0.x, p1.x) * workScale, max(p0.y, p1.y) * workScale,
                            ),
                            paint,
                        )
                    }
                }
            }
            val compositePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                alpha = (layer.opacity * 255f).roundToInt().coerceIn(0, 255)
                applyBlendMode(this, layer.blendMode)
            }
            canvas.save()
            if (layer.transform != LayerTransform()) {
                val m = Matrix().apply {
                    postScale(layer.transform.scaleX, layer.transform.scaleY)
                    if (abs(layer.transform.rotationDegrees) > 1e-3f) postRotate(layer.transform.rotationDegrees)
                    postTranslate(layer.transform.x * workScale, layer.transform.y * workScale)
                }
                canvas.concat(m)
            }
            canvas.drawBitmap(offscreen, 0f, 0f, compositePaint)
            canvas.restore()
        } finally {
            offscreen.recycle()
        }
    }

    private fun renderShapeLayer(canvas: Canvas, layer: EditorLayer.ShapeLayer, workScale: Float) {
        val hw = layer.widthDocUnits * 0.5f * workScale
        val hh = layer.heightDocUnits * 0.5f * workScale
        val rect = RectF(-hw, -hh, hw, hh)
        val alphaMul = layer.opacity.coerceIn(0f, 1f)
        canvas.save()
        val m = Matrix().apply {
            postScale(layer.transform.scaleX, layer.transform.scaleY)
            if (abs(layer.transform.rotationDegrees) > 1e-3f) postRotate(layer.transform.rotationDegrees)
            postTranslate(layer.transform.x * workScale, layer.transform.y * workScale)
        }
        canvas.concat(m)

        if (Color.alpha(layer.fillColorArgb) > 0 && layer.kind != ShapeKind.LINE && layer.kind != ShapeKind.ARROW) {
            val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = multiplyAlpha(layer.fillColorArgb, alphaMul)
                applyBlendMode(this, layer.blendMode)
            }
            when (layer.kind) {
                ShapeKind.RECT -> canvas.drawRect(rect, fillPaint)
                ShapeKind.ROUND_RECT -> canvas.drawRoundRect(rect, layer.cornerRadiusDocUnits * workScale, layer.cornerRadiusDocUnits * workScale, fillPaint)
                ShapeKind.OVAL -> canvas.drawOval(rect, fillPaint)
                else -> Unit
            }
        }
        if (Color.alpha(layer.strokeColorArgb) > 0 && layer.strokeWidthDocUnits > 0f) {
            val strokePx = max(1f, layer.strokeWidthDocUnits * workScale)
            val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = strokePx
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
                color = multiplyAlpha(layer.strokeColorArgb, alphaMul)
                applyBlendMode(this, layer.blendMode)
            }
            when (layer.kind) {
                ShapeKind.LINE -> canvas.drawLine(-hw, 0f, hw, 0f, strokePaint)
                ShapeKind.ARROW -> drawArrow(canvas, -hw, 0f, hw, 0f, strokePx, strokePaint)
                ShapeKind.RECT -> canvas.drawRect(rect, strokePaint)
                ShapeKind.ROUND_RECT -> canvas.drawRoundRect(rect, layer.cornerRadiusDocUnits * workScale, layer.cornerRadiusDocUnits * workScale, strokePaint)
                ShapeKind.OVAL -> canvas.drawOval(rect, strokePaint)
            }
        }
        canvas.restore()
    }

    /** 统一文字排版（StaticLayout）：预览与导出共用同一字号、行距、对齐、描边、背景和阴影计算。 */
    private fun renderTextLayer(canvas: Canvas, layer: EditorLayer.TextLayer, workScale: Float) {
        if (layer.text.isEmpty()) return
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
        val tf = Typeface.create(baseTypeface, typefaceStyle)
        val textSizePx = max(4f, layer.fontSizeDocUnits * workScale)
        val maxWidthPx = max(textSizePx * 2f, layer.maxWidthDocUnits * workScale).roundToInt()
        val align = when (layer.alignment) {
            TextAlignKind.LEFT -> Layout.Alignment.ALIGN_NORMAL
            TextAlignKind.CENTER -> Layout.Alignment.ALIGN_CENTER
            TextAlignKind.RIGHT -> Layout.Alignment.ALIGN_OPPOSITE
        }
        val fillPaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            textSize = textSizePx
            typeface = tf
            color = multiplyAlpha(layer.colorArgb, layer.opacity)
            applyBlendMode(this, layer.blendMode)
            if (Color.alpha(layer.shadowColorArgb) > 0 && layer.shadowRadiusDocUnits > 0f) {
                setShadowLayer(
                    max(0.5f, layer.shadowRadiusDocUnits * workScale),
                    0f,
                    max(0.5f, layer.shadowRadiusDocUnits * 0.4f * workScale),
                    multiplyAlpha(layer.shadowColorArgb, layer.opacity),
                )
            }
        }
        val layout = StaticLayout.Builder.obtain(layer.text, 0, layer.text.length, fillPaint, maxWidthPx)
            .setAlignment(align)
            .setLineSpacing(0f, layer.lineSpacingMultiplier.coerceIn(0.8f, 2.5f))
            .setIncludePad(false)
            .build()

        var actualWidth = 0f
        for (i in 0 until layout.lineCount) {
            actualWidth = max(actualWidth, layout.getLineWidth(i))
        }
        val boxW = max(actualWidth, 4f)
        val boxH = layout.height.toFloat().coerceAtLeast(4f)
        val pad = textSizePx * 0.28f

        canvas.save()
        val m = Matrix().apply {
            postScale(layer.transform.scaleX, layer.transform.scaleY)
            if (abs(layer.transform.rotationDegrees) > 1e-3f) postRotate(layer.transform.rotationDegrees)
            postTranslate(layer.transform.x * workScale, layer.transform.y * workScale)
        }
        canvas.concat(m)

        if (Color.alpha(layer.backgroundColorArgb) > 0) {
            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = multiplyAlpha(layer.backgroundColorArgb, layer.opacity)
                style = Paint.Style.FILL
            }
            canvas.drawRoundRect(
                RectF(-boxW * 0.5f - pad, -boxH * 0.5f - pad * 0.7f, boxW * 0.5f + pad, boxH * 0.5f + pad * 0.7f),
                pad * 0.8f, pad * 0.8f, bgPaint,
            )
        }

        // 将 StaticLayout 居中对齐到图层中心
        canvas.translate(-maxWidthPx * 0.5f, -boxH * 0.5f)
        if (Color.alpha(layer.strokeColorArgb) > 0 && layer.strokeWidthDocUnits > 0f) {
            val strokePaint = TextPaint(fillPaint).apply {
                clearShadowLayer()
                style = Paint.Style.STROKE
                strokeWidth = max(1f, layer.strokeWidthDocUnits * workScale)
                strokeJoin = Paint.Join.ROUND
                color = multiplyAlpha(layer.strokeColorArgb, layer.opacity)
            }
            val strokeLayout = StaticLayout.Builder.obtain(layer.text, 0, layer.text.length, strokePaint, maxWidthPx)
                .setAlignment(align)
                .setLineSpacing(0f, layer.lineSpacingMultiplier.coerceIn(0.8f, 2.5f))
                .setIncludePad(false)
                .build()
            strokeLayout.draw(canvas)
        }
        layout.draw(canvas)
        canvas.restore()
    }

    private fun renderWatermark(
        bitmap: Bitmap,
        plan: ImageRenderPlan,
        assetFileProvider: (EditorAsset) -> File,
        decodeAsset: (File, ImageSize) -> Bitmap,
        bitmapPaint: Paint,
    ) {
        val wm = plan.watermark
        val canvas = Canvas(bitmap)
        val w = bitmap.width.toFloat()
        val h = bitmap.height.toFloat()
        val shortEdge = min(w, h)
        val margin = shortEdge * wm.marginRatio.coerceIn(0f, 0.25f)
        val opacity = wm.opacity.coerceIn(0.05f, 1f)

        val composedText = buildString {
            append(wm.text)
            if (wm.includeTimestamp && wm.frozenTimestampText.isNotBlank()) {
                if (isNotEmpty()) append(" · ")
                append(wm.frozenTimestampText)
            }
        }

        if (wm.mode == WatermarkMode.IMAGE && wm.imageAssetId != null) {
            val asset = plan.assets[wm.imageAssetId]
            val file = asset?.let(assetFileProvider)
            if (asset == null || file == null || !file.isFile || file.length() <= 0L) {
                if (plan.purpose == RenderPurpose.EXPORT) {
                    throw IllegalStateException("图片水印素材缺失，无法导出。请重新选择水印图片或关闭水印后再试。")
                }
                return
            }
            val baseTarget = if (wm.relativeSizing) shortEdge * 0.22f * wm.scale else 180f * wm.scale
            val targetW = max(16, baseTarget.roundToInt()).coerceAtMost(bitmap.width)
            val targetH = max(16, (targetW.toDouble() * asset.height / max(1, asset.width)).roundToInt())
            val wmBmp = decodeAsset(file, ImageSize(targetW, targetH))
            try {
                val p = Paint(bitmapPaint).apply { alpha = (opacity * 255f).roundToInt().coerceIn(0, 255) }
                if (wm.tiled) {
                    val cols = wm.tileDensity.roundToInt().coerceIn(2, 6)
                    val stepX = w / cols
                    val stepY = max(targetH * 1.6f, h / cols)
                    var y = stepY * 0.5f
                    while (y < h + stepY) {
                        var x = stepX * 0.5f
                        while (x < w + stepX) {
                            canvas.save()
                            canvas.translate(x, y)
                            canvas.rotate(wm.rotationDegrees)
                            canvas.drawBitmap(wmBmp, -wmBmp.width * 0.5f, -wmBmp.height * 0.5f, p)
                            canvas.restore()
                            x += stepX
                        }
                        y += stepY
                    }
                } else {
                    val ax = margin + wmBmp.width * 0.5f + wm.anchor.normX * max(0f, w - 2f * margin - wmBmp.width) + wm.offsetXNorm * w
                    val ay = margin + wmBmp.height * 0.5f + wm.anchor.normY * max(0f, h - 2f * margin - wmBmp.height) + wm.offsetYNorm * h
                    canvas.save()
                    canvas.translate(ax, ay)
                    canvas.rotate(wm.rotationDegrees)
                    canvas.drawBitmap(wmBmp, -wmBmp.width * 0.5f, -wmBmp.height * 0.5f, p)
                    canvas.restore()
                }
            } finally {
                wmBmp.recycle()
            }
            return
        }

        if (composedText.isBlank()) return
        val textSizePx = if (wm.relativeSizing) {
            max(10f, shortEdge * (wm.fontSizeDocUnits / 1000f) * wm.scale)
        } else {
            max(10f, wm.fontSizeDocUnits * plan.workScale * wm.scale)
        }
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = textSizePx
            color = multiplyAlpha(wm.colorArgb, opacity)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val strokePaint = TextPaint(paint).apply {
            style = Paint.Style.STROKE
            strokeWidth = max(1f, textSizePx * 0.08f)
            color = multiplyAlpha(wm.strokeColorArgb, opacity)
        }
        val textW = paint.measureText(composedText)
        val fm = paint.fontMetrics
        val textH = fm.descent - fm.ascent

        fun drawAt(cx: Float, cy: Float) {
            canvas.save()
            canvas.translate(cx, cy)
            canvas.rotate(wm.rotationDegrees)
            val baseline = -(fm.ascent + fm.descent) * 0.5f
            if (Color.alpha(wm.strokeColorArgb) > 0) canvas.drawText(composedText, 0f, baseline, strokePaint)
            canvas.drawText(composedText, 0f, baseline, paint)
            canvas.restore()
        }

        if (wm.tiled) {
            val cols = wm.tileDensity.roundToInt().coerceIn(2, 6)
            val stepX = max(textW * 1.35f, w / cols)
            val stepY = max(textH * 3.0f, h / cols)
            var rowIdx = 0
            var y = stepY * 0.5f
            while (y < h + stepY) {
                var x = if (rowIdx % 2 == 0) stepX * 0.35f else stepX * 0.85f
                while (x < w + stepX) {
                    drawAt(x, y)
                    x += stepX
                }
                y += stepY
                rowIdx++
            }
        } else {
            val cx = margin + textW * 0.5f + wm.anchor.normX * max(0f, w - 2f * margin - textW) + wm.offsetXNorm * w
            val cy = margin + textH * 0.5f + wm.anchor.normY * max(0f, h - 2f * margin - textH) + wm.offsetYNorm * h
            drawAt(cx, cy)
        }
    }

    /** 基于实际处理结果异步计算 R/G/B/亮度 256 级直方图。 */
    fun computeHistogram(bitmap: Bitmap): ImageHistogram {
        val r = IntArray(256); val g = IntArray(256); val b = IntArray(256); val l = IntArray(256)
        val w = bitmap.width; val h = bitmap.height
        val step = max(1, min(w, h) / 256)
        val row = IntArray(w)
        var maxCount = 1
        var y = 0
        while (y < h) {
            bitmap.getPixels(row, 0, w, 0, y, w, 1)
            var x = 0
            while (x < w) {
                val px = row[x]
                if ((px ushr 24) and 0xFF > 0) {
                    val rv = (px ushr 16) and 0xFF
                    val gv = (px ushr 8) and 0xFF
                    val bv = px and 0xFF
                    val lv = (0.2126f * rv + 0.7152f * gv + 0.0722f * bv).roundToInt().coerceIn(0, 255)
                    r[rv]++; g[gv]++; b[bv]++; l[lv]++
                    if (r[rv] > maxCount) maxCount = r[rv]
                    if (g[gv] > maxCount) maxCount = g[gv]
                    if (b[bv] > maxCount) maxCount = b[bv]
                    if (l[lv] > maxCount) maxCount = l[lv]
                }
                x += step
            }
            y += step
        }
        return ImageHistogram(r, g, b, l, maxCount)
    }

    /** 吸色器：从真实合成位图按内容坐标采样像素，永不采到棋盘底或选中边框。 */
    fun sampleColor(bitmap: Bitmap, normX: Float, normY: Float): Int {
        val x = (normX.coerceIn(0f, 1f) * (bitmap.width - 1)).roundToInt().coerceIn(0, bitmap.width - 1)
        val y = (normY.coerceIn(0f, 1f) * (bitmap.height - 1)).roundToInt().coerceIn(0, bitmap.height - 1)
        return bitmap.getPixel(x, y)
    }

    private fun buildSmoothPath(points: List<PointNorm>, scale: Float): Path = Path().apply {
        moveTo(points[0].x * scale, points[0].y * scale)
        if (points.size == 2) {
            lineTo(points[1].x * scale, points[1].y * scale)
        } else {
            for (i in 1 until points.lastIndex) {
                val x1 = points[i].x * scale
                val y1 = points[i].y * scale
                val midX = (x1 + points[i + 1].x * scale) * 0.5f
                val midY = (y1 + points[i + 1].y * scale) * 0.5f
                quadTo(x1, y1, midX, midY)
            }
            lineTo(points.last().x * scale, points.last().y * scale)
        }
    }

    private fun drawArrow(canvas: Canvas, x0: Float, y0: Float, x1: Float, y1: Float, strokePx: Float, paint: Paint) {
        canvas.drawLine(x0, y0, x1, y1, paint)
        val angle = atan2((y1 - y0).toDouble(), (x1 - x0).toDouble())
        val headLen = max(12f, strokePx * 3.2f)
        val wingAngle = Math.toRadians(28.0)
        val wx1 = x1 - (headLen * cos(angle - wingAngle)).toFloat()
        val wy1 = y1 - (headLen * sin(angle - wingAngle)).toFloat()
        val wx2 = x1 - (headLen * cos(angle + wingAngle)).toFloat()
        val wy2 = y1 - (headLen * sin(angle + wingAngle)).toFloat()
        canvas.drawLine(x1, y1, wx1, wy1, paint)
        canvas.drawLine(x1, y1, wx2, wy2, paint)
    }

    private fun applyBlendMode(paint: Paint, kind: BlendModeKind) {
        if (kind == BlendModeKind.NORMAL) return
        if (Build.VERSION.SDK_INT >= 29) {
            paint.blendMode = when (kind) {
                BlendModeKind.NORMAL -> BlendMode.SRC_OVER
                BlendModeKind.MULTIPLY -> BlendMode.MULTIPLY
                BlendModeKind.SCREEN -> BlendMode.SCREEN
                BlendModeKind.OVERLAY -> BlendMode.OVERLAY
                BlendModeKind.DARKEN -> BlendMode.DARKEN
                BlendModeKind.LIGHTEN -> BlendMode.LIGHTEN
            }
        } else {
            val mode = when (kind) {
                BlendModeKind.MULTIPLY -> PorterDuff.Mode.MULTIPLY
                BlendModeKind.SCREEN -> PorterDuff.Mode.SCREEN
                BlendModeKind.OVERLAY -> PorterDuff.Mode.OVERLAY
                BlendModeKind.DARKEN -> PorterDuff.Mode.DARKEN
                BlendModeKind.LIGHTEN -> PorterDuff.Mode.LIGHTEN
                BlendModeKind.NORMAL -> PorterDuff.Mode.SRC_OVER
            }
            paint.xfermode = PorterDuffXfermode(mode)
        }
    }

    private fun multiplyAlpha(argb: Int, mul: Float): Int {
        val a = (((argb ushr 24) and 0xFF) * mul.coerceIn(0f, 1f)).roundToInt().coerceIn(0, 255)
        return (argb and 0x00FFFFFF) or (a shl 24)
    }

    private fun lerpArgbPremul(base: Int, over: Int, t: Float): Int {
        val k = t.coerceIn(0f, 1f)
        val inv = 1f - k
        val a0 = ((base ushr 24) and 0xFF) / 255f
        val a1 = ((over ushr 24) and 0xFF) / 255f
        val outA = a0 * inv + a1 * k
        if (outA <= 1e-4f) return 0
        val r = (((base ushr 16) and 0xFF) * a0 * inv + ((over ushr 16) and 0xFF) * a1 * k) / outA
        val g = (((base ushr 8) and 0xFF) * a0 * inv + ((over ushr 8) and 0xFF) * a1 * k) / outA
        val b = ((base and 0xFF) * a0 * inv + (over and 0xFF) * a1 * k) / outA
        return ((outA * 255f).roundToInt().coerceIn(0, 255) shl 24) or
            (r.roundToInt().coerceIn(0, 255) shl 16) or
            (g.roundToInt().coerceIn(0, 255) shl 8) or
            b.roundToInt().coerceIn(0, 255)
    }
}
