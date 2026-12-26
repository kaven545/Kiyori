package com.webtoapp.embedded

import com.webtoapp.data.dao.WebAppSummary
import com.webtoapp.data.home.AppListSort
import com.webtoapp.data.home.mergeVisibleOrder
import com.webtoapp.data.home.sortedForHome
import com.webtoapp.data.model.AppCategory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong

/**
 * 工坊首页真实首批与过滤投影状态：严格区分加载中、加载失败与已就绪（含空库 vs 过滤为空）。
 */
internal sealed interface HomeBatch {
    data object Loading : HomeBatch
    data class Failed(val stage: String) : HomeBatch
    data class Ready(
        val all: List<WebAppSummary>,
        val visible: List<WebAppSummary>,
        val query: String,
        val category: Long?,
        val sort: AppListSort,
    ) : HomeBatch
}

/** 包装可空分类选择（null 表示“全部”），防止 filterNotNull 滤掉有效初始状态。 */
internal data class CategorySelection(val id: Long?)

@OptIn(FlowPreview::class)
internal fun queries(input: Flow<String>): Flow<String> =
    input.debounce { if (it.isBlank()) 0L else 300L }.distinctUntilChanged()

internal fun project(
    all: List<WebAppSummary>,
    query: String,
    category: Long?,
    sort: AppListSort,
): HomeBatch.Ready {
    val rows = all.filter { row ->
        val inGroup = when (category) {
            null -> true
            -1L -> row.categoryId == null
            else -> row.categoryId == category
        }
        inGroup && (query.isBlank() ||
            row.name.contains(query, ignoreCase = true) ||
            row.url.contains(query, ignoreCase = true))
    }.sortedForHome(sort)
    return HomeBatch.Ready(
        all = all,
        visible = rows,
        query = query,
        category = category,
        sort = sort,
    )
}

