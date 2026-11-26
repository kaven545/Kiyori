package com.kiyori.data.imageprocessing

import android.content.ContentValues
import android.content.Context
import android.graphics.*
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.CancellationException

internal data class WorkbenchImage(val id: String, val file: File, val name: String, val size: ImageSize, val bytes: Long)
internal data class ImageProduct(val file: File, val size: ImageSize, val format: ImageOutputFormat, val sourceBytes: Long, val label: String)

internal data class ImageFileMetadata(
    val formatName: String,
    val size: ImageSize,
    val bytes: Long,
    val sha256: String,
    val hasAlpha: Boolean,
    val isAnimated: Boolean,
    val colorSpaceName: String,
    val orientation: Int,
)

internal data class EncodedImageResult(
    val file: File,
    val size: ImageSize,
    val format: ImageOutputFormat,
    val bytes: Long,
    val effectiveQuality: Int,
    val reachedTargetSize: Boolean,
    val targetSizeNote: String? = null,
)

/** 只写本次会话/受管副本；所有 SAF/相册输出都在成功写完后才发布。 */
internal class ImageFiles(private val context: Context, val root: File, private val cancelled: () -> Boolean) {
    fun checkCancelled() { if (cancelled() || Thread.currentThread().isInterrupted) throw CancellationException("已取消") }

