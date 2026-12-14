package com.kiyori.platform.util

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface
import android.util.Base64
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import org.json.JSONObject

enum class ImageOutputFormat {
    PNG,
    JPEG,
    AUTO
}

data class ImageRegistrationOptions(
    val scalePercent: Int? = null,
    val outputFormat: ImageOutputFormat = ImageOutputFormat.AUTO,
    val jpegQuality: Int? = null,
    val normalizeExif: Boolean = true,
    val maxLongEdge: Int? = null
)

internal data class ImageDecodePlan(
    val inSampleSize: Int,
    val targetWidth: Int,
    val targetHeight: Int,
)

internal data class ImageDimensions(val width: Int, val height: Int)

/** 选择解码期降采样倍数：解码后的长边不得小于目标长边，避免把最终图再放大。 */
internal fun calculateImageSampleSize(
    sourceWidth: Int,
    sourceHeight: Int,
    targetLongEdge: Int,
): Int {
    if (sourceWidth <= 0 || sourceHeight <= 0 || targetLongEdge <= 0) return 1
    val sourceLongEdge = maxOf(sourceWidth, sourceHeight).toLong()
    val target = targetLongEdge.toLong()
    var sample = 1
    while (sample < (1 shl 30) && sourceLongEdge / (sample * 2L) >= target) {
        sample *= 2
    }
    return sample
}

/** 与旧全尺寸解码后的 scalePercent + maxLongEdge 缩放公式保持完全一致的最终尺寸。 */
internal fun computeImageRegistrationDimensions(
    sourceWidth: Int,
    sourceHeight: Int,
    scalePercent: Int,
    maxLongEdge: Int?,
): ImageDimensions {
    require(sourceWidth > 0 && sourceHeight > 0) { "Source dimensions must be positive" }
    val percent = scalePercent.coerceIn(1, 100)
    val widthAfterScale = (sourceWidth * percent / 100f).toInt().coerceAtLeast(1)
    val heightAfterScale = (sourceHeight * percent / 100f).toInt().coerceAtLeast(1)
    val limit = maxLongEdge?.takeIf { it > 0 } ?: return ImageDimensions(widthAfterScale, heightAfterScale)
    val currentLongEdge = maxOf(widthAfterScale, heightAfterScale)
    if (currentLongEdge <= limit) return ImageDimensions(widthAfterScale, heightAfterScale)
    val scale = limit.toFloat() / currentLongEdge.toFloat()
    return ImageDimensions(
        (widthAfterScale * scale).toInt().coerceAtLeast(1),
        (heightAfterScale * scale).toInt().coerceAtLeast(1),
    )
}

internal fun planImageDecode(
    sourceWidth: Int,
    sourceHeight: Int,
    scalePercent: Int,
    maxLongEdge: Int?,
): ImageDecodePlan? {
    if (sourceWidth <= 0 || sourceHeight <= 0) return null
    val dimensions = computeImageRegistrationDimensions(sourceWidth, sourceHeight, scalePercent, maxLongEdge)
    return ImageDecodePlan(
        inSampleSize = calculateImageSampleSize(
            sourceWidth = sourceWidth,
            sourceHeight = sourceHeight,
            targetLongEdge = maxOf(dimensions.width, dimensions.height),
        ),
        targetWidth = dimensions.width,
        targetHeight = dimensions.height,
    )
}

/**
 * 全局图片池管理器
 * 支持内存缓存和本地持久化缓存，使用LRU策略。
 *
 * 图片在注册入池时会被统一解码、方向归一、缩放、格式转换，
 * 池中仅保存最终发送用的唯一标准图。
 */
object ImagePoolManager {
    private const val TAG = "ImagePoolManager"
    private const val DEFAULT_SCALE_PERCENT = 100
    private const val DEFAULT_JPEG_QUALITY = 85
    private const val DEFAULT_MAX_LONG_EDGE = 2048

    private val DEFAULT_REGISTRATION_OPTIONS =
        ImageRegistrationOptions(
            scalePercent = DEFAULT_SCALE_PERCENT,
            outputFormat = ImageOutputFormat.AUTO,
            jpegQuality = DEFAULT_JPEG_QUALITY,
            normalizeExif = true,
            maxLongEdge = DEFAULT_MAX_LONG_EDGE
        )

