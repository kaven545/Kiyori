package com.kiyori.feature.anime

import android.content.Context
import com.kiyori.runtime.browser.browser.*
import com.kiyori.runtime.player.*
import com.kiyori.runtime.tools.builtin.standard.StandardBrowserSessionTools
import kotlinx.coroutines.*
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject

/** 临时浏览入口只借用既有解析协议，不安装成来源规则或伪造 Bangumi 条目。 */
internal fun animeBrowserRule(url: String,userAgent: String = WEB_SESSION_ANDROID_USER_AGENT): AnimeRule = AnimeRule.parse(
    JSONObject().put("api",1).put("name","浏览器链接").put("version","1.0").put("baseURL",url).put("userAgent",userAgent)
        .put("searchURL",url).put("searchList","//a").put("searchName",".").put("searchResult","@href")
        .put("chapterRoads","//a").put("chapterResult","@href"))

internal fun animeVideoLink(raw: String): String {
    val value = raw.trim()
    require(value.length <= 16384 && value.none { it <= ' ' }) { "请粘贴一个完整的视频 HTTP(S) 链接" }
    val url = value.toHttpUrlOrNull()
    require(url != null && url.encodedUsername.isEmpty() && url.encodedPassword.isEmpty()) { "仅支持不含账号密码的 HTTP(S) 视频链接" }
    return url.toString()
}

internal suspend fun playAnimeVideoLink(context: Context,raw: String) {
    val url = animeVideoLink(raw)
    val captured = withContext(Dispatchers.Main.immediate) {
        val tools = StandardBrowserSessionTools.getSharedInstance(context)
        StandardBrowserSessionTools.sessions.values.filter { it.profile == WebSessionProfile.NORMAL && !it.transientMediaResolver }
            .flatMap { session -> tools.snapshotMediaCandidates(session).filter { it.documentToken == session.credentialDocumentToken } }
            .filter { it.url == url && it.isActionableVideo }.maxByOrNull { it.lastDiscoveredAt }
    }
    val network = AnimeNetwork.sharedSource
    val media = if(captured != null) AnimeResolvedMedia(url,captured.requestHeaders,captured.displayMimeType,captured.cookieScopeUrl,captured.pageUrl)
        else {
            val ua = resolveWebSessionUserAgent(WebSessionBrowserSettingsStore.getInstance(context).state.value,url,null).userAgent
            AnimeBrowserResolver(context).resolve(animeBrowserRule(url,ua),url)
        }
    // 请求头与 Cookie 使用原浏览器事实；Range 确认正文后才交给唯一播放器。
    val mime = network.verifyMedia(media.url,media.headers)
    val request = PlayerMediaRequest("anime-link-${System.nanoTime()}",media.url,"视频链接",
        source = PlayerMediaSource.ANIME,headers = media.headers,downloadMimeType = mime ?: media.mime,
        persistPlaybackHistory = false,originalSourceType = "anime-link",sourcePageUrl = media.sourcePageUrl,
        cookieScopeUrl = media.cookieScopeUrl)
    val player = PlayerSession.getInstance(context)
    player.openQueue(listOf(request),0,PlayerPresentation.FULLSCREEN_PLAYER)
    player.requestFullscreenActivityLaunchWhenReady()
}
