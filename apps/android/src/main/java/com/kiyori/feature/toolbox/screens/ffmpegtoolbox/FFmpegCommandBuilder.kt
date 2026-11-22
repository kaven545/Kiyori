package com.kiyori.feature.toolbox.screens.ffmpegtoolbox

internal enum class MediaOperation(val title: String, val extension: String) {
    TRANSCODE("转换 MP4", "mp4"), COMPRESS("压缩视频", "mp4"), TRIM("截取片段", "mp4"), AUDIO("提取音频", "m4a"), GIF("生成 GIF", "gif")
}

/** 所有预置命令与表单共用非交互、不覆盖策略；现有文件不能触发无人可答的覆盖提示。 */
internal fun nonOverwritingMediaCommand(options: String): String = "-nostdin -n $options"

/** 常用任务只生成待审阅命令；-n 明确禁止覆盖已有文件，避免等待覆盖提示导致任务挂住。 */
internal fun buildMediaCommand(operation: MediaOperation, input: String, output: String, start: String, duration: String): String {
    fun path(value: String): String {
        val clean = value.trim()
        require(clean.startsWith('/') && clean.none { it == '"' || it == '\\' || it.isISOControl() }) {
            "请输入 Android 绝对文件路径；包含双引号或反斜杠的路径请在高级命令中转义。"
        }
        return "\"$clean\""
    }
    val source = path(input)
    val target = path(output)
    require(java.nio.file.Paths.get(input.trim()).normalize() != java.nio.file.Paths.get(output.trim()).normalize()) { "输入与输出不能是同一个文件。" }
    require(output.trim().substringAfterLast('.').lowercase(java.util.Locale.ROOT) == operation.extension) { "此操作的输出扩展名应为 .${operation.extension}。" }
    val h264 = "-c:v libopenh264 -profile:v constrained_baseline -pix_fmt yuv420p -c:a aac"
    val options = when (operation) {
        MediaOperation.TRANSCODE -> "-i $source $h264"
        MediaOperation.COMPRESS -> "-i $source -vf \"scale=w='min(1280,iw)':h='min(720,ih)':force_original_aspect_ratio=decrease:force_divisible_by=2\" $h264 -b:v 2M -b:a 128k"
        MediaOperation.AUDIO -> "-i $source -vn -c:a aac"
        MediaOperation.GIF -> "-i $source -vf \"fps=10,scale=320:-1:flags=lanczos\""
        MediaOperation.TRIM -> {
            val from = start.toDoubleOrNull()
            val length = duration.toDoubleOrNull()
            require(from != null && from.isFinite() && from >= 0 && length != null && length.isFinite() && length > 0) { "起点应为非负秒数，时长必须大于 0。" }
            "-ss $from -i $source -t $length $h264"
        }
    }
    return nonOverwritingMediaCommand("$options $target")
}

/**
 * 按输入文件推荐不覆盖原文件的输出路径：同目录、原名加操作后缀、使用该操作的扩展名。
 * 输入不是绝对路径时返回 null，由用户手动填写；命令里仍有 `-n` 防止覆盖已有文件。
 */
internal fun suggestMediaOutputPath(input: String, operation: MediaOperation): String? {
    val clean = input.trim()
    if (!clean.startsWith('/') || clean.endsWith('/')) return null
    val directory = clean.substringBeforeLast('/')
    val name = clean.substringAfterLast('/')
    val base = name.substringBeforeLast('.', name).ifBlank { return null }
    val suffix = when (operation) {
        MediaOperation.TRANSCODE -> "converted"
        MediaOperation.COMPRESS -> "compressed"
        MediaOperation.TRIM -> "clip"
        MediaOperation.AUDIO -> "audio"
        MediaOperation.GIF -> "anim"
    }
    return "$directory/${base}_$suffix.${operation.extension}"
}
