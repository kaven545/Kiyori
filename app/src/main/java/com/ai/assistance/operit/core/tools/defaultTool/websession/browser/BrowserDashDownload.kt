package com.ai.assistance.operit.core.tools.defaultTool.websession.browser

/** FFmpeg 只读取本地分片，不接触 Cookie、签名 URL 或网络代理。参数数组保留特殊文件名。 */
internal fun browserDashMuxArguments(video: String, audio: String, output: String): List<String> = listOf(
    "-nostdin", "-y", "-i", video, "-i", audio,
    "-map", "0:v:0", "-map", "1:a:0", "-c", "copy", "-movflags", "+faststart", "-f", "mp4", output,
)
