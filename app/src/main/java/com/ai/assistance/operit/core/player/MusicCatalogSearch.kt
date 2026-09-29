package com.ai.assistance.operit.core.player

import com.ai.assistance.operit.core.player.MusicCatalogApi.objects
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.net.URLEncoder
import java.security.MessageDigest

/** LX e8c7ec14 songList / wy album / wy artist 的公开目录适配；网络复用 PLAYER 路由。 */
internal object MusicCatalogSearch {
    private const val LIMIT = 20
    private fun enc(value: String) = URLEncoder.encode(value, "UTF-8")
    private suspend fun get(url: String, referer: String? = null): JSONObject {
        val request = Request.Builder().url(url).apply { referer?.let { header("Referer", it) } }.build()
        return JSONObject(MusicHttp.bytes(request).toString(Charsets.UTF_8))
    }

    suspend fun search(source: String, type: MusicSearchType, query: String, page: Int): MusicCatalogPage {
        require(source in type.sources() && query.isNotBlank() && query.length <= 200 && page in 1..1000)
        if (type == MusicSearchType.SONG) {
            val result = MusicCatalogApi.search(source, query, page)
            val size = if (source == "wy") 20 else 30
            return MusicCatalogPage(tracks = result.tracks, total = result.total,
                hasMore = result.tracks.isNotEmpty() && page.toLong() * size < result.total)
        }
        val q = enc(query)
        val body = when (source) {
            "wy" -> MusicCatalogApi.eapi("/api/cloudsearch/pc", JSONObject().put("s", query)
                .put("type", when (type) { MusicSearchType.PLAYLIST -> 1000; MusicSearchType.ALBUM -> 10; else -> 100 })
                .put("limit", LIMIT).put("offset", (page - 1) * LIMIT).put("total", page == 1))
            "kw" -> get("https://search.kuwo.cn/r.s?all=$q&pn=${page - 1}&rn=$LIMIT&rformat=json&encoding=utf8&ver=mbox&vipver=MUSIC_8.7.7.0_BCS37&plat=pc&ft=playlist&pay=0&needliveshow=0")
            "kg" -> get("https://msearchretry.kugou.com/api/v3/search/special?keyword=$q&page=$page&pagesize=$LIMIT&showtype=10&filter=0&version=7910&sver=2")
            "tx" -> get("https://c.y.qq.com/soso/fcgi-bin/client_music_search_songlist?page_no=${page - 1}&num_per_page=$LIMIT&format=json&query=$q&remoteplace=txt.yqq.playlist&inCharset=utf8&outCharset=utf-8", "https://y.qq.com/portal/search.html")
            "mg" -> {
                val time = System.currentTimeMillis().toString()
                val device = "963B7AA0D21511ED807EE5846EC87D20"
                val sign = MessageDigest.getInstance("MD5").digest("${query}6cdc72a439cef99a3418d2a78aa28c73yyapp2d16148780a1dcc7408e06336b98cfd50$device$time".toByteArray()).joinToString("") { "%02x".format(it) }
                val switches = "{\"song\":0,\"album\":0,\"singer\":0,\"tagSong\":0,\"mvSong\":0,\"bestShow\":0,\"songlist\":1,\"lyricSong\":0}"
                val request = Request.Builder().url("https://jadeite.migu.cn/music_search/v3/search/searchAll?isCorrect=1&isCopyright=1&searchSwitch=${enc(switches)}&pageSize=$LIMIT&text=$q&pageNo=$page&sort=0&sid=USS")
                    .header("uiVersion", "A_music_3.6.1").header("deviceId", device).header("timestamp", time)
                    .header("sign", sign).header("channel", "0146921").header("User-Agent", "Mozilla/5.0 (Linux; Android 11; MI 11) AppleWebKit/537.36 Mobile Safari/537.36").build()
                JSONObject(MusicHttp.bytes(request).toString(Charsets.UTF_8))
            }
            else -> error("不支持的音乐平台")
        }
        return decodeSearch(source, type, body, page)
    }

