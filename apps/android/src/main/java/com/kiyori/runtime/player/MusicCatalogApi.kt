package com.kiyori.runtime.player

import android.text.Html
import android.util.Base64
import java.net.URLEncoder
import java.security.MessageDigest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/** 平台字段依据 LX-N Music / kunyin / api-enhanced 公开目录协议；保留平台身份，不跨源补搜。 */
internal object MusicCatalogApi {
    internal data class Comment(val id: String, val user: String, val text: String, val time: String, val likes: Int)
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
    private suspend fun get(url: String, referer: String? = null): JSONObject {
        val builder = Request.Builder().url(url).header("User-Agent", "Mozilla/5.0")
        referer?.let { builder.header("Referer", it) }
        return JSONObject(MusicHttp.bytes(builder.build()).toString(Charsets.UTF_8))
    }
    internal suspend fun postJson(url: String, data: JSONObject) = JSONObject(
        MusicHttp.bytes(
            Request.Builder().url(url)
                .header("User-Agent", "Mozilla/5.0")
                .post(data.toString().toRequestBody("application/json".toMediaType()))
                .build()
        ).toString(Charsets.UTF_8)
    )

    suspend fun search(source: String, query: String, page: Int): MusicSearchPage {
        require(query.isNotBlank() && query.length <= 200 && page in 1..1000)
        val q = enc(query)
        return when (source) {
            "wy" -> wySongSearch(query, page)
            "kg" -> {
                val body = get("https://songsearch.kugou.com/song_search_v2?keyword=$q&page=$page&pagesize=30&userid=0&clientver=&platform=WebFilter&filter=2&iscorrection=1&privilege_filter=0&area_code=1")
                check(body.optInt("error_code", -1) == 0) { "酷狗搜索未成功（${body.optInt("error_code")}）" }
                val data = body.getJSONObject("data")
                MusicSearchPage(data.optJSONArray("lists").objects().map { j ->
                    val hash = j.getString("FileHash")
                    val audioId = j.optString("Audioid")
                    val cover = j.optString("Image").replace("{size}", "480")
                    val duration = j.optDouble("Duration", 0.0)
                    track(
                        "kg", hash, j.optString("SongName"), j.optString("SingerName"), j.optString("AlbumName"),
                        cover, duration,
                        JSONObject().put("hash", hash).put("songmid", audioId.ifBlank { hash })
                            .put("albumId", j.optString("AlbumID")),
                    )
                }, data.optInt("total"))
            }
            "kw" -> {
                val data = get("https://search.kuwo.cn/r.s?client=kt&all=$q&pn=${page - 1}&rn=30&uid=794762570&ver=kwplayer_ar_9.2.2.1&vipver=1&show_copyright_off=1&newver=1&ft=music&cluster=0&strategy=2012&encoding=utf8&rformat=json&vermerge=1&mobi=1&issubtitle=1")
                check(data.has("TOTAL") && (data.optString("TOTAL") == "0" || data.optString("SHOW") != "0")) { "酷我搜索被服务端拒绝" }
                MusicSearchPage(data.optJSONArray("abslist").objects().map { j ->
                    val id = j.getString("MUSICRID").removePrefix("MUSIC_")
                    val pic = j.optString("web_albumpic_short").takeIf { it.isNotBlank() }
                        ?.let { "https://img1.kuwo.cn/star/albumcover/" + it.replace("120/", "500/") }.orEmpty()
                    track(
                        "kw", id, j.optString("SONGNAME"), j.optString("ARTIST"), j.optString("ALBUM"),
                        pic, j.optDouble("DURATION", 0.0),
                        JSONObject().put("songmid", id).put("N_MINFO", j.optString("N_MINFO")),
                    )
                }, data.optInt("TOTAL"))
            }
            "mg" -> {
                val time = System.currentTimeMillis().toString()
                val device = "963B7AA0D21511ED807EE5846EC87D20"
                val sign = digest("MD5", "${query}6cdc72a439cef99a3418d2a78aa28c73yyapp2d16148780a1dcc7408e06336b98cfd50$device$time")
                val request = Request.Builder().url(
                    "https://jadeite.migu.cn/music_search/v3/search/searchAll?isCorrect=0&isCopyright=1&searchSwitch=${
                        enc("{\"song\":1,\"album\":0,\"singer\":0,\"tagSong\":1,\"mvSong\":0,\"bestShow\":1,\"songlist\":0,\"lyricSong\":0}")
                    }&pageSize=30&text=$q&pageNo=$page&sort=0&sid=USS"
                )
                    .header("uiVersion", "A_music_3.6.1").header("deviceId", device).header("timestamp", time)
                    .header("sign", sign).header("channel", "0146921")
                    .header("User-Agent", "Mozilla/5.0 (Linux; Android 11; MI 11) AppleWebKit/537.36 Mobile Safari/537.36").build()
                val body = JSONObject(MusicHttp.bytes(request).toString(Charsets.UTF_8))
                check(body.optString("code") == "000000") { "咪咕搜索未成功（${body.optString("code")}）" }
                val data = body.optJSONObject("songResultData") ?: return MusicSearchPage(emptyList(), 0)
                val groups = data.optJSONArray("resultList") ?: JSONArray()
                val songs = (0 until groups.length()).flatMap { groups.optJSONArray(it).objects() }
                MusicSearchPage(songs.filter { it.has("songId") && it.has("copyrightId") }.map { j ->
                    track(
                        "mg", j.getString("songId"), j.optString("name"), j.optJSONArray("singerList").names(), j.optString("album"),
                        j.optString("img3"), j.optDouble("duration", 0.0),
                        JSONObject().put("songmid", j.getString("songId"))
                            .put("copyrightId", j.getString("copyrightId"))
                            .put("audioFormats", j.optJSONArray("audioFormats"))
                            .put("lrcUrl", j.optString("lyricUrl", j.optString("lrcUrl"))),
                    )
                }.distinctBy { it.key }, data.optInt("totalCount"))
            }
            "tx" -> qqSearch(query, page)
            else -> error("不支持的音乐平台")
        }
    }

    /** 网易云歌曲搜索：使用 EAPI /api/cloudsearch/pc（原 /api/search/song/list/page 已返回 code=400 空结果）。 */
    private suspend fun wySongSearch(query: String, page: Int): MusicSearchPage {
        val limit = 30
        val body = eapi(
            "/api/cloudsearch/pc",
            JSONObject()
                .put("s", query)
                .put("type", 1)
                .put("limit", limit)
                .put("offset", (page - 1) * limit)
                .put("total", page == 1),
        )
        check(body.optInt("code") == 200) { "网易云搜索未成功（${body.optInt("code")}）" }
        val result = body.optJSONObject("result") ?: return MusicSearchPage(emptyList(), 0)
        val songs = result.optJSONArray("songs").objects().map(::wyTrack)
        return MusicSearchPage(songs, result.optInt("songCount", songs.size))
    }

    private suspend fun qqSearch(query: String, page: Int): MusicSearchPage {
        val data = JSONObject().put("comm", JSONObject().put("ct", "11").put("cv", "14090508").put("v", "14090508").put("tmeAppID", "qqmusic"))
            .put(
                "req",
                JSONObject().put("module", "music.search.SearchCgiService").put("method", "DoSearchForQQMusicMobile")
                    .put(
                        "param",
                        JSONObject().put("search_type", 0).put("query", query).put("page_num", page).put("num_per_page", 30)
                            .put("highlight", 0).put("searchid", System.currentTimeMillis().toString()).put("cat", 2).put("grp", 1),
                    ),
            )
        data.getJSONObject("comm").apply {
            put("phonetype", "EBG-AN10"); put("deviceScore", "553.47"); put("devicelevel", "50"); put("newdevicelevel", "20")
            put("rom", "HuaWei/EMOTION/EmotionUI_14.2.0"); put("os_ver", "12")
            listOf("OpenUDID", "OpenUDID2", "QIMEI36", "udid", "chid", "aid", "oaid", "taid", "tid", "wid", "uid", "sid", "teenMode").forEach { put(it, "0") }
            put("modeSwitch", "6"); put("ui_mode", "2"); put("nettype", "1020"); put("v4ip", "")
        }
        data.getJSONObject("req").getJSONObject("param").apply { put("nqc_flag", 0); put("multi_zhida", 0); put("sin", 0); put("sem", 0) }
        val encoded = data.toString()
        val body = JSONObject(
            MusicHttp.bytes(
                Request.Builder().url("https://u.y.qq.com/cgi-bin/musics.fcg?sign=${qqSign(encoded)}")
                    .header("User-Agent", "QQMusic 14090508(android 12)")
                    .post(encoded.toRequestBody("application/json".toMediaType())).build()
            ).toString(Charsets.UTF_8)
        )
        val result = body.optJSONObject("req")
        check(body.optInt("code", -1) == 0 && result?.optInt("code", -1) == 0) { "QQ 音乐搜索未成功，平台可能要求登录" }
        val payload = result.getJSONObject("data")
        return MusicSearchPage(payload.optJSONObject("body")?.optJSONArray("item_song").objects().map { j ->
            val album = j.optJSONObject("album") ?: JSONObject()
            val mid = j.getString("mid")
            val albumMid = album.optString("mid")
            val cover = if (albumMid.isNotBlank()) "https://y.gtimg.cn/music/photo_new/T002R500x500M000$albumMid.jpg" else ""
            track(
                "tx", mid, j.optString("title"), j.optJSONArray("singer").names(), album.optString("name"),
                cover, j.optDouble("interval", 0.0),
                JSONObject().put("songmid", mid).put("songId", j.optLong("id")).put("albumMid", albumMid)
                    .put("strMediaMid", j.optJSONObject("file")?.optString("media_mid")).put("file", j.optJSONObject("file")),
            )
        }, payload.optJSONObject("meta")?.optInt("estimate_sum") ?: 0)
    }

    /** 各平台热搜词（只读，失败返回空列表，不影响搜索功能）。 */
    suspend fun hotSearch(source: String): List<String> = runCatching {
        when (source) {
            "wy", "all" -> {
                val body = MusicNeteaseCrypto.weapi("/api/search/hot", JSONObject().put("type", 1111))
                if (body.optInt("code") != 200) emptyList()
                else body.optJSONObject("result")?.optJSONArray("hots").objects()
                    .mapNotNull { it.optString("first").trim().takeIf(String::isNotBlank) }
            }
            "tx" -> {
                val payload = JSONObject()
                    .put("comm", JSONObject().put("ct", 24).put("cv", 0))
                    .put("req", JSONObject().put("module", "music.musicsearch.HotkeyService").put("method", "GetHotkeyForQQMusicMobile").put("param", JSONObject().put("remoteplace", "txt.mqq.all").put("searchid", System.currentTimeMillis().toString())))
                val body = qqZzcRequest(payload)
                body.optJSONObject("req")?.optJSONObject("data")?.optJSONArray("vec_hotkey").objects()
                    .mapNotNull { it.optString("query").trim().takeIf(String::isNotBlank) }
            }
            "kw" -> {
                val body = get("https://hotword.kuwo.cn/hotword.s?prod=kwplayer_ar_9.3.0.1&corp=kuwo&newver=2&vipver=9.3.0.1&source=kwplayer_ar_9.3.0.1_40.apk&p2p=1&notrace=0&uid=0&plat=kwplayer_ar&rformat=json&encoding=utf8&tabid=1")
                body.optJSONArray("tagvalue").objects()
                    .mapNotNull { it.optString("key").trim().takeIf(String::isNotBlank) }
            }
            "kg" -> {
                val body = get("https://gateway.kugou.com/api/v3/search/hot_tab?signature=&plat=0&count=20")
                body.optJSONObject("data")?.optJSONArray("list").objects()
                    .flatMap { it.optJSONArray("keywords").objects() }
                    .mapNotNull { it.optString("keyword").trim().takeIf(String::isNotBlank) }
            }
            else -> emptyList()
        }.distinct().take(20)
    }.getOrDefault(emptyList())

    /** 实时搜索联想词（只读，防抖后由 UI 调用）。 */
    suspend fun searchSuggestions(source: String, query: String): List<String> = runCatching {
        val term = query.trim()
        if (term.isEmpty() || term.length > 100) return emptyList()
        when (source) {
            "wy", "all" -> {
                val body = MusicNeteaseCrypto.weapi("/api/search/suggest/keyword", JSONObject().put("s", term).put("limit", 8))
                if (body.optInt("code") != 200) emptyList()
                else body.optJSONObject("result")?.optJSONArray("allMatch").objects()
                    .mapNotNull { it.optString("keyword").trim().takeIf(String::isNotBlank) }
            }
            "tx" -> {
                val body = get("https://c.y.qq.com/splcloud/fcgi-bin/smartbox_new.fcg?is_xml=0&format=json&key=${enc(term)}&loginUin=0&hostUin=0&inCharset=utf8&outCharset=utf-8&notice=0&platform=yqq&needNewCode=0", "https://y.qq.com/")
                val data = body.optJSONObject("data") ?: return emptyList()
                buildList {
                    data.optJSONObject("song")?.optJSONArray("itemlist").objects().forEach {
                        val name = it.optString("name"); val singer = it.optString("singer")
                        if (name.isNotBlank()) add(if (singer.isNotBlank()) "$name $singer" else name)
                    }
                    data.optJSONObject("singer")?.optJSONArray("itemlist").objects().forEach {
                        val name = it.optString("name"); if (name.isNotBlank()) add(name)
                    }
                }
            }
            "kw" -> {
                val body = get("https://tips.kuwo.cn/t.s?c=mbox&w=${enc(term)}&rformat=json&encoding=utf8")
                body.optJSONArray("WORDITEMS").objects().mapNotNull { it.optString("RELWORD").trim().takeIf(String::isNotBlank) }
            }
            else -> emptyList()
        }.distinct().take(8)
    }.getOrDefault(emptyList())

    suspend fun lyric(track: MusicTrack): Pair<String, String> {
        val full = downloadLyrics(track)
        return full.original to full.translation
    }

    suspend fun downloadLyrics(track: MusicTrack): MusicLyrics = when (track.source) {
        "wy" -> {
            val j = runCatching {
                MusicNeteaseCrypto.eapi(
                    "/api/song/lyric/v1",
                    JSONObject().put("id", track.id).put("cp", false).put("tv", 0).put("lv", 0).put("rv", 0).put("kv", 0).put("yv", 0),
                )
            }.getOrNull()?.takeIf { it.optInt("code") == 200 }
                ?: get("https://music.163.com/api/song/lyric?id=${enc(track.id)}&lv=-1&kv=-1&tv=-1&rv=-1")
            check(j.optInt("code") == 200) { "网易云歌词请求失败" }
            MusicLyrics(
                original = j.optJSONObject("lrc")?.optString("lyric").orEmpty(),
                translation = j.optJSONObject("tlyric")?.optString("lyric").orEmpty(),
                romanized = j.optJSONObject("romalrc")?.optString("lyric").orEmpty(),
            )
        }
        "kw" -> {
            val j = get("https://m.kuwo.cn/newh5/singles/songinfoandlrc?musicId=${enc(track.id)}")
            val lines = j.optJSONObject("data")?.optJSONArray("lrclist").objects()
            check(lines.isNotEmpty()) { "酷我暂无歌词" }
            val text = lines.joinToString("\n") {
                "[${"%02d:%05.2f".format(java.util.Locale.ROOT, it.optDouble("time").toInt() / 60, it.optDouble("time") % 60)}]${clean(it.optString("lineLyric"))}"
            }
            MusicLyrics(text)
        }
        "tx" -> {
            val request = Request.Builder().url("https://c.y.qq.com/lyric/fcgi-bin/fcg_query_lyric_new.fcg?songmid=${enc(track.id)}&g_tk=5381&format=json&platform=yqq")
                .header("Referer", "https://y.qq.com/portal/player.html").build()
            val j = JSONObject(MusicHttp.bytes(request).toString(Charsets.UTF_8))
            check(j.optInt("code", -1) == 0) { "QQ 音乐歌词请求失败" }
            MusicLyrics(decode64(j.optString("lyric")), decode64(j.optString("trans")))
        }
        "kg" -> {
            val hash = JSONObject(track.info).optString("hash", track.id)
            val j = get("https://lyrics.kugou.com/search?ver=1&man=yes&client=pc&keyword=${enc(track.title)}&hash=${enc(hash)}&timelength=${(track.duration * 1000).toLong()}&lrctxt=1")
            val candidate = j.optJSONArray("candidates")?.optJSONObject(0) ?: error("酷狗暂无歌词")
            val lrc = get("https://lyrics.kugou.com/download?ver=1&client=pc&id=${enc(candidate.getString("id"))}&accesskey=${enc(candidate.getString("accesskey"))}&fmt=lrc&charset=utf8")
            MusicLyrics(decode64(lrc.getString("content")))
        }
        "mg" -> {
            val url = JSONObject(track.info).optString("lrcUrl")
            check(url.startsWith("https://") || url.startsWith("http://")) { "咪咕未提供歌词地址" }
            MusicLyrics(MusicHttp.text(url))
        }
        else -> MusicLyrics("")
    }

    /** 通过网易云 v6 EAPI 获取歌单全量曲目（支持分页拉取超过 100 首的大歌单）。 */
    suspend fun wyPlaylistPage(id: String, page: Int = 1, limit: Int = 100): MusicCatalogPage {
        require(id.matches(Regex("\\d+")) && page in 1..1000)
        val detail = eapi("/api/v6/playlist/detail", JSONObject().put("id", id.toLongOrNull() ?: id).put("n", 0).put("s", 0))
        if (detail.optInt("code") == 200) {
            val playlist = detail.optJSONObject("playlist")
            val trackIds = playlist?.optJSONArray("trackIds").objects().mapNotNull { it.optLong("id").takeIf { v -> v > 0 } }
            if (trackIds.isNotEmpty()) {
                val from = (page - 1) * limit
                if (from >= trackIds.size) return MusicCatalogPage(emptyList(), emptyList(), trackIds.size, false)
                val slice = trackIds.subList(from, minOf(from + limit, trackIds.size))
                val songs = wySongDetails(slice)
                return MusicCatalogPage(tracks = songs, total = trackIds.size, hasMore = from + slice.size < trackIds.size)
            }
            val directTracks = playlist?.optJSONArray("tracks").objects().map(::wyTrack).orEmpty()
            if (directTracks.isNotEmpty()) {
                return MusicCatalogPage(tracks = directTracks, total = directTracks.size, hasMore = false)
            }
        }
        // 回退旧接口（兼容极端情况）
        val fallback = get("https://music.163.com/api/playlist/detail?id=$id")
        check(fallback.optInt("code") == 200) { "歌单获取失败" }
        val tracks = fallback.getJSONObject("result").optJSONArray("tracks").objects().map(::wyTrack)
        return MusicCatalogPage(tracks = tracks, total = tracks.size, hasMore = false)
    }

    private suspend fun wySongDetails(ids: List<Long>): List<MusicTrack> {
        val result = mutableListOf<MusicTrack>()
        ids.chunked(100).forEach { chunk ->
            val c = chunk.joinToString(",") { "{\"id\":$it}" }
            val body = MusicNeteaseCrypto.weapi("/api/v3/song/detail", JSONObject().put("c", "[$c]"))
            if (body.optInt("code") == 200) {
                body.optJSONArray("songs").objects().mapTo(result, ::wyTrack)
            }
        }
        return result
    }

    suspend fun charts(id: String): List<MusicTrack> = wyPlaylistPage(id, page = 1, limit = 100).tracks

    internal fun wyTrack(j: JSONObject): MusicTrack {
        val album = j.optJSONObject("al") ?: j.optJSONObject("album") ?: JSONObject()
        val id = j.get("id").toString()
        val pic = album.optString("picUrl").let { if (it.startsWith("http://")) "https://${it.removePrefix("http://")}" else it }
        return track(
            "wy", id, j.optString("name"), (j.optJSONArray("ar") ?: j.optJSONArray("artists")).names(),
            album.optString("name"), pic, j.optDouble("dt", j.optDouble("duration", 0.0)) / 1000,
            JSONObject().put("songmid", id).put("albumId", album.optString("id"))
                .put("artists", j.optJSONArray("ar") ?: j.optJSONArray("artists"))
                .put("alias", (j.optJSONArray("alia") ?: j.optJSONArray("alias"))?.let { a -> List(a.length()) { a.optString(it) }.joinToString(" / ") }.orEmpty())
                .put("qualitys", JSONArray().apply { musicQualityBytes(j).forEach { (type, bytes) -> put(JSONObject().put("type", type).put("bytes", bytes)) } }),
        )
    }

    internal fun track(
        source: String,
        id: String,
        name: String,
        singer: String,
        album: String,
        cover: String,
        duration: Double,
        info: JSONObject = JSONObject().put("songmid", id),
    ): MusicTrack {
        val cleanName = clean(name)
        val cleanSinger = clean(singer)
        val cleanAlbum = clean(album)
        val songmid = info.optString("songmid").ifBlank { id }
        val interval = if (duration > 0) "%02d:%02d".format(java.util.Locale.ROOT, duration.toInt() / 60, duration.toInt() % 60) else ""
        info.put("id", id)
            .put("songmid", songmid)
            .put("name", cleanName)
            .put("singer", cleanSinger)
            .put("source", source)
            .put("albumName", cleanAlbum)
            .put("interval", interval)
            .put("img", cover)
        if (!info.has("meta")) {
            val meta = JSONObject()
                .put("songId", info.opt("songId") ?: songmid)
                .put("albumName", cleanAlbum)
                .put("picUrl", cover)
            info.optString("hash").takeIf { it.isNotBlank() }?.let { meta.put("hash", it) }
            info.optString("copyrightId").takeIf { it.isNotBlank() }?.let { meta.put("copyrightId", it) }
            info.optString("strMediaMid").takeIf { it.isNotBlank() }?.let { meta.put("strMediaMid", it) }
            info.optJSONArray("qualitys")?.let { meta.put("qualitys", it) }
            info.put("meta", meta)
        }
        return MusicTrack(id, source, cleanName, cleanSinger, cleanAlbum, cover, duration, info = info.toString())
    }

    internal fun clean(s: String) = Html.fromHtml(s, Html.FROM_HTML_MODE_LEGACY).toString()

    // Html.fromHtml 会折叠原始换行；逐行解码实体，保留每个 LRC 时间戳的正文边界。
    private fun decode64(s: String) = if (s.isEmpty()) "" else Base64.decode(s, Base64.DEFAULT)
        .toString(Charsets.UTF_8).lineSequence().joinToString("\n") { clean(it) }

    private fun JSONArray?.names() = objects().joinToString("、") { it.optString("name") }
    internal fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
    private fun digest(type: String, text: String) = MessageDigest.getInstance(type).digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    internal suspend fun qqZzcRequest(data: JSONObject): JSONObject {
        val encoded = data.toString()
        return JSONObject(
            MusicHttp.bytes(
                Request.Builder().url("https://u.y.qq.com/cgi-bin/musics.fcg?sign=${qqSign(encoded)}")
                    .header("User-Agent", "QQMusic 14090508(android 12)")
                    .header("Referer", "https://y.qq.com/")
                    .post(encoded.toRequestBody("application/json".toMediaType()))
                    .build()
            ).toString(Charsets.UTF_8)
        )
    }

    internal fun qqSign(text: String): String {
        val hash = digest("SHA-1", text).uppercase()
        fun pick(indices: List<Int>) = indices.mapNotNull { hash.getOrNull(it) }.joinToString("")
        val scramble = intArrayOf(89, 39, 179, 150, 218, 82, 58, 252, 177, 52, 186, 123, 120, 64, 242, 133, 143, 161, 121, 179)
        val bytes = ByteArray(20) { (scramble[it] xor hash.substring(it * 2, it * 2 + 2).toInt(16)).toByte() }
        val middle = Base64.encodeToString(bytes, Base64.NO_WRAP).replace(Regex("[/+=]"), "")
        return ("zzc" + pick(listOf(23, 14, 6, 36, 16, 40, 7, 19)) + middle + pick(listOf(16, 1, 32, 12, 19, 27, 8, 5))).lowercase()
    }

    internal suspend fun eapi(path: String, data: JSONObject): JSONObject = MusicNeteaseCrypto.eapi(path, data)
}
