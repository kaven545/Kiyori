package com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio

import android.content.Context
import android.net.Uri
import com.ai.assistance.operit.core.ffmpeg.runtime.FFmpegRuntimeClient
import com.ai.assistance.operit.core.ffmpeg.runtime.FFmpegRuntimeTerminalState
import com.kiyori.platform.storage.KiyoriPaths
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class ExportResult(
    val outputPath: String,
    val sizeBytes: Long,
    val elapsedMs: Long,
    val logTail: String,
    val probeSummary: String = "",
)

internal object MediaExportEngine {

    suspend fun exportProject(
        context: Context,
        project: MediaProject,
        settings: ExportSettings,
        explicitOutputPath: String? = null,
        jobId: String = newStudioId("exp"),
        onProgress: (ExportProgressState) -> Unit,
    ): ExportResult = withContext(Dispatchers.IO) {
        val startedAt = System.currentTimeMillis()
        fun emit(state: ExportProgressState) {
            onProgress(
                state.copy(
                    jobId = jobId,
                    projectId = project.id,
                    projectRevision = project.revision,
                ),
            )
        }

        emit(
            ExportProgressState(
                phase = ExportPhase.PREPARING,
                progress = 0.03f,
                statusText = "正在准备素材、蒙版与字幕图层...",
            ),
        )

        val finalTarget = reserveOutputFile(context, project, settings, explicitOutputPath)
        val publishTmp = File(finalTarget.parentFile, ".${finalTarget.name}.${UUID.randomUUID().toString().take(6)}.part")

        // Pure text SRT export (atomic temp -> move)
        if (settings.format == ExportFormat.SRT) {
            try {
                require(project.textOverlays.isNotEmpty()) { "当前工程没有可导出的文字或字幕" }
                val srt = buildSrtContent(project.textOverlays)
                publishTmp.writeText(srt, Charsets.UTF_8)
                atomicMoveReplace(publishTmp, finalTarget)
                val elapsed = System.currentTimeMillis() - startedAt
                val size = finalTarget.length()
                val summary = "SRT 字幕 · ${project.textOverlays.size} 条"
                emit(
                    ExportProgressState(
                        phase = ExportPhase.COMPLETED,
                        progress = 1f,
                        statusText = "SRT 字幕导出完成",
                        outputPath = finalTarget.absolutePath,
                        outputSizeBytes = size,
                        elapsedMs = elapsed,
                        probeSummary = summary,
                    ),
                )
                return@withContext ExportResult(finalTarget.absolutePath, size, elapsed, "", summary)
            } catch (err: Throwable) {
                runCatching { publishTmp.delete() }
                runCatching { if (finalTarget.length() == 0L) finalTarget.delete() }
                throw err
            }
        }

        val sessionDir = File(KiyoriPaths.mediaStudioCacheDir(context), "export-$jobId")
        sessionDir.mkdirs()
        val progressFile = File(sessionDir, "progress.txt")
        val stagedFile = File(sessionDir, "staged.${settings.format.extension}")

        try {
            val (outW, outH) = project.resolveCanvasDimensions(settings.resolution)
            val resolved = MediaRenderPlan.resolve(project)

            val renderedTexts = if (!settings.format.audioOnly && resolved.visibleTexts.isNotEmpty()) {
                MediaOverlayRenderer.renderAll(
                    items = resolved.visibleTexts,
                    canvasWidth = outW,
                    canvasHeight = outH,
                    outputDir = File(sessionDir, "overlays"),
                )
            } else {
                emptyList()
            }

            val renderedMasks = if (!settings.format.audioOnly && resolved.visibleOverlays.isNotEmpty()) {
                MediaOverlayRenderer.renderOverlayMasks(
                    overlays = resolved.visibleOverlays,
                    canvasWidth = outW,
                    canvasHeight = outH,
                    outputDir = File(sessionDir, "masks"),
                )
            } else {
                emptyMap()
            }

            val plan = MediaProjectCompiler.compile(
                project = project,
                settings = settings,
                outputPath = stagedFile.absolutePath,
                renderedTextLayers = renderedTexts,
                renderedOverlayMasks = renderedMasks,
                progressFilePath = progressFile.absolutePath,
            )

            emit(
                ExportProgressState(
                    phase = ExportPhase.RENDERING,
                    progress = 0.06f,
                    statusText = "正在渲染 ${plan.description}...",
                ),
            )

            val progressReader = IncrementalProgressReader(progressFile)
            val response = coroutineScope {
                val monitorJob = launch(Dispatchers.IO) {
                    val expectedUs = (plan.expectedDurationMs.coerceAtLeast(100L)) * 1_000L
                    var lastRatio = 0.06f
                    var lastFps = 0f
                    var lastSpeed = 0f
                    while (isActive) {
                        delay(200L)
                        val elapsed = System.currentTimeMillis() - startedAt
                        val stats = progressReader.poll()
                        if (stats != null) {
                            val computed = if (stats.ended) {
                                0.96f
                            } else {
                                (stats.outTimeUs.toDouble() / expectedUs.toDouble())
                                    .toFloat()
                                    .coerceIn(0.06f, 0.95f)
                            }
                            lastRatio = maxOf(lastRatio, computed)
                            if (stats.fps > 0.05f) lastFps = stats.fps
                            if (stats.speed > 0.02f) lastSpeed = stats.speed
                            emit(
                                ExportProgressState(
                                    phase = ExportPhase.RENDERING,
                                    progress = lastRatio,
                                    statusText = "渲染中 ${(lastRatio * 100).toInt()}% · ${plan.description}",
                                    fps = lastFps,
                                    speed = lastSpeed,
                                    elapsedMs = elapsed,
                                ),
                            )
                        } else {
                            emit(
                                ExportProgressState(
                                    phase = ExportPhase.RENDERING,
                                    progress = lastRatio,
                                    statusText = "正在编码 ${plan.description}...",
                                    fps = lastFps,
                                    speed = lastSpeed,
                                    elapsedMs = elapsed,
                                ),
                            )
                        }
                    }
                }
                try {
                    FFmpegRuntimeClient.getInstance(context).executeArguments(plan.arguments)
                } finally {
                    monitorJob.cancel()
                }
            }

            if (response.result.terminalState == FFmpegRuntimeTerminalState.CANCELLED) {
                throw CancellationException("导出已取消")
            }
            if (!response.succeeded || !stagedFile.isFile || stagedFile.length() <= 0L) {
                val tail = response.output.takeLast(2400)
                error("FFmpeg 渲染失败 (code=${response.result.returnCode})\n$tail")
            }

            coroutineContext.ensureActive()

            // Final media probe verification before publishing (fixes F26)
            emit(
                ExportProgressState(
                    phase = ExportPhase.FINALIZING,
                    progress = 0.97f,
                    statusText = "正在校验成品流与时长...",
                    elapsedMs = System.currentTimeMillis() - startedAt,
                ),
            )
            val probeSummary = verifyExportedMedia(context, stagedFile, settings)

            emit(
                ExportProgressState(
                    phase = ExportPhase.FINALIZING,
                    progress = 0.985f,
                    statusText = "正在原子保存成品文件...",
                    elapsedMs = System.currentTimeMillis() - startedAt,
                ),
            )

            // Cooperative cancellable copy to sibling .part file, then atomic move to finalTarget (fixes F26)
            copyFileCooperatively(stagedFile, publishTmp)
            atomicMoveReplace(publishTmp, finalTarget)

            val finalSize = finalTarget.length()
            require(finalSize > 0L) { "保存后的成品文件大小为 0" }
            val elapsed = System.currentTimeMillis() - startedAt
            val tail = response.output.takeLast(1200)
            emit(
                ExportProgressState(
                    phase = ExportPhase.COMPLETED,
                    progress = 1f,
                    statusText = "导出完成",
                    outputPath = finalTarget.absolutePath,
                    outputSizeBytes = finalSize,
                    elapsedMs = elapsed,
                    logTail = tail,
                    probeSummary = probeSummary,
                ),
            )
            ExportResult(
                outputPath = finalTarget.absolutePath,
                sizeBytes = finalSize,
                elapsedMs = elapsed,
                logTail = tail,
                probeSummary = probeSummary,
            )
        } catch (err: Throwable) {
            withContext(NonCancellable) {
                runCatching { publishTmp.delete() }
                // Clean up empty reservation placeholder on cancel/failure without touching pre-existing files
                runCatching {
                    if (finalTarget.isFile && finalTarget.length() == 0L) {
                        finalTarget.delete()
                    }
                }
            }
            throw err
        } finally {
            withContext(NonCancellable) {
                runCatching { sessionDir.deleteRecursively() }
            }
        }
    }

