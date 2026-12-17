package com.kiyori.runtime.player

import com.kiyori.runtime.player.MusicCatalogApi.objects
import java.net.URLEncoder
import kotlin.math.roundToLong
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

internal data class MusicChartInfo(
    val source: String,
    val id: String,
    val name: String,
    val cover: String = "",
    val updateFrequency: String = "",
    val description: String = "",
    val period: String = "",
) {
    val key get() = "$source:chart:$id"
}

internal data class MusicDiscoveryPlaylist(
    val source: String,
    val id: String,
    val title: String,
    val author: String = "",
    val cover: String = "",
    val trackCount: Int = 0,
    val playCount: Long = 0L,
    val description: String = "",
) {
    val key get() = "$source:discover:$id"
    fun toCatalogEntry(): MusicCatalogEntry = MusicCatalogEntry(
        id = id,
        source = source,
        type = MusicSearchType.PLAYLIST,
        title = title,
        subtitle = buildList {
            if (author.isNotBlank()) add(author)
            if (playCount > 0) add("${formatMusicPlayCount(playCount)}次播放")
            if (trackCount > 0) add("${trackCount}首")
        }.joinToString(" · "),
        cover = cover,
    )
}

internal data class MusicDiscoveryPlaylistPage(
    val items: List<MusicDiscoveryPlaylist>,
    val hasMore: Boolean,
    val total: Int,
)

internal fun formatMusicPlayCount(count: Long): String = when {
    count >= 100_000_000L -> String.format(java.util.Locale.ROOT, "%.1f亿", count / 1e8)
    count >= 10_000L -> String.format(java.util.Locale.ROOT, "%.1f万", count / 1e4)
    else -> count.toString()
}

internal val MUSIC_DISCOVERY_PLATFORMS = linkedMapOf(
    "wy" to "网易云",
    "tx" to "QQ 音乐",
    "kg" to "酷狗",
    "kw" to "酷我",
)

internal val MUSIC_WY_PLAYLIST_CATEGORIES = listOf(
    "全部", "华语", "流行", "欧美", "日语", "韩语", "粤语",
    "说唱", "摇滚", "民谣", "电子", "轻音乐", "ACG", "古风", "影视原声", "夜晚", "学习", "运动",
)

/** 多平台排行榜目录、榜单曲目分页与发现歌单广场（参考 kunyin ChartCatalog / ChartSongPages / DiscoverPlaylists）。 */
internal object MusicDiscoveryApi {
    private val cacheMutex = Mutex()
    private data class ChartCache(val at: Long, val items: List<MusicChartInfo>)
    private val chartCache = mutableMapOf<String, ChartCache>()

    private fun enc(value: String) = URLEncoder.encode(value, "UTF-8")
    private fun httpsUrl(url: String): String =
        if (url.startsWith("http://")) "https://${url.removePrefix("http://")}" else url

    private suspend fun getJson(url: String, referer: String? = null): JSONObject {
        val builder = Request.Builder().url(url).header("User-Agent", "Mozilla/5.0")
        referer?.let { builder.header("Referer", it) }
        return JSONObject(MusicHttp.bytes(builder.build()).toString(Charsets.UTF_8))
    }

    suspend fun charts(source: String, refresh: Boolean = false): List<MusicChartInfo> {
        require(source in MUSIC_DISCOVERY_PLATFORMS) { "不支持的排行榜平台：$source" }
        val now = System.currentTimeMillis()
        cacheMutex.withLock {
            if (!refresh) chartCache[source]?.takeIf { now - it.at < 30 * 60_000L }?.let { return it.items }
        }
        val loaded = runCatching { fetchChartsOnline(source) }.getOrNull()?.takeIf { it.isNotEmpty() }
            ?: fallbackCharts.getValue(source)
        cacheMutex.withLock { chartCache[source] = ChartCache(now, loaded) }
        return loaded
    }

