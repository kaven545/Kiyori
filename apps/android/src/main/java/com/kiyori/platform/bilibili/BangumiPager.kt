package com.kiyori.platform.bilibili

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal data class BangumiListState(
    val items: List<BangumiCard> = emptyList(), val page: Int = 0, val hasNext: Boolean = true,
    val loading: Boolean = false, val started: Boolean = false, val error: String? = null,
)

/** 换词/筛选先取消旧代际；失败保留已有结果与页码，重试仍请求同一页。 */
internal class BangumiPager(private val scope: CoroutineScope) {
    private val mutable = MutableStateFlow(BangumiListState())
    val state = mutable.asStateFlow()
    private var fetch: (suspend (Int) -> BangumiPage)? = null
    private var job: Job? = null
    private var generation = 0L
    private var failedRefresh = false
    private var active = true
    private var pending = false
    fun activate(value: Boolean) {
        active = value
        if (!value) {
            generation++
            if (mutable.value.loading) pending = true
            job?.cancel()
            mutable.value = mutable.value.copy(loading = false)
        } else if (pending) load(refresh = failedRefresh || mutable.value.page == 0)
    }
    fun reset(loader: suspend (Int) -> BangumiPage) {
        generation++
        job?.cancel()
        fetch = loader
        mutable.value = BangumiListState()
        load()
    }
    fun refresh() {
        generation++
        job?.cancel()
        load(refresh = true)
    }
    fun loadMore() {
        val current = mutable.value
        if (!current.loading && current.hasNext && current.error == null) load()
    }
    fun retry() = load(refresh = failedRefresh || mutable.value.page == 0)
    private fun load(refresh: Boolean = false) {
        val loader = fetch ?: return
        if (!active) { pending = true; failedRefresh = refresh; return }
        pending = false
        val token = generation
        val previous = mutable.value
        if (previous.loading && !refresh) return
        val nextPage = if (refresh) 1 else previous.page + 1
        failedRefresh = refresh
        mutable.value = previous.copy(loading = true, started = true, error = null)
        job = scope.launch {
            try {
                val result = loader(nextPage)
                if (token != generation) return@launch
                mutable.value = BangumiListState(
                    items = (if (nextPage == 1) result.items else previous.items + result.items).distinctBy { it.id },
                    page = nextPage, hasNext = result.hasNext && result.items.isNotEmpty(), started = true,
                )
                failedRefresh = false
            } catch (error: CancellationException) { throw error }
            catch (error: Exception) {
                if (token == generation) {
                    failedRefresh = refresh
                    mutable.value = previous.copy(loading = false, started = true, error = bangumiError(error))
                }
            }
        }
    }
}

internal fun bangumiError(error: Exception): String = when (error) {
    is BangumiException -> error.message.orEmpty()
    is com.kiyori.platform.accounts.bilibili.BilibiliAccountException -> error.message.orEmpty()
    is com.kiyori.platform.accounts.bilibili.BilibiliLoggedOutException -> "登录已失效，请在设置 → 我的账号重新登录"
    else -> "加载失败，请稍后重试"
}