    fun import(uri: Uri): WorkbenchImage {
        require(uri.scheme == "content") { "请选择系统文件选择器中的图片。" }
        val id = UUID.randomUUID().toString()
        val output = File(root, "$id.input")
        try {
            val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            }?.take(120)?.ifBlank { null } ?: "图片"
            context.contentResolver.openInputStream(uri).use { input ->
                requireNotNull(input) { "无法读取所选图片，请确认文件存在且未撤销读取授权。" }
                copyStreamBounded(input, output)
            }
            val size = dimensions(output).checked(128_000_000)
            return WorkbenchImage(id, output, name, size, output.length())
        } catch (failure: Throwable) { output.delete(); throw failure }
    }

    /** 仅用于内置文件管理/图库受信任路径，不放宽外部 import(uri) 的 content:// 约束。 */
    fun importTrustedInternalFile(sourceFile: File, displayName: String? = null, targetDir: File = root): WorkbenchImage {
        checkCancelled()
        require(sourceFile.isFile && sourceFile.canRead()) { "原图片文件不存在或不可读取。" }
        require(!Files.isSymbolicLink(sourceFile.toPath())) { "不支持通过符号链接导入图片。" }
        targetDir.mkdirs()
        val id = UUID.randomUUID().toString()
        val output = File(targetDir, "$id.input")
        try {
            sourceFile.inputStream().use { input -> copyStreamBounded(input, output) }
            val size = dimensions(output).checked(128_000_000)
            val name = (displayName?.takeIf { it.isNotBlank() } ?: sourceFile.name).take(120)
            return WorkbenchImage(id, output, name, size, output.length())
        } catch (failure: Throwable) { output.delete(); throw failure }
    }

    fun importAsset(uri: Uri, assetsDir: File): EditorAsset {
        require(uri.scheme == "content") { "请选择系统文件选择器中的图片。" }
        assetsDir.mkdirs()
        val id = "asset-${UUID.randomUUID()}"
        val file = File(assetsDir, "$id.img")
        try {
            val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            }?.take(120)?.ifBlank { null } ?: "图片"
            context.contentResolver.openInputStream(uri).use { input ->
                requireNotNull(input) { "无法读取所选图片，可能已被删除、云端未下载或授权已撤销。" }
                copyStreamBounded(input, file)
            }
            val meta = inspectImageFile(file)
            return EditorAsset(
                assetId = id,
                relativePath = file.name,
                displayName = name,
                width = meta.size.width,
                height = meta.size.height,
                sourceFormat = meta.formatName,
                bytes = meta.bytes,
                sha256 = meta.sha256,
                hasAlpha = meta.hasAlpha,
                isAnimatedSource = meta.isAnimated,
                colorSpaceName = meta.colorSpaceName,
            )
        } catch (failure: Throwable) { file.delete(); throw failure }
    }

    fun importTrustedInternalAsset(sourceFile: File, displayName: String?, assetsDir: File): EditorAsset {
        checkCancelled()
        require(sourceFile.isFile && sourceFile.canRead()) { "原图片文件不存在或不可读取。" }
        require(!Files.isSymbolicLink(sourceFile.toPath())) { "不支持通过符号链接导入图片。" }
        assetsDir.mkdirs()
        val id = "asset-${UUID.randomUUID()}"
        val file = File(assetsDir, "$id.img")
        try {
            sourceFile.inputStream().use { input -> copyStreamBounded(input, file) }
            val meta = inspectImageFile(file)
            return EditorAsset(
                assetId = id,
                relativePath = file.name,
                displayName = (displayName?.takeIf { it.isNotBlank() } ?: sourceFile.name).take(120),
                width = meta.size.width,
                height = meta.size.height,
                sourceFormat = meta.formatName,
                bytes = meta.bytes,
                sha256 = meta.sha256,
                hasAlpha = meta.hasAlpha,
                isAnimatedSource = meta.isAnimated,
                colorSpaceName = meta.colorSpaceName,
            )
        } catch (failure: Throwable) { file.delete(); throw failure }
    }

    fun registerDerivedAsset(sourceFile: File, displayName: String, assetsDir: File, sourceAssetId: String?, isDerivedFromAi: Boolean): EditorAsset {
        checkCancelled()
        assetsDir.mkdirs()
        val id = "asset-${UUID.randomUUID()}"
        val dest = File(assetsDir, "$id.png")
        try {
            sourceFile.inputStream().use { input -> copyStreamBounded(input, dest) }
            val meta = inspectImageFile(dest)
            return EditorAsset(
                assetId = id,
                relativePath = dest.name,
                displayName = displayName.take(120),
                width = meta.size.width,
                height = meta.size.height,
                sourceFormat = meta.formatName,
                bytes = meta.bytes,
                sha256 = meta.sha256,
                hasAlpha = meta.hasAlpha,
                isAnimatedSource = false,
                colorSpaceName = meta.colorSpaceName,
                isDerivedFromAi = isDerivedFromAi,
                sourceAssetId = sourceAssetId,
            )
        } catch (failure: Throwable) { dest.delete(); throw failure }
    }

    private fun copyStreamBounded(input: java.io.InputStream, output: File) {
        output.outputStream().use { target ->
            val buffer = ByteArray(128 * 1024)
            var total = 0L
            while (true) {
                checkCancelled()
                val count = input.read(buffer)
                if (count < 0) break
                total += count
                require(total <= 200L * 1024 * 1024) { "单张图片不能超过 200 MiB。" }
                target.write(buffer, 0, count)
            }
            require(total > 0L) { "所选图片文件为空（0 字节）。" }
        }
    }

    fun inspectImageFile(file: File): ImageFileMetadata {
        checkCancelled()
        require(file.isFile && file.length() > 0L) { "图片文件不存在或为空。" }
        val header = ByteArray(64)
        val readCount = file.inputStream().use { it.read(header) }.coerceAtLeast(0)
        val formatInfo = detectMagicFormat(header, readCount, file)
        val size = dimensions(file).checked(128_000_000)
        val ori = orientation(file)
        val sha256 = sha256(file)
        val hasAlpha = formatInfo.first in setOf("PNG", "WebP", "GIF", "AVIF", "HEIF")
        return ImageFileMetadata(
            formatName = formatInfo.first,
            size = size,
            bytes = file.length(),
            sha256 = sha256,
            hasAlpha = hasAlpha,
            isAnimated = formatInfo.second,
            colorSpaceName = "sRGB",
            orientation = ori,
        )
    }

    fun dimensions(file: File): ImageSize {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        file.inputStream().use { BitmapFactory.decodeStream(it, null, options) }
        require(options.outWidth > 0 && options.outHeight > 0) { "无法解码此图片，请选择有效的 JPEG、PNG、WebP 或设备支持的静态图片。" }
        val rotated = orientation(file) in 5..8
        return if (rotated) ImageSize(options.outHeight, options.outWidth) else ImageSize(options.outWidth, options.outHeight)
    }

    fun orientation(file: File): Int = try {
        file.inputStream().use { ExifInterface(it) }.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
    } catch (_: Exception) {
        ExifInterface.ORIENTATION_NORMAL
    }

    fun decode(file: File, target: ImageSize): Bitmap {
        checkCancelled(); target.checked()
        memory(target.pixels * 12)
        // 先按目标采样，再校正 EXIF 和精确缩放；所有支持系统共用同一像素与内存约束。
        val original = dimensions(file)
        val opts = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inPreferredColorSpace = ColorSpace.get(ColorSpace.Named.SRGB)
            inSampleSize = 1
            while (original.width / (inSampleSize * 2) >= target.width && original.height / (inSampleSize * 2) >= target.height) {
                inSampleSize *= 2
            }
        }
        memory(original.pixels / opts.inSampleSize.coerceAtLeast(1).let { it.toLong() * it } * 12)
        val decoded = requireNotNull(file.inputStream().use { BitmapFactory.decodeStream(it, null, opts) }) { "图片解码失败。" }
        var current = decoded
        try {
            val ori = orientation(file)
            if (ori != ExifInterface.ORIENTATION_NORMAL && ori != ExifInterface.ORIENTATION_UNDEFINED) {
                val matrix = Matrix().apply {
                    when (ori) {
                        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> setScale(-1f, 1f)
                        ExifInterface.ORIENTATION_ROTATE_180 -> setRotate(180f)
                        ExifInterface.ORIENTATION_FLIP_VERTICAL -> setScale(1f, -1f)
                        ExifInterface.ORIENTATION_TRANSPOSE -> { setRotate(90f); postScale(-1f, 1f) }
                        ExifInterface.ORIENTATION_ROTATE_90 -> setRotate(90f)
                        ExifInterface.ORIENTATION_TRANSVERSE -> { setRotate(-90f); postScale(-1f, 1f) }
                        ExifInterface.ORIENTATION_ROTATE_270 -> setRotate(-90f)
                    }
                }
                val oriented = Bitmap.createBitmap(current, 0, 0, current.width, current.height, matrix, true)
                if (oriented !== current) { current.recycle(); current = oriented }
            }
            checkCancelled()
            if (current.width == target.width && current.height == target.height) {
                return current
            }
            val scaled = Bitmap.createScaledBitmap(current, target.width, target.height, true)
            if (scaled !== current) current.recycle()
            return scaled
        } catch (failure: Throwable) { if (!current.isRecycled) current.recycle(); throw failure }
    }

    /**
     * 区域原像素解码（用于超大图小区域裁剪，避免先整图降采样再放大丢细节，F09）。
     * 坐标系为 EXIF 归一后的源图像像素坐标 `[0..width, 0..height]`。
     * 当无法使用 BitmapRegionDecoder（如非常规编码或带 EXIF 旋转且需全图校正）时返回 null，交由调用方走受控回退。
     */
    fun decodeRegionIfSupported(file: File, orientedRegion: Rect, target: ImageSize): Bitmap? {
        checkCancelled()
        target.checked()
        val ori = orientation(file)
        if (ori != ExifInterface.ORIENTATION_NORMAL && ori != ExifInterface.ORIENTATION_UNDEFINED) {
            return null
        }
        val original = dimensions(file)
        val clamped = Rect(
            orientedRegion.left.coerceIn(0, (original.width - 1).coerceAtLeast(0)),
            orientedRegion.top.coerceIn(0, (original.height - 1).coerceAtLeast(0)),
            orientedRegion.right.coerceIn(1, original.width.coerceAtLeast(1)),
            orientedRegion.bottom.coerceIn(1, original.height.coerceAtLeast(1)),
        )
        if (clamped.width() <= 0 || clamped.height() <= 0) return null
        val decoder = try {
            if (Build.VERSION.SDK_INT >= 31) BitmapRegionDecoder.newInstance(file.absolutePath)
            else @Suppress("DEPRECATION") BitmapRegionDecoder.newInstance(file.absolutePath, false)
        } catch (_: Exception) {
            null
        } ?: return null

        return try {
            val opts = BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.ARGB_8888
                inPreferredColorSpace = ColorSpace.get(ColorSpace.Named.SRGB)
                inSampleSize = 1
                while (clamped.width() / (inSampleSize * 2) >= target.width &&
                    clamped.height() / (inSampleSize * 2) >= target.height
                ) {
                    inSampleSize *= 2
                }
            }
            val regionPixels = (clamped.width().toLong() * clamped.height()) / (opts.inSampleSize.toLong() * opts.inSampleSize)
            memory(regionPixels * 8L + target.pixels * 8L)
            val decoded = decoder.decodeRegion(clamped, opts) ?: return null
            checkCancelled()
            if (decoded.width == target.width && decoded.height == target.height) {
                decoded
            } else {
                try {
                    val scaled = Bitmap.createScaledBitmap(decoded, target.width, target.height, true)
                    if (scaled !== decoded) decoded.recycle()
                    scaled
                } catch (err: Throwable) {
                    if (!decoded.isRecycled) decoded.recycle()
                    throw err
                }
            }
        } finally {
            runCatching { decoder.recycle() }
        }
    }

    /** 向用户选择的 SAF 目录树创建并写入文件（供 Android 26–28 及自定义目录批量导出使用，F31）。 */
    fun writeToDocumentTree(treeUri: Uri, sourceFile: File, displayName: String, mimeType: String): Uri {
        checkCancelled()
        val parentDocId = android.provider.DocumentsContract.getTreeDocumentId(treeUri)
        val parentUri = android.provider.DocumentsContract.buildDocumentUriUsingTree(treeUri, parentDocId)
        val createdUri = requireNotNull(
            android.provider.DocumentsContract.createDocument(context.contentResolver, parentUri, mimeType, displayName),
        ) { "无法在所选目录创建文件（$displayName），请检查目录写入权限。" }
        try {
            writeFileToUri(sourceFile, createdUri)
            return createdUri
        } catch (failure: Throwable) {
            runCatching { android.provider.DocumentsContract.deleteDocument(context.contentResolver, createdUri) }
            throw failure
        }
    }

    fun memory(required: Long) {
        val runtime = Runtime.getRuntime()
        val available = runtime.maxMemory() - (runtime.totalMemory() - runtime.freeMemory())
        require(required + 24L * 1024 * 1024 < available) { "当前可用内存不足，请降低输出像素或减少图片后重试。" }
        require(root.usableSpace > required + 16L * 1024 * 1024) { "存储空间不足，请释放空间后重试。" }
    }

    fun encode(bitmap: Bitmap, format: ImageOutputFormat, quality: Int, background: Int): File =
        encodeWithOptions(bitmap, format, quality, webpLossless = false, background = background, targetMaxBytes = null, outputDir = root).file

    fun encodeWithOptions(
        bitmap: Bitmap,
        format: ImageOutputFormat,
        quality: Int,
        webpLossless: Boolean,
        background: Int,
        targetMaxBytes: Long?,
        outputDir: File = root,
        onProgress: ((String) -> Unit)? = null,
    ): EncodedImageResult {
        checkCancelled()
        require(quality in 1..100) { "图像品质必须在 1–100 之间。" }
        outputDir.mkdirs()

        val effectiveLossless = format == ImageOutputFormat.PNG || (format == ImageOutputFormat.WEBP && webpLossless && Build.VERSION.SDK_INT >= 30)
        if (targetMaxBytes == null || effectiveLossless) {
            val file = encodeSinglePass(bitmap, format, if (effectiveLossless) 100 else quality, webpLossless, background, outputDir)
            verifyEncodedHeader(file, format)
            val len = file.length()
            val reached = targetMaxBytes == null || len <= targetMaxBytes
            val note = if (targetMaxBytes != null && !reached) "无损格式无法通过品质压缩至目标体积，实际输出为 ${len} 字节。" else null
            return EncodedImageResult(file, ImageSize(bitmap.width, bitmap.height), format, len, if (effectiveLossless) 100 else quality, reached, note)
        }

        // 有目标体积限制：有限二分搜索品质 [10..quality]，绝不悄悄减小像素尺寸！
        var bestFile: File? = null
        var bestQuality = quality
        var bestBytes = Long.MAX_VALUE
        var low = 10
        var high = quality.coerceAtLeast(10)

        // 先尝试请求品质
        onProgress?.invoke("目标体积试编码（品质 $high%）…")
        val initialFile = encodeSinglePass(bitmap, format, high, false, background, outputDir)
        verifyEncodedHeader(initialFile, format)
        val initialLen = initialFile.length()
        if (initialLen <= targetMaxBytes) {
            return EncodedImageResult(initialFile, ImageSize(bitmap.width, bitmap.height), format, initialLen, high, true)
        }
        bestFile = initialFile
        bestBytes = initialLen
        bestQuality = high

        var smallestMeetingFile: File? = null
        var smallestMeetingQuality = low
        var smallestMeetingBytes = Long.MAX_VALUE

        try {
            var iteration = 0
            while (low <= high && iteration < 7) {
                checkCancelled()
                iteration++
                val mid = (low + high) / 2
                onProgress?.invoke("目标体积优化第 $iteration 次（品质 $mid%）…")
                val candidate = encodeSinglePass(bitmap, format, mid, false, background, outputDir)
                verifyEncodedHeader(candidate, format)
                val len = candidate.length()
                if (len <= targetMaxBytes) {
                    smallestMeetingFile?.delete()
                    smallestMeetingFile = candidate
                    smallestMeetingQuality = mid
                    smallestMeetingBytes = len
                    low = mid + 1
                } else {
                    if (len < bestBytes) {
                        bestFile?.delete()
                        bestFile = candidate
                        bestBytes = len
                        bestQuality = mid
                    } else {
                        candidate.delete()
                    }
                    high = mid - 1
                }
            }
            return if (smallestMeetingFile != null) {
                bestFile?.delete()
                EncodedImageResult(smallestMeetingFile, ImageSize(bitmap.width, bitmap.height), format, smallestMeetingBytes, smallestMeetingQuality, true)
            } else {
                val chosen = requireNotNull(bestFile)
                EncodedImageResult(
                    file = chosen,
                    size = ImageSize(bitmap.width, bitmap.height),
                    format = format,
                    bytes = bestBytes,
                    effectiveQuality = bestQuality,
                    reachedTargetSize = false,
                    targetSizeNote = "当前像素尺寸在最低品质（$bestQuality%）下仍为 $bestBytes 字节，未能达到目标上限（$targetMaxBytes 字节）；已保留最小体积结果且未擅自缩小像素。",
                )
            }
        } catch (failure: Throwable) {
            bestFile?.delete()
            smallestMeetingFile?.delete()
            throw failure
        }
    }

    private fun encodeSinglePass(
        bitmap: Bitmap,
        format: ImageOutputFormat,
        quality: Int,
        webpLossless: Boolean,
        background: Int,
        outputDir: File,
    ): File {
        checkCancelled()
        val file = File(outputDir, "${UUID.randomUUID()}.${format.extension}")
        var flatten: Bitmap? = null
        try {
            // JPEG 没有透明通道，明确按所选底色合成，防止透明区域变黑。
            val encoded = if (format == ImageOutputFormat.JPEG && bitmap.hasAlpha()) {
                memory(bitmap.width.toLong() * bitmap.height * 8)
                Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888).also {
                    flatten = it
                    Canvas(it).apply {
                        drawColor(if (background == Color.TRANSPARENT) Color.WHITE else background or 0xff000000.toInt())
                        drawBitmap(bitmap, 0f, 0f, null)
                    }
                }
            } else bitmap
            val codec = when (format) {
                ImageOutputFormat.JPEG -> Bitmap.CompressFormat.JPEG
                ImageOutputFormat.PNG -> Bitmap.CompressFormat.PNG
                ImageOutputFormat.WEBP -> when {
                    Build.VERSION.SDK_INT >= 30 && webpLossless -> Bitmap.CompressFormat.WEBP_LOSSLESS
                    Build.VERSION.SDK_INT >= 30 -> Bitmap.CompressFormat.WEBP_LOSSY
                    else -> @Suppress("DEPRECATION") Bitmap.CompressFormat.WEBP
                }
            }
            file.outputStream().use { check(encoded.compress(codec, quality, it)) { "图片编码失败。" } }
            checkCancelled()
            require(file.length() > 0) { "图片编码结果为空。" }
            return file
        } catch (failure: Throwable) { file.delete(); throw failure } finally { flatten?.recycle() }
    }

    fun compress(input: WorkbenchImage, size: ImageSize, format: ImageOutputFormat, quality: Int, background: Int): ImageProduct {
        size.checked(); val bitmap = decode(input.file, size)
        return try { ImageProduct(encode(bitmap, format, quality, background), size, format, input.bytes, input.name) }
        finally { bitmap.recycle() }
    }

    fun stitch(inputs: List<WorkbenchImage>, direction: StitchDirection, uniform: Boolean, gap: Int, margin: Int,
        background: Int, format: ImageOutputFormat, quality: Int, progress: (Int) -> Unit): ImageProduct {
        val plan = ImageGeometry.stitch(inputs.map { it.size }, direction, uniform, gap, margin)
        memory(plan.size.pixels * 8 + plan.placements.maxOf { it.size.pixels } * 12)
        val bitmap = Bitmap.createBitmap(plan.size.width, plan.size.height, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bitmap); canvas.drawColor(background)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            inputs.zip(plan.placements).forEachIndexed { index, (input, position) ->
                checkCancelled(); val image = decode(input.file, position.size)
                try { canvas.drawBitmap(image, position.x.toFloat(), position.y.toFloat(), paint) } finally { image.recycle() }
                progress(index + 1)
            }
            return ImageProduct(encode(bitmap, format, quality, background), plan.size, format, inputs.sumOf { it.bytes }, "拼接图片")
        } finally { bitmap.recycle() }
    }

    fun save(product: ImageProduct, customName: String? = null): Uri {
        require(Build.VERSION.SDK_INT >= 29) { "此系统请使用“另存为”选择导出位置。" }
        checkCancelled()
        val safeBase = customName?.trim()?.replace(Regex("""[\\/:*?"<>|\u0000-\u001F]"""), "_")?.take(64)?.ifBlank { null }
        val displayName = if (safeBase != null) "${safeBase}.${product.format.extension}"
        else "Kiyori_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}.${product.format.extension}"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Images.Media.MIME_TYPE, product.format.mime)
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Kiyori/Images")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = requireNotNull(context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)) { "无法创建相册图片。" }
        try {
            write(product, uri); checkCancelled()
            require(context.contentResolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null) == 1) { "无法发布相册图片。" }
            return uri
        } catch (failure: Throwable) {
            if (context.contentResolver.delete(uri, null, null) != 1) throw IllegalStateException("导出失败，未完成的相册文件无法清理。", failure)
            throw failure
        }
    }

    fun write(product: ImageProduct, uri: Uri) {
        writeFileToUri(product.file, uri)
    }

    /** 写入到外部调用方已有文档（如 EXTRA_OUTPUT）：失败时不删除非本应用新建的外部 URI。 */
    fun writeFileToUri(file: File, uri: Uri) {
        context.contentResolver.openOutputStream(uri, "wt").use { output ->
            requireNotNull(output) { "无法打开导出位置，请检查写入权限或可用空间。" }
            file.inputStream().use { input ->
                val buffer = ByteArray(128 * 1024)
                var written = 0L
                while (true) {
                    checkCancelled()
                    val count = input.read(buffer)
                    if (count < 0) break
                    output.write(buffer, 0, count)
                    written += count
                }
                require(written == file.length()) { "文件写入不完整（已写 $written / ${file.length()} 字节）。" }
            }
            output.flush()
            checkCancelled()
        }
    }

    companion object {
        private val NON_SENSITIVE_EXIF_TAGS = listOf(
            ExifInterface.TAG_MAKE,
            ExifInterface.TAG_MODEL,
            ExifInterface.TAG_DATETIME,
            ExifInterface.TAG_DATETIME_ORIGINAL,
            ExifInterface.TAG_EXPOSURE_TIME,
            ExifInterface.TAG_F_NUMBER,
            ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY,
            ExifInterface.TAG_FOCAL_LENGTH,
            ExifInterface.TAG_WHITE_BALANCE,
            ExifInterface.TAG_FLASH,
        )

        /** 仅在用户明确选择保留非敏感拍摄信息且输出为 JPEG 时，按白名单复制，不复制 GPS，并更新方向与尺寸。 */
        fun copyNonSensitiveExif(sourceFile: File, targetJpegFile: File, outWidth: Int, outHeight: Int) {
            if (!sourceFile.isFile || !targetJpegFile.isFile) return
            runCatching {
                val src = ExifInterface(sourceFile.absolutePath)
                val dst = ExifInterface(targetJpegFile.absolutePath)
                NON_SENSITIVE_EXIF_TAGS.forEach { tag ->
                    src.getAttribute(tag)?.let { dst.setAttribute(tag, it) }
                }
                dst.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
                dst.setAttribute(ExifInterface.TAG_IMAGE_WIDTH, outWidth.toString())
                dst.setAttribute(ExifInterface.TAG_IMAGE_LENGTH, outHeight.toString())
                dst.saveAttributes()
            }
        }

        /** 核验实际编码文件头与目标格式一致，不依赖扩展名。 */
        fun verifyEncodedHeader(file: File, format: ImageOutputFormat) {
            val header = ByteArray(16)
            val count = file.inputStream().use { it.read(header) }
            val ok = when (format) {
                ImageOutputFormat.JPEG -> count >= 3 && header[0] == 0xFF.toByte() && header[1] == 0xD8.toByte() && header[2] == 0xFF.toByte()
                ImageOutputFormat.PNG -> count >= 8 && header[0] == 0x89.toByte() && header[1] == 0x50.toByte() && header[2] == 0x4E.toByte() && header[3] == 0x47.toByte()
                ImageOutputFormat.WEBP -> count >= 12 &&
                    header[0] == 'R'.code.toByte() && header[1] == 'I'.code.toByte() && header[2] == 'F'.code.toByte() && header[3] == 'F'.code.toByte() &&
                    header[8] == 'W'.code.toByte() && header[9] == 'E'.code.toByte() && header[10] == 'B'.code.toByte() && header[11] == 'P'.code.toByte()
            }
            check(ok) { "编码输出文件头与目标格式（${format.title}）不符。" }
        }

        fun detectMagicFormat(header: ByteArray, length: Int, file: File): Pair<String, Boolean> {
            if (length >= 3 && header[0] == 0xFF.toByte() && header[1] == 0xD8.toByte() && header[2] == 0xFF.toByte()) {
                return "JPEG" to false
            }
            if (length >= 8 && header[0] == 0x89.toByte() && header[1] == 0x50.toByte() && header[2] == 0x4E.toByte() && header[3] == 0x47.toByte()) {
                return "PNG" to false
            }
            if (length >= 12 &&
                header[0] == 'R'.code.toByte() && header[1] == 'I'.code.toByte() && header[2] == 'F'.code.toByte() && header[3] == 'F'.code.toByte() &&
                header[8] == 'W'.code.toByte() && header[9] == 'E'.code.toByte() && header[10] == 'B'.code.toByte() && header[11] == 'P'.code.toByte()
            ) {
                val animated = length >= 21 &&
                    header[12] == 'V'.code.toByte() && header[13] == 'P'.code.toByte() && header[14] == '8'.code.toByte() && header[15] == 'X'.code.toByte() &&
                    (header[20].toInt() and 0x02) != 0
                return "WebP" to animated
            }
            if (length >= 6 &&
                header[0] == 'G'.code.toByte() && header[1] == 'I'.code.toByte() && header[2] == 'F'.code.toByte() && header[3] == '8'.code.toByte()
            ) {
                // 检测 GIF 多帧（粗检 Graphic Control Extension 次数 > 1）；
                // 不能使用 InputStream.readNBytes(int)（Android API 33+，minSdk=26 且不在 desugar 范围）。
                val animated = runCatching {
                    val sample = ByteArray(65536)
                    var totalRead = 0
                    file.inputStream().use { input ->
                        while (totalRead < sample.size) {
                            val n = input.read(sample, totalRead, sample.size - totalRead)
                            if (n <= 0) break
                            totalRead += n
                        }
                    }
                    var gceCount = 0
                    for (i in 0 until totalRead - 2) {
                        if (sample[i] == 0x21.toByte() && sample[i + 1] == 0xF9.toByte() && sample[i + 2] == 0x04.toByte()) {
                            gceCount++
                            if (gceCount > 1) return@runCatching true
                        }
                    }
                    false
                }.getOrDefault(false)
                return "GIF" to animated
            }
            if (length >= 12 &&
                header[4] == 'f'.code.toByte() && header[5] == 't'.code.toByte() && header[6] == 'y'.code.toByte() && header[7] == 'p'.code.toByte()
            ) {
                val brand = String(header, 8, 4, Charsets.US_ASCII)
                return when {
                    brand.startsWith("avi") -> "AVIF" to (brand == "avis")
                    brand.startsWith("hei") || brand.startsWith("mif") || brand.startsWith("msf") -> "HEIF" to (brand == "msf1")
                    else -> "IMAGE" to false
                }
            }
            return "IMAGE" to false
        }

        fun sha256(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    digest.update(buf, 0, n)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }

        /** 清理过期的分享副本（仅删除受管分享目录中的陈旧文件，绝不立即删掉刚刚交给外部应用的文件）。 */
        fun cleanupExpiredShareCopies(shareDir: File, maxAgeMs: Long = 24L * 60L * 60L * 1000L) {
            if (!shareDir.isDirectory) return
            val cutoff = System.currentTimeMillis() - maxAgeMs
            shareDir.listFiles()?.forEach { file ->
                if (file.isFile && !Files.isSymbolicLink(file.toPath()) && file.lastModified() < cutoff) {
                    file.delete()
                }
            }
        }
    }
}
