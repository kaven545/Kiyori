package com.kiyori.feature.toolbox.screens.sqlviewer

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteBlobTooBigException
import android.os.CancellationSignal
import android.os.OperationCanceledException
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.sqlite.db.SupportSQLiteDatabase
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.db.AppDatabase
import com.kiyori.platform.util.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SqlViewerViewModel(
    private val context: Context,
    private val databaseFactory: () -> SupportSQLiteDatabase = { AppDatabase.getDatabase(context).openHelper.writableDatabase },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : ViewModel() {
    data class QueryResult(
        val columns: List<String>,
        val rows: List<List<String>>
    )

    data class State(
        val requestId: Long = 0,
        val isRunning: Boolean = false,
        val result: QueryResult? = null,
        val error: String? = null,
        val message: String? = null,
        val affectedRows: Int? = null,
        val lastBaseQuery: String = "",
        val canPaginate: Boolean = false,
        val currentOffset: Int = 0,
        val pageSize: Int = 50,
        val lastFetchCount: Int = 0
    )

    private val _state = MutableStateFlow(State())
    private val queryGeneration = java.util.concurrent.atomic.AtomicLong()
    val state: StateFlow<State> = _state.asStateFlow()

    private val queryLock = Any()
    private var activeQueryJob: Job? = null
    private var activeCancellationSignal: CancellationSignal? = null

    private val database by lazy(databaseFactory)
    private val _tables = MutableStateFlow<List<String>>(emptyList())
    val tables = _tables.asStateFlow()
    private val _tableError = MutableStateFlow<String?>(null)
    val tableError = _tableError.asStateFlow()
    private var loadingTables = false
    private val _history = MutableStateFlow<List<String>>(emptyList())
    val history = _history.asStateFlow()

    fun loadTables() {
        if (loadingTables) return
        loadingTables = true
        viewModelScope.launch {
            try {
                _tables.value = withContext(ioDispatcher) {
                    database.query("SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%' ORDER BY name").use { cursor ->
                        buildList { while (cursor.moveToNext()) add(cursor.getString(0)) }
                    }
                }
                _tableError.value = null
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                AppLogger.e("SqlViewer", "Unable to load table catalog", error)
                _tableError.value = "无法读取数据库表，请重试。"
            }
            finally { loadingTables = false }
        }.invokeOnCompletion { loadingTables = false }
    }

    fun runQuery(
        rawSql: String,
        pageSize: Int,
        offset: Int,
        canPaginate: Boolean,
        append: Boolean
    ) {
        if (_state.value.isRunning) return
        if (rawSql.isBlank()) {
            _state.value = _state.value.copy(error = context.getString(R.string.sql_viewer_empty_sql), message = null, affectedRows = null)
            return
        }
        val plan = try { planSqlViewerQuery(rawSql, pageSize, offset, canPaginate) }
        catch (error: IllegalArgumentException) {
            _state.value = _state.value.copy(error = error.message, message = null, affectedRows = null)
            return
        }
        val previous = _state.value
        if (append && previous.result != null && previous.result.rows.size >= 5_000) {
            _state.value = previous.copy(error = "已载入 5000 行，请用 WHERE / LIMIT 缩小查询范围。")
            return
        }
        if (append && (previous.result == null || !previous.canPaginate ||
                previous.lastBaseQuery != plan.baseSql || previous.pageSize != pageSize ||
                offset != previous.currentOffset + previous.lastFetchCount)) return
        val trimmed = plan.baseSql
        val effectiveSql = plan.sql

        val generation = queryGeneration.incrementAndGet()
        val signal = CancellationSignal()
        _state.value = _state.value.copy(requestId = generation, isRunning = true, error = null, message = null, affectedRows = null)

        val job = viewModelScope.launch(ioDispatcher) {
            try {
                if (plan.returnsRows) {
                    val existingRows = if (append) previous.result?.rows.orEmpty() else emptyList()
                    val queryResult = executeQuery(effectiveSql, existingRows, signal)
                    check(!append || previous.result?.columns == queryResult.columns) { "Query columns changed; run the query again before loading more rows" }
                    withContext(Dispatchers.Main) {
                        _state.update { current ->
                            if (current.requestId != generation) return@update current
                            val mergedRows =
                                if (append && current.result != null) {
                                    current.result.rows + queryResult.rows
                                } else {
                                    queryResult.rows
                                }
                            current.copy(
                                isRunning = false,
                                result = queryResult.copy(rows = mergedRows),
                                lastBaseQuery = trimmed,
                                canPaginate = plan.paginated,
                                currentOffset = offset,
                                pageSize = pageSize,
                                lastFetchCount = queryResult.rows.size
                            )
                        }
                        if (_state.value.requestId == generation) {
                            _history.value = (listOf(trimmed) + _history.value).distinct().take(12)
                        }
                    }
                } else {
                    database.execSQL(trimmed)
                    val affected = queryChanges()
                    withContext(Dispatchers.Main) {
                        _state.update { current ->
                            if (current.requestId != generation) return@update current
                            current.copy(
                                isRunning = false,
                                result = null,
                                affectedRows = affected,
                                message = "OK",
                                lastBaseQuery = trimmed,
                                canPaginate = false,
                                currentOffset = 0,
                                pageSize = pageSize,
                                lastFetchCount = 0
                            )
                        }
                        if (_state.value.requestId == generation) {
                            _history.value = (listOf(trimmed) + _history.value).distinct().take(12)
                        }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: OperationCanceledException) {
                withContext(Dispatchers.Main) {
                    _state.update { current ->
                        if (current.requestId != generation) current
                        else current.copy(isRunning = false, message = "查询已取消", error = null, affectedRows = null)
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    _state.update { current ->
                        if (current.requestId != generation) current
                        else current.copy(
                            isRunning = false,
                            error = e.message ?: "Unknown error",
                            message = null,
                            affectedRows = null
                        )
                    }
                }
            } finally {
                synchronized(queryLock) {
                    if (activeCancellationSignal === signal) {
                        activeCancellationSignal = null
                    }
                }
            }
        }
        synchronized(queryLock) {
            activeQueryJob = job
            activeCancellationSignal = signal
        }
        job.invokeOnCompletion {
            synchronized(queryLock) {
                if (activeQueryJob === job) {
                    activeQueryJob = null
                }
                if (activeCancellationSignal === signal) {
                    activeCancellationSignal = null
                }
            }
            _state.update { current -> if (current.requestId == generation) current.copy(isRunning = false) else current }
        }
    }

    /** 主动取消当前正在执行的只读查询，通过 SQLite CancellationSignal 中断底层游标扫描，不关闭共享连接。 */
    fun cancelQuery() {
        val signal: CancellationSignal?
        val job: Job?
        synchronized(queryLock) {
            signal = activeCancellationSignal
            job = activeQueryJob
            activeCancellationSignal = null
            activeQueryJob = null
        }
        if (signal == null && job == null && !_state.value.isRunning) return
        queryGeneration.incrementAndGet()
        runCatching { signal?.cancel() }
        job?.cancel()
        _state.update { current ->
            if (current.isRunning) {
                current.copy(isRunning = false, message = "查询已取消", error = null, affectedRows = null)
            } else {
                current
            }
        }
    }

    override fun onCleared() {
        cancelQuery()
    }

    fun returnToDirectory() {
        _state.update { current ->
            if (current.isRunning) current else State(requestId = current.requestId, pageSize = current.pageSize)
        }
    }

    fun loadNextPage() {
        val current = _state.value
        if (current.isRunning || !current.canPaginate || current.lastFetchCount < current.pageSize) return
        runQuery(current.lastBaseQuery, current.pageSize, current.currentOffset + current.lastFetchCount, true, true)
    }

    private suspend fun executeQuery(
        sql: String,
        existingRows: List<List<String>>,
        cancellationSignal: CancellationSignal,
    ): QueryResult {
        val queryContext = currentCoroutineContext()
        queryContext.ensureActive()
        database.query(SimpleSQLiteQuery(sql), cancellationSignal).use { cursor ->
            val columns = cursor.columnNames.toList()
            val rows = mutableListOf<List<String>>()
            var characters = existingRows.sumOf { row -> row.sumOf { it.length.toLong() } }
            while (cursor.moveToNext()) {
                queryContext.ensureActive()
                // 不通过省略单元格掩盖超量；失败明确引导缩小查询，旧成功结果仍保留。
                check(existingRows.size + rows.size < 5_000) { "结果超过 5000 行，请启用分页或添加 WHERE / LIMIT。" }
                val row = buildList {
                    for (index in columns.indices) {
                        val cell = readCell(cursor, index)
                        characters += cell.length
                        check(characters <= 4_000_000) { "结果文本超过 400 万字符，请缩小查询或选择较少列。" }
                        add(cell)
                    }
                }
                rows.add(row)
            }
            return QueryResult(columns = columns, rows = rows)
        }
    }

    private fun readCell(cursor: Cursor, index: Int): String {
        return try {
            when (cursor.getType(index)) {
                android.database.Cursor.FIELD_TYPE_NULL -> "NULL"
                android.database.Cursor.FIELD_TYPE_INTEGER -> cursor.getLong(index).toString()
                android.database.Cursor.FIELD_TYPE_FLOAT -> cursor.getDouble(index).toString()
                android.database.Cursor.FIELD_TYPE_BLOB -> {
                    val blob = cursor.getBlob(index)
                    "BLOB(${blob?.size ?: 0} B)"
                }
                else -> cursor.getString(index) ?: ""
            }
        } catch (_: SQLiteBlobTooBigException) {
            // 超出 CursorWindow 上限的大 BLOB 给出明确可操作提示，避免整次诊断查询崩溃。
            "BLOB(>CursorWindow 上限，请使用 length(col) 查看大小)"
        }
    }

    private fun queryChanges(): Int? {
        return try {
            database.query("SELECT changes()").use { cursor ->
                if (cursor.moveToFirst()) cursor.getInt(0) else null
            }
        } catch (_: Exception) {
            null
        }
    }

    class Factory(private val context: Context) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            if (modelClass.isAssignableFrom(SqlViewerViewModel::class.java)) {
                return SqlViewerViewModel(context) as T
            }
            throw IllegalArgumentException("Unknown ViewModel class")
        }
    }
}