    private const val DEFAULT_MAX_MEMORY_BYTES = 24L * 1024L * 1024L
    private const val DEFAULT_MAX_DISK_ENTRIES = 256
    private const val DEFAULT_MAX_DISK_BYTES = 256L * 1024L * 1024L

    var maxPoolSize = 20
        set(value) {
            if (value > 0) {
                field = value
                AppLogger.d(TAG, "池子大小限制已更新为: $value")
            }
        }

    /** 磁盘池容量与内存 LRU 上限解耦：内存仍按 maxPoolSize/maxMemoryBytes 淘汰，磁盘按条目与字节双重封顶。 */
    var maxDiskEntries: Int = DEFAULT_MAX_DISK_ENTRIES
        set(value) {
            if (value > 0) field = value
        }

    var maxDiskBytes: Long = DEFAULT_MAX_DISK_BYTES
        set(value) {
            if (value > 0L) field = value
        }

    /** 内存缓存总字节预算（按 Base64 字符估算）；仅淘汰内存副本，绝不删除仍在磁盘上的历史池 ID。 */
    var maxMemoryBytes: Long = DEFAULT_MAX_MEMORY_BYTES
        set(value) {
            if (value > 0L) {
                field = value
                synchronized(this) { enforceMemoryBudgetLocked() }
            }
        }

    private var currentMemoryBytes: Long = 0L

    private var cacheDir: File? = null
    private val cacheIdPattern = Regex("[A-Za-z0-9_-]{1,128}")
    /** 已确认 MIME 与真实编码一致的当前内存条目；避免每次 getImage 都 Base64 解码。 */
    private val mimeNormalizedIds = HashSet<String>()

    data class ImageData(
        val base64: String,
        val mimeType: String,
        val width: Int,
        val height: Int
    )

    private data class ResolvedRegistrationOptions(
        val scalePercent: Int,
        val outputFormat: ImageOutputFormat,
        val jpegQuality: Int,
        val normalizeExif: Boolean,
        val maxLongEdge: Int?
    )

    private data class NormalizedBase64Input(
        val base64: String,
        val mimeType: String
    )

    private val imagePool = LinkedHashMap<String, ImageData>(16, 0.75f, true)

    private fun estimateBytes(data: ImageData): Long = data.base64.length.toLong() + 128L

    private fun putInMemoryLocked(id: String, data: ImageData) {
        removeFromMemoryLocked(id)
        imagePool[id] = data
        currentMemoryBytes += estimateBytes(data)
        enforceMemoryBudgetLocked()
    }

    private fun removeFromMemoryLocked(id: String): ImageData? {
        mimeNormalizedIds.remove(id)
        val removed = imagePool.remove(id) ?: return null
        currentMemoryBytes = (currentMemoryBytes - estimateBytes(removed)).coerceAtLeast(0L)
        return removed
    }

    private fun enforceMemoryBudgetLocked() {
        val iterator = imagePool.entries.iterator()
        while (imagePool.size > 1 && (imagePool.size > maxPoolSize || currentMemoryBytes > maxMemoryBytes) && iterator.hasNext()) {
            val eldest = iterator.next()
            mimeNormalizedIds.remove(eldest.key)
            currentMemoryBytes = (currentMemoryBytes - estimateBytes(eldest.value)).coerceAtLeast(0L)
            iterator.remove()
            AppLogger.d(TAG, "图片池内存预算触发淘汰(保留磁盘): ${eldest.key}")
        }
    }

    fun defaultRegistrationOptions(): ImageRegistrationOptions = DEFAULT_REGISTRATION_OPTIONS.copy()

    @Synchronized
    fun initialize(cacheDirPath: File, preloadNow: Boolean = true) {
        val targetDir = OperitPaths.imagePoolDir(cacheDirPath)
        if (!targetDir.exists()) {
            targetDir.mkdirs()
            AppLogger.d(TAG, "创建图片缓存目录: ${targetDir.absolutePath}")
        }

        if (cacheDir?.absolutePath != targetDir.absolutePath) {
            imagePool.clear()
            mimeNormalizedIds.clear()
            currentMemoryBytes = 0L
        }
        cacheDir = targetDir
        // XML 只保存池 ID。启动时清盘会让仍在历史消息中的图片永久失效；
        // 沿用同一缓存与容量，只淘汰超额项，不创建第二份图片存储。
        trimDiskCache()

        if (preloadNow) {
            loadAllFromDisk()
        }
    }

