package com.kiyori.runtime.player

import android.content.Context
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.*
import com.kiyori.runtime.browser.browser.*
import com.kiyori.runtime.browser.browser.BrowserDownloadDestination
import com.kiyori.runtime.browser.browser.BrowserDownloadEngine
import com.kiyori.runtime.browser.browser.BrowserDownloadSettingsStore
import com.kiyori.runtime.browser.browser.PendingBrowserDownloadRequest
import com.kiyori.runtime.browser.browser.dispatchBrowserDownloadRequest
import com.kiyori.runtime.tools.builtin.standard.StandardBrowserSessionTools
import java.net.URI
import java.util.Locale
import java.util.UUID

internal fun playerDownloadUnavailableReason(request: PlayerMediaRequest?): String? = when {
    request == null -> "当前没有视频"
    request.downloadBlockedReason != null -> request.downloadBlockedReason
    request.uri.startsWith("file:", true) || request.uri.startsWith("content:", true) -> "这是本地视频，无需重复下载"
    !isPlayerNetworkMediaUri(request.uri) -> "当前资源不是可下载的 HTTP(S) 视频"
    runCatching { URI(request.uri).let { it.host.isNullOrBlank() || it.rawUserInfo != null } }.getOrDefault(true) -> "视频下载地址无效"
    request.externalAudioUri == null && (request.downloadMimeType?.substringBefore(';')?.trim().equals("application/dash+xml", true) ||
        request.uri.substringBefore('?').substringBefore('#').endsWith(".mpd", true)) -> "当前为 DASH 播放清单，需提供独立视频和音轨地址才能下载完整视频"
    else -> null
}

/** 确认后的当前媒体快照直接交给原下载所有者，避免把确认框留在全屏背后的浏览器。 */
internal fun downloadPlayerMedia(context: Context, request: PlayerMediaRequest, settings: PlayerSettings): Boolean {
    val pending = createPlayerDownloadRequest(request, settings, BrowserDownloadSettingsStore.getInstance(context).current.defaultEngine)
    return StandardBrowserSessionTools.getSharedInstance(context.applicationContext)
        .dispatchBrowserDownloadRequest(pending, request.externalAudioUri)
}

internal fun createPlayerDownloadRequest(request: PlayerMediaRequest, settings: PlayerSettings, defaultEngine: BrowserDownloadEngine): PendingBrowserDownloadRequest {
    require(playerDownloadUnavailableReason(request) == null) { "当前视频不可下载" }
    val destination = if (settings.videoDownloadDirectoryUri.isBlank()) BrowserDownloadDestination.FollowSettings
        else BrowserDownloadDestination.DocumentTree(settings.videoDownloadDirectoryUri, settings.videoDownloadDirectoryName)
    val mime = request.downloadMimeType?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT)
    val extension = if (request.externalAudioUri != null) "mp4" else when (mime) {
        "application/vnd.apple.mpegurl", "application/x-mpegurl" -> "m3u8"
        "application/dash+xml" -> "mpd"
        "video/webm" -> "webm"
        "video/x-matroska" -> "mkv"
        else -> URI(request.uri).path.orEmpty().substringAfterLast('.', "mp4").lowercase(Locale.ROOT).takeIf { it in setOf("mp4", "mkv", "webm", "mov", "m3u8", "mpd", "ts", "flv", "m4v") } ?: "mp4"
    }
    val title = request.title.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trim(' ', '.').take(100).ifBlank { "视频" }
    var base = if (title.endsWith(".$extension", true)) title.dropLast(extension.length + 1) else title
    // 文件系统限制的是 UTF-8 字节，不是 Kotlin 字符数；按码点裁剪，保留完整扩展名。
    while ((base + ".$extension").toByteArray(Charsets.UTF_8).size > 240) {
        base = base.substring(0, base.offsetByCodePoints(base.length, -1))
    }
    val name = "$base.$extension"
    return PendingBrowserDownloadRequest(
        requestId = UUID.randomUUID().toString(), sessionId = request.sourceSessionId ?: "player:${request.requestId}",
        url = request.uri, fileName = name, mimeType = mime ?: if (extension == "m3u8") "application/vnd.apple.mpegurl" else null,
        contentLength = -1, headers = request.headers.toMap(),
        // 分离音轨需要已有 FFmpeg 合并链；SAF 也由原内部引擎持有，不另建下载状态。
        engine = if (request.externalAudioUri != null || destination is BrowserDownloadDestination.DocumentTree) BrowserDownloadEngine.INTERNAL else defaultEngine,
        destination = destination,
    )
}
