package io.legado.app.data.repository

import io.legado.app.data.dao.RssArticleDao
import io.legado.app.data.entities.RssArticle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class RssArticleRepository(
    private val dao: RssArticleDao,
) {

    suspend fun findByLink(origin: String, link: String): RssArticle? =
        withContext(Dispatchers.IO) {
            dao.getByLink(origin, link)
        }

    suspend fun insert(vararg articles: RssArticle) = withContext(Dispatchers.IO) {
        dao.insert(*articles)
    }

    internal suspend fun commitPage(page: RssPage, paginated: Boolean) {
        withContext(Dispatchers.IO) {
            if (page.first) {
                dao.refreshPage(page.rows, paginated)
            } else if (page.rows.isNotEmpty()) {
                // IGNORE 按数据库完整主键保留旧项，不能用首尾是否命中决定整页去留。
                dao.append(*page.rows.toTypedArray())
            }
        }
    }

    suspend fun deleteByOrigin(origin: String) = withContext(Dispatchers.IO) {
        dao.delete(origin)
    }
}

internal typealias RssArticleKey = Triple<String, String, String>

internal class RssPage(
    val first: Boolean,
    val request: String,
    val keys: List<RssArticleKey>,
    val rows: List<RssArticle>,
    val next: String?,
)

/** 每次刷新独占一个游标。准备页面不推进位置，写入失败仍能请求原页。 */
internal class RssPageCursor(private val numbered: Boolean) {
    private val requests = mutableSetOf<String>()
    private val sequences = mutableSetOf<List<RssArticleKey>>()
    private var repeatedPages = 0
    var next: String? = null
        private set
    var page = 0
        private set
    var order = System.currentTimeMillis()
        private set

    fun prepare(request: String, articles: List<RssArticle>, candidate: String?): RssPage {
        val unique = linkedMapOf<RssArticleKey, RssArticle>()
        for (article in articles) {
            val key = Triple(article.origin, article.link, article.sort)
            // 首页 REPLACE 保留末值，续页 IGNORE 保留首值，两者均保持解析器返回的首见顺序。
            if (page == 0 || key !in unique) unique[key] = article
        }
        val keys = unique.keys.toList()
        // PAGE 复用同一模板，须比较输出键序列。普通游标即使整页重叠也可能指向新地址。
        val seen = keys in sequences
        // 普通地址可能每次只换时间戳。允许跨过重叠页，但连续两次重放已见内容时中止自动加载。
        if (!numbered && seen && repeatedPages > 0 && !candidate.isNullOrBlank() &&
            candidate != request && candidate !in requests
        ) {
            error("订阅连续返回已加载的页面，请检查下一页规则")
        }
        val repeated = numbered && seen
        val rows = if (repeated) emptyList() else unique.values.mapIndexed { index, item ->
            item.copy(order = order - index)
        }
        val next = candidate?.takeIf {
            rows.isNotEmpty() && it.isNotBlank() && (numbered || (it != request && it !in requests))
        }
        return RssPage(page == 0, request, keys, rows, next)
    }

    fun accept(result: RssPage) {
        if (!numbered) requests.add(result.request)
        repeatedPages = if (sequences.add(result.keys)) 0 else repeatedPages + 1
        next = result.next
        order -= result.rows.size
        page++
    }
}