    @Synchronized
    fun addImage(filePath: String, options: ImageRegistrationOptions? = null): String {
        return try {
            val file = File(filePath)
            if (!file.exists() || !file.isFile) {
                AppLogger.e(TAG, "文件不存在或不是文件: $filePath")
                return "error"
            }

            val resolvedOptions = resolveOptions(options)
            val bounds = readImageBoundsFromFile(file.absolutePath) ?: run {
                AppLogger.e(TAG, "无法读取图片尺寸: $filePath")
                return "error"
            }
            val orientation =
                if (resolvedOptions.normalizeExif) {
                    readExifOrientation(file.absolutePath)
                } else {
                    ExifInterface.ORIENTATION_NORMAL
                }
            val swapped = swapsDimensionsForExifOrientation(orientation)
            val orientedWidth = if (swapped) bounds.second else bounds.first
            val orientedHeight = if (swapped) bounds.first else bounds.second
            val decodePlan =
                planImageDecode(
                    sourceWidth = orientedWidth,
                    sourceHeight = orientedHeight,
                    scalePercent = resolvedOptions.scalePercent,
                    maxLongEdge = resolvedOptions.maxLongEdge,
                ) ?: run {
                    AppLogger.e(TAG, "图片尺寸无效: $filePath")
                    return "error"
                }
            val bitmap = decodeBitmapFromFile(file.absolutePath, decodePlan) ?: run {
                AppLogger.e(TAG, "无法将文件解码为位图: $filePath")
                return "error"
            }

            val sourceMimeType = getMimeTypeFromFile(file) ?: "image/png"
            registerBitmap(
                sourceBitmap = bitmap,
                sourceMimeType = sourceMimeType,
                options = options,
                sourcePath = file.absolutePath,
                recycleSource = true,
                decodePlan = decodePlan,
            )
        } catch (e: Exception) {
            AppLogger.e(TAG, "添加图片时发生异常: $filePath", e)
            "error"
        }
    }

    @Synchronized
    fun addImageFromBase64(
        base64: String,
        mimeType: String,
        options: ImageRegistrationOptions? = null
    ): String {
        return try {
            val normalized = normalizeBase64Input(base64, mimeType)
            val bytes = Base64.decode(normalized.base64, Base64.DEFAULT)
            val resolvedOptions = resolveOptions(options)
            val bounds = readImageBoundsFromBytes(bytes) ?: run {
                AppLogger.e(TAG, "无法读取 base64 图片尺寸")
                return "error"
            }
            val decodePlan =
                planImageDecode(
                    sourceWidth = bounds.first,
                    sourceHeight = bounds.second,
                    scalePercent = resolvedOptions.scalePercent,
                    maxLongEdge = resolvedOptions.maxLongEdge,
                ) ?: return "error"
            val bitmap = decodeBitmapFromBytes(bytes, decodePlan) ?: run {
                AppLogger.e(TAG, "无法将 base64 解码为位图")
                return "error"
            }

            registerBitmap(
                sourceBitmap = bitmap,
                sourceMimeType = normalized.mimeType,
                options = options,
                recycleSource = true,
                decodePlan = decodePlan,
            )
        } catch (e: Exception) {
            AppLogger.e(TAG, "从base64添加图片时发生异常", e)
            "error"
        }
    }

    @Synchronized
    fun addImageFromBitmap(
        bitmap: Bitmap,
        mimeType: String,
        options: ImageRegistrationOptions? = null
    ): String {
        return try {
            registerBitmap(
                sourceBitmap = bitmap,
                sourceMimeType = mimeType.ifBlank { "image/png" },
                options = options,
                recycleSource = false
            )
        } catch (e: Exception) {
            AppLogger.e(TAG, "从bitmap添加图片时发生异常", e)
            "error"
        }
    }

