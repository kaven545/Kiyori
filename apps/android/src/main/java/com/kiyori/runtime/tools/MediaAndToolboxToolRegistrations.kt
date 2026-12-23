package com.kiyori.runtime.tools

import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.tools.StringResultData
import com.ai.assistance.operit.data.model.ToolResult
import com.kiyori.runtime.tools.builtin.ToolGetter

private const val CALCULATION_PREFIX = "Calculation result: "

/** 保持原工具的字符串协议。仅解析工具账本里的精确结果，不从聊天文本推测数值。 */
internal fun calculationValue(value: String?): Double? =
    value?.takeIf { it.startsWith(CALCULATION_PREFIX) }?.removePrefix(CALCULATION_PREFIX)
        ?.toDoubleOrNull()?.takeIf { it.isFinite() && value == CALCULATION_PREFIX + it }

internal fun executeCalculation(tool: com.ai.assistance.operit.data.model.AITool): ToolResult {
    val expression = tool.parameters.find { it.name == "expression" }?.value?.trim() ?: ""
    if (expression.isEmpty()) {
        return ToolResult(
            toolName = tool.name,
            success = false,
            result = StringResultData(""),
            error = "Calculation error: expression must not be empty"
        )
    }
    return try {
        val result = ToolGetter.getCalculator().evalExpression(expression)
        if (!result.isFinite()) {
            val label = when {
                result.isNaN() -> "NaN"
                result == Double.POSITIVE_INFINITY -> "Infinity"
                else -> "-Infinity"
            }
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(CALCULATION_PREFIX + label),
                error = "Non-finite arithmetic result ($label): check for division by zero or invalid domain"
            )
        }
        ToolResult(tool.name, true, StringResultData(CALCULATION_PREFIX + result))
    } catch (e: Exception) {
        ToolResult(tool.name, false, StringResultData(""), error = "Calculation error: ${e.message}")
    }
}

