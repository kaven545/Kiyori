package com.ai.assistance.operit.core.player

import android.text.Html
import android.util.Base64
import okhttp3.Request
import okhttp3.FormBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaType
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/** 平台字段依据 LX-N Music e8c7ec14 src/utils/musicSdk；保留平台身份，不跨源补搜。 */
internal object MusicCatalogApi {
    internal data class Comment(val id: String, val user: String, val text: String, val time: String, val likes: Int)
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
    private suspend fun get(url: String) = JSONObject(MusicHttp.text(url))
    internal suspend fun postJson(url: String, data: JSONObject) = JSONObject(MusicHttp.bytes(Request.Builder().url(url)
        .header("User-Agent", "Mozilla/5.0").post(data.toString().toRequestBody("application/json".toMediaType())).build()).toString(Charsets.UTF_8))
    suspend fun search(source: String, query: String, page: Int): MusicSearchPage {
        require(query.isNotBlank() && query.length <= 200 && page in 1..1000)
        val q = enc(query)
        return when (source) {
            "wy" -> {
                val body = eapi("/api/search/song/list/page", JSONObject().put("keyword", query).put("needCorrect", "1")
                    .put("channel", "typing").put("offset", (page - 1) * 20).put("scene", "normal").put("total", page == 1).put("limit", 20))
                check(body.optInt("code") == 200) { "网易云搜索未成功（${body.optInt("code")}）" }
                val data = body.getJSONObject("data")
                MusicSearchPage(data.optJSONArray("resources").objects().map { wyTrack(it.getJSONObject("baseInfo").getJSONObject("simpleSongData")) }, data.optInt("totalCount"))
            }
            "kg" -> {
                val body = get("https://songsearch.kugou.com/song_search_v2?keyword=$q&page=$page&pagesize=30&userid=0&clientver=&platform=WebFilter&filter=2&iscorrection=1&privilege_filter=0&area_code=1")
                check(body.optInt("error_code", -1) == 0) { "酷狗搜索未成功（${body.optInt("error_code")}）" }
                val data = body.getJSONObject("data")
                MusicSearchPage(data.optJSONArray("lists").objects().map { j ->
                    track("kg", j.getString("FileHash"), j.optString("SongName"), j.optString("SingerName"), j.optString("AlbumName"),
                        j.optString("Image").replace("{size}", "480"), j.optDouble("Duration", 0.0),
                        JSONObject().put("hash", j.getString("FileHash")).put("songmid", j.optString("Audioid")))
                }, data.optInt("total"))
            }
            "kw" -> {
                val data = get("https://search.kuwo.cn/r.s?client=kt&all=$q&pn=${page - 1}&rn=30&uid=794762570&ver=kwplayer_ar_9.2.2.1&vipver=1&show_copyright_off=1&newver=1&ft=music&cluster=0&strategy=2012&encoding=utf8&rformat=json&vermerge=1&mobi=1&issubtitle=1")
                check(data.has("TOTAL") && (data.optString("TOTAL") == "0" || data.optString("SHOW") != "0")) { "酷我搜索被服务端拒绝" }
                MusicSearchPage(data.optJSONArray("abslist").objects().map { j ->
                    val id = j.getString("MUSICRID").removePrefix("MUSIC_")
                    track("kw", id, j.optString("SONGNAME"), j.optString("ARTIST"), j.optString("ALBUM"),
                        j.optString("web_albumpic_short").takeIf { it.isNotBlank() }?.let { "https://img1.kuwo.cn/star/albumcover/" + it.replace("120/", "500/") }.orEmpty(), j.optDouble("DURATION", 0.0), JSONObject().put("songmid", id).put("N_MINFO", j.optString("N_MINFO")))
                }, data.optInt("TOTAL"))
            }
            "mg" -> {
                val time = System.currentTimeMillis().toString()
                val device = "963B7AA0D21511ED807EE5846EC87D20"
                val sign = digest("MD5", "${query}6cdc72a439cef99a3418d2a78aa28c73yyapp2d16148780a1dcc7408e06336b98cfd50$device$time")
                val request = Request.Builder().url("https://jadeite.migu.cn/music_search/v3/search/searchAll?isCorrect=0&isCopyright=1&searchSwitch=${enc("{\"song\":1,\"album\":0,\"singer\":0,\"tagSong\":1,\"mvSong\":0,\"bestShow\":1,\"songlist\":0,\"lyricSong\":0}")}&pageSize=30&text=$q&pageNo=$page&sort=0&sid=USS")
                    .header("uiVersion", "A_music_3.6.1").header("deviceId", device).header("timestamp", time).header("sign", sign).header("channel", "0146921")
                    .header("User-Agent", "Mozilla/5.0 (Linux; Android 11; MI 11) AppleWebKit/537.36 Mobile Safari/537.36").build()
                val body = JSONObject(MusicHttp.bytes(request).toString(Charsets.UTF_8))
                check(body.optString("code") == "000000") { "咪咕搜索未成功（${body.optString("code")}）" }
                val data = body.optJSONObject("songResultData") ?: return MusicSearchPage(emptyList(), 0)
                val groups = data.optJSONArray("resultList") ?: JSONArray()
                val songs = (0 until groups.length()).flatMap { groups.optJSONArray(it).objects() }
                MusicSearchPage(songs.filter { it.has("songId") && it.has("copyrightId") }.map { j ->
                    track("mg", j.getString("songId"), j.optString("name"), j.optJSONArray("singerList").names(), j.optString("album"),
                        j.optString("img3"), j.optDouble("duration", 0.0), JSONObject().put("songmid", j.getString("songId"))
                            .put("copyrightId", j.getString("copyrightId")).put("audioFormats", j.optJSONArray("audioFormats")).put("lrcUrl", j.optString("lyricUrl", j.optString("lrcUrl"))))
                }.distinctBy { it.key }, data.optInt("totalCount"))
            }
            "tx" -> qqSearch(query, page)
            else -> error("不支持的音乐平台")
        }
    }

