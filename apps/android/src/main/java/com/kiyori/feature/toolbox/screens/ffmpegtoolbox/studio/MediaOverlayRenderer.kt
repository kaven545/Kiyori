package com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import java.io.File
import java.io.FileOutputStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Renders text, title, subtitle, badge overlays, and anti-aliased PiP alpha masks to RGBA/Gray PNGs
 * using Android's native text & graphics engine. Consumes [StudioTextLayoutContract] so layout,
 * font scaling, stroke, background padding, and rotation match Compose preview pixel-for-pixel.
 */
internal object MediaOverlayRenderer {

    fun renderAll(
        items: List<TextOverlayItem>,
        canvasWidth: Int,
        canvasHeight: Int,
        outputDir: File,
    ): List<RenderedTextLayer> {
        if (items.isEmpty()) return emptyList()
        if (!outputDir.isDirectory) outputDir.mkdirs()
        return items.mapIndexedNotNull { index, item ->
            if (item.text.isBlank()) return@mapIndexedNotNull null
            renderOne(item, index, canvasWidth, canvasHeight, outputDir)
        }
    }

    fun renderOverlayMasks(
        overlays: List<OverlayClip>,
        canvasWidth: Int,
        canvasHeight: Int,
        outputDir: File,
    ): Map<String, RenderedOverlayMask> {
        if (overlays.isEmpty()) return emptyMap()
        if (!outputDir.isDirectory) outputDir.mkdirs()
        val result = LinkedHashMap<String, RenderedOverlayMask>()
        overlays.forEachIndexed { idx, ov ->
            val needsMask = ov.maskShape != LayerMaskShape.NONE &&
                (ov.maskShape != LayerMaskShape.ROUNDED_RECT || ov.cornerRadiusFraction > 0.005f || ov.maskInvert || ov.maskFeather > 0.01f)
            if (!needsMask) return@forEachIndexed
            val pipW = CanvasAspectRatio.evenDim((canvasWidth * ov.widthFraction.coerceIn(0.1f, 1f)).roundToInt())
            val pipH = CanvasAspectRatio.evenDim((pipW / ov.aspectRatio).roundToInt().coerceIn(16, canvasHeight))
            val maskFile = renderSingleOverlayMask(ov, idx, pipW, pipH, outputDir)
            result[ov.id] = RenderedOverlayMask(ov.id, maskFile.absolutePath, pipW, pipH)
        }
        return result
    }

    private fun renderSingleOverlayMask(
        overlay: OverlayClip,
        index: Int,
        width: Int,
        height: Int,
        outputDir: File,
    ): File {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val fgColor = if (overlay.maskInvert) Color.BLACK else Color.WHITE
        val bgColor = if (overlay.maskInvert) Color.WHITE else Color.BLACK
        canvas.drawColor(bgColor)

        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = fgColor
            style = Paint.Style.FILL
            val featherPx = overlay.maskFeather.coerceIn(0f, 1f) * minOf(width, height) * 0.16f
            if (featherPx >= 1.5f && overlay.maskShape != LayerMaskShape.LINEAR) {
                maskFilter = BlurMaskFilter(featherPx, BlurMaskFilter.Blur.NORMAL)
            }
        }

