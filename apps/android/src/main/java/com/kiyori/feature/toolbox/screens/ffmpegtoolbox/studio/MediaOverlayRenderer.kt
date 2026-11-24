package com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import java.io.File
import java.io.FileOutputStream
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Renders text, title, subtitle and badge overlays to crisp RGBA PNG bitmaps using Android's
 * native text layout engine (full CJK, emoji, stroke, shadow, pill background support) so exported
 * videos match the Compose preview pixel-for-pixel without fontconfig failures.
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

    private fun renderOne(
        item: TextOverlayItem,
        index: Int,
        canvasWidth: Int,
        canvasHeight: Int,
        outputDir: File,
    ): RenderedTextLayer? {
        val scaleFactor = (minOf(canvasWidth, canvasHeight) / 720f).coerceIn(0.65f, 3.0f)
        val textSizePx = (item.fontSizeSp * scaleFactor * item.scale.coerceIn(0.4f, 3.0f))
            .coerceIn(18f, 220f)
        val maxTextWidth = (canvasWidth * 0.86f).roundToInt().coerceAtLeast(120)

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
            .obtain(item.text.trim(), 0, item.text.trim().length, fillPaint, maxTextWidth)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setIncludePad(true)
            .setLineSpacing(4f * scaleFactor, 1.08f)
            .build()

        var measuredTextWidth = 0f
        for (line in 0 until layout.lineCount) {
            measuredTextWidth = maxOf(measuredTextWidth, layout.getLineWidth(line))
        }
        val contentWidth = ceil(measuredTextWidth).toInt().coerceIn(40, maxTextWidth)
        val contentHeight = layout.height.coerceAtLeast(24)

        val hasBackground = ((item.backgroundColorArgb ushr 24) and 0xFF) > 0
        val padH = if (hasBackground) (22f * scaleFactor).roundToInt() else (14f * scaleFactor).roundToInt()
        val padV = if (hasBackground) (12f * scaleFactor).roundToInt() else (10f * scaleFactor).roundToInt()
        val bitmapW = (contentWidth + padH * 2).coerceIn(32, canvasWidth)
        val bitmapH = (contentHeight + padV * 2).coerceIn(32, canvasHeight)

        val bitmap = Bitmap.createBitmap(bitmapW, bitmapH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        if (hasBackground) {
            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = item.backgroundColorArgb.toInt()
                style = Paint.Style.FILL
            }
            val radius = 14f * scaleFactor
            canvas.drawRoundRect(RectF(0f, 0f, bitmapW.toFloat(), bitmapH.toFloat()), radius, radius, bgPaint)
        }

        val drawOffsetX = (bitmapW - layout.width) / 2f
        val drawOffsetY = padV.toFloat()

        canvas.save()
        canvas.translate(drawOffsetX, drawOffsetY)

        // Stroke pass first
        val strokeAlpha = ((item.strokeColorArgb ushr 24) and 0xFF)
        if (strokeAlpha > 0 && item.strokeWidthPx > 0.2f) {
            val strokePaint = TextPaint(fillPaint).apply {
                clearShadowLayer()
                style = Paint.Style.STROKE
                strokeWidth = item.strokeWidthPx * scaleFactor
                strokeJoin = Paint.Join.ROUND
                color = item.strokeColorArgb.toInt()
            }
            val strokeLayout = StaticLayout.Builder
                .obtain(item.text.trim(), 0, item.text.trim().length, strokePaint, maxTextWidth)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setIncludePad(true)
                .setLineSpacing(4f * scaleFactor, 1.08f)
                .build()
            strokeLayout.draw(canvas)
        }

        layout.draw(canvas)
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