    private suspend fun verifyExportedMedia(
        context: Context,
        stagedFile: File,
        settings: ExportSettings,
    ): String {
        val probe = runCatching {
            FFmpegRuntimeClient.getInstance(context).probeMedia(stagedFile.absolutePath)
        }.getOrNull()
        val info = probe?.result?.mediaInformation ?: return "已校验文件非空 (${stagedFile.length() / 1024} KB)"
        val durSec = info.duration?.toDoubleOrNull() ?: 0.0
        val vStream = info.streams.firstOrNull { it.type.equals("video", ignoreCase = true) }
        val aStream = info.streams.firstOrNull { it.type.equals("audio", ignoreCase = true) }

        if (!settings.format.audioOnly) {
            require(vStream != null) { "成品校验失败：输出文件缺少视频流" }
            if (settings.format != ExportFormat.GIF) {
                require(aStream != null) { "成品校验失败：输出视频缺少音频流" }
            }
        } else {
            require(aStream != null) { "成品校验失败：输出文件缺少音频流" }
        }

        return buildString {
            if (vStream != null && (vStream.width ?: 0) > 0 && (vStream.height ?: 0) > 0) {
                append("${vStream.width}×${vStream.height}")
            }
            if (aStream != null) {
                if (isNotEmpty()) append(" · ")
                append(aStream.codec ?: "audio")
            }
            if (durSec > 0.0) {
                if (isNotEmpty()) append(" · ")
                append(String.format(Locale.ROOT, "%.2fs", durSec))
            }
        }
    }