    private suspend fun fetchChartsOnline(source: String): List<MusicChartInfo> = when (source) {
        "wy" -> {
            val json = MusicNeteaseCrypto.weapi("/api/toplist/detail", JSONObject())
            if (json.optInt("code") != 200) emptyList()
            else json.optJSONArray("list").objects().mapNotNull { obj ->
                val id = obj.optString("id")
                val name = MusicCatalogApi.clean(obj.optString("name"))
                if (id.isBlank() || name.isBlank()) null
                else MusicChartInfo(
                    source = "wy",
                    id = id,
                    name = name,
                    cover = httpsUrl(obj.optString("coverImgUrl")),
                    updateFrequency = obj.optString("updateFrequency"),
                    description = MusicCatalogApi.clean(obj.optString("description")),
                )
            }.distinctBy { it.id }
        }
        "tx" -> {
            val payload = JSONObject()
                .put("comm", JSONObject().put("ct", 20).put("cv", 1859).put("format", "json").put("uin", 0))
                .put("req", JSONObject().put("module", "musicToplist.ToplistInfoServer").put("method", "GetAll").put("param", JSONObject()))
            val json = MusicCatalogApi.qqZzcRequest(payload)
            val req = json.optJSONObject("req") ?: return emptyList()
            if (req.optInt("code", -1) != 0) return emptyList()
            req.optJSONObject("data")?.optJSONArray("group").objects()
                .flatMap { it.optJSONArray("toplist").objects() }
                .mapNotNull { obj ->
                    val id = obj.optString("topId")
                    val rawName = MusicCatalogApi.clean(obj.optString("title")).removePrefix("巅峰榜·")
                    if (id.isBlank() || id == "201" || rawName.isBlank()) null
                    else MusicChartInfo(
                        source = "tx",
                        id = id,
                        name = if (rawName.endsWith("榜")) rawName else "${rawName}榜",
                        cover = httpsUrl(obj.optString("frontPicUrl").ifBlank { obj.optString("headPicUrl") }),
                        updateFrequency = obj.optString("updateTime"),
                        period = obj.optString("period"),
                    )
                }.distinctBy { it.id }
        }
        else -> fallbackCharts.getValue(source)
    }

    suspend fun chartTracks(source: String, chartId: String, page: Int = 1, period: String = ""): MusicCatalogPage {
        require(source in MUSIC_DISCOVERY_PLATFORMS && chartId.isNotBlank() && page in 1..1000)
        val size = 100
        return when (source) {
            "wy" -> MusicCatalogApi.wyPlaylistPage(chartId, page, size)
            "tx" -> {
                val topId = chartId.toLongOrNull() ?: error("无效的 QQ 榜单 ID")
                val payload = JSONObject()
                    .put("comm", JSONObject().put("ct", 20).put("cv", 1859).put("format", "json").put("uin", 0))
                    .put(
                        "req",
                        JSONObject().put("module", "musicToplist.ToplistInfoServer").put("method", "GetDetail")
                            .put("param", JSONObject().put("topid", topId).put("num", size).put("offset", (page - 1) * size).put("period", period)),
                    )
                val body = MusicCatalogApi.qqZzcRequest(payload)
                val req = body.optJSONObject("req") ?: error("QQ 榜单响应异常")
                check(req.optInt("code", -1) == 0) { "QQ 榜单加载失败" }
                val data = req.optJSONObject("data") ?: JSONObject()
                val tracks = data.optJSONArray("songInfoList").objects().mapNotNull { j ->
                    runCatching {
                        val album = j.optJSONObject("album") ?: JSONObject()
                        val mid = j.getString("mid")
                        val albumMid = album.optString("mid")
                        val singers = j.optJSONArray("singer").objects().joinToString("、") { it.optString("name") }
                        MusicCatalogApi.track(
                            "tx", mid, j.optString("title"), singers, album.optString("name"),
                            if (albumMid.isNotBlank()) "https://y.gtimg.cn/music/photo_new/T002R500x500M000$albumMid.jpg" else "",
                            j.optDouble("interval", 0.0),
                            JSONObject().put("songmid", mid).put("songId", j.optLong("id")).put("albumMid", albumMid)
                                .put("strMediaMid", j.optJSONObject("file")?.optString("media_mid")).put("file", j.optJSONObject("file")),
                        )
                    }.getOrNull()
                }
                val total = data.optJSONObject("data")?.optInt("totalNum") ?: tracks.size
                MusicCatalogPage(tracks = tracks, total = total, hasMore = tracks.isNotEmpty() && page * size < total)
            }
            "kg" -> {
                val body = getJson("http://mobilecdnbj.kugou.com/api/v3/rank/song?version=9108&ranktype=1&plat=0&pagesize=$size&area_code=1&page=$page&rankid=${enc(chartId)}&with_res_tag=0&show_portrait_mv=1")
                check(body.optInt("errcode", -1) == 0) { "酷狗榜单加载失败" }
                val data = body.optJSONObject("data") ?: JSONObject()
                val tracks = data.optJSONArray("info").objects().mapNotNull { j ->
                    runCatching {
                        val hash = j.getString("hash")
                        val rawName = j.optString("filename")
                        val title = j.optString("songname").ifBlank { rawName.substringAfter(" - ", rawName) }
                        val singer = j.optString("singername").ifBlank { rawName.substringBefore(" - ", "") }
                        val cover = j.optJSONObject("trans_param")?.optString("union_cover").orEmpty()
                            .replace("{size}", "480").ifBlank { j.optString("album_sizable_cover").replace("{size}", "480") }
                        MusicCatalogApi.track(
                            "kg", hash, title, singer, j.optString("album_name"), httpsUrl(cover),
                            j.optDouble("duration", 0.0),
                            JSONObject().put("hash", hash).put("songmid", j.optString("audio_id").ifBlank { hash }),
                        )
                    }.getOrNull()
                }
                val total = data.optInt("total", tracks.size)
                MusicCatalogPage(tracks = tracks, total = total, hasMore = tracks.isNotEmpty() && page * size < total)
            }
            "kw" -> {
                val body = getJson("https://kbangserver.kuwo.cn/ksong.s?from=pc&fmt=json&pn=${page - 1}&rn=$size&type=bang&data=content&id=${enc(chartId)}&show_copyright_off=0&pcmp4=1&isbang=1")
                val tracks = body.optJSONArray("musiclist").objects().mapNotNull { j ->
                    runCatching {
                        val id = j.get("id").toString()
                        val pic = j.optString("pic").ifBlank { j.optString("albumpic") }
                        MusicCatalogApi.track(
                            "kw", id, j.optString("name"), j.optString("artist"), j.optString("album"),
                            httpsUrl(pic), j.optDouble("duration", 0.0),
                            JSONObject().put("songmid", id),
                        )
                    }.getOrNull()
                }
                val total = body.optInt("num", tracks.size)
                MusicCatalogPage(tracks = tracks, total = total, hasMore = tracks.isNotEmpty() && page * size < total)
            }
            else -> error("不支持的排行榜平台")
        }
    }

