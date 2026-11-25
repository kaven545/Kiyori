package com.kiyori.data.imageprocessing

import android.graphics.Rect
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

internal enum class RenderPurpose {
    PREVIEW,
    THUMBNAIL,
    EXPORT,
}

internal data class ImageHistogram(
    val red: IntArray,
    val green: IntArray,
    val blue: IntArray,
    val luma: IntArray,
    val maxCount: Int,
)

/**
 * 不可变单一渲染计划：预览、缩略图、对比、批量与最终导出全部从同一参数真源编译。
 *
 * 执行顺序（预览与导出严格一致）：
 * 1. 底图或拼图画布合成（EXIF 归一、sRGB ARGB_8888）
 * 2. 全局非线性调色、曲线 LUT、HSL 6 分色与滤镜预设（按 intensity 混合）
 * 3. 空间算法（双边降噪、清晰度局部对比、预乘反差蒙版锐化、全局/径向/线性虚化、暗角）
 * 4. 有序图层栈合成（贴图、隐私马赛克/虚化/遮挡采样下方已合成画面、局部调节遮罩、涂鸦离屏合成、形状、文字 StaticLayout）
 * 5. 文档几何变换（透视四角矫正 → 镜像 → 旋转/拉直 → 裁剪）
 * 6. 水印（单点九宫格 / 平铺）
 * 7. 最终输出重采样（仅导出或目标像素与裁剪后像素不同时）
 */
