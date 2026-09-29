package com.kiyori.platform.bilibili

import org.json.JSONArray
import org.json.JSONObject

// 页面结构与字段来自 xiaomiao-player@52c086cd 的 bili_bangumi.dart（GPL-3.0）。
internal data class BangumiCard(
    val id: Long, val title: String, val cover: String, val subtitle: String = "",
    val badge: String = "", val corner: String = "", val score: String = "", val episodeId: Long = 0,
)
internal data class BangumiPage(val items: List<BangumiCard>, val hasNext: Boolean)
internal data class BangumiFilter(val field: String, val name: String, val values: List<Pair<String, String>>)
internal data class BangumiDay(val date: String, val week: Int, val today: Boolean, val items: List<BangumiCard>)
internal data class BangumiEpisode(val id: Long, val cid: Long, val title: String, val longTitle: String, val badge: String) {
    val displayTitle: String get() = listOf(title, longTitle).filter { it.isNotBlank() }.joinToString(" · ")
}
internal data class BangumiSeason(
    val card: BangumiCard, val description: String, val metadata: String, val statistics: String,
    val episodes: List<BangumiEpisode>, val seasons: List<BangumiCard>,
)
internal class BangumiException(message: String) : Exception(message)
internal data class BangumiReference(val id: Long, val episode: Boolean)
internal fun parseBangumiReference(text: String): BangumiReference? {
    val match = Regex("(?:^|/)(ss|ep)([1-9][0-9]*)(?:[/?#\\s]|$)").find(text.trim()) ?: return null
    val id = match.groupValues[2].toLongOrNull() ?: return null
    return BangumiReference(id, match.groupValues[1] == "ep")
}
internal fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else
    (0 until length()).mapNotNull { optJSONObject(it) }
internal fun JSONObject.text(key: String): String = if (isNull(key)) "" else optString(key)
internal fun bangumiCover(raw: String): String = if (raw.startsWith("//")) "https:$raw" else raw
internal fun parseBangumiCard(json: JSONObject): BangumiCard = BangumiCard(
    json.optLong("season_id"), json.text("title").replace(Regex("</?em[^>]*>"), ""),
    bangumiCover(json.text("cover")), listOf(json.text("index_show"), json.text("areas"), json.text("styles"))
        .filter { it.isNotBlank() }.joinToString(" · "), json.text("badge"), json.text("order"),
    json.optJSONObject("media_score")?.text("score").orEmpty(),
)
internal fun parseBangumiSeason(json: JSONObject): BangumiSeason {
    val episodes = (json.optJSONArray("episodes").objects() + json.optJSONArray("section").objects()
        .flatMap { it.optJSONArray("episodes").objects() }).map { ep ->
        BangumiEpisode(ep.optLong("ep_id", ep.optLong("id")), ep.optLong("cid"), ep.text("title"), ep.text("long_title"), ep.text("badge"))
    }.filter { it.id > 0 }.distinctBy { it.id }
    val stat = json.optJSONObject("stat") ?: JSONObject()
    return BangumiSeason(
        parseBangumiCard(json).copy(subtitle = json.optJSONObject("new_ep")?.text("desc").orEmpty(),
            score = json.optJSONObject("rating")?.text("score").orEmpty()),
        json.text("evaluate"), (json.optJSONArray("areas").objects().map { it.text("name") } +
            listOf(json.optJSONObject("publish")?.text("pub_time_show").orEmpty())).filter { it.isNotBlank() }.joinToString(" · "),
        listOf("播放" to "views", "弹幕" to "danmakus", "收藏" to "favorite", "点赞" to "likes", "投币" to "coins")
            .joinToString(" · ") { (label, key) -> "$label ${stat.optLong(key)}" }, episodes,
        json.optJSONArray("seasons").objects().map { parseBangumiCard(it).copy(title = it.text("season_title")) }.filter { it.id > 0 },
    )
}

internal data class BangumiPlayback(val video: String, val audio: String, val quality: Int, val qualities: List<Pair<Int, String>>)
internal fun parseBangumiPlayback(json: JSONObject): BangumiPlayback {
    if (json.text("v_voucher").isNotBlank()) throw BangumiException("哔哩哔哩要求验证，请在浏览器完成验证后重试")
    val videos = json.optJSONObject("dash")?.optJSONArray("video").objects()
    val audios = json.optJSONObject("dash")?.optJSONArray("audio").objects()
    val quality = json.optInt("quality")
    val video = videos.filter { it.optInt("id") == quality }.let { same ->
        same.firstOrNull { it.optInt("codecid") == 7 } ?: same.firstOrNull()
    } ?: throw BangumiException("当前账号没有可播放的视频，请检查会员、地区或登录状态")
    val audio = audios.firstOrNull { it.optInt("id") == 30280 } ?: audios.firstOrNull()
        ?: throw BangumiException("服务未返回可播放的音轨")
    fun url(stream: JSONObject): String {
        val raw = stream.text("baseUrl").ifBlank { stream.text("base_url") }
        return validateBangumiMediaUrl(raw)
    }
    val ids = json.optJSONArray("accept_quality") ?: JSONArray()
    val labels = json.optJSONArray("accept_description") ?: JSONArray()
    return BangumiPlayback(url(video), url(audio), quality,
        (0 until ids.length()).map { ids.getInt(it) to labels.optString(it, ids.getInt(it).toString()) })
}

internal fun validateBangumiMediaUrl(raw: String): String {
    if (raw.length > 8192) throw BangumiException("播放地址超过大小限制")
    val uri = try { java.net.URI(raw) } catch (_: java.net.URISyntaxException) {
        // URI 异常带原始签名地址，不能直接进入 UI 或日志。
        throw BangumiException("播放服务返回了无效的媒体地址")
    }
    val host = uri.host?.lowercase().orEmpty()
    // 官方 playurl 的 MCDN 使用 8082；不能因一条合法 AV1/音轨地址而拒绝整个 DASH 响应。
    // 仅为该域和资源路径开放端口，仍不接受任意主机或任意服务端口。
    val mcdn = host.endsWith(".mcdn.bilivideo.cn") && uri.path.startsWith("/v1/resource/upgcxcode/")
    val portAllowed = uri.port in setOf(-1, 80, 443) || (uri.port == 8082 && mcdn)
    if (uri.scheme !in setOf("https", "http") || uri.userInfo != null || uri.fragment != null || !portAllowed ||
        listOf("bilivideo.com", "bilivideo.cn", "bilivideo.net", "bilibili.com").none { host == it || host.endsWith(".$it") }) {
        throw BangumiException("播放服务返回了不受支持的媒体地址")
    }
    return raw
}
