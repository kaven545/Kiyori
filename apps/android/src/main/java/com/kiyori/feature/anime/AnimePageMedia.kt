package com.kiyori.feature.anime

import org.json.JSONObject
import org.jsoup.Jsoup
import java.net.URLDecoder
import java.util.Base64

/** MacCMS播放数据只提取JSON，不执行站点脚本；加密标识1为百分号、2为Base64后百分号解码。 */
internal fun animePlayerPageMedia(html: String,pageUrl: String): String? {
    return animePlayerPageMediaCandidates(html,pageUrl).firstOrNull()
}

/** 只读取播放器声明的媒体候选；是否可播放由真实HTTP样本验证，不能只凭后缀。 */
internal fun animePlayerPageMediaCandidates(html: String,pageUrl: String): List<String> {
    val result = linkedSetOf<String>()
    animeMacCmsPageMedia(html,pageUrl)?.let(result::add)
    val document = Jsoup.parse(html)
    document.select("video[src], video source[src]").forEach { node ->
        runCatching { animeUrl(node.attr("src"),pageUrl) }.getOrNull()?.let(result::add)
    }
    // Artplayer/DPlayer/XGPlayer 等将媒体直接声明在配置对象，不一定立即发起请求（例如 autoplay=false）。
    val property = Regex("(?:[\"']?(?:url|src|file|source|video_url|play_url|m3u8|streamUrl|hlsUrl)[\"']?)\\s*:\\s*([\"'])((?:\\\\.|[^\"'\\\\])*)\\1")
    document.select("script").forEach { script ->
        property.findAll(script.data()).forEach { match ->
            val raw = runCatching { org.json.JSONTokener(match.groupValues[1]+match.groupValues[2]+match.groupValues[1]).nextValue() as? String }.getOrNull()
            raw?.let { runCatching { animeUrl(it,pageUrl) }.getOrNull() }
                ?.takeIf(::isAnimeDirectMedia)?.let(result::add)
        }
    }
    return result.take(32)
}

/** 只跟随播放器iframe；空src、跟踪像素和广告iframe不应抢占当前解析页。 */
internal fun animePlayerFrames(html: String,pageUrl: String): List<String> = Jsoup.parse(html).select("iframe[src]")
    .filter { frame ->
        val identity = (frame.id()+" "+frame.className()+" "+frame.parent()?.id()+" "+frame.parent()?.className()).lowercase()
        frame.attr("src").isNotBlank() && (frame.hasAttr("allowfullscreen") ||
            identity.contains("player") || identity.contains("video") || identity.contains("playfram") ||
            (frame.attr("width").removeSuffix("px").toIntOrNull() ?: 0) >= 200 &&
            (frame.attr("height").removeSuffix("px").toIntOrNull() ?: 0) >= 120)
    }.mapNotNull { frame -> runCatching { animeUrl(frame.attr("src"),pageUrl) }.getOrNull() }
    .filterNot { it.contains("googleads",true) }.distinct()

private fun animeMacCmsPageMedia(html: String,pageUrl: String): String? {
    val scripts = Jsoup.parse(html).select("script").map { it.data() }
    for(script in scripts) {
        for(match in Regex("(?:var\\s+)?player_[A-Za-z0-9_]+\\s*=\\s*\\{").findAll(script)) {
            val start = match.range.last
            var depth = 0; var quote = false; var escaped = false
            for(i in start until script.length) {
                val c = script[i]
                if(escaped) { escaped = false; continue }
                if(quote && c == '\\') { escaped = true; continue }
                if(c == '"') { quote = !quote; continue }
                if(quote) continue
                if(c == '{') depth++
                if(c == '}' && --depth == 0) {
                    val data = runCatching { JSONObject(script.substring(start,i+1)) }.getOrNull() ?: break
                    val raw = data.optString("url")
                    val decoded = runCatching { when(data.optInt("encrypt")) {
                        1 -> URLDecoder.decode(raw.replace("+","%2B"),"UTF-8")
                        2 -> URLDecoder.decode(String(Base64.getDecoder().decode(raw),Charsets.UTF_8).replace("+","%2B"),"UTF-8")
                        else -> raw
                    } }.getOrNull() ?: break
                    val url = runCatching { animeUrl(decoded,pageUrl) }.getOrNull()
                    if(url != null && isAnimeDirectMedia(url)) return url
                    break
                }
            }
        }
    }
    return null
}