/**
 * 首页投影与筛选/排序持久化控制器：
 * - CategoryFilterStore 与 AppListSortStore 均延迟至 IO 恢复，不阻塞 ViewModel 构造；
 * - 用户手动更改选择/排序时用各自单调序号拒绝旧恢复；
 * - 持久化走单队列 IO 串行写入，搜索输入绝不触发保存；
 * - 自定义重排捕获当前 Ready 全集并在写入前验证全集身份，冲突时要求刷新而不覆盖隐藏项目。
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal class StudioHomeProjectionController(
    private val scope: CoroutineScope,
    private val allSummariesFlow: Flow<List<WebAppSummary>>,
    private val categoriesFlow: Flow<List<AppCategory>>,
    private val searchQuery: StateFlow<String>,
    private val loadCategoryPreference: suspend () -> Pair<Boolean, Long?>,
    private val saveCategoryPreference: suspend (Long?) -> Unit,
    private val loadSortPreference: suspend () -> AppListSort,
    private val saveSortPreference: suspend (AppListSort) -> Unit,
    private val persistHomeOrder: suspend (List<Long>) -> Unit,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val defaultDispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    private val retryEpoch = MutableStateFlow(0L)
    private val categoryUserSeq = AtomicLong(0L)
    private val sortUserSeq = AtomicLong(0L)

    private val _selectedCategoryId = MutableStateFlow<Long?>(null)
    val selectedCategoryId: StateFlow<Long?> = _selectedCategoryId.asStateFlow()

    private val _restoredSelection = MutableStateFlow<CategorySelection?>(null)

    private val _appListSort = MutableStateFlow(AppListSort.UPDATED_DESC)
    val appListSort: StateFlow<AppListSort> = _appListSort.asStateFlow()

    private val _restoredSort = MutableStateFlow<AppListSort?>(null)

    private val persistenceQueue = Channel<suspend () -> Unit>(Channel.UNLIMITED)

    init {
        scope.launch(ioDispatcher) {
            for (task in persistenceQueue) {
                try {
                    task()
                } catch (c: CancellationException) {
                    throw c
                } catch (_: Exception) {
                    // 单个保存失败由各自调用点处理，不终止串行写入协程
                }
            }
        }
        restorePreferences()
    }

    private fun restorePreferences() {
        val catSeqAtStart = categoryUserSeq.get()
        val sortSeqAtStart = sortUserSeq.get()

        scope.launch(ioDispatcher) {
            val loadedSort = runCatching { loadSortPreference() }.getOrDefault(AppListSort.UPDATED_DESC)
            if (sortUserSeq.get() == sortSeqAtStart) {
                _appListSort.value = loadedSort
                _restoredSort.value = loadedSort
            }
        }

        scope.launch(ioDispatcher) {
            val resolved: Long? = runCatching {
                val (rememberEnabled, saved) = loadCategoryPreference()
                if (!rememberEnabled || saved == null) {
                    null
                } else when {
                    saved == -1L -> -1L
                    saved > 0L -> {
                        val existing = categoriesFlow.first()
                        saved.takeIf { id -> existing.any { it.id == id } }
                    }
                    else -> null
                }
            }.getOrNull()
            if (categoryUserSeq.get() == catSeqAtStart) {
                _selectedCategoryId.value = resolved
                _restoredSelection.value = CategorySelection(resolved)
            }
        }
    }

    val home: StateFlow<HomeBatch> = retryEpoch
        .flatMapLatest {
            // 将仓库异常早于 combine 转化为显式失败，避免在分类/排序恢复前卡死在 Loading。
            val guardedSummaries: Flow<Result<List<WebAppSummary>>> = allSummariesFlow
                .mapLatest { Result.success(it) }
                .catch { e ->
                    if (e is CancellationException) throw e
                    emit(Result.failure(e))
                }
            guardedSummaries
                .flatMapLatest { summaryResult ->
                    val err = summaryResult.exceptionOrNull()
                    if (err != null) {
                        flowOf(HomeBatch.Failed(err.javaClass.simpleName))
                    } else {
                        val snapshot = summaryResult.getOrThrow()
                        combine(
                            queries(searchQuery),
                            _restoredSelection.filterNotNull(),
                            _restoredSort.filterNotNull(),
                        ) { query, selection, sort ->
                            Triple(query, selection.id, sort)
                        }.mapLatest { (query, categoryId, sort) ->
                            withContext(defaultDispatcher) {
                                project(snapshot, query, categoryId, sort)
                            }
                        }
                    }
                }
                .onStart { emit(HomeBatch.Loading) }
                .catch { e ->
                    if (e is CancellationException) throw e
                    emit(HomeBatch.Failed(e.javaClass.simpleName))
                }
        }
        .stateIn(
            scope = scope,
            started = SharingStarted.WhileSubscribed(5_000L, replayExpirationMillis = 0L),
            initialValue = HomeBatch.Loading,
        )

    fun retry() {
        retryEpoch.value = retryEpoch.value + 1L
        if (_restoredSelection.value == null || _restoredSort.value == null) {
            restorePreferences()
        }
    }

    fun selectCategory(categoryId: Long?) {
        categoryUserSeq.incrementAndGet()
        _selectedCategoryId.value = categoryId
        _restoredSelection.value = CategorySelection(categoryId)
        persistenceQueue.trySend {
            saveCategoryPreference(categoryId)
        }
    }

    fun setAppListSort(sort: AppListSort) {
        sortUserSeq.incrementAndGet()
        val changed = _appListSort.value != sort
        _appListSort.value = sort
        _restoredSort.value = sort
        if (changed) {
            persistenceQueue.trySend {
                saveSortPreference(sort)
            }
        }
    }

    /**
     * 在 Ready 快照上执行可见项重排；写入前校验当前全集身份集合，避免过期列表或过滤子集污染隐藏项目。
     */
    fun saveVisibleHomeOrder(
        visibleIdsInOrder: List<Long>,
        onConflict: () -> Unit,
        onError: (Exception) -> Unit,
    ) {
        if (visibleIdsInOrder.isEmpty()) return
        val capturedReady = home.value as? HomeBatch.Ready ?: return
        val capturedAll = capturedReady.all
        if (capturedAll.isEmpty()) return
        val capturedIds = capturedAll.map { it.id }.toSet()

        persistenceQueue.trySend {
            try {
                val latestReady = home.value as? HomeBatch.Ready
                val currentAll = latestReady?.all
                if (currentAll == null || currentAll.map { it.id }.toSet() != capturedIds) {
                    onConflict()
                    return@trySend
                }
                val fullIds = currentAll.sortedForHome(AppListSort.CUSTOM).map { it.id }
                val merged = mergeVisibleOrder(fullIds, visibleIdsInOrder)
                persistHomeOrder(merged)
            } catch (c: CancellationException) {
                throw c
            } catch (e: Exception) {
                onError(e)
            }
        }
    }
}