    private suspend fun qqSearch(query: String, page: Int): MusicSearchPage {
        val data = JSONObject().put("comm", JSONObject().put("ct", "11").put("cv", "14090508").put("v", "14090508").put("tmeAppID", "qqmusic"))
            .put("req", JSONObject().put("module", "music.search.SearchCgiService").put("method", "DoSearchForQQMusicMobile")
                .put("param", JSONObject().put("search_type", 0).put("query", query).put("page_num", page).put("num_per_page", 30)
                    .put("highlight", 0).put("searchid", System.currentTimeMillis().toString()).put("cat", 2).put("grp", 1)))
        data.getJSONObject("comm").apply {
            put("phonetype", "EBG-AN10"); put("deviceScore", "553.47"); put("devicelevel", "50"); put("newdevicelevel", "20")
            put("rom", "HuaWei/EMOTION/EmotionUI_14.2.0"); put("os_ver", "12")
            listOf("OpenUDID", "OpenUDID2", "QIMEI36", "udid", "chid", "aid", "oaid", "taid", "tid", "wid", "uid", "sid", "teenMode").forEach { put(it, "0") }
            put("modeSwitch", "6"); put("ui_mode", "2"); put("nettype", "1020"); put("v4ip", "")
        }
        data.getJSONObject("req").getJSONObject("param").apply { put("nqc_flag", 0); put("multi_zhida", 0); put("sin", 0); put("sem", 0) }
        val encoded = data.toString()
        val body = JSONObject(MusicHttp.bytes(Request.Builder().url("https://u.y.qq.com/cgi-bin/musics.fcg?sign=${qqSign(encoded)}")
            .header("User-Agent", "QQMusic 14090508(android 12)").post(encoded.toRequestBody("application/json".toMediaType())).build()).toString(Charsets.UTF_8))
        val result = body.optJSONObject("req")
        check(body.optInt("code", -1) == 0 && result?.optInt("code", -1) == 0) { "QQ 音乐搜索未成功，平台可能要求登录" }
        val payload = result.getJSONObject("data")
        return MusicSearchPage(payload.optJSONObject("body")?.optJSONArray("item_song").objects().map { j ->
            val album = j.optJSONObject("album") ?: JSONObject()
            track("tx", j.getString("mid"), j.optString("title"), j.optJSONArray("singer").names(), album.optString("name"),
                "https://y.gtimg.cn/music/photo_new/T002R500x500M000${album.optString("mid")}.jpg", j.optDouble("interval", 0.0),
                JSONObject().put("songmid", j.getString("mid")).put("songId", j.optLong("id")).put("albumMid", album.optString("mid"))
                    .put("strMediaMid", j.optJSONObject("file")?.optString("media_mid")).put("file", j.optJSONObject("file")))
        }, payload.optJSONObject("meta")?.optInt("estimate_sum") ?: 0)
    }