    suspend fun discoverPlaylists(
        source: String,
        category: String = "",
        order: String = "hot",
        page: Int = 1,
        size: Int = 24,
    ): MusicDiscoveryPlaylistPage {
        require(source in MUSIC_DISCOVERY_PLATFORMS && page in 1..1000)
        return when (source) {
            "wy" -> {
                val body = MusicNeteaseCrypto.weapi(
                    "/api/playlist/list",
                    JSONObject()
                        .put("cat", category.ifBlank { "全部" })
                        .put("order", if (order == "new") "new" else "hot")
                        .put("limit", size)
                        .put("offset", (page - 1) * size)
                        .put("total", true),
                )
                check(body.optInt("code") == 200) { "网易云发现歌单加载失败" }
                val items = body.optJSONArray("playlists").objects().mapNotNull { p ->
                    val id = p.optString("id")
                    val name = MusicCatalogApi.clean(p.optString("name"))
                    if (id.isBlank() || name.isBlank()) null
                    else MusicDiscoveryPlaylist(
                        source = "wy",
                        id = id,
                        title = name,
                        author = MusicCatalogApi.clean(p.optJSONObject("creator")?.optString("nickname").orEmpty()),
                        cover = httpsUrl(p.optString("coverImgUrl")),
                        trackCount = p.optInt("trackCount"),
                        playCount = p.optLong("playCount"),
                        description = MusicCatalogApi.clean(p.optString("description")),
                    )
                }
                val total = body.optInt("total", items.size)
                MusicDiscoveryPlaylistPage(items, items.isNotEmpty() && page * size < total, total)
            }
            "tx" -> {
                val payload = JSONObject()
                    .put("comm", JSONObject().put("ct", 20).put("cv", 1859).put("format", "json").put("uin", 0))
                    .put(
                        "req",
                        JSONObject().put("module", "playlist.PlayListPlazaServer").put("method", "get_playlist_by_tag")
                            .put(
                                "param",
                                JSONObject().put("id", 10000000).put("sin", (page - 1) * size).put("size", size)
                                    .put("order", if (order == "new") 2 else 5).put("cur_page", page),
                            ),
                    )
                val body = MusicCatalogApi.qqZzcRequest(payload)
                val req = body.optJSONObject("req") ?: error("QQ 歌单响应异常")
                check(req.optInt("code", -1) == 0) { "QQ 发现歌单加载失败" }
                val data = req.optJSONObject("data") ?: JSONObject()
                val items = data.optJSONArray("v_playlist").objects().mapNotNull { p ->
                    val id = p.optString("tid").ifBlank { p.optString("dissid") }
                    val name = MusicCatalogApi.clean(p.optString("title").ifBlank { p.optString("dissname") })
                    if (id.isBlank() || name.isBlank()) null
                    else MusicDiscoveryPlaylist(
                        source = "tx",
                        id = id,
                        title = name,
                        author = MusicCatalogApi.clean(p.optJSONObject("creator_info")?.optString("nick").orEmpty()),
                        cover = httpsUrl(p.optString("cover_url_medium").ifBlank { p.optString("imgurl") }),
                        trackCount = p.optJSONArray("song_ids")?.length() ?: p.optInt("song_count"),
                        playCount = p.optLong("access_num"),
                    )
                }
                val total = data.optInt("total", items.size)
                MusicDiscoveryPlaylistPage(items, items.isNotEmpty() && page * size < total, total)
            }
            "kg" -> {
                val sort = if (order == "new") "7" else "6"
                val body = getJson("http://www2.kugou.kugou.com/yueku/v9/special/getSpecial?is_ajax=1&cdn=cdn&t=$sort&c=&p=$page")
                check(body.optInt("status") == 1) { "酷狗发现歌单加载失败" }
                val items = body.optJSONArray("special_db").objects().mapNotNull { p ->
                    val id = p.optString("specialid")
                    val name = MusicCatalogApi.clean(p.optString("specialname"))
                    if (id.isBlank() || name.isBlank()) null
                    else MusicDiscoveryPlaylist(
                        source = "kg",
                        id = id,
                        title = name,
                        author = MusicCatalogApi.clean(p.optString("nickname")),
                        cover = httpsUrl(p.optString("img")),
                        trackCount = p.optInt("songcount"),
                        playCount = parsePlayCount(p.optString("play_count")),
                    )
                }
                MusicDiscoveryPlaylistPage(items, items.size >= 20, items.size)
            }
            "kw" -> {
                val kwOrder = if (order == "new") "new" else "hot"
                val body = getJson("http://wapi.kuwo.cn/api/pc/classify/playlist/getRcmPlayList?loginUid=0&loginSid=0&appUid=76039576&pn=$page&rn=$size&order=$kwOrder")
                check(body.optInt("code") == 200) { "酷我发现歌单加载失败" }
                val data = body.optJSONObject("data") ?: JSONObject()
                val items = data.optJSONArray("data").objects().mapNotNull { p ->
                    val id = p.optString("id")
                    val name = MusicCatalogApi.clean(p.optString("name"))
                    if (id.isBlank() || name.isBlank()) null
                    else MusicDiscoveryPlaylist(
                        source = "kw",
                        id = id,
                        title = name,
                        author = MusicCatalogApi.clean(p.optString("uname")),
                        cover = httpsUrl(p.optString("img")),
                        trackCount = p.optInt("total"),
                        playCount = parsePlayCount(p.optString("listencnt")),
                    )
                }
                val total = data.optInt("total", items.size)
                MusicDiscoveryPlaylistPage(items, items.isNotEmpty() && page * size < total, total)
            }
            else -> error("不支持的发现平台")
        }
    }