    internal fun decodeSearch(source: String, type: MusicSearchType, body: JSONObject, page: Int): MusicCatalogPage {
        val data: JSONObject
        val array: JSONArray?
        val total: Int
        when (source) {
            "wy" -> {
                check(body.optInt("code") == 200) { "网易音乐目录搜索失败" }
                // 无结果时网易可能不返回 result，不把它当网络失败。
                data = body.optJSONObject("result") ?: JSONObject()
                val (list, count) = when (type) {
                    MusicSearchType.PLAYLIST -> "playlists" to "playlistCount"
                    MusicSearchType.ALBUM -> "albums" to "albumCount"
                    MusicSearchType.ARTIST -> "artists" to "artistCount"
                    else -> error("歌曲使用独立适配")
                }
                array = data.optJSONArray(list); total = data.optInt(count)
            }
            "kw" -> { check(body.has("TOTAL")); data = body; array = data.optJSONArray("abslist"); total = data.optInt("TOTAL") }
            "kg" -> { check(body.optInt("errcode", -1) == 0); data = body.getJSONObject("data"); array = data.optJSONArray("info"); total = data.optInt("total") }
            "tx" -> { check(body.optInt("code", -1) == 0); data = body.getJSONObject("data"); array = data.optJSONArray("list"); total = data.optInt("sum") }
            "mg" -> { check(body.optString("code") == "000000"); data = body.optJSONObject("songListResultData") ?: JSONObject(); array = data.optJSONArray("result"); total = data.optInt("totalCount") }
            else -> error("不支持的音乐平台")
        }
        val entries = array.objects().map { j ->
            val id = when (source) { "kw" -> "playlistid"; "kg" -> "specialid"; "tx" -> "dissid"; else -> "id" }
            val title = when (source) { "kg" -> "specialname"; "tx" -> "dissname"; else -> "name" }
            val cover = when (source) { "kw" -> "pic"; "kg", "tx" -> "imgurl"; "mg" -> "musicListPicUrl"; else -> if (type == MusicSearchType.PLAYLIST) "coverImgUrl" else "picUrl" }
            val author = when (source) {
                "kw", "kg" -> j.optString("nickname")
                "tx" -> j.optJSONObject("creator")?.optString("name").orEmpty()
                "mg" -> j.optString("userName")
                else -> when (type) {
                    MusicSearchType.PLAYLIST -> j.optJSONObject("creator")?.optString("nickname").orEmpty()
                    MusicSearchType.ALBUM -> j.optJSONObject("artist")?.optString("name").orEmpty()
                    else -> j.optJSONArray("alias")?.let { aliases -> (0 until aliases.length()).joinToString(" / ") { aliases.optString(it) } }.orEmpty()
                }
            }
            MusicCatalogEntry(j.get(id).toString(), source, type, j.optString(title), author, j.optString(cover))
        }.filter { it.id.isNotBlank() && it.title.isNotBlank() }.distinctBy { it.key }
        return MusicCatalogPage(entries = entries, total = total.coerceAtLeast(0), hasMore = entries.isNotEmpty() && page.toLong() * LIMIT < total)
    }

    suspend fun detail(entry: MusicCatalogEntry, page: Int): MusicCatalogPage {
        require(entry.id.matches(Regex("[0-9A-Za-z_-]{1,100}")) && page in 1..1000)
        val id = enc(entry.id)
        // 咪咕服务端会钳制大页大小；采用 LX 的 30 条契约，不能按请求的 100 条跳页。
        val limit = if (entry.source == "mg") 30 else 100
        val body: JSONObject
        val raw: List<JSONObject>
        val total: Int
        var more = false
        when (entry.source) {
            "wy" -> {
                body = when (entry.type) {
                    MusicSearchType.PLAYLIST -> get("https://music.163.com/api/playlist/detail?id=$id")
                    MusicSearchType.ALBUM -> MusicCatalogApi.eapi("/api/v1/album/$id", JSONObject())
                    MusicSearchType.ARTIST -> MusicCatalogApi.eapi("/api/v1/artist/songs", JSONObject().put("id", entry.id)
                        .put("private_cloud", "true").put("work_type", 1).put("order", "hot").put("offset", (page - 1) * limit).put("limit", limit))
                    else -> error("无效的目录类型")
                }
                check(body.optInt("code") == 200) { "网易音乐详情加载失败" }
                raw = if (entry.type == MusicSearchType.PLAYLIST) body.getJSONObject("result").optJSONArray("tracks").objects() else body.optJSONArray("songs").objects()
                total = if (entry.type == MusicSearchType.ARTIST) body.optInt("total", raw.size) else raw.size
                more = entry.type == MusicSearchType.ARTIST && body.optBoolean("more") && raw.isNotEmpty()
            }
            "kw" -> {
                body = get("https://nplserver.kuwo.cn/pl.svc?op=getlistinfo&pid=$id&pn=${page - 1}&rn=$limit&encode=utf8&keyset=pl2012&identity=kuwo&pcmp4=1&vipver=MUSIC_9.0.5.0_W1&newver=1")
                check(body.optString("result") == "ok"); raw = body.optJSONArray("musiclist").objects(); total = body.optInt("total")
                more = raw.isNotEmpty() && page.toLong() * limit < total
            }
            "tx" -> {
                body = get("https://c.y.qq.com/qzone/fcg-bin/fcg_ucc_getcdinfo_byids_cp.fcg?type=1&json=1&utf8=1&onlysong=0&new_format=1&disstid=$id&loginUin=0&hostUin=0&format=json&inCharset=utf8&outCharset=utf-8&notice=0&platform=yqq.json&needNewCode=0", "https://y.qq.com/")
                check(body.optInt("code", -1) == 0); raw = body.getJSONArray("cdlist").getJSONObject(0).optJSONArray("songlist").objects(); total = raw.size
            }
            "mg" -> {
                body = get("https://app.c.nf.migu.cn/MIGUM3.0/resource/playlist/song/v2.0?pageNo=$page&pageSize=$limit&playlistId=$id", "https://m.music.migu.cn/")
                check(body.optString("code") == "000000"); val data = body.getJSONObject("data")
                raw = data.optJSONArray("songList").objects(); total = data.optInt("totalCount"); more = raw.isNotEmpty() && page.toLong() * limit < total
            }
            "kg" -> {
                // LX 的公开歌单目录仅提供此 HTTP 端点，无账号或鉴权信息；歌曲解析仍为 HTTPS。
                val html = MusicHttp.text("http://www2.kugou.kugou.com/yueku/v9/special/single/$id-5-9999.html")
                raw = decodeKugouPlaylist(html); total = raw.size
            }
            else -> error("不支持的音乐平台")
        }
        val tracks = raw.map { detailTrack(entry.source, it) }.distinctBy { it.key }
        return MusicCatalogPage(tracks = tracks, total = total, hasMore = more && page < 1000)
    }