    suspend fun lyric(track: MusicTrack): Pair<String, String> = when (track.source) {
        "wy" -> {
            val j = get("https://music.163.com/api/song/lyric?id=${enc(track.id)}&lv=-1&kv=-1&tv=-1")
            check(j.optInt("code") == 200) { "网易云歌词请求失败" }
            j.optJSONObject("lrc")?.optString("lyric").orEmpty() to j.optJSONObject("tlyric")?.optString("lyric").orEmpty()
        }
        "kw" -> {
            val j = get("https://m.kuwo.cn/newh5/singles/songinfoandlrc?musicId=${enc(track.id)}")
            val lines = j.optJSONObject("data")?.optJSONArray("lrclist").objects()
            check(lines.isNotEmpty()) { "酷我暂无歌词" }
            lines.joinToString("\n") { "[${"%02d:%05.2f".format(java.util.Locale.ROOT, it.optDouble("time").toInt() / 60, it.optDouble("time") % 60)}]${clean(it.optString("lineLyric"))}" } to ""
        }
        "tx" -> {
            val request = Request.Builder().url("https://c.y.qq.com/lyric/fcgi-bin/fcg_query_lyric_new.fcg?songmid=${enc(track.id)}&g_tk=5381&format=json&platform=yqq")
                .header("Referer", "https://y.qq.com/portal/player.html").build()
            val j = JSONObject(MusicHttp.bytes(request).toString(Charsets.UTF_8))
            check(j.optInt("code", -1) == 0) { "QQ 音乐歌词请求失败" }
            decode64(j.optString("lyric")) to decode64(j.optString("trans"))
        }
        "kg" -> {
            val hash = JSONObject(track.info).getString("hash")
            val j = get("https://lyrics.kugou.com/search?ver=1&man=yes&client=pc&keyword=${enc(track.title)}&hash=${enc(hash)}&timelength=${(track.duration * 1000).toLong()}&lrctxt=1")
            val candidate = j.optJSONArray("candidates")?.optJSONObject(0) ?: error("酷狗暂无歌词")
            val lrc = get("https://lyrics.kugou.com/download?ver=1&client=pc&id=${enc(candidate.getString("id"))}&accesskey=${enc(candidate.getString("accesskey"))}&fmt=lrc&charset=utf8")
            decode64(lrc.getString("content")) to ""
        }
        "mg" -> {
            val url = JSONObject(track.info).optString("lrcUrl")
            check(url.startsWith("https://") || url.startsWith("http://")) { "咪咕未提供歌词地址" }
            MusicHttp.text(url) to ""
        }
        else -> "" to ""
    }

    suspend fun downloadLyrics(track: MusicTrack): MusicLyrics {
        if (track.source == "wy") {
            val j = get("https://music.163.com/api/song/lyric?id=${enc(track.id)}&lv=-1&kv=-1&tv=-1&rv=-1")
            check(j.optInt("code") == 200) { "网易云歌词请求失败" }
            return MusicLyrics(j.optJSONObject("lrc")?.optString("lyric").orEmpty(),
                j.optJSONObject("tlyric")?.optString("lyric").orEmpty(), j.optJSONObject("romalrc")?.optString("lyric").orEmpty())
        }
        val (original, translation) = lyric(track)
        return MusicLyrics(original, translation)
    }


