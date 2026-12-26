package com.webtoapp.embedded

import com.webtoapp.data.dao.WebAppSummary
import com.webtoapp.data.home.AppListSort
import com.webtoapp.data.model.AppCategory
import com.webtoapp.data.model.AppType
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class StudioHomeProjectionTest {

    private fun summary(id: Long, name: String, categoryId: Long? = null, sortOrder: Int = id.toInt()) =
        WebAppSummary(
            id = id,
            name = name,
            url = "https://$name.example.com",
            iconPath = null,
            appType = AppType.WEB,
            updatedAt = id * 100L,
            categoryId = categoryId,
            activationEnabled = false,
            adBlockEnabled = false,
            announcementEnabled = false,
            createdAt = id * 100L,
            homeSortIndex = sortOrder,
        )

    @Test
    fun blankAtZeroAndLatestAt300() = runTest {
        val input = MutableStateFlow("")
        val collected = mutableListOf<String>()
        val job = backgroundScope.launch {
            queries(input).collect { collected += it }
        }
        runCurrent()
        assertEquals(listOf(""), collected)

        input.value = "a"
        advanceTimeBy(150)
        runCurrent()
        assertEquals(listOf(""), collected)

        input.value = "abc"
        advanceTimeBy(299)
        runCurrent()
        assertEquals(listOf(""), collected)

        advanceTimeBy(1)
        runCurrent()
        assertEquals(listOf("", "abc"), collected)

        // 清空搜索必须 0ms 立即生效
        input.value = ""
        runCurrent()
        assertEquals(listOf("", "abc", ""), collected)
        job.cancel()
    }

    @Test
    fun firstBatchFailureAndCustomMerge() {
        val dispatcher = StandardTestDispatcher()
        runTest(dispatcher) {
            val scope = CoroutineScope(SupervisorJob() + dispatcher)
            try {
                var attempts = 0
                val initialRows = listOf(
                    summary(1, "Alpha", categoryId = 10L, sortOrder = 0),
                    summary(2, "Beta", categoryId = 20L, sortOrder = 1),
                    summary(3, "Gamma", categoryId = 10L, sortOrder = 2),
                )
                val liveRows = MutableStateFlow(initialRows)
                val categories = MutableStateFlow(listOf(AppCategory(id = 10L, name = "Work")))
                val search = MutableStateFlow("")
                val persistedOrders = mutableListOf<List<Long>>()
                var conflicts = 0
                var gateNextPersist: CompletableDeferred<Unit>? = null

                val sourceFlow = flow {
                    attempts++
                    if (attempts == 1) {
                        throw IllegalStateException("database offline")
                    }
                    liveRows.collect { emit(it) }
                }

                val controller = StudioHomeProjectionController(
                    scope = scope,
                    allSummariesFlow = sourceFlow,
                    categoriesFlow = categories,
                    searchQuery = search,
                    loadCategoryPreference = { false to null },
                    saveCategoryPreference = { gateNextPersist?.await() },
                    loadSortPreference = { AppListSort.CUSTOM },
                    saveSortPreference = {},
                    persistHomeOrder = { persistedOrders += it },
                    ioDispatcher = dispatcher,
                    defaultDispatcher = dispatcher,
                )

                val collectJob = scope.launch { controller.home.collect {} }
                assertEquals(HomeBatch.Loading, controller.home.value)

                advanceUntilIdle()
                assertEquals(HomeBatch.Failed("IllegalStateException"), controller.home.value)

                // 重试后恢复 Ready
                controller.retry()
                advanceUntilIdle()
                val ready = controller.home.value as HomeBatch.Ready
                assertEquals(listOf(1L, 2L, 3L), ready.visible.map { it.id })

                // 仅在分类 10 内重排可见项 [3, 1]，应保持隐藏项 2 的原始槽位
                controller.selectCategory(10L)
                advanceUntilIdle()
                val filtered = controller.home.value as HomeBatch.Ready
                assertEquals(listOf(1L, 3L), filtered.visible.map { it.id })

                controller.saveVisibleHomeOrder(
                    visibleIdsInOrder = listOf(3L, 1L),
                    onConflict = { conflicts++ },
                    onError = { throw it },
                )
                advanceUntilIdle()
                assertEquals(0, conflicts)
                assertEquals(listOf(listOf(3L, 2L, 1L)), persistedOrders)

                // 写入队列前序任务仍在执行期间，仓库全集新增了项目 4 -> 重排任务校验全集冲突并拒绝覆盖
                val writeGate = CompletableDeferred<Unit>()
                gateNextPersist = writeGate
                controller.selectCategory(10L)
                runCurrent()
                controller.saveVisibleHomeOrder(
                    visibleIdsInOrder = listOf(1L, 3L),
                    onConflict = { conflicts++ },
                    onError = { throw it },
                )
                liveRows.value = initialRows + summary(4, "Delta", categoryId = 10L, sortOrder = 3)
                runCurrent()
                writeGate.complete(Unit)
                advanceUntilIdle()
                assertEquals(1, conflicts)
                assertEquals(1, persistedOrders.size)

                collectJob.cancel()
            } finally {
                scope.cancel()
            }
        }
    }

    @Test
    fun userSelectionBeatsLateRestore() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val slowCategory = CompletableDeferred<Pair<Boolean, Long?>>()
        val slowSort = CompletableDeferred<AppListSort>()
        val rows = MutableStateFlow(listOf(summary(1, "One", categoryId = 10L)))
        val categories = MutableStateFlow(listOf(AppCategory(id = 10L, name = "A"), AppCategory(id = 20L, name = "B")))

        val controller = StudioHomeProjectionController(
            scope = backgroundScope,
            allSummariesFlow = rows,
            categoriesFlow = categories,
            searchQuery = MutableStateFlow(""),
            loadCategoryPreference = { slowCategory.await() },
            saveCategoryPreference = {},
            loadSortPreference = { slowSort.await() },
            saveSortPreference = {},
            persistHomeOrder = {},
            ioDispatcher = dispatcher,
            defaultDispatcher = dispatcher,
        )

        val collectJob = backgroundScope.launch(dispatcher) { controller.home.collect {} }
        controller.selectCategory(20L)
        controller.setAppListSort(AppListSort.NAME_ASC)
        slowCategory.complete(true to 10L)
        slowSort.complete(AppListSort.CREATED_DESC)
        advanceUntilIdle()

        assertEquals(20L, controller.selectedCategoryId.value)
        assertEquals(AppListSort.NAME_ASC, controller.appListSort.value)
        collectJob.cancel()
    }
}