    @Synchronized
    fun getImage(id: String): ImageData? {
        // 模型输出中的 ID 不是文件路径，禁止越过池目录读取任意 .dat/.meta。
        if (!cacheIdPattern.matches(id)) return null
        imagePool[id]?.let { cached ->
            var current = cached
            if (id !in mimeNormalizedIds) {
                val normalized = normalizeImageDataMimeTypeIfNeeded(id, current)
                mimeNormalizedIds.add(id)
                if (normalized !== current) {
                    putInMemoryLocked(id, normalized)
                    mimeNormalizedIds.add(id)
                    saveToDisk(id, normalized)
                }
                current = normalized
            }
            AppLogger.d(TAG, "从内存缓存获取图片: $id")
            touchDiskEntry(id)
            return current
        }

        val imageData = loadFromDisk(id)
        if (imageData != null) {
            val alreadyNormalized = id in mimeNormalizedIds
            val normalized = if (alreadyNormalized) imageData else normalizeImageDataMimeTypeIfNeeded(id, imageData)
            mimeNormalizedIds.add(id)
            AppLogger.d(TAG, "从磁盘缓存加载图片到内存: $id")
            putInMemoryLocked(id, normalized)
            mimeNormalizedIds.add(id)
            if (normalized !== imageData) {
                saveToDisk(id, normalized)
            }
            touchDiskEntry(id)
            return normalized
        }

        AppLogger.w(TAG, "图片不存在: $id")
        return null
    }

    @Synchronized
    fun getImageMimeType(id: String): String? = getImage(id)?.mimeType

    @Synchronized
    fun removeImage(id: String) {
        if (!cacheIdPattern.matches(id)) return
        removeFromMemoryLocked(id)?.let { AppLogger.d(TAG, "从内存缓存移除图片: $id") }
        deleteFromDisk(id)
    }

    /** 仅释放内存缓存以响应系统内存压力；磁盘池保留，避免破坏历史消息中的池 ID 引用。 */
    @Synchronized
    fun trimMemory() {
        val released = imagePool.size
        imagePool.clear()
        mimeNormalizedIds.clear()
        currentMemoryBytes = 0L
        if (released > 0) {
            AppLogger.d(TAG, "响应内存回收，已释放 $released 张图片内存缓存（磁盘保留）")
        }
    }

    @Synchronized
    fun clear() {
        imagePool.clear()
        mimeNormalizedIds.clear()
        currentMemoryBytes = 0L
        clearDiskCache()
        AppLogger.d(TAG, "清空图片池和磁盘缓存")
    }

    @Synchronized
    fun size(): Int = imagePool.size

    @Synchronized
    fun memoryBytes(): Long = currentMemoryBytes

    @Synchronized
    fun preloadFromDisk() {
        loadAllFromDisk()
    }

