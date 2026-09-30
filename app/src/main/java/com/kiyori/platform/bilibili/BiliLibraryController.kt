package com.kiyori.platform.bilibili

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal data class BiliLibraryState(
    val shelf: BiliShelf? = null, val folder: BiliItem? = null, val items: List<BiliItem> = emptyList(),
    val next: BiliCursor? = BiliCursor(), val loading: Boolean = false, val loaded: Boolean = false, val error: String? = null,
)

/** 列表状态唯一所有者；游标只在成功后推进，换账号/页面时丢弃迟到响应。 */
internal class BiliLibraryController(private val scope: CoroutineScope,
    private val fetch: suspend (BiliShelf, Long, BiliCursor, Long) -> BiliPage) {
    private val mutable = MutableStateFlow(BiliLibraryState())
    val state = mutable.asStateFlow()
    private var generation = 0L
    private var job: Job? = null
    private var uid = 0L
    private var revision = 0L
    private var refreshFailed = false
    private var active = true
    private var pending = false
    fun activate(value: Boolean) {
        active = value
        if (!value) cancel()
        else if (pending || (!mutable.value.loaded && mutable.value.error == null)) retry()
    }
    fun account(id: Long, version: Long = 0) {
        if (id == uid && revision == version) return
        uid = id; revision = version; cancel(); mutable.value = BiliLibraryState()
    }
    fun open(shelf: BiliShelf?, folder: BiliItem? = null) {
        cancel(); refreshFailed = false; mutable.value = BiliLibraryState(shelf, folder)
        if (shelf != null) load()
    }
    fun cancel() {
        generation++
        if (mutable.value.loading) pending = true
        job?.cancel(); mutable.value = mutable.value.copy(loading = false)
    }
    fun refresh() { cancel(); load(refresh = true) }
    fun retry() = load(refresh = refreshFailed)
    fun load(refresh: Boolean = false) {
        val previous = mutable.value
        val shelf = previous.shelf ?: return
        if (!active) { pending = true; refreshFailed = refresh; return }
        if (previous.loading || uid <= 0) return
        val cursor = if (refresh) BiliCursor() else previous.next ?: return
        val token = generation
        val owner = uid
        pending = false
        refreshFailed = refresh
        mutable.value = previous.copy(loading = true, error = null)
        job = scope.launch {
            try {
                val page = fetch(shelf, owner, cursor, previous.folder?.folderId ?: 0)
                if (token != generation) return@launch
                refreshFailed = false
                mutable.value = previous.copy(items = (if (refresh) page.items else previous.items + page.items).distinctBy { it.key },
                    next = page.next, loading = false, loaded = true, error = null)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                if (token == generation) {
                    refreshFailed = refresh
                    mutable.value = previous.copy(loading = false, error = bangumiError(error))
                }
            }
        }
    }
}
