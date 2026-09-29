package com.kiyori.platform.bilibili

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal data class BiliCommentsState(val items: List<BiliComment> = emptyList(), val total: Int? = null,
    val next: BiliCommentCursor? = BiliCommentCursor(), val notice: String = "", val loaded: Boolean = false,
    val loading: Boolean = false, val error: String? = null)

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
    private val seenOffsets = mutableSetOf<String>()

    fun open(videoId: Long, sort: BiliCommentOrder, rootId: Long = 0) {
        cancel(); aid = videoId; root = rootId; order = sort
        seenOffsets.clear(); refreshFailed = false; mutable.value = BiliCommentsState()
        load()
    }
    fun cancel() { generation++; job?.cancel(); mutable.value = mutable.value.copy(loading = false) }
    fun refresh() { cancel(); load(refresh = true) }
    fun retry() = load(refresh = refreshFailed)
    fun load(refresh: Boolean = false) {
        val previous = mutable.value
        if (aid <= 0 || previous.loading) return
        val cursor = if (refresh) BiliCommentCursor() else previous.next ?: return
        val token = generation; val videoId = aid; val rootId = root; val sort = order
        mutable.value = previous.copy(loading = true, error = null)
        job = scope.launch {
            try {
                val page = fetch(videoId, sort, rootId, cursor)
                if (token != generation) return@launch
                val offset = page.next?.offset
                if (rootId == 0L && !refresh && !offset.isNullOrEmpty() && offset in seenOffsets)
                    throw BangumiException("评论分页游标重复，请稍后重试")
                if (refresh) seenOffsets.clear()
                if (!offset.isNullOrEmpty()) seenOffsets += offset
                refreshFailed = false
                mutable.value = BiliCommentsState(
                    (if (refresh) page.items else previous.items + page.items).distinctBy { it.id },
                    page.total ?: previous.total, page.next, page.notice, loaded = true)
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
