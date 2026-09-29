package com.ai.assistance.operit.core.player

import com.ai.assistance.operit.core.player.MusicCatalogApi.objects
import okhttp3.FormBody
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.security.MessageDigest

internal data class MusicCommentPage(val total: Int, val comments: List<MusicCatalogApi.Comment>, val cursor: String = "")

/** LX e8c7ec14 musicSdk 的公开只读评论入口；游标由当前弹层持有，不跨歌曲共享。 */
internal object MusicComments {
    suspend fun load(track: MusicTrack, page: Int, hot: Boolean, cursor: String): MusicCommentPage {
        require(page in 1..1000)
        val id = URLEncoder.encode(track.id, "UTF-8")
        val offset = (page - 1) * 20
        fun date(value: Long) = if (value <= 0) "" else java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).format(java.util.Date(value))
        suspend fun get(url: String) = JSONObject(MusicHttp.text(url))
        return when (track.source) {
            "wy" -> {
                val body = get(if (hot) "https://music.163.com/api/v1/resource/hotcomments/R_SO_4_$id?limit=20&offset=$offset"
                    else "https://music.163.com/api/v1/resource/comments/R_SO_4_$id?limit=20&offset=$offset")
                check(body.optInt("code") == 200) { "网易云评论请求失败，平台可能限制匿名访问" }
                MusicCommentPage(body.optInt("total"), body.optJSONArray(if (hot) "hotComments" else "comments").objects().map {
                    val reply = it.optJSONArray("beReplied").objects().joinToString("\n") { r -> "${r.optJSONObject("user")?.optString("nickname").orEmpty()}：${r.optString("content")}" }
                    MusicCatalogApi.Comment(it.optString("commentId"), it.optJSONObject("user")?.optString("nickname").orEmpty(),
                        it.optString("content") + if (reply.isBlank()) "" else "\n\n回复：$reply", date(it.optLong("time")), it.optInt("likedCount"))
                })
            }
            "kw" -> {
                val body = get("http://ncomment.kuwo.cn/com.s?f=web&type=${if (hot) "get_rec_comment" else "get_comment"}&aapiver=1&prod=kwplayer_ar_10.5.2.0&digest=15&sid=$id&start=$offset&msgflag=1&count=20&newver=3&uid=0")
                check(body.optString("code") == "200") { "酷我评论请求失败" }
                MusicCommentPage(body.optInt(if (hot) "hot_comments_counts" else "comments_counts"), body.optJSONArray(if (hot) "hot_comments" else "comments").objects().map {
                    MusicCatalogApi.Comment(it.optString("id"), it.optString("u_name"), it.optString("msg"), date(it.optLong("time") * 1000), it.optInt("like_num"))
                })
            }
            "tx" -> {
                val songId = JSONObject(track.info).optLong("songId")
                check(songId > 0) { "歌曲缺少 QQ 评论身份，请从搜索结果重新打开" }
                val form = FormBody.Builder().add("uin", "0").add("format", "json").add("cid", "205360772").add("reqtype", "2")
                    .add("biztype", "1").add("topid", songId.toString()).add("cmd", if (hot) "9" else "8")
                    .add("needmusiccrit", "1").add("pagenum", (page - 1).toString()).add("pagesize", "20").build()
                val body = JSONObject(MusicHttp.bytes(Request.Builder().url("https://c.y.qq.com/base/fcgi-bin/fcg_global_comment_h5.fcg").post(form).build()).toString(Charsets.UTF_8))
                check(body.optInt("code", -1) == 0) { "QQ 音乐评论请求失败" }
                val data = body.optJSONObject("comment") ?: JSONObject()
                MusicCommentPage(data.optInt("commenttotal"), data.optJSONArray("commentlist").objects().map {
                    MusicCatalogApi.Comment(it.optString("rootcommentid") + "_" + it.optString("commentid"), it.optString("rootcommentnick").removePrefix("@"),
                        it.optString("rootcommentcontent").replace("\\n", "\n"), date(it.optLong("time") * 1000), it.optInt("praisenum"))
                })
            }
            "kg" -> {
                val hash = URLEncoder.encode(JSONObject(track.info).optString("hash", track.id), "UTF-8")
                val params = "dfid=0&mid=16249512204336365674023395779019&clienttime=${System.currentTimeMillis()}&uuid=0&extdata=$hash&appid=1005&code=fc4be23b4e972707f36b8a828a93ba8a&schash=$hash&clientver=11409&p=$page&clienttoken=&pagesize=20&ver=10&kugouid=0"
                val salt = "OIlwieks28dk2k092lksi2UIkp"
                val sign = MessageDigest.getInstance("MD5").digest((salt + params.split('&').sorted().joinToString("") + salt).toByteArray()).joinToString("") { "%02x".format(it) }
                val body = get("http://m.comment.service.kugou.com/r/v1/rank/${if (hot) "topliked" else "newest"}?$params&signature=$sign")
                check(body.optInt("err_code", -1) == 0) { "酷狗评论请求失败" }
                MusicCommentPage(body.optInt("count"), body.optJSONArray("list").objects().map {
                    MusicCatalogApi.Comment(it.optString("id"), it.optString("user_name"), MusicCatalogApi.clean(it.optString("content")), it.optString("addtime"), it.optJSONObject("like")?.optInt("likenum") ?: 0)
                })
            }
            "mg" -> {
                check(hot || page == 1 || cursor.isNotBlank()) { "评论游标缺失，请重新打开评论" }
                val query = if (hot) "queryType=2&hotCommentStart=$offset" else "queryType=1&commentId=${URLEncoder.encode(cursor, "UTF-8")}"
                val body = get("https://app.c.nf.migu.cn/MIGUM3.0/user/comment/stack/v1.0?pageSize=20&resourceId=$id&resourceType=2&$query")
                check(body.optString("code") == "000000") { "咪咕评论请求失败" }
                val data = body.optJSONObject("data") ?: JSONObject()
                val rows = data.optJSONArray(if (hot) "hotComments" else "comments").objects().map {
                    MusicCatalogApi.Comment(it.optString("commentId"), it.optJSONObject("user")?.optString("nickName").orEmpty(), it.optString("commentInfo"),
                        it.optString("commentTime"), it.optJSONObject("opNumItem")?.optInt("thumbNum") ?: 0)
                }
                MusicCommentPage(data.optInt(if (hot) "cfgHotCount" else "commentNums"), rows, rows.lastOrNull()?.id.orEmpty())
            }
            else -> error("本地歌曲尚未关联在线资料，匹配歌曲后可查看评论")
        }
    }
}
