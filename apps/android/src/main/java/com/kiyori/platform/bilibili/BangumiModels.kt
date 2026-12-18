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
internal data class BangumiEpisode(val id: Long, val cid: Long, val title: String, val longTitle: String, val badge: String, val aid: Long = 0) {
    val displayTitle: String get() = listOf(title, longTitle).filter { it.isNotBlank() }.joinToString(" · ")
}
internal data class BangumiSeason(
    val card: BangumiCard, val description: String, val metadata: String, val statistics: String,
    val episodes: List<BangumiEpisode>, val seasons: List<BangumiCard>,
)
internal class BangumiException(message: String, val apiCode: Int? = null) : Exception(message)
internal data class BangumiReference(val id: Long, val episode: Boolean)
internal fun parseBangumiReference(text: String): BangumiReference? {
    val match =
        Regex(
            "(?:^|[/=\\s【】\\[\\]()（）:：])(ss|ep)([1-9][0-9]*)(?:[/?#&\\s.,;，。；、】\\])）]|$)",
            RegexOption.IGNORE_CASE,
        ).find(text.trim()) ?: return null
    val id = match.groupValues[2].toLongOrNull() ?: return null
    return BangumiReference(id, match.groupValues[1].equals("ep", ignoreCase = true))
}
internal fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else
    (0 until length()).mapNotNull { optJSONObject(it) }
internal fun JSONObject.text(key: String): String = if (isNull(key)) "" else optString(key)
internal fun bangumiCover(raw: String): String = if (raw.startsWith("//")) "https:$raw" else raw
internal fun parseBangumiCard(json: JSONObject): BangumiCard = BangumiCard(
    json.optLong("season_id"), json.text("title").replace(Regex("</?em[^>]*>"), ""),
    bangumiCover(json.text("cover")), listOf(json.text("index_show"), json.text("areas"), json.text("styles"))
        .filter { it.isNotBlank() }.joinToString(" · "), json.text("badge"), json.text("order"),
    bangumiScore(json),
)
/** 索引、搜索和详情使用不同评分字段；只显示实际有效评分，不把暂无评分写成 0 分。 */
internal fun bangumiScore(json: JSONObject): String {
    val raw = when {
        json.has("score") -> json.text("score")
        json.optJSONObject("media_score") != null -> json.getJSONObject("media_score").text("score")
        json.has("media_score") -> json.text("media_score")
        else -> json.optJSONObject("rating")?.text("score").orEmpty()
    }
    val score = raw.toDoubleOrNull() ?: return ""
    return if (score.isFinite() && score > 0 && score <= 10)
        String.format(java.util.Locale.ROOT, "%.1f", score) else ""
}
internal fun parseBangumiSeason(json: JSONObject): BangumiSeason {
    val episodes = (json.optJSONArray("episodes").objects() + json.optJSONArray("section").objects()
        .flatMap { it.optJSONArray("episodes").objects() }).map { ep ->
        BangumiEpisode(ep.optLong("ep_id", ep.optLong("id")), ep.optLong("cid"), ep.text("title"), ep.text("long_title"), ep.text("badge"), ep.optLong("aid"))
    }.filter { it.id > 0 }.distinctBy { it.id }
    val stat = json.optJSONObject("stat") ?: JSONObject()
    return BangumiSeason(
        parseBangumiCard(json).copy(subtitle = json.optJSONObject("new_ep")?.text("desc").orEmpty(),
            score = bangumiScore(json)),
        json.text("evaluate"), (json.optJSONArray("areas").objects().map { it.text("name") } +
            listOf(json.optJSONObject("publish")?.text("pub_time_show").orEmpty())).filter { it.isNotBlank() }.joinToString(" · "),
        listOf("播放" to "views", "弹幕" to "danmakus", "收藏" to "favorite", "点赞" to "likes", "投币" to "coins")
            .joinToString(" · ") { (label, key) -> "$label ${stat.optLong(key)}" }, episodes,
        json.optJSONArray("seasons").objects().map {
            parseBangumiCard(it).copy(title = it.text("season_title").ifBlank { it.text("title") })
        }.filter { it.id > 0 }.distinctBy { it.id },
    )
}

internal data class BangumiPlayback(val video: String, val audio: String, val quality: Int, val qualities: List<Pair<Int, String>>, val preview: Boolean = false)
internal fun parseBangumiPlayback(json: JSONObject): BangumiPlayback {
    requireBiliUnencryptedMedia(json)
    if (json.text("v_voucher").isNotBlank()) throw BangumiException("哔哩哔哩要求验证，请在浏览器完成验证后重试")
    val videos = json.optJSONObject("dash")?.optJSONArray("video").objects()
    val audios = json.optJSONObject("dash")?.optJSONArray("audio").objects()
    val quality = json.optInt("quality")
    val video = videos.filter { it.optInt("id") == quality }.let { same ->
        same.firstOrNull { it.optInt("codecid") == 7 } ?: same.firstOrNull()
    } ?: throw BangumiException("当前账号没有可播放的视频，请检查会员、地区或登录状态")
    val audio = audios.firstOrNull { it.optInt("id") == 30280 } ?: audios.firstOrNull()
        ?: throw BangumiException("服务未返回可播放的音轨")
    val ids = json.optJSONArray("accept_quality") ?: JSONArray()
    val labels = json.optJSONArray("accept_description") ?: JSONArray()
    return BangumiPlayback(biliDashMediaUrl(video), biliDashMediaUrl(audio), quality,
        (0 until ids.length()).map { ids.getInt(it) to labels.optString(it, ids.getInt(it).toString()) },
        json.optBoolean("is_preview") || json.optInt("is_preview") == 1 || json.text("play_video_type") == "preview")
}

internal fun requireBiliUnencryptedMedia(json: JSONObject) {
    if (json.optBoolean("has_drm") || json.optInt("has_drm") == 1 ||
        json.optInt("drm_tech_type") > 0 || json.optJSONObject("drm_tech_type") != null) {
        throw BangumiException("此媒体受 DRM 保护，当前播放器与下载器不支持，请在哔哩哔哩官方客户端观看")
    }
}

/** 官方 DASH 的两种字段结构；只读取声明的主地址，不在校验失败时静默换源。 */
internal fun biliDashMediaUrl(stream: JSONObject): String {
    val primary = stream.text("baseUrl").ifBlank { stream.text("base_url") }.ifBlank {
        val first = (stream.optJSONArray("baseUrls") ?: stream.optJSONArray("base_urls"))?.opt(0)
        when (first) {
            is String -> first
            is JSONObject -> first.text("baseUrl").ifBlank { first.text("base_url") }
            else -> ""
        }
    }
    return validateBangumiMediaUrl(primary)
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
    // 2026-09 官方 UGC/PGC playurl 的边缘节点使用此 HTTPS 端口和路径；
    // 不接受整个合作域、HTTP 或其他端口，且下载/播放仍不携带账号凭据。
    val edge = host.endsWith(".edge.mountaintoys.cn") && uri.scheme == "https" && uri.port == 4483 &&
        uri.path.startsWith("/upgcxcode/") && uri.normalize().path == uri.path
    val standard = listOf("bilivideo.com", "bilivideo.cn", "bilivideo.net", "bilibili.com")
        .any { host == it || host.endsWith(".$it") } && (uri.port in setOf(-1, 80, 443) || (uri.port == 8082 && mcdn))
    if (uri.scheme !in setOf("https", "http") || uri.userInfo != null || uri.fragment != null || !(standard || edge)) {
        throw BangumiException("播放服务返回了不受支持的媒体地址")
    }
    return raw
}
