package com.kiyori.platform.bilibili

import org.json.JSONObject

/** bilibilias 的用户内容 API，复用受限的官方 API 客户端和 WBI 签名。 */
internal class BiliLibraryApi(private val api: BangumiApi) {
    suspend fun comments(aid: Long, order: BiliCommentOrder, root: Long, cursor: BiliCommentCursor): BiliCommentPage {
        require(aid > 0 && root >= 0)
        val response = try {
            if (root > 0) api.get("/x/v2/reply/reply", mapOf("oid" to "$aid", "type" to "1", "root" to "$root", "pn" to "${cursor.page}", "ps" to "20"))
            else api.signed("/x/v2/reply/wbi/main", mapOf("oid" to "$aid", "type" to "1", "mode" to "${order.mode}",
                "pagination_str" to JSONObject().put("offset", cursor.offset).toString(), "plat" to "1", "web_location" to "1315875") +
                if (cursor.offset.isEmpty()) mapOf("seek_rpid" to "") else emptyMap())
        } catch (error: BangumiException) {
            if (error.apiCode == 12002) return BiliCommentPage(emptyList(), notice = "该视频的评论区已关闭")
            throw error
        }
        return parseBiliComments(response.getJSONObject("data"), cursor, replies = root > 0)
    }
    suspend fun search(keyword: String, page: Int): BiliPage {
        require(keyword.isNotBlank() && page > 0)
        val data = api.signed("/x/web-interface/wbi/search/type", mapOf("search_type" to "video", "keyword" to keyword,
            "page" to "$page", "page_size" to "20", "order" to "totalrank", "platform" to "pc")).getJSONObject("data")
        return parseBiliVideoSearch(data, page)
    }
    suspend fun profile(uid: Long): BiliProfile {
        val nav = api.get("/x/web-interface/nav").getJSONObject("data")
        if (nav.optLong("mid") != uid || !nav.optBoolean("isLogin")) throw BangumiException("账号身份已变化，请重新登录")
        val stat = api.get("/x/relation/stat", mapOf("vmid" to "$uid")).getJSONObject("data")
        return BiliProfile(bangumiCover(nav.text("face")), stat.optLong("following"), stat.optLong("follower"))
    }
    suspend fun page(shelf: BiliShelf, uid: Long, cursor: BiliCursor, folderId: Long = 0): BiliPage {
        require(uid > 0)
        val paging = mapOf("pn" to "${cursor.page}", "ps" to "20")
        if (folderId > 0) {
            val data = api.get("/x/v3/fav/resource/list", paging + mapOf("media_id" to "$folderId", "platform" to "web")).getJSONObject("data")
            return BiliPage(data.optJSONArray("medias").objects().map(::biliArchive),
                if (data.optBoolean("has_more")) cursor.copy(page = cursor.page + 1) else null)
        }
        return when (shelf) {
            BiliShelf.LIKES, BiliShelf.COINS -> {
                val response = api.get(if (shelf == BiliShelf.LIKES) "/x/space/like/video" else "/x/space/coin/video", mapOf("vmid" to "$uid"))
                val list = response.optJSONArray("data") ?: response.optJSONObject("data")?.optJSONArray("list")
                BiliPage(list.objects().map(::biliArchive))
            }
            BiliShelf.FOLDERS -> {
                val data = api.get("/x/v3/fav/folder/created/list-all", mapOf("up_mid" to "$uid")).getJSONObject("data")
                BiliPage(data.optJSONArray("list").objects().map {
                    BiliItem("folder:${it.optLong("id")}", it.text("title"), bangumiCover(it.text("cover")),
                        "${it.optInt("media_count")} 个内容", folderId = it.optLong("id"))
                })
            }
            BiliShelf.HISTORY -> {
                val data = api.get("/x/web-interface/history/cursor", mapOf("max" to "${cursor.max}", "view_at" to "${cursor.viewAt}",
                    "business" to cursor.business, "ps" to "20", "type" to "all")).getJSONObject("data")
                val raw = data.optJSONArray("list").objects()
                val items = raw.map { item ->
                    val h = item.optJSONObject("history") ?: JSONObject()
                    val target = when (h.text("business")) {
                        "archive" -> h.text("bvid").ifBlank { "av${h.optLong("oid")}" }
                        "pgc" -> "ep${h.optLong("epid")}"
                        else -> ""
                    }
                    BiliItem("${h.text("business")}:${h.optLong("oid")}:${item.optLong("view_at")}", item.text("title"),
                        bangumiCover(item.text("cover")), item.text("author_name").ifBlank { item.text("show_title") }, target,
                        duration = biliDuration(item))
                }
                val c = data.optJSONObject("cursor")
                val next = c?.let { BiliCursor(cursor.page + 1, it.optLong("max"), it.optLong("view_at"), it.text("business")) }
                BiliPage(items, next?.takeIf { raw.isNotEmpty() && (it.max != cursor.max || it.viewAt != cursor.viewAt) && it.max > 0 })
            }
            BiliShelf.BANGUMI, BiliShelf.DRAMA -> {
                val data = api.signed("/x/space/bangumi/follow/list", paging + mapOf("vmid" to "$uid", "type" to if (shelf == BiliShelf.BANGUMI) "1" else "2", "platform" to "web")).getJSONObject("data")
                BiliPage(data.optJSONArray("list").objects().map {
                    BiliItem("ss${it.optLong("season_id")}", it.text("title"), bangumiCover(it.text("cover")),
                        it.optJSONObject("new_ep")?.text("index_show").orEmpty().ifBlank { it.text("evaluate") }, "ss${it.optLong("season_id")}")
                }, if (cursor.page * 20 < data.optInt("total")) cursor.copy(page = cursor.page + 1) else null)
            }
            BiliShelf.WATCH_LATER -> {
                val data = api.get("/x/v2/history/toview").getJSONObject("data")
                BiliPage(data.optJSONArray("list").objects().map(::biliArchive))
            }
            BiliShelf.UPLOADS -> {
                val data = api.signed("/x/space/wbi/arc/search", paging + mapOf("mid" to "$uid", "order" to "pubdate")).getJSONObject("data")
                BiliPage(data.optJSONObject("list")?.optJSONArray("vlist").objects().map(::biliArchive),
                    if (cursor.page * 20 < (data.optJSONObject("page")?.optInt("count") ?: 0)) cursor.copy(page = cursor.page + 1) else null)
            }
        }
    }