    private fun parsePlayCount(raw: String): Long {
        val m = Regex("^([\\d.]+)\\s*(亿|万|w|W)?").find(raw.trim()) ?: return 0L
        val v = m.groupValues[1].toDoubleOrNull()?.takeIf { it.isFinite() } ?: return 0L
        val factor = when (m.groupValues[2]) {
            "亿" -> 1e8
            "万", "w", "W" -> 1e4
            else -> 1.0
        }
        return (v * factor).roundToLong().coerceAtLeast(0L)
    }

    internal val fallbackCharts: Map<String, List<MusicChartInfo>> = mapOf(
        "wy" to listOf(
            MusicChartInfo("wy", "19723756", "飙升榜", updateFrequency = "每天更新"),
            MusicChartInfo("wy", "3779629", "新歌榜", updateFrequency = "每天更新"),
            MusicChartInfo("wy", "2884035", "原创榜", updateFrequency = "每周四更新"),
            MusicChartInfo("wy", "3778678", "热歌榜", updateFrequency = "每周四更新"),
            MusicChartInfo("wy", "991319590", "说唱榜", updateFrequency = "每周五更新"),
            MusicChartInfo("wy", "1978921795", "电音榜", updateFrequency = "每周五更新"),
            MusicChartInfo("wy", "71385702", "ACG 榜", updateFrequency = "每周四更新"),
            MusicChartInfo("wy", "5059642708", "国风榜", updateFrequency = "每周五更新"),
            MusicChartInfo("wy", "5059633707", "摇滚榜", updateFrequency = "每周五更新"),
            MusicChartInfo("wy", "5059661515", "民谣榜", updateFrequency = "每周五更新"),
            MusicChartInfo("wy", "2809513713", "欧美热歌榜", updateFrequency = "每周四更新"),
            MusicChartInfo("wy", "5059644681", "日语榜", updateFrequency = "每周四更新"),
            MusicChartInfo("wy", "745956260", "韩语榜", updateFrequency = "每周四更新"),
            MusicChartInfo("wy", "60198", "Billboard 榜", updateFrequency = "每周更新"),
            MusicChartInfo("wy", "180106", "UK 排行榜周榜", updateFrequency = "每周更新"),
            MusicChartInfo("wy", "60131", "日本 Oricon 榜", updateFrequency = "每周更新"),
            MusicChartInfo("wy", "6723173524", "网络热歌榜", updateFrequency = "每天更新"),
            MusicChartInfo("wy", "5338990334", "潜力爆款榜", updateFrequency = "每天更新"),
        ),
        "tx" to listOf(
            MusicChartInfo("tx", "4", "流行指数榜", updateFrequency = "每天更新"),
            MusicChartInfo("tx", "26", "热歌榜", updateFrequency = "每周四更新"),
            MusicChartInfo("tx", "27", "新歌榜", updateFrequency = "每天更新"),
            MusicChartInfo("tx", "62", "飙升榜", updateFrequency = "每天更新"),
            MusicChartInfo("tx", "58", "说唱榜"),
            MusicChartInfo("tx", "57", "电音榜"),
            MusicChartInfo("tx", "28", "网络歌曲榜"),
            MusicChartInfo("tx", "5", "内地榜"),
            MusicChartInfo("tx", "3", "欧美榜"),
            MusicChartInfo("tx", "59", "香港地区榜"),
            MusicChartInfo("tx", "16", "韩国榜"),
            MusicChartInfo("tx", "17", "日本榜"),
            MusicChartInfo("tx", "65", "国风热歌榜"),
            MusicChartInfo("tx", "29", "影视金曲榜"),
            MusicChartInfo("tx", "72", "动漫音乐榜"),
            MusicChartInfo("tx", "73", "游戏音乐榜"),
            MusicChartInfo("tx", "52", "原创榜"),
            MusicChartInfo("tx", "60", "抖快榜"),
        ),
        "kg" to listOf(
            MusicChartInfo("kg", "8888", "酷狗 TOP500", updateFrequency = "每天更新"),
            MusicChartInfo("kg", "6666", "飙升榜", updateFrequency = "每天更新"),
            MusicChartInfo("kg", "52144", "抖音热歌榜"),
            MusicChartInfo("kg", "52767", "快手热歌榜"),
            MusicChartInfo("kg", "23784", "网络红歌榜"),
            MusicChartInfo("kg", "44412", "说唱先锋榜"),
            MusicChartInfo("kg", "31308", "内地榜"),
            MusicChartInfo("kg", "33160", "电音榜"),
            MusicChartInfo("kg", "31313", "香港地区榜"),
            MusicChartInfo("kg", "51341", "民谣榜"),
            MusicChartInfo("kg", "31310", "欧美榜"),
            MusicChartInfo("kg", "33162", "ACG 新歌榜"),
            MusicChartInfo("kg", "31311", "韩国榜"),
            MusicChartInfo("kg", "31312", "日本榜"),
            MusicChartInfo("kg", "33165", "粤语金曲榜"),
            MusicChartInfo("kg", "33161", "古风新歌榜"),
            MusicChartInfo("kg", "59896", "摇滚榜"),
            MusicChartInfo("kg", "59900", "纯音乐榜"),
        ),
        "kw" to listOf(
            MusicChartInfo("kw", "93", "飙升榜", updateFrequency = "每天更新"),
            MusicChartInfo("kw", "17", "新歌榜", updateFrequency = "每天更新"),
            MusicChartInfo("kw", "16", "热歌榜", updateFrequency = "每天更新"),
            MusicChartInfo("kw", "158", "抖音热歌榜"),
            MusicChartInfo("kw", "284", "热评榜"),
            MusicChartInfo("kw", "290", "ACG 新歌榜"),
            MusicChartInfo("kw", "278", "古风音乐榜"),
            MusicChartInfo("kw", "242", "电音榜"),
            MusicChartInfo("kw", "104", "华语榜"),
            MusicChartInfo("kw", "182", "粤语榜"),
            MusicChartInfo("kw", "22", "欧美榜"),
            MusicChartInfo("kw", "184", "韩语榜"),
            MusicChartInfo("kw", "183", "日语榜"),
            MusicChartInfo("kw", "64", "影视金曲榜"),
            MusicChartInfo("kw", "26", "经典怀旧榜"),
            MusicChartInfo("kw", "12", "Billboard 榜"),
        ),
    )
}