    internal fun decodeKugouPlaylist(html: String): List<JSONObject> {
        val assignment = Regex("global\\.data\\s*=\\s*").find(html) ?: error("酷狗歌单未提供公开歌曲列表")
        // 仅解析紧随赋值的 JSON 数据；字符串里的 ]; 不得截断数组，也不执行后续脚本。
        val data = JSONTokener(html.substring(assignment.range.last + 1)).nextValue()
        check(data is JSONArray) { "酷狗歌单数据格式异常" }
        return data.objects()
    }

    internal fun detailTrack(source: String, j: JSONObject): MusicTrack {
        if (source == "wy") return MusicCatalogApi.wyTrack(j)
        fun names(key: String) = j.optJSONArray(key).objects().joinToString("、") { it.optString("name") }
        return when (source) {
            "kw" -> MusicCatalogApi.track(source, j.get("id").toString(), j.optString("name"), j.optString("artist"), j.optString("album"), j.optString("albumpic", j.optString("pic")), j.optDouble("duration", 0.0))
            "tx" -> {
                val album = j.optJSONObject("album") ?: JSONObject()
                MusicCatalogApi.track(source, j.getString("mid"), j.optString("title"), names("singer"), album.optString("name"),
                    "https://y.gtimg.cn/music/photo_new/T002R500x500M000${album.optString("mid")}.jpg", j.optDouble("interval", 0.0),
                    JSONObject().put("songmid", j.getString("mid")).put("songId", j.optLong("id")).put("albumMid", album.optString("mid")).put("strMediaMid", j.optJSONObject("file")?.optString("media_mid")).put("file", j.optJSONObject("file")))
            }
            "mg" -> {
                val image = j.optString("img3", j.optString("img2", j.optString("img1")))
                MusicCatalogApi.track(source, j.getString("songId"), j.optString("songName"), names("singerList"), j.optString("album"),
                    if (image.startsWith("/")) "https://d.musicapp.migu.cn$image" else image, j.optDouble("duration", 0.0),
                    JSONObject().put("songmid", j.getString("songId")).put("copyrightId", j.getString("copyrightId")).put("audioFormats", j.optJSONArray("audioFormats")).put("lrcUrl", j.optString("lrcUrl")))
            }
            "kg" -> {
                val name = j.optString("filename")
                val cover = j.optJSONObject("trans_param")?.optString("union_cover").orEmpty().replace("{size}", "480")
                MusicCatalogApi.track(source, j.getString("hash"), j.optString("songname", name.substringAfter(" - ")),
                    j.optString("singername", name.substringBefore(" - ", "")), j.optString("album_name"), cover, j.optDouble("duration", 0.0) / 1000,
                    JSONObject().put("hash", j.getString("hash")).put("songmid", j.optString("audio_id")))
            }
            else -> error("不支持的音乐平台")
        }
    }
}
