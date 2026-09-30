package com.kiyori.platform.bilibili

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal data class BiliCommentsState(val items: List<BiliComment> = emptyList(), val total: Int? = null,
    val next: BiliCommentCursor? = BiliCommentCursor(), val notice: String = "", val loaded: Boolean = false,
    val loading: Boolean = false, val error: String? = null, val paginationError: String? = null,
    val autoPaused: Boolean = false, val firstPageRevision: Long = 0)

/** 单个评论列表拥有唯一游标；视频、排序或根评论切换时旧请求不能回写。 */
internal class BiliCommentsController(private val scope: CoroutineScope,
    private val fetch: suspend (Long, BiliCommentOrder, Long, BiliCommentCursor) -> BiliCommentPage) {
    private val mutable = MutableStateFlow(BiliCommentsState())
    val state = mutable.asStateFlow()
    private var aid = 0L
    private var root = 0L
    private var order = BiliCommentOrder.HOT
    private var generation = 0L
    private var job: Job? = null
    private var refreshFailed = false
    private var active = true
    private var pending = false
    private var revision = 0L
    private val seenOffsets = mutableSetOf<String>()

    fun open(videoId: Long, sort: BiliCommentOrder, rootId: Long = 0) {
        cancel(); aid = videoId; root = rootId; order = sort
        seenOffsets.clear(); refreshFailed = false; mutable.value = BiliCommentsState()
        load()
    }
    fun activate(value: Boolean) {
        active = value
        if (!value) cancel() else if (pending) retry()
    }
    fun cancel() {
        generation++; job?.cancel()
        if (mutable.value.loading) pending = true
        mutable.value = mutable.value.copy(loading = false)
    }
    fun refresh() { cancel(); load(refresh = true) }
    fun retry() = load(refresh = refreshFailed)
    fun load(refresh: Boolean = false, automatic: Boolean = false) {
        val previous = mutable.value
        if (aid <= 0 || previous.loading) return
        if (automatic && (previous.error != null || previous.paginationError != null || previous.autoPaused)) return
        if (!active) { pending = true; refreshFailed = refresh; return }
        val cursor = if (refresh) BiliCommentCursor() else previous.next ?: return
        pending = false; refreshFailed = refresh
        val token = generation; val videoId = aid; val rootId = root; val sort = order
        mutable.value = previous.copy(loading = true, error = null)
        job = scope.launch {
            try {
                val page = fetch(videoId, sort, rootId, cursor)
                if (token != generation) return@launch
                val offset = page.next?.offset
                val cyclic = rootId == 0L && !refresh && !offset.isNullOrEmpty() && offset in seenOffsets
                if (refresh) seenOffsets.clear()
                if (!offset.isNullOrEmpty()) seenOffsets += offset
                refreshFailed = false
                val base = if (refresh) emptyList() else previous.items
                val merged = (base + page.items).distinctBy { it.id }
                // 会话型热门排序用同一个不透明游标返回不同批次，只有内容也无进展才停止循环。
                val paginationError = page.paginationError ?: if (cyclic && merged.size == base.size)
                    "后续评论暂不可用，已保留当前内容。请刷新评论区后重试。" else null
                mutable.value = BiliCommentsState(merged, page.total ?: previous.total,
                    if (paginationError != null) null else page.next, page.notice, loaded = true,
                    paginationError = paginationError, autoPaused = page.next != null && merged.size == base.size,
                    firstPageRevision = if (refresh || !previous.loaded) ++revision else previous.firstPageRevision)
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
