package com.kiyori.feature.bilibili

import android.content.Context
import com.ai.assistance.operit.core.player.*
import com.ai.assistance.operit.ui.features.player.PlayerActivity
import com.kiyori.platform.bilibili.*
import com.kiyori.platform.bilibili.BANGUMI_UA
import com.kiyori.platform.bilibili.BangumiException
import com.kiyori.platform.bilibili.BiliDetail
import com.kiyori.platform.bilibili.BiliDownloadMode
import com.kiyori.platform.bilibili.BiliLibraryApi
import com.kiyori.platform.bilibili.BiliPart
import com.kiyori.platform.bilibili.BiliStream
import com.kiyori.platform.bilibili.BiliSubtitle
import com.kiyori.platform.bilibili.BiliSubtitleFormat
import com.kiyori.platform.bilibili.biliFileName
import com.kiyori.platform.bilibili.text
import com.kiyori.platform.bilibili.validateBangumiMediaUrl
import com.kiyori.runtime.browser.browser.BrowserDownloadManager
import com.kiyori.runtime.player.*
import com.kiyori.runtime.player.PlayerMediaRequest
import com.kiyori.runtime.player.PlayerMediaSource
import com.kiyori.runtime.player.PlayerOnlineSubtitle
import com.kiyori.runtime.player.PlayerPresentation
import com.kiyori.runtime.player.PlayerSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 页面仅提交明确选择的资源；下载生命周期、文件及输出目录仍由原 manager 持有。 */
internal class BiliLibraryActions(private val context: Context, private val api: BiliLibraryApi) {
    fun download(detail: BiliDetail, part: BiliPart, mode: BiliDownloadMode, video: BiliStream?, audio: BiliStream?): String {
        val primary = if (mode == BiliDownloadMode.AUDIO) audio else video
        if (primary == null || (mode == BiliDownloadMode.MERGED && audio == null)) throw BangumiException("请选择有效的视频和音轨")
        if (primary.preview || (mode == BiliDownloadMode.MERGED && audio?.preview == true))
            throw BangumiException("当前账号仅返回试看内容，不能作为完整视频下载；请检查账号权限后重新解析")
        val ext = if (mode == BiliDownloadMode.AUDIO) "m4a" else "mp4"
        return BrowserDownloadManager.getInstance(context).startHttpDownload(
            sessionId = "bilibili:${part.key}", url = validateBangumiMediaUrl(primary.url),
            suggestedFileName = "${biliFileName(detail.title)}_${biliFileName(part.title)}_${primary.id}_${primary.codecFamily}_${mode.name.lowercase()}.$ext",
            mimeType = if (mode == BiliDownloadMode.AUDIO) "audio/mp4" else "video/mp4",
            headers = mapOf("User-Agent" to BANGUMI_UA, "Referer" to part.referer),
            companionAudioUrl = if (mode == BiliDownloadMode.MERGED) audio?.url else null,
        ).id
    }
    suspend fun subtitle(detail: BiliDetail, part: BiliPart, subtitle: BiliSubtitle, format: BiliSubtitleFormat): String {
        val text = api.subtitleText(subtitle, format)
        return withContext(Dispatchers.IO) {
            BrowserDownloadManager.getInstance(context).startInlineDownload(
                sessionId = "bilibili:${part.key}", type = "inline",
                suggestedFileName = "${biliFileName(detail.title)}_${biliFileName(part.title)}_${biliFileName(subtitle.language)}.${format.name.lowercase()}",
                mimeType = if (format == BiliSubtitleFormat.JSON) "application/json" else "text/plain",
                bytes = text.toByteArray(Charsets.UTF_8), sourceUrl = part.referer,
            ).id
        }
    }
    suspend fun danmaku(detail: BiliDetail, part: BiliPart): String {
        val xml = api.danmaku(part)
        return withContext(Dispatchers.IO) {
            BrowserDownloadManager.getInstance(context).startInlineDownload(
                sessionId = "bilibili:${part.key}", type = "inline",
                suggestedFileName = "${biliFileName(detail.title)}_${biliFileName(part.title)}_danmaku.xml",
                mimeType = "application/xml", bytes = xml.toByteArray(Charsets.UTF_8), sourceUrl = part.referer,
            ).id
        }
    }
    fun cover(detail: BiliDetail, part: BiliPart): String {
        val uri = java.net.URI(detail.cover)
        val host = uri.host?.lowercase().orEmpty()
        require(uri.scheme in setOf("https", "http") && uri.userInfo == null && uri.port in setOf(-1, 80, 443) &&
            (host == "hdslb.com" || host.endsWith(".hdslb.com"))) { "封面地址不受支持" }
        return BrowserDownloadManager.getInstance(context).startHttpDownload(
            sessionId = "bilibili:${part.key}", url = detail.cover,
            mimeType = null,
            suggestedFileName = "${biliFileName(detail.title)}_cover.${uri.path.substringAfterLast('.', "jpg").takeIf { it in setOf("jpg", "png", "webp", "jpeg") } ?: "jpg"}",
            headers = mapOf("User-Agent" to BANGUMI_UA, "Referer" to part.referer),
        ).id
    }
    fun play(detail: BiliDetail, part: BiliPart, video: BiliStream, audio: BiliStream?, available: BiliStreams,
        presentation: PlayerPresentation = PlayerPresentation.FULLSCREEN_PLAYER) {
        val needsPermission = presentation == PlayerPresentation.FLOATING_PLAYER && !android.provider.Settings.canDrawOverlays(context)
        fun request(p: BiliPart, v: BiliStream, a: BiliStream?, streams: BiliStreams): PlayerMediaRequest = PlayerMediaRequest(
            "bili-${p.key}-${System.nanoTime()}", v.url, "${detail.title} · ${p.title}",
            headers = mapOf("User-Agent" to BANGUMI_UA, "Referer" to p.referer), source = PlayerMediaSource.BILIBILI,
            externalAudioUri = a?.url, bilibiliCid = p.cid, persistPlaybackHistory = false, originalSource = p.referer, originalSourceType = "bilibili",
            downloadBlockedReason = if (v.preview || a?.preview == true) "当前账号仅返回试看资源，请检查权限后重新解析完整视频" else null,
            onlineSubtitles = { api.subtitles(p).map { subtitle ->
                com.kiyori.runtime.player.PlayerOnlineSubtitle(subtitle.title, subtitle.language) {
                    api.subtitleText(subtitle, BiliSubtitleFormat.SRT)
                }
            } },
            qualityOptions = streams.video.distinctBy { it.id }.sortedByDescending { it.id }.map { PlayerQualityOption(it.id, it.label) },
            selectedQuality = v.id,
            resolveQuality = { quality ->
                // URL 有时效；切换时重新解析并严格核对返回画质，不把权限降级冒充成功。
                val next = api.streams(p, quality)
                val selected = next.video.firstOrNull { it.id == quality && it.codecFamily == v.codecFamily }
                    ?: next.video.firstOrNull { it.id == quality }
                    ?: throw BangumiException("当前账号无法播放所选画质，请检查权限")
                request(p, selected, next.audio.firstOrNull { it.id == a?.id } ?: next.audio.firstOrNull(), next)
            },
        )
        val queue = detail.parts.map { p ->
            val base = if (p.key == part.key) request(p, video, audio, available) else
                PlayerMediaRequest("bili-${p.key}", p.referer, "${detail.title} · ${p.title}", source = PlayerMediaSource.BILIBILI, persistPlaybackHistory = false)
            base.copy(resolveForPlayback = {
                val streams = api.streams(p, video.id)
                val v = streams.video.firstOrNull { it.id == streams.quality && it.codecFamily == video.codecFamily }
                    ?: streams.video.firstOrNull { it.id == streams.quality } ?: throw BangumiException("当前分集没有可播放视频")
                request(p, v, streams.audio.firstOrNull { it.id == audio?.id } ?: streams.audio.firstOrNull(), streams)
            })
        }
        val player = PlayerSession.getInstance(context)
        player.openQueue(queue, detail.parts.indexOfFirst { it.key == part.key },
            if (needsPermission) PlayerPresentation.FULLSCREEN_PLAYER else presentation)
        if (needsPermission || presentation == PlayerPresentation.FULLSCREEN_PLAYER)
            context.startActivity(PlayerActivity.createReuseSessionIntent(context, requestFloating = needsPermission)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