        val inset = (overlay.maskFeather.coerceIn(0f, 1f) * minOf(width, height) * 0.08f)
        when (overlay.maskShape) {
            LayerMaskShape.NONE -> canvas.drawColor(Color.WHITE)
            LayerMaskShape.ROUNDED_RECT -> {
                val r = minOf(width, height) * overlay.cornerRadiusFraction.coerceIn(0f, 0.5f)
                canvas.drawRoundRect(
                    RectF(inset, inset, width - inset, height - inset),
                    r,
                    r,
                    paint,
                )
            }
            LayerMaskShape.CIRCLE -> {
                canvas.drawOval(RectF(inset, inset, width - inset, height - inset), paint)
            }
            LayerMaskShape.RECT -> {
                val mx = width * 0.08f + inset
                val my = height * 0.08f + inset
                canvas.drawRect(RectF(mx, my, width - mx, height - my), paint)
            }
            LayerMaskShape.LINEAR -> {
                val feather = overlay.maskFeather.coerceIn(0.08f, 0.9f)
                val startY = height * (1f - feather)
                val gradPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(
                        0f, startY, 0f, height.toFloat(),
                        fgColor, bgColor, Shader.TileMode.CLAMP,
                    )
                }
                canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), gradPaint)
            }
        }

        val file = File(outputDir, "mask_${index}_${overlay.id}.png")
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        bitmap.recycle()
        return file
    }

    private fun renderOne(
        item: TextOverlayItem,
        index: Int,
        canvasWidth: Int,
        canvasHeight: Int,
        outputDir: File,
    ): RenderedTextLayer? {
        val scaleFactor = StudioTextLayoutContract.scaleFactor(canvasWidth.toFloat(), canvasHeight.toFloat())
        val textSizePx = StudioTextLayoutContract.fontSizePx(item, canvasWidth.toFloat(), canvasHeight.toFloat())
        val maxTextWidth = (canvasWidth * StudioTextLayoutContract.MAX_WIDTH_FRACTION).roundToInt().coerceAtLeast(120)

        val cleanText = item.text.trim()
        val typeface = if (item.bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        val fillPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = item.textColorArgb.toInt()
            textSize = textSizePx
            this.typeface = typeface
            if (item.backgroundColorArgb == 0L) {
                setShadowLayer(4f * scaleFactor, 0f, 2f * scaleFactor, 0x99000000.toInt())
            }
        }

        val layout = StaticLayout.Builder
            .obtain(cleanText, 0, cleanText.length, fillPaint, maxTextWidth)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setIncludePad(true)
            .setLineSpacing(4f * scaleFactor, 1.08f)
            .build()

        var measuredTextWidth = 0f
        for (line in 0 until layout.lineCount) {
            measuredTextWidth = maxOf(measuredTextWidth, layout.getLineWidth(line))
        }
        val contentWidth = ceil(measuredTextWidth).toInt().coerceIn(32, maxTextWidth)
        val contentHeight = layout.height.coerceAtLeast(24)

        val hasBackground = ((item.backgroundColorArgb ushr 24) and 0xFF) > 0
        val padH = StudioTextLayoutContract.horizontalPaddingPx(hasBackground, scaleFactor).roundToInt()
        val padV = StudioTextLayoutContract.verticalPaddingPx(hasBackground, scaleFactor).roundToInt()
        val baseW = (contentWidth + padH * 2).coerceIn(32, canvasWidth)
        val baseH = (contentHeight + padV * 2).coerceIn(32, canvasHeight)

        // Expand transparent bitmap bounds to preserve full rotated text without clipping (fixes F07 rotation!)
        val rotDeg = item.rotationDegrees
        val (bitmapW, bitmapH) = if (abs(rotDeg) > 0.1f) {
            val rad = abs(rotDeg.toDouble()) * PI / 180.0
            val c = cos(rad)
            val s = sin(rad)
            val rw = ceil(baseW * c + baseH * s).toInt().coerceIn(baseW, canvasWidth)
            val rh = ceil(baseW * s + baseH * c).toInt().coerceIn(baseH, canvasHeight)
            rw to rh
        } else {
            baseW to baseH
        }

        val bitmap = Bitmap.createBitmap(bitmapW, bitmapH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        canvas.save()
        canvas.translate(bitmapW / 2f, bitmapH / 2f)
        if (abs(rotDeg) > 0.1f) {
            canvas.rotate(rotDeg)
        }
        canvas.translate(-baseW / 2f, -baseH / 2f)

        if (hasBackground) {
            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = item.backgroundColorArgb.toInt()
                style = Paint.Style.FILL
            }
            val radius = StudioTextLayoutContract.cornerRadiusPx(scaleFactor)
            canvas.drawRoundRect(RectF(0f, 0f, baseW.toFloat(), baseH.toFloat()), radius, radius, bgPaint)
        }

        val drawOffsetX = (baseW - layout.width) / 2f
        val drawOffsetY = padV.toFloat()

        canvas.save()
        canvas.translate(drawOffsetX, drawOffsetY)

        // Stroke pass first
        val strokeAlpha = ((item.strokeColorArgb ushr 24) and 0xFF)
        if (strokeAlpha > 0 && item.strokeWidthPx > 0.2f) {
            val strokePaint = TextPaint(fillPaint).apply {
                clearShadowLayer()
                style = Paint.Style.STROKE
                strokeWidth = StudioTextLayoutContract.strokeWidthPx(item, scaleFactor)
                strokeJoin = Paint.Join.ROUND
                color = item.strokeColorArgb.toInt()
            }
            val strokeLayout = StaticLayout.Builder
                .obtain(cleanText, 0, cleanText.length, strokePaint, maxTextWidth)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setIncludePad(true)
                .setLineSpacing(4f * scaleFactor, 1.08f)
                .build()
            strokeLayout.draw(canvas)
        }

        layout.draw(canvas)
        canvas.restore()
        canvas.restore()

        val file = File(outputDir, "overlay_${index}_${item.id}.png")
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        bitmap.recycle()

        val centerX = (item.normalizedX.coerceIn(0f, 1f) * canvasWidth).roundToInt()
        val centerY = (item.normalizedY.coerceIn(0f, 1f) * canvasHeight).roundToInt()
        val xPx = (centerX - bitmapW / 2).coerceIn(0, (canvasWidth - bitmapW).coerceAtLeast(0))
        val yPx = (centerY - bitmapH / 2).coerceIn(0, (canvasHeight - bitmapH).coerceAtLeast(0))

        return RenderedTextLayer(
            item = item,
            imagePath = file.absolutePath,
            xPx = xPx,
            yPx = yPx,
        )
    }
}
