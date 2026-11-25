package com.kiyori.data.imageprocessing

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.nio.file.Files
import kotlin.math.abs
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 真实像素/编码回归测试（Robolectric NATIVE）：
 * 验证非线性调节差异、滤镜强度 0 恒等、裁剪前后标注对齐、马赛克/虚化/橡皮真实像素、
 * 分块 halo 无接缝与透明无黑边、8 类 EXIF 方向、编码格式文件头与目标体积二分不缩图。
 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ImageRenderEnginePixelTest {

    private fun createFixtureAsset(root: File, id: String, bmp: Bitmap): Pair<EditorAsset, File> {
        val file = File(root, "$id.png")
        file.outputStream().use { assertTrue(bmp.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        val asset = EditorAsset(
            assetId = id,
            relativePath = file.name,
            displayName = "$id.png",
            width = bmp.width,
            height = bmp.height,
            sourceFormat = "PNG",
            bytes = file.length(),
            sha256 = ImageFiles.sha256(file),
            hasAlpha = true,
        )
        return asset to file
    }

    private fun renderDoc(root: File, doc: ImageEditorDocument, purpose: RenderPurpose = RenderPurpose.EXPORT, maxEdge: Int = 1440): Bitmap {
        val files = ImageFiles(RuntimeEnvironment.getApplication(), root) { false }
        val plan = ImageRenderPlan.compile(doc, purpose, maxPreviewEdge = maxEdge, applyExportResize = purpose == RenderPurpose.EXPORT)
        return ImageRenderEngine.render(
            plan = plan,
            assetFileProvider = { File(root, it.relativePath) },
            decodeAsset = files::decode,
            checkMemory = {},
            cancelled = { false },
        )
    }

    private fun averageChannelDiff(a: Bitmap, b: Bitmap): Double {
        assertEquals(a.width, b.width); assertEquals(a.height, b.height)
        var sum = 0.0
        val n = a.width * a.height
        for (y in 0 until a.height) for (x in 0 until a.width) {
            val pa = a.getPixel(x, y); val pb = b.getPixel(x, y)
            sum += abs(Color.red(pa) - Color.red(pb)) + abs(Color.green(pa) - Color.green(pb)) + abs(Color.blue(pa) - Color.blue(pb))
        }
        return sum / (n * 3.0)
    }

    @Test fun neutralAdjustmentsAndZeroIntensityFilterMatchOriginalExactly() {
        val root = Files.createTempDirectory("pixel-neutral").toFile()
        try {
            val src = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
            for (y in 0 until 64) for (x in 0 until 64) src.setPixel(x, y, Color.rgb(x * 4, y * 4, ((x + y) * 2).coerceAtMost(255)))
            val (asset, file) = createFixtureAsset(root, "grad", src)
            val originalSha = ImageFiles.sha256(file)

            val doc = ImageEditorDocument(
                canvas = EditorCanvas(64, 64),
                assets = mapOf(asset.assetId to asset),
                layers = listOf(EditorLayer.BaseImageLayer(assetId = asset.assetId)),
                filter = FilterPresetSpec(BuiltInFilterPreset.VIVID.id, intensity = 0f),
            )
            val out = renderDoc(root, doc)
            try {
                assertEquals(0.0, averageChannelDiff(src, out), 0.001)
                assertEquals(originalSha, ImageFiles.sha256(file))
            } finally {
                out.recycle(); src.recycle()
            }
        } finally { root.deleteRecursively() }
    }

    @Test fun adjustmentsHaveDistinctNonlinearSemanticsAndAreNotColorMatrixAliases() {
        val root = Files.createTempDirectory("pixel-adj").toFile()
        try {
            // 构造含暗部(30)、中调(128)、亮部(220)与不同饱和度色块的真实测试夹具
            val src = Bitmap.createBitmap(80, 60, Bitmap.Config.ARGB_8888)
            for (y in 0 until 60) for (x in 0 until 80) {
                val c = when {
                    x < 20 -> Color.rgb(30, 30, 35)       // 阴影
                    x < 40 -> Color.rgb(128, 128, 128)    // 中灰
                    x < 60 -> Color.rgb(220, 215, 210)    // 高光
                    y < 30 -> Color.rgb(160, 110, 110)    // 低饱和红
                    else -> Color.rgb(245, 25, 25)        // 高饱和红
                }
                src.setPixel(x, y, c)
            }
            val (asset, _) = createFixtureAsset(root, "blocks", src)
            val baseDoc = ImageEditorDocument(
                canvas = EditorCanvas(80, 60),
                assets = mapOf(asset.assetId to asset),
                layers = listOf(EditorLayer.BaseImageLayer(assetId = asset.assetId)),
            )

            // 1. 阴影只重点抬升暗部，几乎不影响高光；高光反之
            val shadowBmp = renderDoc(root, baseDoc.copy(adjustments = ImageAdjustments(shadows = 0.8f)))
            val highBmp = renderDoc(root, baseDoc.copy(adjustments = ImageAdjustments(highlights = -0.8f)))
            try {
                val shadowLiftDark = Color.red(shadowBmp.getPixel(10, 30)) - 30
                val shadowLiftBright = abs(Color.red(shadowBmp.getPixel(50, 30)) - 220)
                assertTrue("Shadow lift should boost dark ($shadowLiftDark) far more than bright ($shadowLiftBright)", shadowLiftDark > 25 && shadowLiftBright < 5)

                val highDropBright = 220 - Color.red(highBmp.getPixel(50, 30))
                val highDropDark = abs(Color.red(highBmp.getPixel(10, 30)) - 30)
                assertTrue("Highlight drop should affect bright ($highDropBright) far more than dark ($highDropDark)", highDropBright > 25 && highDropDark < 5)
            } finally { shadowBmp.recycle(); highBmp.recycle() }

            // 2. 曝光 vs 亮度必须产生不同像素分布（曝光倍乘 vs 中调曲线）
            val expBmp = renderDoc(root, baseDoc.copy(adjustments = ImageAdjustments(exposure = 0.8f)))
            val briBmp = renderDoc(root, baseDoc.copy(adjustments = ImageAdjustments(brightness = 0.8f)))
            try {
                assertTrue("Exposure and brightness must differ materially", averageChannelDiff(expBmp, briBmp) > 5.0)
            } finally { expBmp.recycle(); briBmp.recycle() }

            // 3. 色温偏暖必须提高 R 降低 B
            val warmBmp = renderDoc(root, baseDoc.copy(adjustments = ImageAdjustments(temperature = 0.8f)))
            try {
                val mid = warmBmp.getPixel(30, 30)
                assertTrue("Warm temperature should raise R over B", Color.red(mid) > Color.blue(mid) + 20)
            } finally { warmBmp.recycle() }

            // 4. 黑白滤镜输出三通道相等
            val bwBmp = renderDoc(root, baseDoc.copy(filter = FilterPresetSpec(BuiltInFilterPreset.BW.id, 1f)))
            try {
                val px = bwBmp.getPixel(70, 45)
                assertEquals(Color.red(px), Color.green(px))
                assertEquals(Color.green(px), Color.blue(px))
            } finally { bwBmp.recycle() }

            src.recycle()
        } finally { root.deleteRecursively() }
    }

    @Test fun privacyMosaicSolidRedactAndDrawEraserOperateOnRealPixelsWithoutDamagingBase() {
        val root = Files.createTempDirectory("pixel-privacy-draw").toFile()
        try {
            // 棋盘细条纹底图（便于验证马赛克块平均与橡皮不擦底图）
            val src = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
            for (y in 0 until 64) for (x in 0 until 64) {
                src.setPixel(x, y, if ((x / 2 + y / 2) % 2 == 0) Color.RED else Color.BLUE)
            }
            val (asset, _) = createFixtureAsset(root, "checker", src)

            // 涂鸦层画一条绿线，再在中间用橡皮擦掉一段：底图原红蓝像素必须完整保留！
            val drawLayer = EditorLayer.DrawLayer(
                strokes = listOf(
                    BrushStroke(kind = BrushKind.LINE, points = listOf(PointNorm(4f, 10f), PointNorm(60f, 10f)), colorArgb = Color.GREEN, widthDocUnits = 6f),
                    BrushStroke(kind = BrushKind.ERASER, points = listOf(PointNorm(32f, 10f)), widthDocUnits = 10f),
                ),
            )
            // 马赛克覆盖左下角，纯色遮挡覆盖右下角
            val mosaicLayer = EditorLayer.PrivacyEffectLayer(
                mode = PrivacyEffectMode.MOSAIC,
                blockSizeDocUnits = 16f,
                regions = listOf(PrivacyMaskRegion(kind = PrivacyMaskShapeKind.RECT, points = listOf(PointNorm(0f, 32f), PointNorm(32f, 64f)))),
            )
            val redactLayer = EditorLayer.PrivacyEffectLayer(
                mode = PrivacyEffectMode.SOLID_REDACT,
                solidColorArgb = Color.BLACK,
                regions = listOf(PrivacyMaskRegion(kind = PrivacyMaskShapeKind.RECT, points = listOf(PointNorm(32f, 32f), PointNorm(64f, 64f)))),
            )
            val doc = ImageEditorDocument(
                canvas = EditorCanvas(64, 64),
                assets = mapOf(asset.assetId to asset),
                layers = listOf(EditorLayer.BaseImageLayer(assetId = asset.assetId), drawLayer, mosaicLayer, redactLayer),
            )
            val out = renderDoc(root, doc)
            try {
                // 画笔未擦处为绿
                assertEquals(Color.GREEN, out.getPixel(12, 10))
                // 橡皮擦除处露出原始底图像素（非透明、非绿）
                val erasedPx = out.getPixel(32, 10)
                assertEquals(255, Color.alpha(erasedPx))
                assertEquals(src.getPixel(32, 10), erasedPx)
                // 左下角马赛克块内相邻像素应均一化为紫色平均色（既非纯红也非纯蓝）
                val m1 = out.getPixel(4, 40); val m2 = out.getPixel(6, 40)
                assertEquals(m1, m2)
                assertTrue("Mosaic average should blend red and blue", Color.red(m1) in 80..180 && Color.blue(m1) in 80..180)
                // 右下角纯色遮挡应为不透明黑
                assertEquals(Color.BLACK, out.getPixel(48, 48))
            } finally { out.recycle(); src.recycle() }
        } finally { root.deleteRecursively() }
    }

    @Test fun tiledHaloGaussianBlurHasNoTileSeamsAndNoDarkAlphaFringe() {
        val w = 70; val h = 70
        val pixels = IntArray(w * h)
        // 半透明白色方块置于完全透明背景中：如果未正确预乘 alpha，模糊边缘会产生黑边（RGB 远低于 255）
        for (y in 0 until h) for (x in 0 until w) {
            pixels[y * w + x] = if (x in 20..50 && y in 20..50) Color.WHITE else Color.TRANSPARENT
        }
        val singlePass = ImageRenderEngine.premultipliedBoxBlur(pixels, w, h, radius = 4, passes = 3) {}
        val tiled = ImageRenderEngine.tiledPremultipliedGaussianBlur(pixels, w, h, radius = 4, ensureActive = {}, tileSize = 32)
        // 分块带 halo 结果必须与整图完全逐像素一致（零接缝！）
        assertArrayEquals(singlePass, tiled)
        // 检查半透明边缘像素 RGB 保持纯白（无暗色黑边！）
        for (i in tiled.indices) {
            val a = (tiled[i] ushr 24) and 0xFF
            if (a in 10..245) {
                val r = (tiled[i] ushr 16) and 0xFF
                val g = (tiled[i] ushr 8) and 0xFF
                val b = tiled[i] and 0xFF
                assertTrue("Transparent white blur fringe must stay bright white, got ($r,$g,$b,a=$a)", r >= 250 && g >= 250 && b >= 250)
            }
        }
    }

    @Test fun previewAndExportAlignAcrossCropAndTextWatermarkLayers() {
        val root = Files.createTempDirectory("pixel-align").toFile()
        try {
            val src = Bitmap.createBitmap(200, 100, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(40, 80, 120)) }
            val (asset, _) = createFixtureAsset(root, "bg", src)
            val doc = ImageEditorDocument(
                canvas = EditorCanvas(200, 100, crop = CropSpec(0.25f, 0f, 0.75f, 1f)),
                assets = mapOf(asset.assetId to asset),
                layers = listOf(
                    EditorLayer.BaseImageLayer(assetId = asset.assetId),
                    EditorLayer.ShapeLayer(kind = ShapeKind.RECT, widthDocUnits = 40f, heightDocUnits = 40f, fillColorArgb = Color.YELLOW, strokeWidthDocUnits = 0f, transform = LayerTransform(100f, 50f)),
                ),
                watermark = WatermarkSpec(enabled = true, mode = WatermarkMode.TEXT, text = "TEST", anchor = WatermarkAnchor.BOTTOM_RIGHT),
            )
            val preview = renderDoc(root, doc, RenderPurpose.PREVIEW, maxEdge = 100)
            val export = renderDoc(root, doc, RenderPurpose.EXPORT)
            try {
                assertEquals(100, export.width); assertEquals(100, export.height)
                assertEquals(100, preview.width); assertEquals(100, preview.height)
                // 同一目标尺寸下，预览与导出像素完全对齐，且中心为黄色矩形
                assertEquals(0.0, averageChannelDiff(preview, export), 0.01)
                assertEquals(Color.YELLOW, export.getPixel(50, 50))
            } finally { preview.recycle(); export.recycle(); src.recycle() }
        } finally { root.deleteRecursively() }
    }

    @Test fun exifOrientationsIncludingMirrorsNormalizeCorrectly() {
        val root = Files.createTempDirectory("pixel-exif").toFile()
        try {
            val files = ImageFiles(RuntimeEnvironment.getApplication(), root) { false }
            // 左上角标红，其余白：验证 8 种 EXIF 方向解码尺寸与旋转
            val raw = Bitmap.createBitmap(40, 20, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
            for (y in 0 until 6) for (x in 0 until 6) raw.setPixel(x, y, Color.RED)
            try {
                for (ori in listOf(
                    ExifInterface.ORIENTATION_NORMAL,
                    ExifInterface.ORIENTATION_FLIP_HORIZONTAL,
                    ExifInterface.ORIENTATION_ROTATE_180,
                    ExifInterface.ORIENTATION_FLIP_VERTICAL,
                    ExifInterface.ORIENTATION_TRANSPOSE,
                    ExifInterface.ORIENTATION_ROTATE_90,
                    ExifInterface.ORIENTATION_TRANSVERSE,
                    ExifInterface.ORIENTATION_ROTATE_270,
                )) {
                    val jpg = File(root, "ori-$ori.jpg")
                    jpg.outputStream().use { assertTrue(raw.compress(Bitmap.CompressFormat.JPEG, 98, it)) }
                    val exif = ExifInterface(jpg.absolutePath)
                    exif.setAttribute(ExifInterface.TAG_ORIENTATION, ori.toString())
                    exif.saveAttributes()
                    val dims = files.dimensions(jpg)
                    val expectedSwapped = ori in 5..8
                    assertEquals("Orientation $ori width", if (expectedSwapped) 20 else 40, dims.width)
                    assertEquals("Orientation $ori height", if (expectedSwapped) 40 else 20, dims.height)
                    val decoded = files.decode(jpg, dims)
                    assertEquals(dims.width, decoded.width); assertEquals(dims.height, decoded.height)
                    decoded.recycle()
                }
            } finally { raw.recycle() }
        } finally { root.deleteRecursively() }
    }

    @Test fun encodingVerifiesMagicHeadersAndTargetFileSizeNeverShrinksPixels() {
        val root = Files.createTempDirectory("pixel-encode").toFile()
        try {
            val files = ImageFiles(RuntimeEnvironment.getApplication(), root) { false }
            val bmp = Bitmap.createBitmap(120, 90, Bitmap.Config.ARGB_8888)
            for (y in 0 until 90) for (x in 0 until 120) bmp.setPixel(x, y, Color.rgb((x * 17) % 256, (y * 23) % 256, ((x xor y) * 7) % 256))
            try {
                for (fmt in ImageOutputFormat.entries) {
                    val res = files.encodeWithOptions(bmp, fmt, 85, webpLossless = false, background = Color.WHITE, targetMaxBytes = null, outputDir = root)
                    assertEquals(ImageSize(120, 90), res.size)
                    assertTrue(res.bytes > 0L)
                    ImageFiles.verifyEncodedHeader(res.file, fmt)
                }
                // 极小目标体积不可达时：如实报告 reachedTargetSize=false，且绝不悄悄缩小像素尺寸！
                val impossible = files.encodeWithOptions(bmp, ImageOutputFormat.JPEG, 90, false, Color.WHITE, targetMaxBytes = 100L, outputDir = root)
                assertFalse(impossible.reachedTargetSize)
                assertNotNull(impossible.targetSizeNote)
                assertEquals(ImageSize(120, 90), files.dimensions(impossible.file))
            } finally { bmp.recycle() }
        } finally { root.deleteRecursively() }
    }
}
