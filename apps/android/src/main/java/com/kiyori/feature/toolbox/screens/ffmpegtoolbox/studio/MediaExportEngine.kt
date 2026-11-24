package com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio

import android.content.Context
import android.net.Uri
import com.ai.assistance.operit.core.ffmpeg.runtime.FFmpegRuntimeClient
import com.ai.assistance.operit.core.ffmpeg.runtime.FFmpegRuntimeTerminalState
import com.kiyori.platform.storage.KiyoriPaths
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class ExportResult(
    val outputPath: String,
    val sizeBytes: Long,
    val elapsedMs: Long,
    val logTail: String,
)

internal object MediaExportEngine {

    suspend fun exportProject(
        context: Context,
        project: MediaProject,
        settings: ExportSettings,
        explicitOutputPath: String? = null,
        onProgress: (ExportProgressState) -> Unit,
    ): ExportResult = withContext(Dispatchers.IO) {
        val startedAt = System.currentTimeMillis()
        onProgress(
            ExportProgressState(
                phase = ExportPhase.PREPARING,
                progress = 0.03f,
                statusText = "正在准备素材与字幕图层...",
            ),
        )

        val finalTarget = resolveOutputFile(project, settings, explicitOutputPath)
        finalTarget.parentFile?.mkdirs()

        // Pure text SRT export
        if (settings.format == ExportFormat.SRT) {
            require(project.textOverlays.isNotEmpty()) { "当前工程没有可导出的文字或字幕" }
            val srt = buildSrtContent(project.textOverlays)
            finalTarget.writeText(srt, Charsets.UTF_8)
            val elapsed = System.currentTimeMillis() - startedAt
            onProgress(
                ExportProgressState(
                    phase = ExportPhase.COMPLETED,
                    progress = 1f,
                    statusText = "SRT 字幕导出完成",
                    outputPath = finalTarget.absolutePath,
                    outputSizeBytes = finalTarget.length(),
                    elapsedMs = elapsed,
                ),
            )
            return@withContext ExportResult(finalTarget.absolutePath, finalTarget.length(), elapsed, "")
        }

        val sessionDir = File(KiyoriPaths.mediaStudioCacheDir(context), "export-${UUID.randomUUID()}")
        sessionDir.mkdirs()
        val progressFile = File(sessionDir, "progress.txt")
        val stagedFile = File(sessionDir, "staged.${settings.format.extension}")

        try {
            val (outW, outH) = project.resolveCanvasDimensions(settings.resolution)
            val renderedTexts = if (!settings.format.audioOnly && project.textOverlays.isNotEmpty()) {
                MediaOverlayRenderer.renderAll(
                    items = project.textOverlays,
                    canvasWidth = outW,
                    canvasHeight = outH,
                    outputDir = File(sessionDir, "overlays"),
                )
            } else {
                emptyList()
            }

            val plan = MediaProjectCompiler.compile(
                project = project,
                settings = settings,
                outputPath = stagedFile.absolutePath,
                renderedTextLayers = renderedTexts,
                progressFilePath = progressFile.absolutePath,
            )

            onProgress(
                ExportProgressState(
                    phase = ExportPhase.RENDERING,
                    progress = 0.06f,
                    statusText = "正在渲染 ${plan.description}...",
                ),
            )

            val response = coroutineScope {
                val monitorJob = launch(Dispatchers.IO) {
                    val expectedUs = (plan.expectedDurationMs.coerceAtLeast(100L)) * 1_000L
                    var lastRatio = 0.06f
                    var lastFps = 0f
                    var lastSpeed = 0f
                    while (isActive) {
                        delay(200L)
                        val elapsed = System.currentTimeMillis() - startedAt
                        val stats = parseProgressFile(progressFile)
                        if (stats != null) {
                            val computed = if (stats.ended) {
                                0.97f
                            } else {
                                (stats.outTimeUs.toDouble() / expectedUs.toDouble())
                                    .toFloat()
                                    .coerceIn(0.06f, 0.96f)
                            }
                            lastRatio = maxOf(lastRatio, computed)
                            if (stats.fps > 0.05f) lastFps = stats.fps
                            if (stats.speed > 0.02f) lastSpeed = stats.speed
                            onProgress(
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
                            // Keep elapsed clock & gentle pre-encoding heartbeat alive during filter graph init / reverse / palettegen
                            onProgress(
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

            onProgress(
                ExportProgressState(
                    phase = ExportPhase.FINALIZING,
                    progress = 0.98f,
                    statusText = "正在保存成品文件...",
                    elapsedMs = System.currentTimeMillis() - startedAt,
                ),
            )

            stagedFile.inputStream().use { input ->
                finalTarget.outputStream().use { output ->
                    input.copyTo(output, bufferSize = 64 * 1024)
                }
            }
            val finalSize = finalTarget.length()
            val elapsed = System.currentTimeMillis() - startedAt
            val tail = response.output.takeLast(1200)
            onProgress(
                ExportProgressState(
                    phase = ExportPhase.COMPLETED,
                    progress = 1f,
                    statusText = "导出完成",
                    outputPath = finalTarget.absolutePath,
                    outputSizeBytes = finalSize,
                    elapsedMs = elapsed,
                    logTail = tail,
                ),
            )
            ExportResult(
                outputPath = finalTarget.absolutePath,
                sizeBytes = finalSize,
                elapsedMs = elapsed,
                logTail = tail,
            )
        } finally {
            sessionDir.deleteRecursively()
        }
    }

    suspend fun copyFileToSafUri(context: Context, sourcePath: String, targetUri: Uri): Long =
        withContext(Dispatchers.IO) {
            val source = File(sourcePath)
            require(source.isFile) { "源文件不存在：$sourcePath" }
            val resolver = context.contentResolver
            val output = requireNotNull(resolver.openOutputStream(targetUri)) { "无法写入目标位置" }
            output.use { out ->
                source.inputStream().use { inp ->
                    inp.copyTo(out, bufferSize = 64 * 1024)
                }
            }
            source.length()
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
                        outTimeUs = parsed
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
