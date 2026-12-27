package io.legado.app.ui.rss.article

import android.app.Application
import android.os.Bundle
import androidx.lifecycle.viewModelScope
import io.legado.app.base.BaseViewModel
import io.legado.app.constant.AppLog
import io.legado.app.data.entities.RssSource
import io.legado.app.data.repository.RssArticleRepository
import io.legado.app.data.repository.RssPageCursor
import io.legado.app.model.rss.Rss
import io.legado.app.utils.stackTraceStr
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class RssArticlesViewModel(
    application: Application,
    private val repository: RssArticleRepository,
) : BaseViewModel(application) {

    private val _loadState = MutableStateFlow(RssArticlesLoadState())
    val loadState: StateFlow<RssArticlesLoadState> = _loadState.asStateFlow()

    private var cursor = RssPageCursor(numbered = false)
    private var request: Job? = null
    var sortName: String = ""
    var sortUrl: String = ""
    var searchKey: String? = null

    fun init(bundle: Bundle?) {
        bundle?.let {
            init(
                sortName = it.getString("sortName") ?: "",
                sortUrl = it.getString("sortUrl") ?: "",
                searchKey = it.getString("searchKey")
            )
        }
    }

    fun init(sortName: String, sortUrl: String, searchKey: String? = null) {
        if (this.sortName == sortName && this.sortUrl == sortUrl && this.searchKey == searchKey) return
        this.sortName = sortName
        this.sortUrl = sortUrl
        this.searchKey = searchKey
        request?.cancel()
        cursor = RssPageCursor(numbered = false)
        _loadState.value = RssArticlesLoadState()
    }

    fun loadArticles(rssSource: RssSource) {
        cursor = RssPageCursor(rssSource.ruleNextPage.equals("PAGE", ignoreCase = true))
        fetch(rssSource, sortUrl, refresh = true)
    }

    fun loadMore(rssSource: RssSource) {
        val state = _loadState.value
        if (state.isRefreshing || state.isLoadingMore) return
        if (cursor.page == 0 && state.errorMessage != null) {
            loadArticles(rssSource)
            return
        }
        val url = cursor.next ?: return
        fetch(rssSource, url, refresh = false)
    }

    private fun fetch(rssSource: RssSource, url: String, refresh: Boolean) {
        val source = rssSource.copy()
        val current = cursor
        val sort = sortName
        val key = searchKey
        val previous = request
        previous?.cancel()
        _loadState.value = RssArticlesLoadState(isRefreshing = refresh, isLoadingMore = !refresh)
        request = viewModelScope.launch {
            try {
                previous?.join()
                val result = withContext(IO) {
                    val (rows, next) = Rss.getArticlesAwait(sort, url, source, current.page + 1, key)
                    require(rows.all { it.origin == source.sourceUrl && it.sort == sort }) {
                        "订阅条目与请求来源或分类不一致"
                    }
                    current.prepare(url, rows, next)
                }
                repository.commitPage(result, paginated = !source.ruleNextPage.isNullOrEmpty())
                current.accept(result)
                _loadState.value = RssArticlesLoadState(hasMore = current.next != null)
            } catch (e: CancellationException) {
                if (cursor === current) _loadState.value = RssArticlesLoadState(hasMore = current.next != null)
                throw e
            } catch (e: Exception) {
                ensureActive()
                AppLog.put("rss获取内容失败", e)
                _loadState.value = RssArticlesLoadState(
                    hasMore = current.next != null,
                    errorMessage = e.stackTraceStr,
                )
            }
        }
    }
}

data class RssArticlesLoadState(
    val isRefreshing: Boolean = false,
    val isLoadingMore: Boolean = false,
    val hasMore: Boolean = true,
    val errorMessage: String? = null
) {
    val canLoadMore: Boolean
        get() = hasMore && !isRefreshing && !isLoadingMore && errorMessage == null
}