    suspend fun charts(id: String): List<MusicTrack> {
        require(id.matches(Regex("\\d+")))
        val j = get("https://music.163.com/api/playlist/detail?id=$id")
        check(j.optInt("code") == 200) { "歌单获取失败" }
        return j.getJSONObject("result").optJSONArray("tracks").objects().map(::wyTrack)
    }

    internal fun wyTrack(j: JSONObject): MusicTrack {
        val album = j.optJSONObject("al") ?: j.optJSONObject("album") ?: JSONObject()
        return track("wy", j.getString("id"), j.optString("name"), (j.optJSONArray("ar") ?: j.optJSONArray("artists")).names(),
            album.optString("name"), album.optString("picUrl"), j.optDouble("dt", j.optDouble("duration", 0.0)) / 1000,
            JSONObject().put("songmid", j.getString("id")).put("albumId", album.optString("id"))
                .put("artists", j.optJSONArray("ar") ?: j.optJSONArray("artists"))
                .put("alias", (j.optJSONArray("alia") ?: j.optJSONArray("alias"))?.let { a -> List(a.length()) { a.optString(it) }.joinToString(" / ") }.orEmpty())
                .put("qualitys", JSONArray().apply { musicQualityBytes(j).forEach { (type, bytes) -> put(JSONObject().put("type", type).put("bytes", bytes)) } }))
    }
    internal fun track(source: String, id: String, name: String, singer: String, album: String, cover: String, duration: Double, info: JSONObject = JSONObject().put("songmid", id)): MusicTrack {
        info.put("name", clean(name)).put("singer", clean(singer)).put("source", source).put("albumName", clean(album))
        return MusicTrack(id, source, clean(name), clean(singer), clean(album), cover, duration, info = info.toString())
    }
    internal fun clean(s: String) = Html.fromHtml(s, Html.FROM_HTML_MODE_LEGACY).toString()
    // Html.fromHtml 会折叠原始换行；逐行解码实体，保留每个 LRC 时间戳的正文边界。
    private fun decode64(s: String) = if (s.isEmpty()) "" else Base64.decode(s, Base64.DEFAULT)
        .toString(Charsets.UTF_8).lineSequence().joinToString("\n") { clean(it) }
    private fun JSONArray?.names() = objects().joinToString("、") { it.optString("name") }
    internal fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
    private fun digest(type: String, text: String) = MessageDigest.getInstance(type).digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
    private fun qqSign(text: String): String {
        val hash = digest("SHA-1", text).uppercase()
        fun pick(indices: List<Int>) = indices.mapNotNull { hash.getOrNull(it) }.joinToString("")
        val scramble = intArrayOf(89, 39, 179, 150, 218, 82, 58, 252, 177, 52, 186, 123, 120, 64, 242, 133, 143, 161, 121, 179)
        val bytes = ByteArray(20) { (scramble[it] xor hash.substring(it * 2, it * 2 + 2).toInt(16)).toByte() }
        val middle = Base64.encodeToString(bytes, Base64.NO_WRAP).replace(Regex("[/+=]"), "")
        return ("zzc" + pick(listOf(23, 14, 6, 36, 16, 40, 7, 19)) + middle + pick(listOf(16, 1, 32, 12, 19, 27, 8, 5))).lowercase()
    }
    internal suspend fun eapi(path: String, data: JSONObject): JSONObject {
        val text = data.toString()
        val signature = digest("MD5", "nobody${path}use${text}md5forencrypt")
        val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding").apply { init(Cipher.ENCRYPT_MODE, SecretKeySpec("e82ckenh8dichen8".toByteArray(), "AES")) }
        val encrypted = cipher.doFinal("$path-36cd479b6b5-$text-36cd479b6b5-$signature".toByteArray()).joinToString("") { "%02X".format(it) }
        return JSONObject(MusicHttp.bytes(Request.Builder().url("https://interface.music.163.com/eapi/batch")
            .header("User-Agent", "Mozilla/5.0").header("Origin", "https://music.163.com")
            .post(FormBody.Builder().add("params", encrypted).build()).build()).toString(Charsets.UTF_8))
    }
}
