package com.kiyori.platform.bilibili

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal data class BiliBrowseState<T>(
    val items: List<T> = emptyList(), val page: Int = 0, val hasMore: Boolean = true,
    val loading: Boolean = false, val refreshing: Boolean = false, val loaded: Boolean = false,
    val error: String? = null, val autoPaused: Boolean = false, val limitReached: Boolean = false,
)

/** 一个栏目会话一个控制器。取消不丢列表；旧代际不能覆盖新账号/筛选，刷新失败仍重试第一页。 */
internal class BiliBrowseController<T>(
    private val scope: CoroutineScope, private val identity: (T) -> String, private val limit: Int = 600,
) {
    private val mutable = MutableStateFlow(BiliBrowseState<T>())
    val state = mutable.asStateFlow()
    private var loader: (suspend (Int) -> BiliBrowsePage<T>)? = null
    private var job: Job? = null
    private var generation = 0L
    private var active = false
    private var resumePending = false
    private var retryRefresh = false

    fun reset(fetch: suspend (Int) -> BiliBrowsePage<T>) {
        cancel()
        loader = fetch
        mutable.value = BiliBrowseState()
        retryRefresh = false
        resumePending = true
        if (active) load()
    }

    fun activate(value: Boolean) {
        active = value
        if (!value) cancel()
        else if (resumePending || (!mutable.value.loaded && mutable.value.error == null)) load()
    }

    fun refresh() {
        cancel()
        retryRefresh = true
        resumePending = true
        load()
    }

    fun cancel() {
        generation++
        if (mutable.value.loading) resumePending = true
        job?.cancel()
        mutable.value = mutable.value.copy(loading = false, refreshing = false)
    }

    fun load(automatic: Boolean = false) {
        val fetch = loader ?: return
        val previous = mutable.value
        if (!active || previous.loading || (automatic && (previous.error != null || previous.autoPaused))) return
        if (!retryRefresh && (!previous.hasMore || previous.limitReached)) return
        val refreshing = retryRefresh
        val page = if (refreshing) 1 else previous.page + 1
        val token = generation
        resumePending = false
        mutable.value = previous.copy(loading = true, refreshing = refreshing, error = null)
        job = scope.launch {
            try {
                val result = fetch(page)
                if (token != generation) return@launch
                val base = if (refreshing) emptyList() else previous.items
                val combined = (base + result.items).distinctBy(identity)
                // 不滑动删除用户已浏览的卡片，达到会话边界后明确要求刷新，保护五栏常驻内存。
                val bounded = combined.take(limit)
                mutable.value = BiliBrowseState(items = bounded, page = page, hasMore = result.hasMore,
                    loaded = true, autoPaused = bounded.size == base.size && result.hasMore,
                    limitReached = combined.size >= limit)
                retryRefresh = false
            } catch (c: CancellationException) { throw c }
            catch (e: Exception) {
                if (token == generation) mutable.value = previous.copy(loading = false, refreshing = false, error = bangumiError(e))
            }
        }
    }
}