internal data class ImageRenderPlan(
    val documentId: String,
    val revision: Long,
    val purpose: RenderPurpose,
    val documentSize: ImageSize,
    val workSize: ImageSize,
    val croppedOutputSize: ImageSize,
    val finalOutputSize: ImageSize,
    val workScale: Float,
    val canvas: EditorCanvas,
    val ignoreCrop: Boolean = false,
    /** 超大图（>32MP）导出合法小裁剪区时的源区域解码窗口，保留 1:1 原始像素细节（F09）。 */
    val sourceCropRegion: Rect? = null,
    val collagePlan: ComputedCollagePlan?,
    val collageCells: List<CollageCell>,
    val collageBackgroundColor: Int,
    val assets: Map<String, EditorAsset>,
    val visibleLayers: List<EditorLayer>,
    val adjustments: ImageAdjustments,
    val curveLuts: CompiledCurveLuts?,
    val hsl: HslAdjustmentSpec,
    val filter: FilterPresetSpec,
    val depthBlur: DepthBlurSpec,
    val watermark: WatermarkSpec,
    val estimatedPeakMemoryBytes: Long,
) {
    companion object {
        private const val MAX_INPUT_PIXELS = 128_000_000L
        private const val MAX_WORK_AND_OUTPUT_PIXELS = 32_000_000L

        fun compile(
            document: ImageEditorDocument,
            purpose: RenderPurpose,
            maxPreviewEdge: Int = 1440,
            applyExportResize: Boolean = (purpose == RenderPurpose.EXPORT),
            overrideOutputSize: ImageSize? = null,
            ignoreCrop: Boolean = false,
        ): ImageRenderPlan {
            val collagePlan = if (document.collage.mode != CollageMode.NONE && document.collage.cells.size >= 2) {
                val assetSizes = document.assets.mapValues { it.value.size }
                EditorCoordinateMath.computeCollagePlan(document.collage, assetSizes)
            } else null

            // F08：输入文档画布检查使用 128MP 输入上限，绝不提前用 32MP 拒绝合法的预览或缩小导出路径
            val docSize = collagePlan?.canvasSize ?: ImageSize(
                document.canvas.width.coerceAtLeast(1),
                document.canvas.height.coerceAtLeast(1),
            ).checked(MAX_INPUT_PIXELS)

            val effectiveCanvas = document.canvas.copy(width = docSize.width, height = docSize.height)
            val naturalCroppedSize = EditorCoordinateMath.effectiveDocumentSize(effectiveCanvas, ignoreCrop = ignoreCrop)
                .checked(MAX_INPUT_PIXELS)

            val targetFinalSize = when {
                overrideOutputSize != null -> overrideOutputSize.checked(MAX_WORK_AND_OUTPUT_PIXELS)
                applyExportResize -> resolveExportTargetSize(naturalCroppedSize, document.exportSettings).checked(MAX_WORK_AND_OUTPUT_PIXELS)
                else -> fitWithinEdge(naturalCroppedSize, maxPreviewEdge).checked(MAX_WORK_AND_OUTPUT_PIXELS)
            }

            // F09：超大图（>32MP）导出合法小区域裁剪时，优先走区域解码窗口保留 1:1 原像素细节，避免先整图缩小再放大
            val baseLayer = document.layers.firstOrNull { it.visible && it is EditorLayer.BaseImageLayer } as? EditorLayer.BaseImageLayer
            val baseAsset = baseLayer?.let { document.assets[it.assetId] }
            val canUseSourceCropRegion = purpose == RenderPurpose.EXPORT &&
                !ignoreCrop &&
                collagePlan == null &&
                baseLayer != null &&
                baseAsset != null &&
                baseAsset.width == docSize.width &&
                baseAsset.height == docSize.height &&
                abs(baseLayer.offsetXDocUnits) < 0.5f &&
                abs(baseLayer.offsetYDocUnits) < 0.5f &&
                (baseLayer.contentWidthDocUnits <= 0f || abs(baseLayer.contentWidthDocUnits - docSize.width) < 0.5f) &&
                (baseLayer.contentHeightDocUnits <= 0f || abs(baseLayer.contentHeightDocUnits - docSize.height) < 0.5f) &&
                !effectiveCanvas.crop.isFullFrame() &&
                effectiveCanvas.perspective.isIdentity() &&
                abs(effectiveCanvas.straightenDegrees) < 1e-4f &&
                (effectiveCanvas.rotationQuarterTurns % 4 == 0) &&
                !effectiveCanvas.flipHorizontal &&
                !effectiveCanvas.flipVertical &&
                docSize.pixels > MAX_WORK_AND_OUTPUT_PIXELS &&
                naturalCroppedSize.pixels <= MAX_WORK_AND_OUTPUT_PIXELS

            val sourceCropRegion = if (canUseSourceCropRegion) {
                val c = EditorCoordinateMath.clampCrop(effectiveCanvas.crop)
                val left = (c.left * docSize.width).roundToInt().coerceIn(0, docSize.width - 1)
                val top = (c.top * docSize.height).roundToInt().coerceIn(0, docSize.height - 1)
                val right = (c.right * docSize.width).roundToInt().coerceIn(left + 1, docSize.width)
                val bottom = (c.bottom * docSize.height).roundToInt().coerceIn(top + 1, docSize.height)
                Rect(left, top, right, bottom)
            } else null

            // 工作画布尺寸：
            // - PREVIEW/THUMBNAIL：保证裁剪区清晰且受 2048 长边上限控制；
            // - EXPORT：<=32MP 严格 1:1；>32MP 小区域裁剪走区域原像素窗口；>32MP 整图缩小按目标分辨率推导，避免无谓分配 32MP 缓冲。
            val workSize = when (purpose) {
                RenderPurpose.PREVIEW, RenderPurpose.THUMBNAIL -> {
                    val scaleNeeded = max(
                        targetFinalSize.width.toDouble() / naturalCroppedSize.width.coerceAtLeast(1),
                        targetFinalSize.height.toDouble() / naturalCroppedSize.height.coerceAtLeast(1),
                    ).coerceIn(0.05, 1.0)
                    val desiredEdge = max(
                        maxPreviewEdge.coerceIn(64, 2048),
                        (max(docSize.width, docSize.height) * scaleNeeded).roundToInt(),
                    ).coerceAtMost(2048)
                    fitWithinEdge(docSize, desiredEdge).checked(MAX_WORK_AND_OUTPUT_PIXELS)
                }
                RenderPurpose.EXPORT -> {
                    when {
                        sourceCropRegion != null -> ImageSize(sourceCropRegion.width(), sourceCropRegion.height()).checked(MAX_WORK_AND_OUTPUT_PIXELS)
                        docSize.pixels <= MAX_WORK_AND_OUTPUT_PIXELS && docSize.width <= 32768 && docSize.height <= 32768 -> docSize
                        else -> {
                            val neededScale = max(
                                targetFinalSize.width.toDouble() / naturalCroppedSize.width.coerceAtLeast(1),
                                targetFinalSize.height.toDouble() / naturalCroppedSize.height.coerceAtLeast(1),
                            ).coerceIn(0.05, 1.0)
                            val capScale = kotlin.math.sqrt(MAX_WORK_AND_OUTPUT_PIXELS.toDouble() / docSize.pixels.toDouble())
                            val chosenScale = min(neededScale, capScale)
                            ImageSize(
                                max(1, (docSize.width * chosenScale).roundToInt()),
                                max(1, (docSize.height * chosenScale).roundToInt()),
                            ).checked(MAX_WORK_AND_OUTPUT_PIXELS)
                        }
                    }
                }
            }

            val workScale = if (sourceCropRegion != null) {
                1f
            } else {
                workSize.width.toFloat() / docSize.width.toFloat()
            }
            val croppedOutSize = when (purpose) {
                RenderPurpose.PREVIEW, RenderPurpose.THUMBNAIL -> targetFinalSize
                RenderPurpose.EXPORT -> if (naturalCroppedSize.pixels <= MAX_WORK_AND_OUTPUT_PIXELS) naturalCroppedSize else targetFinalSize
            }

            val curveLuts = if (document.curve.isNeutral()) null else CompiledCurveLuts.from(document.curve)

            // 峰值内存估算（Long 算术防溢出）：工作画布 + 空间算法/遮罩缓冲 + 离屏图层 + 最终输出
            val workBytes = workSize.pixels * 4L
            val outBytes = targetFinalSize.pixels * 4L
            val hasSpatial = document.adjustments.clarity != 0f ||
                document.adjustments.sharpen > 0f ||
                document.adjustments.denoise > 0f ||
                !document.depthBlur.isNeutral()
            val hasOffscreenLayer = document.layers.any {
                it.visible && (it is EditorLayer.PrivacyEffectLayer || it is EditorLayer.DrawLayer || it is EditorLayer.LocalAdjustmentLayer)
            }
            val workBuffers = 1L + (if (hasSpatial) 2L else 0L) + (if (hasOffscreenLayer) 1L else 0L)
            val peakBytes = workBytes * workBuffers + outBytes * 2L

            return ImageRenderPlan(
                documentId = document.documentId,
                revision = document.revision,
                purpose = purpose,
                documentSize = docSize,
                workSize = workSize,
                croppedOutputSize = croppedOutSize,
                finalOutputSize = targetFinalSize,
                workScale = workScale,
                canvas = effectiveCanvas,
                ignoreCrop = ignoreCrop,
                sourceCropRegion = sourceCropRegion,
                collagePlan = collagePlan,
                collageCells = document.collage.cells,
                collageBackgroundColor = document.collage.backgroundColorArgb,
                assets = document.assets,
                visibleLayers = document.layers.filter { it.visible },
                adjustments = document.adjustments,
                curveLuts = curveLuts,
                hsl = document.hsl,
                filter = document.filter,
                depthBlur = document.depthBlur,
                watermark = document.watermark,
                estimatedPeakMemoryBytes = peakBytes,
            )
        }

        /**
         * F07：严格区分“跟随自然尺寸”（explicitResize=false）与“用户显式指定尺寸”（explicitResize=true）。
         * 普通裁剪、旋转、拼图或超分在未显式指定尺寸时，导出严格使用自然裁剪像素，绝不沿用旧图宽高偷偷放大。
         */
        fun resolveExportTargetSize(naturalSize: ImageSize, settings: ExportSettings): ImageSize {
            if (!settings.explicitResize) {
                return when (settings.resizeMode) {
                    ImageResizeMode.PERCENT -> {
                        val pct = settings.targetPercent.coerceIn(1, 800)
                        if (pct == 100) naturalSize
                        else ImageSize(
                            max(1, (naturalSize.width.toLong() * pct / 100).toInt()),
                            max(1, (naturalSize.height.toLong() * pct / 100).toInt()),
                        )
                    }
                    ImageResizeMode.PIXELS -> naturalSize
                }
            }
            return when (settings.resizeMode) {
                ImageResizeMode.PERCENT -> {
                    val pct = settings.targetPercent.coerceIn(1, 800)
                    if (pct == 100) naturalSize
                    else ImageSize(
                        max(1, (naturalSize.width.toLong() * pct / 100).toInt()),
                        max(1, (naturalSize.height.toLong() * pct / 100).toInt()),
                    )
                }
                ImageResizeMode.PIXELS -> {
                    val w = settings.targetWidth
                    val h = settings.targetHeight
                    when {
                        w == null && h == null -> naturalSize
                        settings.ratioLocked && settings.widthChanged && w != null -> ImageGeometry.resized(naturalSize, w, true)
                        settings.ratioLocked && !settings.widthChanged && h != null -> ImageGeometry.resized(naturalSize, h, false)
                        w != null && h != null -> ImageSize(w, h)
                        w != null -> ImageGeometry.resized(naturalSize, w, true)
                        else -> ImageGeometry.resized(naturalSize, requireNotNull(h), false)
                    }
                }
            }
        }

        private fun fitWithinEdge(size: ImageSize, maxEdge: Int): ImageSize {
            val longest = max(size.width, size.height)
            if (longest <= maxEdge) return size
            val ratio = maxEdge.toDouble() / longest.toDouble()
            return ImageSize(
                max(1, (size.width * ratio).roundToInt()),
                max(1, (size.height * ratio).roundToInt()),
            )
        }
    }
}