    suspend fun detail(input: String): BiliDetail {
        val target = api.expandLink(input)
        val pgc = parseBangumiReference(target)
        if (pgc != null) {
            val data = api.get("/pgc/view/web/season", mapOf((if (pgc.episode) "ep_id" else "season_id") to "${pgc.id}")).getJSONObject("result")
            val episodes = data.optJSONArray("episodes").objects().map { it to "正片" } + data.optJSONArray("section").objects()
                .flatMap { section -> section.optJSONArray("episodes").objects().map { it to section.text("title") } }
            val parts = episodes.map { (it, section) ->
                BiliPart(it.optLong("cid"), listOf(it.text("title"), it.text("long_title")).filter(String::isNotBlank).joinToString(" · "),
                    it.optLong("aid"), it.text("bvid"), it.optLong("ep_id", it.optLong("id")),
                    duration = it.optLong("duration") / 1000, section = section)
            }.filter { it.cid > 0 && it.epId > 0 }.distinctBy { it.key }
            val season = parseBangumiSeason(data)
            return BiliDetail(data.text("title"), bangumiCover(data.text("cover")), data.text("evaluate"), parts,
                statistics = season.statistics, selectedPart = biliSelectedPart(target, parts),
                seasons = season.seasons, seasonId = data.optLong("season_id"),
                subtitle = season.card.subtitle, metadata = season.metadata, score = season.card.score)
        }
        val reference = biliVideoReference(target) ?: throw BangumiException("请输入 BV / av / ss / ep 号或哔哩哔哩、b23.tv 链接")
        val data = api.signed("/x/web-interface/wbi/view", mapOf(reference)).getJSONObject("data")
        // 合集里每个投稿都从 P1 开始。先在原视频的实际页中选定，再按键定位到完整队列。
        val current = biliCurrentUgcPages(data)
        val selectedKey = current[biliSelectedPart(target, current)].key
        val parts = biliUgcParts(data, current)
        val selectedPart = parts.indexOfFirst { it.key == selectedKey }.takeIf { it >= 0 }
            ?: throw BangumiException("当前视频没有可用分集")
        val stat = data.optJSONObject("stat") ?: JSONObject()
        return BiliDetail(data.text("title"), bangumiCover(data.text("pic")), data.text("desc"), parts,
            author = data.optJSONObject("owner")?.text("name").orEmpty(),
            statistics = listOf("播放" to "view", "点赞" to "like", "投币" to "coin", "收藏" to "favorite")
                .joinToString(" · ") { (label, key) -> "$label ${stat.optLong(key)}" }, selectedPart = selectedPart)
    }
    suspend fun streams(part: BiliPart, quality: Int = 127): BiliStreams {
        val params = mapOf("cid" to "${part.cid}", "qn" to "$quality", "fnval" to "4048", "fnver" to "0", "fourk" to "1")
        val data = if (part.epId > 0) api.signed("/pgc/player/web/v2/playurl", params + mapOf("ep_id" to "${part.epId}", "web_location" to "1315873"))
            .getJSONObject("result").optJSONObject("video_info") ?: throw BangumiException("当前番剧不可用")
        else api.signed("/x/player/wbi/playurl", params + mapOf("bvid" to part.bvid)).getJSONObject("data")
        return parseBiliStreams(data)
    }
    suspend fun subtitles(part: BiliPart): List<BiliSubtitle> {
        val data = api.signed("/x/player/wbi/v2", mapOf("cid" to "${part.cid}", "aid" to "${part.aid}" ) +
            (if (part.epId > 0) mapOf("ep_id" to "${part.epId}") else emptyMap())).getJSONObject("data")
        return data.optJSONObject("subtitle")?.optJSONArray("subtitles").objects().map {
            BiliSubtitle(it.text("lan"), it.text("lan_doc"), bangumiCover(it.text("subtitle_url")))
        }
    }
    suspend fun subtitleText(subtitle: BiliSubtitle, format: BiliSubtitleFormat) = biliSubtitleText(api.subtitleBody(subtitle.url), format)
    suspend fun danmaku(part: BiliPart) = api.danmaku(part.cid)
}
