package com.kiyori.platform.bilibili

import org.json.JSONObject

internal enum class BiliCommentOrder(val label: String, val mode: Int) { HOT("热门", 3), NEW("最新", 2) }
internal data class BiliComment(
    val id: Long, val userId: Long, val name: String, val avatar: String, val message: String,
    val time: Long, val likes: Long, val replyCount: Int, val pinned: Boolean = false,
    val location: String = "", val replies: List<BiliComment> = emptyList(), val pictures: List<String> = emptyList(),
)
internal data class BiliCommentCursor(val offset: String = "", val page: Int = 1)
internal data class BiliCommentPage(val items: List<BiliComment>, val total: Int? = null,
    val next: BiliCommentCursor? = null, val notice: String = "", val paginationError: String? = null)

private fun parseBiliComment(json: JSONObject, pinned: Boolean = false, includeReplies: Boolean = true): BiliComment? {
    val id = json.optLong("rpid", json.optLong("rpid_str"))
    if (id <= 0) return null
    val user = json.optJSONObject("member") ?: JSONObject()
    val content = json.optJSONObject("content") ?: JSONObject()
    return BiliComment(id, user.optLong("mid"), user.text("uname").ifBlank { "哔哩哔哩用户" },
        biliCommentImage(user.text("avatar")), content.text("message"), json.optLong("ctime"), json.optLong("like"),
        json.optInt("rcount", json.optInt("count")).coerceAtLeast(0), pinned,
        json.optJSONObject("reply_control")?.text("location").orEmpty(),
        if (includeReplies) json.optJSONArray("replies").objects().mapNotNull { parseBiliComment(it, includeReplies = false) } else emptyList(),
        content.optJSONArray("pictures").objects().mapNotNull { biliCommentImage(it.text("img_src")).takeIf(String::isNotBlank) })
}

/** 评论是用户输入，图片仅接受平台 CDN，禁止将任意用户提供地址交给图片加载器。 */
internal fun biliCommentImage(raw: String): String {
    val normalized = bangumiCover(raw).let { if (it.startsWith("http://")) "https://${it.removePrefix("http://")}" else it }
    val uri = runCatching { java.net.URI(normalized) }.getOrNull() ?: return ""
    val host = uri.host?.lowercase(java.util.Locale.ROOT) ?: return ""
    return normalized.takeIf { uri.scheme == "https" && uri.userInfo == null && uri.fragment == null &&
        uri.port in setOf(-1, 443) && (host == "hdslb.com" || host.endsWith(".hdslb.com")) }.orEmpty()
}

internal fun parseBiliComments(data: JSONObject, cursor: BiliCommentCursor, replies: Boolean): BiliCommentPage {
    val raw = data.optJSONArray("replies").objects()
    val items = raw.mapNotNull { parseBiliComment(it) }
    if (replies) {
        val page = data.optJSONObject("page") ?: JSONObject()
        val total = page.optInt("count", -1).takeIf { it >= 0 }
        val size = page.optInt("size", 20).coerceAtLeast(1)
        return BiliCommentPage(items.distinctBy { it.id }, total,
            if (raw.isNotEmpty() && total != null && cursor.page.toLong() * size < total) cursor.copy(page = cursor.page + 1) else null)
    }
    val state = data.optJSONObject("cursor") ?: throw BangumiException("评论服务未返回分页状态，请刷新重试")
    val nextOffset = state.optJSONObject("pagination_reply")?.text("next_offset").orEmpty()
    val end = state.optBoolean("is_end")
    // 热门会话可连续返回相同 offset，由服务端推进内容；不能以字符串相等判定停滞。
    // 控制器结合新增评论判断进展；空批次也不代表结束，结束以 is_end 为准。
    val paginationError = if (!end && nextOffset.isBlank())
        "后续评论暂不可用，已保留当前内容。请刷新评论区后重试。" else null
    val top = data.optJSONObject("top_replies")
    val pinned = data.optJSONArray("top_replies").objects() + listOfNotNull(
        top?.optJSONObject("up"), data.optJSONObject("upper")?.optJSONObject("top"))
    val notice = data.optJSONObject("notice")?.text("content").orEmpty()
    return BiliCommentPage((pinned.mapNotNull { parseBiliComment(it, pinned = true) } + items).distinctBy { it.id },
        state.optInt("all_count", -1).takeIf { it >= 0 },
        if (end || paginationError != null) null else cursor.copy(offset = nextOffset, page = cursor.page + 1), notice, paginationError)
}