    private suspend fun copyFileCooperatively(source: File, target: File) {
        val buf = ByteArray(64 * 1024)
        source.inputStream().use { input ->
            target.outputStream().use { output ->
                while (true) {
                    coroutineContext.ensureActive()
                    val read = input.read(buf)
                    if (read <= 0) break
                    output.write(buf, 0, read)
                }
                output.fd.sync()
            }
        }
    }

    private fun atomicMoveReplace(source: File, target: File) {
        try {
            Files.move(
                source.toPath(),
                target.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE,
            )
        } catch (_: Exception) {
            Files.move(source.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    suspend fun copyFileToSafUri(context: Context, sourcePath: String, targetUri: Uri): Long =
        withContext(Dispatchers.IO) {
            val source = File(sourcePath)
            require(source.isFile) { "源文件不存在：$sourcePath" }
            val resolver = context.contentResolver
            val output = requireNotNull(resolver.openOutputStream(targetUri)) { "无法写入目标位置" }
            val buf = ByteArray(64 * 1024)
            output.use { out ->
                source.inputStream().use { inp ->
                    while (true) {
                        coroutineContext.ensureActive()
                        val n = inp.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                    }
                }
            }
            source.length()
        }

    /** Atomically reserves a non-existing output file via createNewFile to eliminate TOCTOU races (F26). */
    internal fun reserveOutputFile(
        context: Context?,
        project: MediaProject,
        settings: ExportSettings,
        explicitOutputPath: String?,
    ): File {
        if (!explicitOutputPath.isNullOrBlank()) {
            val explicit = File(explicitOutputPath.trim())
            require(explicit.isAbsolute) { "导出路径必须是绝对路径" }
            explicit.parentFile?.mkdirs()
            require(explicit.createNewFile()) { "目标文件已存在，不会覆盖：${explicit.absolutePath}" }
            return explicit
        }
        val dir = if (settings.exportToPublicDownloads || context == null) {
            KiyoriPaths.mediaStudioExportsDir()
        } else {
            File(context.filesDir, "Kiyori/media-studio/exports").apply { mkdirs() }
        }
        dir.mkdirs()
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).format(Date())
        val rawBase = settings.outputFileName.trim().ifBlank { project.name.trim() }
            .replace(Regex("""[\\/:*?"<>|\u0000-\u001F]"""), "_")
            .trim('.', ' ')
            .ifBlank { "Kiyori_Edit" }
        val ext = settings.format.extension
        val baseWithoutExt = rawBase.removeSuffix(".$ext")
        var counter = 0
        while (counter < 10_000) {
            val name = if (counter == 0) "${baseWithoutExt}_$stamp.$ext" else "${baseWithoutExt}_${stamp}_$counter.$ext"
            val candidate = File(dir, name)
            if (candidate.createNewFile()) {
                return candidate
            }
            counter++
        }
        error("无法为导出文件分配唯一名称")
    }

    internal fun resolveOutputFile(
        project: MediaProject,
        settings: ExportSettings,
        explicitOutputPath: String?,
    ): File {
        if (!explicitOutputPath.isNullOrBlank()) {
            val explicit = File(explicitOutputPath.trim())
            require(explicit.isAbsolute) { "导出路径必须是绝对路径" }
            require(!explicit.exists()) { "目标文件已存在，不会覆盖：${explicit.absolutePath}" }
            return explicit
        }
        val dir = KiyoriPaths.mediaStudioExportsDir()
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).format(Date())
        val rawBase = settings.outputFileName.trim().ifBlank { project.name.trim() }
            .replace(Regex("""[\\/:*?"<>|\u0000-\u001F]"""), "_")
            .trim('.', ' ')
            .ifBlank { "Kiyori_Edit" }
        val ext = settings.format.extension
        val baseWithoutExt = rawBase.removeSuffix(".$ext")
        var candidate = File(dir, "${baseWithoutExt}_$stamp.$ext")
        var counter = 1
        while (candidate.exists()) {
            candidate = File(dir, "${baseWithoutExt}_${stamp}_$counter.$ext")
            counter++
        }
        return candidate
    }

    internal data class FfmpegProgressSnapshot(
        val outTimeUs: Long,
        val fps: Float,
        val speed: Float,
        val ended: Boolean = false,
    )

    /**
     * Incremental tail reader for FFmpeg `-progress` files so long exports read O(delta) bytes
     * per tick instead of re-reading the entire growing file every 200ms (fixes F26).
     */
    internal class IncrementalProgressReader(private val file: File) {
        private var offset: Long = 0L
        private var outTimeUs: Long = 0L
        private var fps: Float = 0f
        private var speed: Float = 0f
        private var found: Boolean = false
        private var ended: Boolean = false
        private val carry = StringBuilder()

        fun poll(): FfmpegProgressSnapshot? {
            if (!file.isFile) return if (found) FfmpegProgressSnapshot(outTimeUs, fps, speed, ended) else null
            val len = file.length()
            if (len <= offset) {
                return if (found) FfmpegProgressSnapshot(outTimeUs, fps, speed, ended) else null
            }
            val chunk = runCatching {
                RandomAccessFile(file, "r").use { raf ->
                    raf.seek(offset)
                    val toRead = (len - offset).coerceAtMost(256 * 1024L).toInt()
                    val buf = ByteArray(toRead)
                    val read = raf.read(buf)
                    if (read > 0) {
                        offset += read
                        String(buf, 0, read, Charsets.UTF_8)
                    } else ""
                }
            }.getOrDefault("")
            if (chunk.isNotEmpty()) {
                carry.append(chunk)
                val lastNewline = carry.lastIndexOf('\n')
                if (lastNewline >= 0) {
                    val complete = carry.substring(0, lastNewline + 1)
                    carry.delete(0, lastNewline + 1)
                    consumeLines(complete)
                }
            }
            return if (found) FfmpegProgressSnapshot(outTimeUs, fps, speed, ended) else null
        }

        private fun consumeLines(text: String) {
            for (line in text.lineSequence()) {
                val idx = line.indexOf('=')
                if (idx <= 0) continue
                val key = line.substring(0, idx).trim()
                val value = line.substring(idx + 1).trim()
                when (key) {
                    "out_time_us", "out_time_ms" -> {
                        val parsed = value.toLongOrNull()
                        if (parsed != null && parsed >= 0L) {
                            outTimeUs = maxOf(outTimeUs, parsed)
                            found = true
                        }
                    }
                    "out_time" -> {
                        val parsedUs = parseClockTimeToUs(value)
                        if (parsedUs != null && parsedUs >= 0L) {
                            outTimeUs = maxOf(outTimeUs, parsedUs)
                            found = true
                        }
                    }
                    "fps" -> fps = value.toFloatOrNull() ?: fps
                    "speed" -> speed = value.removeSuffix("x").toFloatOrNull() ?: speed
                    "progress" -> if (value.equals("end", ignoreCase = true)) {
                        ended = true
                        found = true
                    }
                }
            }
        }
    }

    internal fun parseProgressFile(file: File): FfmpegProgressSnapshot? {
        if (!file.isFile || file.length() <= 0L) return null
        val text = runCatching { file.readText(Charsets.UTF_8) }.getOrNull() ?: return null
        var outTimeUs = 0L
        var fps = 0f
        var speed = 0f
        var found = false
        var ended = false
        for (line in text.lineSequence()) {
            val idx = line.indexOf('=')
            if (idx <= 0) continue
            val key = line.substring(0, idx).trim()
            val value = line.substring(idx + 1).trim()
            when (key) {
                "out_time_us", "out_time_ms" -> {
                    val parsed = value.toLongOrNull()
                    if (parsed != null && parsed >= 0L) {
                        outTimeUs = maxOf(outTimeUs, parsed)
                        found = true
                    }
                }
                "out_time" -> {
                    val parsedUs = parseClockTimeToUs(value)
                    if (parsedUs != null && parsedUs >= 0L) {
                        outTimeUs = maxOf(outTimeUs, parsedUs)
                        found = true
                    }
                }
                "fps" -> fps = value.toFloatOrNull() ?: fps
                "speed" -> speed = value.removeSuffix("x").toFloatOrNull() ?: speed
                "progress" -> if (value.equals("end", ignoreCase = true)) {
                    ended = true
                    found = true
                }
            }
        }
        return if (found) FfmpegProgressSnapshot(outTimeUs, fps, speed, ended) else null
    }

    internal fun parseClockTimeToUs(raw: String): Long? {
        val parts = raw.trim().split(':')
        if (parts.size != 3) return null
        val h = parts[0].toLongOrNull() ?: return null
        val m = parts[1].toLongOrNull() ?: return null
        val secDouble = parts[2].toDoubleOrNull() ?: return null
        if (h < 0 || m < 0 || secDouble < 0.0) return null
        return ((h * 3600.0 + m * 60.0 + secDouble) * 1_000_000.0).toLong()
    }
}
