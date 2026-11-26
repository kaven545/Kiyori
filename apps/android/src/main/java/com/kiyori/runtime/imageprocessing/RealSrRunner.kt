package com.kiyori.runtime.imageprocessing

import android.content.Context
import com.kiyori.data.imageprocessing.*
import com.kiyori.platform.storage.KiyoriPaths
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.TimeUnit

internal data class RealSrOptions(val backend: String = "vulkan", val tile: Int = 64, val threads: Int = 2, val tta: Boolean = false)

internal data class RealSrAlphaResult(
    val product: ImageProduct,
    val alphaInterpolated: Boolean,
)

/** 使用参考项目的完整 CLI 推理链；argv 无 shell，程序和宿主 MNN 不在同一进程。 */
internal class RealSrRunner(private val context: Context, private val stopped: () -> Boolean) {
    @Volatile private var process: Process? = null
    fun cancel() { process?.destroy() }

    /**
     * 带透明通道保护的超分执行：
     * - 纯不透明图片直接走标准 RealSR CLI。
     * - 含真实透明像素的图片拆分 RGB 与 Alpha：RGB 交由 RealSR 模型超分，Alpha 使用双线性插值缩放到精确目标倍率后合成 RGBA，
     *   避免引擎丢弃 alpha 导致透明区域静默变黑/变白，并在结果中明确告知 alphaInterpolated=true。
     */
    fun runWithAlphaPreservation(
        input: WorkbenchImage,
        model: RealSrModel,
        models: RealSrModels,
        options: RealSrOptions,
        files: ImageFiles,
        progress: (String, Float?) -> Unit,
    ): RealSrAlphaResult {
        files.checkCancelled()
        val sourceBmp = files.decode(input.file, input.size)
        var hasTransparency = false
        try {
            if (sourceBmp.hasAlpha()) {
                val w = sourceBmp.width
                val h = sourceBmp.height
                val row = IntArray(w)
                outer@ for (y in 0 until h) {
                    if (y and 63 == 0) files.checkCancelled()
                    sourceBmp.getPixels(row, 0, w, 0, y, w, 1)
                    for (x in 0 until w) {
                        if ((row[x] ushr 24) and 0xFF < 255) {
                            hasTransparency = true
                            break@outer
                        }
                    }
                }
            }
            if (!hasTransparency) {
                sourceBmp.recycle()
                return RealSrAlphaResult(run(input, model, models, options, files, progress), alphaInterpolated = false)
            }

            // 透明图拆分：将 RGB 扁平化为不透明 PNG 供 AI 超分，同时保留 alpha 单独平滑放大
            val w = sourceBmp.width
            val h = sourceBmp.height
            val expected = ImageSize(w * model.scale, h * model.scale).checked()
            files.memory(input.size.pixels * 8L + expected.pixels * 12L)
            val rgbBmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
            val alphaBmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
            val rgbFile = File(files.root, "sr-rgb-${java.util.UUID.randomUUID()}.png")
            val mergedFile = File(files.root, "sr-rgba-${java.util.UUID.randomUUID()}.png")
            var succeeded = false
            try {
                val row = IntArray(w)
                val rgbRow = IntArray(w)
                val alphaRow = IntArray(w)
                for (y in 0 until h) {
                    files.checkCancelled()
                    sourceBmp.getPixels(row, 0, w, 0, y, w, 1)
                    for (x in 0 until w) {
                        val px = row[x]
                        val a = (px ushr 24) and 0xFF
                        // 对完全透明像素使用中性灰防边缘渗黑
                        rgbRow[x] = if (a == 0) android.graphics.Color.rgb(128, 128, 128) else (0xFF000000.toInt() or (px and 0x00FFFFFF))
                        alphaRow[x] = (0xFF shl 24) or (a shl 16) or (a shl 8) or a
                    }
                    rgbBmp.setPixels(rgbRow, 0, w, 0, y, w, 1)
                    alphaBmp.setPixels(alphaRow, 0, w, 0, y, w, 1)
                }
                rgbFile.outputStream().use { check(rgbBmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)) { "超分前 RGB 拆分编码失败。" } }
                rgbBmp.recycle()
                sourceBmp.recycle()

                val rgbInput = WorkbenchImage(input.id, rgbFile, input.name, input.size, rgbFile.length())
                val srRgbProduct = run(rgbInput, model, models, options, files, progress)
                try {
                    files.checkCancelled()
                    progress("正在合并透明通道…", 0.96f)
                    val srRgbBmp = files.decode(srRgbProduct.file, expected)
                    try {
                        val scaledAlpha = android.graphics.Bitmap.createScaledBitmap(alphaBmp, expected.width, expected.height, true)
                        try {
                            val outBmp = android.graphics.Bitmap.createBitmap(expected.width, expected.height, android.graphics.Bitmap.Config.ARGB_8888)
                            try {
                                val rgbLine = IntArray(expected.width)
                                val aLine = IntArray(expected.width)
                                for (y in 0 until expected.height) {
                                    if (y and 31 == 0) files.checkCancelled()
                                    srRgbBmp.getPixels(rgbLine, 0, expected.width, 0, y, expected.width, 1)
                                    scaledAlpha.getPixels(aLine, 0, expected.width, 0, y, expected.width, 1)
                                    for (x in 0 until expected.width) {
                                        val a = (aLine[x] ushr 16) and 0xFF
                                        rgbLine[x] = (a shl 24) or (rgbLine[x] and 0x00FFFFFF)
                                    }
                                    outBmp.setPixels(rgbLine, 0, expected.width, 0, y, expected.width, 1)
                                }
                                mergedFile.outputStream().use { check(outBmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)) { "超分透明合成编码失败。" } }
                                require(mergedFile.length() > 0L) { "超分透明合成输出为空。" }
                                succeeded = true
                                return RealSrAlphaResult(
                                    product = ImageProduct(mergedFile, expected, ImageOutputFormat.PNG, input.bytes, input.name),
                                    alphaInterpolated = true,
                                )
                            } finally { outBmp.recycle() }
                        } finally {
                            scaledAlpha.recycle()
                        }
                    } finally {
                        srRgbBmp.recycle()
                    }
                } finally {
                    srRgbProduct.file.delete()
                }
            } finally {
                if (!rgbBmp.isRecycled) rgbBmp.recycle()
                if (!alphaBmp.isRecycled) alphaBmp.recycle()
                rgbFile.delete()
                if (!succeeded) mergedFile.delete()
            }
        } finally {
            if (!sourceBmp.isRecycled) sourceBmp.recycle()
        }
    }
    fun run(input: WorkbenchImage, model: RealSrModel, models: RealSrModels, options: RealSrOptions,
        files: ImageFiles, progress: (String, Float?) -> Unit): ImageProduct = models.withLease(model) { directory ->
        models.verify(model, directory); files.checkCancelled()
        val expected = ImageSize(input.size.width * model.scale, input.size.height * model.scale).checked()
        files.memory(input.size.pixels * 8 + expected.pixels * 8)
        val normalized = files.compress(input, input.size, ImageOutputFormat.PNG, 100, -1).file
        val output = File(files.root, "sr-${java.util.UUID.randomUUID()}.png")
        var succeeded = false
        try {
            progress("准备本地超分引擎", null)
            val runtime = prepareRuntime(files)
            val nativeDir = File(context.applicationInfo.nativeLibraryDir)
            val command = command(File(nativeDir, "libkiyori_${if (model.engine == "mnn") "mnnsr" else model.engine}.so"),
                File(nativeDir, "libkiyori_mihomo_launcher.so"), normalized, output, File(directory, model.modelPath), model, options)
            files.checkCancelled()
            val child = ProcessBuilder(command).directory(runtime).redirectErrorStream(true).apply {
                environment()["LD_LIBRARY_PATH"] = "${runtime.absolutePath}:/system/lib64:/vendor/lib64:/vendor/lib64/egl"
                environment()["OMP_NUM_THREADS"] = options.threads.toString()
            }.start()
            process = child
            // 输出可能含图片和模型私有路径，只把数值进度送到 UI。
            val reader = Thread({
                try { child.inputStream.bufferedReader().useLines { lines -> lines.forEach { line ->
                    val percent = Regex("([0-9]+(?:\\.[0-9]+)?)%").find(line)?.groupValues?.get(1)?.toFloatOrNull()
                    if (percent != null && percent in 0f..100f) progress("本地超分处理中", percent / 100f)
                } } } catch (_: java.io.IOException) { /* 进程取消时管道关闭。 */ }
            }, "image-upscale-progress").apply { isDaemon = true; start() }
            val deadline = android.os.SystemClock.elapsedRealtime() + 60 * 60 * 1000
            try {
                while (!child.waitFor(200, TimeUnit.MILLISECONDS)) {
                    files.checkCancelled()
                    check(android.os.SystemClock.elapsedRealtime() < deadline) { "超分超过一小时，请减小图片或调整分块后重试。" }
                }
                reader.join(2000); files.checkCancelled()
                check(child.exitValue() == 0) { "超分引擎退出（${child.exitValue()}）。请核对设备后端、可用内存和模型；可手动切换 CPU 或减小分块后重试。" }
                require(output.isFile && output.length() > 0 && files.dimensions(output) == expected) { "超分输出为空或尺寸与模型倍率不符。" }
                succeeded = true
                ImageProduct(output, expected, ImageOutputFormat.PNG, input.bytes, input.name)
            } finally {
                child.destroy()
                if (!child.waitFor(3, TimeUnit.SECONDS)) { child.destroyForcibly(); check(child.waitFor(3, TimeUnit.SECONDS)) { "超分进程停止失败，模型仍被占用。" } }
                reader.join(2000); process = null
            }
        } finally { normalized.delete(); if (!succeeded) output.delete() }
    }

    private fun prepareRuntime(files: ImageFiles): File {
        val root = KiyoriPaths.imageProcessingRuntimeDir(context)
        val rows = context.assets.open("image_processing/runtime/SHA256SUMS").bufferedReader().use { it.readLines() }
        rows.forEach { line ->
            files.checkCancelled(); val parts = line.split(' ')
            require(parts.size == 2 && parts[0].matches(Regex("[a-f0-9]{64}")) && parts[1].matches(Regex("lib[A-Za-z0-9_+.-]+\\.so")))
            val target = File(root, parts[1])
            if (!target.isFile || RealSrTransfer.hash(target, stopped) != parts[0]) {
                val pending = File(root, "${parts[1]}.pending")
                try {
                    java.util.zip.GZIPInputStream(context.assets.open("image_processing/runtime/${parts[1]}.gzip")).use { input ->
                        pending.outputStream().use { output ->
                            val buffer = ByteArray(128 * 1024); var total = 0L
                            while (true) { files.checkCancelled(); val count = input.read(buffer); if (count < 0) break
                                total += count; require(total <= 40_000_000) { "超分运行时超出大小限制。" }; output.write(buffer, 0, count) }
                        }
                    }
                    require(RealSrTransfer.hash(pending, stopped) == parts[0]) { "超分运行时校验失败。" }
                    Files.move(pending.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
                } finally { pending.delete() }
            }
        }
        return root
    }

    companion object {
        internal fun command(executable: File, launcher: File, input: File, output: File, path: File, model: RealSrModel, options: RealSrOptions): List<String> {
            require(options.tile in listOf(32, 64, 128, 200) && options.threads in 1..8 && options.backend in listOf("cpu", "vulkan", "opencl"))
            require(model.engine == "mnn" || options.backend != "opencl") { "NCNN 模型不支持 OpenCL。" }
            require(!options.tta || model.engine != "mnn") { "MNN 模型不支持 TTA。" }
            require(path.absolutePath.toByteArray().size < 240) { "模型路径超过引擎限制。" }
            return buildList {
                addAll(listOf(launcher.absolutePath, executable.absolutePath, "-i", input.absolutePath, "-o", output.absolutePath,
                    "-m", path.absolutePath, "-s", model.scale.toString(), "-t", options.tile.toString(), "-f", "png"))
                if (model.engine == "mnn") addAll(listOf("-b", when (options.backend) { "cpu" -> "0"; "opencl" -> "3"; else -> "7" }))
                else { addAll(listOf("-g", if (options.backend == "cpu") "-1" else "0", "-j", "1:${options.threads}:1")); if (options.tta) add("-x") }
                if (model.engine == "realcugan") addAll(listOf("-n", model.noise.toString()))
            }
        }
    }
}
