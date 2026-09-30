package com.kiyori.platform.bilibili

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal data class BiliVideoSearchState(val query: String = "", val items: List<BiliItem> = emptyList(),
    val next: Int? = 1, val loading: Boolean = false, val loaded: Boolean = false, val error: String? = null)

/** 搜索独立于个人列表，换词/换账号取消旧代际，分页失败保留结果并重试同页。 */
internal class BiliVideoSearchController(private val scope: CoroutineScope, private val fetch: suspend (String, Int) -> BiliPage) {
    private val mutable = MutableStateFlow(BiliVideoSearchState())
    val state = mutable.asStateFlow()
    private var job: Job? = null
    private var generation = 0L
    fun search(query: String, loadImmediately: Boolean = true) {
        cancel()
        mutable.value = BiliVideoSearchState(query.trim())
        if (loadImmediately) load()
    }
    fun cancel() {
        generation++
        job?.cancel()
        mutable.value = mutable.value.copy(loading = false)
    }
    fun load() {
        val previous = mutable.value
        val page = previous.next ?: return
        if (previous.loading || previous.query.isBlank()) return
        val token = generation
        mutable.value = previous.copy(loading = true, error = null)
        job = scope.launch {
            try {
                val result = fetch(previous.query, page)
                if (token == generation) mutable.value = previous.copy(
                    items = (previous.items + result.items).distinctBy { it.key }, next = result.next?.page,
                    loading = false, loaded = true, error = null)
            } catch (c: CancellationException) { throw c }
            catch (e: Exception) {
                if (token == generation) mutable.value = previous.copy(loading = false, error = bangumiError(e))
            }
        }
    }
}
