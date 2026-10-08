package com.kiyori.platform.bilibili

import org.json.JSONObject

internal enum class BiliFeed(val label: String) { RECOMMEND("推荐"), POPULAR("热门") }
internal enum class BiliCinema(val type: Int, val label: String) {
    MOVIE(2, "电影"), TV(5, "电视剧"), DOCUMENTARY(3, "纪录片"), VARIETY(7, "综艺")
}

internal data class BiliBrowsePage<T>(val items: List<T>, val hasMore: Boolean)

/** 浏览数据与个人资源共用官方客户端；不创建匿名账号、备用线路或另一份签名缓存。 */
internal class BiliBrowseApi(private val api: BangumiApi) {
    suspend fun feed(feed: BiliFeed, page: Int): BiliBrowsePage<BiliItem> {
        require(page > 0)
        val data = when (feed) {
            BiliFeed.RECOMMEND -> api.signed("/x/web-interface/wbi/index/top/feed/rcmd", mapOf(
                "fresh_type" to "4", "ps" to "20", "fresh_idx" to "$page", "fresh_idx_1h" to "$page",
                "web_location" to "1430650"))
            BiliFeed.POPULAR -> api.get("/x/web-interface/popular", mapOf("pn" to "$page", "ps" to "20"))
        }.getJSONObject("data")
        return parseBiliFeed(data, feed)
    }

    suspend fun cinema(category: BiliCinema, page: Int, filters: Map<String, String>): BiliBrowsePage<BangumiCard> {
        require(page > 0)
        val data = api.get("/pgc/season/index/result", filters + mapOf("season_type" to "${category.type}",
            "st" to "${category.type}", "type" to "1", "page" to "$page", "pagesize" to "21")).getJSONObject("data")
        val list = data.optJSONArray("list") ?: throw BangumiException("影视服务未返回有效列表")
        return BiliBrowsePage(list.objects().map(::parseBangumiCard).filter { it.id > 0 }, data.optInt("has_next") != 0)
    }

    suspend fun conditions(category: BiliCinema): List<BangumiFilter> {
        val data = api.get("/pgc/season/index/condition", mapOf("season_type" to "${category.type}", "type" to "0")).getJSONObject("data")
        return parseBiliConditions(data).also { if (it.isEmpty()) throw BangumiException("影视服务未返回有效筛选条件") }
    }

    suspend fun searchCinema(keyword: String, page: Int): BiliBrowsePage<BangumiCard> {
        require(keyword.isNotBlank() && page > 0)
        val data = api.signed("/x/web-interface/wbi/search/type", mapOf("search_type" to "media_ft", "keyword" to keyword,
            "page" to "$page", "page_size" to "20", "platform" to "pc")).getJSONObject("data")
        return parseBiliCinemaSearch(data, page)
    }
}

internal fun parseBiliFeed(data: JSONObject, feed: BiliFeed): BiliBrowsePage<BiliItem> {
    val raw = data.optJSONArray(if (feed == BiliFeed.RECOMMEND) "item" else "list")
        ?: throw BangumiException("浏览服务未返回有效列表")
    val items = raw.objects().filter {
        // 推荐包含直播、广告或业务卡片；仅接入本模块确实支持的普通视频，禁止把 URI 当作播放地址。
        (feed == BiliFeed.POPULAR || it.text("goto") == "av") && it.optJSONObject("ad_info") == null
    }.map(::biliArchive).filter { it.target.isNotBlank() }.distinctBy { it.key }
    return BiliBrowsePage(items, if (feed == BiliFeed.POPULAR) !data.optBoolean("no_more") && raw.length() > 0 else raw.length() > 0)
}

internal fun parseBiliConditions(data: JSONObject): List<BangumiFilter> =
    (listOf(BangumiFilter("order", "排序", data.optJSONArray("order").objects().map { it.text("field") to it.text("name") })) +
        data.optJSONArray("filter").objects().map { filter ->
            BangumiFilter(filter.text("field"), filter.text("name"), filter.optJSONArray("values").objects()
                .map { it.text("keyword") to it.text("name") })
        }).map { it.copy(values = it.values.filter { pair -> pair.first.isNotBlank() && pair.second.isNotBlank() }.distinctBy { pair -> pair.first }) }
        .filter { it.field.isNotBlank() && it.values.isNotEmpty() }.distinctBy { it.field }

internal fun parseBiliCinemaSearch(data: JSONObject, page: Int): BiliBrowsePage<BangumiCard> {
    val items = data.optJSONArray("result").objects().filter { it.text("type") == "media_ft" }
        .map(::parseBangumiCard).filter { it.id > 0 }.distinctBy { it.id }
    val pages = data.optInt("numPages")
    return BiliBrowsePage(items, if (pages > 0) page < pages else page * data.optInt("pagesize", 20).coerceAtLeast(1) < data.optInt("numResults"))
}