/** 预计算的 256 级单调三次 Hermite 曲线查找表。 */
internal class CompiledCurveLuts(
    val master: IntArray,
    val red: IntArray,
    val green: IntArray,
    val blue: IntArray,
) {
    companion object {
        fun from(spec: ToneCurveSpec): CompiledCurveLuts = CompiledCurveLuts(
            master = buildLut(spec.master),
            red = buildLut(spec.red),
            green = buildLut(spec.green),
            blue = buildLut(spec.blue),
        )

        fun buildLut(rawPoints: List<CurvePoint>): IntArray {
            val pts = rawPoints
                .filter { it.x.isFinite() && it.y.isFinite() }
                .map { CurvePoint(it.x.coerceIn(0f, 1f), it.y.coerceIn(0f, 1f)) }
                .sortedBy { it.x }
                .fold(mutableListOf<CurvePoint>()) { acc, p ->
                    if (acc.isEmpty() || p.x - acc.last().x > 1e-4f) acc.add(p)
                    else acc[acc.lastIndex] = p
                    acc
                }
            val lut = IntArray(256) { it }
            if (pts.size < 2) return lut

            val n = pts.size
            val d = FloatArray(n - 1)
            val m = FloatArray(n)
            for (i in 0 until n - 1) {
                val dx = (pts[i + 1].x - pts[i].x).coerceAtLeast(1e-5f)
                d[i] = (pts[i + 1].y - pts[i].y) / dx
            }
            m[0] = d[0]
            m[n - 1] = d[n - 2]
            for (i in 1 until n - 1) {
                m[i] = if (d[i - 1] * d[i] <= 0f) 0f else (d[i - 1] + d[i]) * 0.5f
            }
            // Fritsch-Carlson 单调约束防止过冲震荡
            for (i in 0 until n - 1) {
                if (kotlin.math.abs(d[i]) < 1e-5f) {
                    m[i] = 0f
                    m[i + 1] = 0f
                } else {
                    val a = m[i] / d[i]
                    val b = m[i + 1] / d[i]
                    val sq = a * a + b * b
                    if (sq > 9f) {
                        val tau = 3f / kotlin.math.sqrt(sq)
                        m[i] = tau * a * d[i]
                        m[i + 1] = tau * b * d[i]
                    }
                }
            }

            var seg = 0
            for (v in 0..255) {
                val x = v / 255f
                val y = when {
                    x <= pts.first().x -> pts.first().y
                    x >= pts.last().x -> pts.last().y
                    else -> {
                        while (seg < n - 2 && x > pts[seg + 1].x) seg++
                        val x0 = pts[seg].x
                        val x1 = pts[seg + 1].x
                        val h = (x1 - x0).coerceAtLeast(1e-5f)
                        val t = ((x - x0) / h).coerceIn(0f, 1f)
                        val t2 = t * t
                        val t3 = t2 * t
                        val h00 = 2f * t3 - 3f * t2 + 1f
                        val h10 = t3 - 2f * t2 + t
                        val h01 = -2f * t3 + 3f * t2
                        val h11 = t3 - t2
                        (h00 * pts[seg].y + h10 * h * m[seg] + h01 * pts[seg + 1].y + h11 * h * m[seg + 1]).coerceIn(0f, 1f)
                    }
                }
                lut[v] = (y * 255f).roundToInt().coerceIn(0, 255)
            }
            return lut
        }
    }
}