internal fun ToolRegistrationContext.registerMediaAndToolboxTools() {
    // 音乐播放工具
    val musicLibraryTools = com.kiyori.runtime.tools.builtin.standard.StandardMusicLibraryTools(context)
    handler.registerSuspendTool(
        name = "music_library",
        descriptionGenerator = { _ -> "Use Kiyori music library and player" },
        executor = { tool -> musicLibraryTools.execute(tool) }
    )
    // 音视频剪辑工作台（人机协同多轨时间轴）
    val mediaStudioTools = com.kiyori.runtime.tools.builtin.standard.StandardMediaStudioTools(context)
    handler.registerSuspendTool(
        name = "media_studio",
        descriptionGenerator = { _ -> "Collaborate on Kiyori Media Studio timeline project" },
        executor = { tool -> mediaStudioTools.execute(tool) }
    )
    // 内置题库工作台（医学与通用多学科题库检索、刷题、建库、导入与学习分析）
    val questionBankTools = com.kiyori.runtime.tools.builtin.standard.StandardQuestionBankTools(context)
    handler.registerSuspendTool(
        name = "question_bank",
        descriptionGenerator = { _ -> "Use Kiyori Question Bank (search, browse, author, import, study records)" },
        executor = { tool -> questionBankTools.execute(tool) }
    )
    // 网页打包工作台（网址/多网页/HTML 项目管理、预检、Android APK 签名构建与 Windows 导出）
    val webPackagerTools = com.kiyori.runtime.tools.builtin.standard.StandardWebPackagerTools(context)
    handler.registerSuspendTool(
        name = "web_packager",
        descriptionGenerator = { _ -> "Use Kiyori Web Packager (manage web/HTML projects, preflight, build signed APK & Windows app)" },
        executor = { tool -> webPackagerTools.execute(tool) }
    )
    // 内置原生天气服务（与工具箱「天气」及首页天气胶囊共享同一 WeatherRepository 缓存、定位与和风/免费多源引擎）
    val weatherTools = com.kiyori.runtime.tools.builtin.standard.StandardWeatherTools(context)
    handler.registerSuspendTool(
        name = "weather_service",
        descriptionGenerator = { _ -> "Use Kiyori unified Weather Service (QWeather + Open-Meteo + MET Norway)" },
        executor = { tool -> weatherTools.execute(tool) }
    )
    val musicPlaybackTools = ToolGetter.getMusicPlaybackTools(context)

    handler.registerSuspendTool(
            name = "music_play",
            descriptionGenerator = { tool ->
                val source = tool.parameters.find { it.name == "source" }?.value ?: ""
                "Play music: $source"
            },
            executor = { tool ->
                musicPlaybackTools.play(tool)
            }
    )

    handler.registerSuspendTool(
            name = "music_play_queue",
            descriptionGenerator = { tool ->
                val items = tool.parameters.find { it.name == "items" }?.value ?: ""
                "Play music queue: $items"
            },
            executor = { tool ->
                musicPlaybackTools.playQueue(tool)
            }
    )

    handler.registerSuspendTool(
            name = "music_pause",
            descriptionGenerator = { _ -> "Pause music playback" },
            executor = { tool ->
                musicPlaybackTools.pause(tool)
            }
    )

    handler.registerSuspendTool(
            name = "music_resume",
            descriptionGenerator = { _ -> "Resume music playback" },
            executor = { tool ->
                musicPlaybackTools.resume(tool)
            }
    )

    handler.registerSuspendTool(
            name = "music_stop",
            descriptionGenerator = { _ -> "Stop music playback" },
            executor = { tool ->
                musicPlaybackTools.stop(tool)
            }
    )

    handler.registerSuspendTool(
            name = "music_seek",
            descriptionGenerator = { tool ->
                val positionMs = tool.parameters.find { it.name == "position_ms" }?.value ?: ""
                "Seek music playback to ${positionMs}ms"
            },
            executor = { tool ->
                musicPlaybackTools.seek(tool)
            }
    )

    handler.registerSuspendTool(
            name = "music_set_volume",
            descriptionGenerator = { tool ->
                val volume = tool.parameters.find { it.name == "volume" }?.value ?: ""
                "Set music playback volume to $volume"
            },
            executor = { tool ->
                musicPlaybackTools.setVolume(tool)
            }
    )

    handler.registerSuspendTool(
            name = "music_status",
            descriptionGenerator = { _ -> "Get music playback status" },
            executor = { tool ->
                musicPlaybackTools.status(tool)
            }
    )

    // 计算器工具
    handler.registerTool(
            name = "calculate",
            descriptionGenerator = { tool ->
                val expression = tool.parameters.find { it.name == "expression" }?.value ?: ""
                s(R.string.toolreg_calculate_desc, expression)
            },
            executor = { tool -> executeCalculation(tool) }
    )

    // FFmpeg工具 - 执行通用FFmpeg命令
    handler.registerTool(
            name = "ffmpeg_execute",
            descriptionGenerator = { tool ->
                val command = tool.parameters.find { it.name == "command" }?.value ?: ""
                s(R.string.toolreg_ffmpeg_execute_desc, command)
            },
            executor = ToolGetter.getFFmpegToolExecutor(context)
    )

    // FFmpeg信息工具 - 获取FFmpeg信息
    handler.registerTool(
            name = "ffmpeg_info",
            descriptionGenerator = { tool ->
                val section = tool.parameters.find { it.name == "section" }?.value ?: "summary"
                s(R.string.toolreg_ffmpeg_info_desc, section)
            },
            executor = ToolGetter.getFFmpegInfoToolExecutor(context)
    )

    // Android FFprobe工具 - 使用与转换验证相同的 :ffmpeg 执行面探测媒体
    handler.registerTool(
            name = "ffmpeg_probe",
            descriptionGenerator = { tool ->
                val inputPath = tool.parameters.find { it.name == "input_path" }?.value ?: ""
                s(R.string.toolreg_ffmpeg_probe_desc, inputPath)
            },
            executor = ToolGetter.getFFmpegProbeToolExecutor(context)
    )

    // FFmpeg视频转换工具 - 简化的视频转换接口
    handler.registerTool(
            name = "ffmpeg_convert",
            descriptionGenerator = { tool ->
                val inputPath = tool.parameters.find { it.name == "input_path" }?.value ?: ""
                val outputPath = tool.parameters.find { it.name == "output_path" }?.value ?: ""
                s(R.string.toolreg_ffmpeg_convert_desc, inputPath, outputPath)
            },
            executor = ToolGetter.getFFmpegConvertToolExecutor(context)
    )
}