    private fun registerBitmap(
        sourceBitmap: Bitmap,
        sourceMimeType: String,
        options: ImageRegistrationOptions?,
        sourcePath: String? = null,
        recycleSource: Boolean,
        decodePlan: ImageDecodePlan? = null,
    ): String {
        val resolvedOptions = resolveOptions(options)
        var workingBitmap = sourceBitmap
        var ownsWorkingBitmap = recycleSource

        try {
            if (resolvedOptions.normalizeExif && sourcePath != null) {
                val normalizedBitmap = normalizeBitmapOrientationIfNeeded(workingBitmap, sourcePath)
                if (normalizedBitmap !== workingBitmap) {
                    if (ownsWorkingBitmap) {
                        workingBitmap.recycle()
                    }
                    workingBitmap = normalizedBitmap
                    ownsWorkingBitmap = true
                }
            }

            if (decodePlan != null) {
                // 文件/base64 解码已按最终目标长边采样，这里只做精确尺寸归一，避免再次套用 scalePercent 造成双重缩放。
                if (workingBitmap.width != decodePlan.targetWidth || workingBitmap.height != decodePlan.targetHeight) {
                    val resized = Bitmap.createScaledBitmap(
                        workingBitmap,
                        decodePlan.targetWidth,
                        decodePlan.targetHeight,
                        true,
                    )
                    if (resized !== workingBitmap) {
                        if (ownsWorkingBitmap) {
                            workingBitmap.recycle()
                        }
                        workingBitmap = resized
                        ownsWorkingBitmap = true
                    }
                }
            } else {
                val scaledBitmap = scaleBitmapIfNeeded(workingBitmap, resolvedOptions.scalePercent)
                if (scaledBitmap !== workingBitmap) {
                    if (ownsWorkingBitmap) {
                        workingBitmap.recycle()
                    }
                    workingBitmap = scaledBitmap
                    ownsWorkingBitmap = true
                }

                val longEdgeLimitedBitmap =
                    limitBitmapLongEdgeIfNeeded(workingBitmap, resolvedOptions.maxLongEdge)
                if (longEdgeLimitedBitmap !== workingBitmap) {
                    if (ownsWorkingBitmap) {
                        workingBitmap.recycle()
                    }
                    workingBitmap = longEdgeLimitedBitmap
                    ownsWorkingBitmap = true
                }
            }

            val finalFormat = resolveOutputFormat(workingBitmap, resolvedOptions.outputFormat)
            val outputBitmap =
                if (finalFormat == ImageOutputFormat.JPEG && workingBitmap.hasAlpha()) {
                    val flattened = flattenAlphaForJpeg(workingBitmap)
                    if (flattened !== workingBitmap) {
                        if (ownsWorkingBitmap) {
                            workingBitmap.recycle()
                        }
                        workingBitmap = flattened
                        ownsWorkingBitmap = true
                    }
                    workingBitmap
                } else {
                    workingBitmap
                }

            val finalBytes =
                encodeBitmap(
                    bitmap = outputBitmap,
                    outputFormat = finalFormat,
                    jpegQuality = resolvedOptions.jpegQuality
                )

            val declaredFinalMimeType =
                when (finalFormat) {
                    ImageOutputFormat.PNG -> "image/png"
                    ImageOutputFormat.JPEG -> "image/jpeg"
                    ImageOutputFormat.AUTO -> error("AUTO must be resolved before encoding")
                }
            val detectedFinalMimeType = detectImageMimeTypeFromBytes(finalBytes)
            val finalMimeType = detectedFinalMimeType ?: declaredFinalMimeType
            if (detectedFinalMimeType != null &&
                !detectedFinalMimeType.equals(declaredFinalMimeType, ignoreCase = true)
            ) {
                AppLogger.w(
                    TAG,
                    "图片编码结果与声明格式不一致，已按真实编码修正: declared=$declaredFinalMimeType, detected=$detectedFinalMimeType, sourceMime=$sourceMimeType"
                )
            }

            val imageData =
                ImageData(
                    base64 = Base64.encodeToString(finalBytes, Base64.NO_WRAP),
                    mimeType = finalMimeType,
                    width = outputBitmap.width,
                    height = outputBitmap.height
                )

            val id = UUID.randomUUID().toString()
            putInMemoryLocked(id, imageData)
            mimeNormalizedIds.add(id)
            saveToDisk(id, imageData)

            AppLogger.d(
                TAG,
                "成功添加图片到池子: $id, mime=$finalMimeType, size=${imageData.width}x${imageData.height}, sourceMime=$sourceMimeType"
            )
            return id
        } catch (e: Exception) {
            AppLogger.e(TAG, "处理图片入池失败, sourceMime=$sourceMimeType", e)
            return "error"
        } finally {
            if (ownsWorkingBitmap) {
                try {
                    workingBitmap.recycle()
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun resolveOptions(options: ImageRegistrationOptions?): ResolvedRegistrationOptions {
        val merged = options ?: DEFAULT_REGISTRATION_OPTIONS
        return ResolvedRegistrationOptions(
            scalePercent =
                (merged.scalePercent ?: DEFAULT_SCALE_PERCENT)
                    .coerceIn(1, 100),
            outputFormat = merged.outputFormat,
            jpegQuality =
                (merged.jpegQuality ?: DEFAULT_JPEG_QUALITY)
                    .coerceIn(1, 100),
            normalizeExif = merged.normalizeExif,
            maxLongEdge =
                when {
                    options == null -> DEFAULT_MAX_LONG_EDGE
                    options.maxLongEdge != null -> options.maxLongEdge.takeIf { it > 0 }
                    else -> DEFAULT_MAX_LONG_EDGE
                }
        )
    }

    private fun normalizeBase64Input(base64: String, mimeType: String): NormalizedBase64Input {
        val trimmed = base64.trim()
        if (trimmed.startsWith("data:", ignoreCase = true)) {
            val commaIndex = trimmed.indexOf(',')
            if (commaIndex > 0) {
                val header = trimmed.substring(5, commaIndex)
                val headerMimeType = header.substringBefore(';').trim()
                return NormalizedBase64Input(
                    base64 = trimmed.substring(commaIndex + 1),
                    mimeType = headerMimeType.ifBlank { mimeType.ifBlank { "image/png" } }
                )
            }
        }
        return NormalizedBase64Input(
            base64 = trimmed,
            mimeType = mimeType.ifBlank { "image/png" }
        )
    }

    private fun readImageBoundsFromFile(filePath: String): Pair<Int, Int>? {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        return try {
            BitmapFactory.decodeFile(filePath, options)
            if (options.outWidth > 0 && options.outHeight > 0) {
                options.outWidth to options.outHeight
            } else {
                null
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun readImageBoundsFromBytes(bytes: ByteArray): Pair<Int, Int>? {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        return try {
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            if (options.outWidth > 0 && options.outHeight > 0) {
                options.outWidth to options.outHeight
            } else {
                null
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun decodeBitmapFromFile(filePath: String, plan: ImageDecodePlan): Bitmap? {
        val options =
            BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.ARGB_8888
                inSampleSize = plan.inSampleSize
            }
        return try {
            BitmapFactory.decodeFile(filePath, options)
        } catch (_: Throwable) {
            null
        }
    }

    private fun decodeBitmapFromBytes(bytes: ByteArray, plan: ImageDecodePlan): Bitmap? {
        val options =
            BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.ARGB_8888
                inSampleSize = plan.inSampleSize
            }
        return try {
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        } catch (_: Throwable) {
            null
        }
    }

    private fun detectImageMimeTypeFromBytes(bytes: ByteArray): String? {
        val options =
            BitmapFactory.Options().apply {
                inJustDecodeBounds = true
            }
        return try {
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            options.outMimeType?.takeIf { it.startsWith("image/", ignoreCase = true) }
        } catch (_: Throwable) {
            null
        }
    }

    private fun normalizeImageDataMimeTypeIfNeeded(id: String, imageData: ImageData): ImageData {
        if (!imageData.mimeType.startsWith("image/", ignoreCase = true)) {
            return imageData
        }
        val bytes = try {
            Base64.decode(imageData.base64, Base64.DEFAULT)
        } catch (_: Throwable) {
            return imageData
        }
        val detectedMimeType = detectImageMimeTypeFromBytes(bytes) ?: return imageData
        if (detectedMimeType.equals(imageData.mimeType, ignoreCase = true)) {
            return imageData
        }
        AppLogger.w(
            TAG,
            "检测到图片MIME与真实编码不一致，已修正: id=$id, stored=${imageData.mimeType}, detected=$detectedMimeType"
        )
        return imageData.copy(mimeType = detectedMimeType)
    }

    private fun readExifOrientation(filePath: String): Int =
        try {
            ExifInterface(filePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        } catch (e: Exception) {
            AppLogger.w(TAG, "读取 EXIF 方向失败: $filePath", e)
            ExifInterface.ORIENTATION_NORMAL
        }

    private fun swapsDimensionsForExifOrientation(orientation: Int): Boolean =
        when (orientation) {
            ExifInterface.ORIENTATION_TRANSPOSE,
            ExifInterface.ORIENTATION_ROTATE_90,
            ExifInterface.ORIENTATION_TRANSVERSE,
            ExifInterface.ORIENTATION_ROTATE_270 -> true
            else -> false
        }

    private fun normalizeBitmapOrientationIfNeeded(bitmap: Bitmap, filePath: String): Bitmap {
        val orientation = readExifOrientation(filePath)

        if (orientation == ExifInterface.ORIENTATION_NORMAL ||
            orientation == ExifInterface.ORIENTATION_UNDEFINED
        ) {
            return bitmap
        }

        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> {
                matrix.setRotate(180f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.setRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.setRotate(-90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(-90f)
            else -> return bitmap
        }

        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    private fun scaleBitmapIfNeeded(bitmap: Bitmap, scalePercent: Int): Bitmap {
        if (scalePercent >= 100) {
            return bitmap
        }

        val newWidth = (bitmap.width * scalePercent / 100f).toInt().coerceAtLeast(1)
        val newHeight = (bitmap.height * scalePercent / 100f).toInt().coerceAtLeast(1)

        if (newWidth == bitmap.width && newHeight == bitmap.height) {
            return bitmap
        }

        return Bitmap.createScaledBitmap(bitmap, newWidth, newHeight, true)
    }

    private fun limitBitmapLongEdgeIfNeeded(bitmap: Bitmap, maxLongEdge: Int?): Bitmap {
        val targetLongEdge = maxLongEdge?.takeIf { it > 0 } ?: return bitmap
        val currentLongEdge = maxOf(bitmap.width, bitmap.height)
        if (currentLongEdge <= targetLongEdge) {
            return bitmap
        }

        val scale = targetLongEdge.toFloat() / currentLongEdge.toFloat()
        val newWidth = (bitmap.width * scale).toInt().coerceAtLeast(1)
        val newHeight = (bitmap.height * scale).toInt().coerceAtLeast(1)
        if (newWidth == bitmap.width && newHeight == bitmap.height) {
            return bitmap
        }

        return Bitmap.createScaledBitmap(bitmap, newWidth, newHeight, true)
    }

    private fun resolveOutputFormat(
        bitmap: Bitmap,
        outputFormat: ImageOutputFormat
    ): ImageOutputFormat {
        return when (outputFormat) {
            ImageOutputFormat.PNG -> ImageOutputFormat.PNG
            ImageOutputFormat.JPEG -> ImageOutputFormat.JPEG
            ImageOutputFormat.AUTO ->
                if (bitmap.hasAlpha()) ImageOutputFormat.PNG else ImageOutputFormat.JPEG
        }
    }

    private fun flattenAlphaForJpeg(bitmap: Bitmap): Bitmap {
        if (!bitmap.hasAlpha()) {
            return bitmap
        }
        val flattened = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(flattened)
        canvas.drawColor(Color.WHITE)
        canvas.drawBitmap(bitmap, 0f, 0f, null)
        return flattened
    }

    private fun encodeBitmap(
        bitmap: Bitmap,
        outputFormat: ImageOutputFormat,
        jpegQuality: Int
    ): ByteArray {
        val compressFormat =
            when (outputFormat) {
                ImageOutputFormat.PNG -> Bitmap.CompressFormat.PNG
                ImageOutputFormat.JPEG -> Bitmap.CompressFormat.JPEG
                ImageOutputFormat.AUTO -> error("AUTO must be resolved before encoding")
            }

        val quality =
            when (compressFormat) {
                Bitmap.CompressFormat.PNG -> 100
                else -> jpegQuality
            }

        return ByteArrayOutputStream().use { output ->
            if (!bitmap.compress(compressFormat, quality, output)) {
                error("Bitmap compress failed")
            }
            output.toByteArray()
        }
    }

    private fun getMimeTypeFromFile(file: File): String? {
        val extension = file.extension.lowercase()
        return when (extension) {
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "gif" -> "image/gif"
            "webp" -> "image/webp"
            "bmp" -> "image/bmp"
            "ico" -> "image/x-ico"
            else -> {
                try {
                    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(file.absolutePath, options)
                    options.outMimeType
                } catch (e: Exception) {
                    AppLogger.e(TAG, "无法通过文件头识别MIME类型", e)
                    null
                }
            }
        }
    }

    private fun saveToDisk(id: String, imageData: ImageData) {
        val dir = cacheDir
        if (dir == null) {
            AppLogger.w(TAG, "缓存目录未初始化，跳过磁盘保存")
            return
        }

        try {
            val dataFile = File(dir, "$id.dat")
            val metaFile = File(dir, "$id.meta")
            FileOutputStream(dataFile).use { it.write(imageData.base64.toByteArray()) }
            val meta =
                JSONObject()
                    .put("mimeType", imageData.mimeType)
                    .put("width", imageData.width)
                    .put("height", imageData.height)
            FileOutputStream(metaFile).use { it.write(meta.toString().toByteArray()) }
            trimDiskCache(keepId = id)
            AppLogger.d(TAG, "图片已保存到磁盘: $id")
        } catch (e: Exception) {
            AppLogger.e(TAG, "保存图片到磁盘失败: $id", e)
        }
    }

    private fun loadFromDisk(id: String): ImageData? {
        val dir = cacheDir ?: return null

        return try {
            val dataFile = File(dir, "$id.dat")
            val metaFile = File(dir, "$id.meta")

            if (!dataFile.exists() || !metaFile.exists()) {
                return null
            }

            val base64 = dataFile.readText()
            val meta = JSONObject(metaFile.readText())
            ImageData(
                base64 = base64,
                mimeType = meta.optString("mimeType", "image/png"),
                width = meta.optInt("width", 0),
                height = meta.optInt("height", 0)
            )
        } catch (e: Exception) {
            AppLogger.e(TAG, "从磁盘加载图片失败: $id", e)
            null
        }
    }

    @Synchronized
    private fun loadAllFromDisk() {
        val dir = cacheDir ?: return
        if (!dir.exists()) return

        try {
            val files = dir.listFiles { file -> file.extension == "meta" && cacheIdPattern.matches(file.nameWithoutExtension) }
                ?.sortedBy { it.lastModified() } ?: return
            var loadedCount = 0
            for (file in files) {
                val id = file.nameWithoutExtension
                val imageData = loadFromDisk(id) ?: continue
                putInMemoryLocked(id, imageData)
                loadedCount++
            }
            AppLogger.d(TAG, "从磁盘加载了 $loadedCount 张图片到内存")
        } catch (e: Exception) {
            AppLogger.e(TAG, "从磁盘加载图片失败", e)
        }
    }

    private fun deleteFromDisk(id: String) {
        val dir = cacheDir ?: return

        try {
            File(dir, "$id.dat").delete()
            File(dir, "$id.meta").delete()
            AppLogger.d(TAG, "从磁盘删除图片: $id")
        } catch (e: Exception) {
            AppLogger.e(TAG, "从磁盘删除图片失败: $id", e)
        }
    }

    private fun touchDiskEntry(id: String) {
        cacheDir?.let { File(it, "$id.meta").setLastModified(System.currentTimeMillis()) }
    }

    /** 懒加载启动也必须限制磁盘容量，不能靠内存 LRU 触发才清理旧会话图片。 */
    private fun trimDiskCache(keepId: String? = null) {
        val dir = cacheDir ?: return
        val entries = dir.listFiles { file ->
            file.isFile && file.extension == "meta" && cacheIdPattern.matches(file.nameWithoutExtension)
        } ?: return
        if (entries.isEmpty()) return
        // 优先级：本次刚写入的 keepId > 当前内存中的活跃图（按 LRU 新到旧）> 磁盘最近访问。
        // 同毫秒写入或系统时钟校正时，当前成功注册的图也必须保留；默认磁盘容量(256)大于内存上限(20)，
        // 因此活跃会话的内存图不会被磁盘清理误删；条目数与字节数双重封顶，避免池无限膨胀。
        val memoryOrder = imagePool.keys.withIndex().associate { (position, id) -> id to position }
        val sorted = entries.sortedWith(
            compareByDescending<File> { it.nameWithoutExtension == keepId }
                .thenByDescending { memoryOrder[it.nameWithoutExtension] ?: -1 }
                .thenByDescending { it.lastModified() }
        )
        val sizes = sorted.associate { meta ->
            val id = meta.nameWithoutExtension
            id to (meta.length() + File(dir, "$id.dat").length())
        }
        var totalBytes = sizes.values.sum()
        var remaining = sorted.size
        var index = sorted.lastIndex
        while (remaining > 1 && index >= 0 && (remaining > maxDiskEntries || totalBytes > maxDiskBytes)) {
            val meta = sorted[index]
            val id = meta.nameWithoutExtension
            removeFromMemoryLocked(id)
            deleteFromDisk(id)
            totalBytes -= sizes[id] ?: 0L
            remaining -= 1
            index -= 1
        }
    }

    private fun clearDiskCache() {
        val dir = cacheDir ?: return
        if (!dir.exists()) return

        try {
            dir.listFiles()?.forEach { it.deleteRecursively() }
            AppLogger.d(TAG, "已清空磁盘缓存")
        } catch (e: Exception) {
            AppLogger.e(TAG, "清空磁盘缓存失败", e)
        }
    }
}
