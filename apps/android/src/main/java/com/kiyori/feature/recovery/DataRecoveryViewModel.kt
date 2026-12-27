package com.kiyori.feature.recovery

import android.content.Context
import android.database.Cursor
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.ai.assistance.operit.data.backup.RawSnapshotBackupManager
import com.ai.assistance.operit.data.db.AppDatabase
import com.kiyori.data.backup.DataMaintenanceCoordinator
import com.kiyori.data.backup.DataMaintenanceInProgressException
import com.kiyori.platform.util.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class DataRecoveryViewModel(private val context: Context) : ViewModel() {

    enum class Operation { EMPTY_SQL, SQL, EXPORT, RESTORE }

    data class QueryResult(
        val columns: List<String>,
        val rows: List<List<String>>,
        val attempt: Long,
        val inputRevision: Long
    )

    data class State(
        val isRunning: Boolean = false,
        private val operationStatus: String? = null,
        private val operationError: String? = null,
        val sqlText: String = SAFE_MESSAGES_QUERY,
        val lastQueryResult: QueryResult? = null,
        private val changedRows: Int? = null,
        val lastSnapshotPath: String? = null,
        val restoreCompleted: Boolean = false,
        val operation: Operation? = null,
        val operationId: Long = 0,
        val inputRevision: Long = 0,
        private val submittedRevision: Long = 0,
        val lastSqlAttempt: Long = 0
    ) {
        private val previousSql: Boolean
            get() = operation == Operation.SQL && submittedRevision != inputRevision

        // 编辑可以和正在执行的语句交错。保留真实写入回执和错误，但不能把它们归给新草稿。
        val status: String?
            get() = when {
                !previousSql || operationStatus == null -> operationStatus
                isRunning -> "正在执行上次提交的 SQL"
                lastQueryResult != null -> null
                else -> "上次 SQL 执行完成" + (changedRows?.let { "，受影响行数：$it" } ?: "")
            }
        val affectedRows: Int? get() = changedRows.takeUnless { previousSql }
        val error: String?
            get() = when {
                operation == Operation.EMPTY_SQL && submittedRevision != inputRevision -> null
                previousSql -> operationError?.let { "上次 SQL：$it" }
                else -> operationError
            }
        val failure: Operation? get() = operation.takeIf { error != null }

        // 同一输入反复提交、编辑后改回原文都不是同一次查询。导出不改变查询归属。
        val isPreviousResult: Boolean
            get() = lastQueryResult?.let { it.attempt != lastSqlAttempt || it.inputRevision != inputRevision } == true

        // 尚未标注来源的表格只显示当前结果。带来源的视图可同时读取 lastQueryResult 和 isPreviousResult。
        val queryResult: QueryResult? get() = lastQueryResult?.takeUnless { isPreviousResult }

        internal fun editSql(text: String): State {
            if (text == sqlText) return this
            return copy(sqlText = text, inputRevision = inputRevision + 1)
        }

        internal fun begin(next: Operation, recoveryRequired: Boolean = false): State? {
            if (isRunning || restoreCompleted || (recoveryRequired && failure == Operation.RESTORE)) return null
            val id = operationId + 1
            return copy(
                operation = next,
                operationId = id,
                submittedRevision = inputRevision,
                isRunning = next != Operation.EMPTY_SQL,
                operationStatus = when (next) {
                    Operation.EMPTY_SQL -> null
                    Operation.SQL -> "正在执行 SQL"
                    Operation.EXPORT -> "正在导出原始快照"
                    Operation.RESTORE -> "正在导入原始快照"
                },
                operationError = if (next == Operation.EMPTY_SQL) "SQL 为空" else null,
                changedRows = null,
                lastSqlAttempt = if (next == Operation.SQL || next == Operation.EMPTY_SQL) id else lastSqlAttempt,
                // 导入失败也可能已经开始替换数据库，不能再呈现导入前的表。
                lastQueryResult = if (next == Operation.RESTORE) null else lastQueryResult,
                lastSnapshotPath = if (next == Operation.EXPORT) null else lastSnapshotPath
            )
        }

        // 快照进度可通过 Handler 延迟到达，不能覆盖终态或后续请求的提示。
        internal inline fun whileRunning(id: Long, update: State.() -> State): State =
            if (isRunning && operationId == id) update() else this

        internal fun finishQuery(result: QueryResult): State = whileRunning(result.attempt) {
            copy(
                isRunning = false,
                operationStatus = "查询完成：${result.rows.size} 行",
                lastQueryResult = result
            )
        }

        internal fun finishWrite(id: Long, changes: Int?): State = whileRunning(id) {
            copy(isRunning = false, operationStatus = "SQL 执行完成", lastQueryResult = null, changedRows = changes)
        }

        internal fun finishRestore(id: Long): State = whileRunning(id) {
            copy(isRunning = false, operationStatus = "原始快照导入完成，请重启应用", restoreCompleted = true)
        }

        internal fun fail(id: Long, message: String): State = whileRunning(id) {
            copy(isRunning = false, operationError = message, operationStatus = null)
        }
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    fun setSqlText(sql: String) {
        _state.value = _state.value.editSql(sql)
    }

    private fun runOperation(operation: Operation, block: suspend (id: Long, revision: Long) -> Unit) {
        // 已有恢复锁时保留原始错误。新打开的窗口也要显示拒绝原因，不替存储层解除屏障。
        val started = _state.value.begin(operation, DataMaintenanceCoordinator.isRecoveryRequired) ?: return
        try {
            DataMaintenanceCoordinator.assertWritable("data_recovery")
        } catch (blocked: DataMaintenanceInProgressException) {
            _state.value = started.copy(
                isRunning = false,
                operationStatus = null,
                operationError = blocked.message ?: blocked.javaClass.name,
                lastQueryResult = null
            )
            return
        }
        _state.value = started
        if (!started.isRunning) return
        val id = started.operationId
        val revision = started.inputRevision
        viewModelScope.launch {
            try {
                block(id, revision)
            } catch (error: CancellationException) {
                _state.value = _state.value.fail(id, error.message ?: error.javaClass.name)
                throw error
            } catch (e: Exception) {
                // SQLite 异常消息可能携带用户输入的 SQL，只在救援页显示原始错误。
                AppLogger.e(TAG, "Recovery $operation failed: ${e.javaClass.name}")
                _state.value = _state.value.fail(id, e.message ?: e.javaClass.name)
            }
        }
    }

    fun runSql() {
        val sql = sanitizeSql(_state.value.sqlText)
        runOperation(if (sql.isBlank()) Operation.EMPTY_SQL else Operation.SQL) { id, revision ->
            if (isQueryStatement(sql)) {
                val result = withContext(Dispatchers.IO) { executeQuery(sql, id, revision) }
                _state.value = _state.value.finishQuery(result)
            } else {
                val changes = withContext(Dispatchers.IO) {
                    writableDatabase().execSQL(sql)
                    queryChanges()
                }
                _state.value = _state.value.finishWrite(id, changes)
            }
        }
    }

    fun exportRawSnapshot() {
        runOperation(Operation.EXPORT) { id, _ ->
            val outFile = RawSnapshotBackupManager.exportToBackupDir(context) { progress ->
                _state.value = _state.value.whileRunning(id) { copy(operationStatus = exportProgressText(progress)) }
            }
            _state.value = _state.value.whileRunning(id) {
                copy(isRunning = false, operationStatus = "原始快照导出完成", lastSnapshotPath = outFile.absolutePath)
            }
        }
    }

    fun restoreRawSnapshot(uri: Uri) {
        runOperation(Operation.RESTORE) { id, _ ->
            RawSnapshotBackupManager.restoreFromBackupUri(context, uri) { progress ->
                _state.value = _state.value.whileRunning(id) { copy(operationStatus = restoreProgressText(progress)) }
            }
            _state.value = _state.value.finishRestore(id)
        }
    }

    private fun writableDatabase() = AppDatabase.getDatabase(context).openHelper.writableDatabase

    private fun executeQuery(sql: String, attempt: Long, inputRevision: Long): QueryResult {
        writableDatabase().query(sql).use { cursor ->
            val columns = cursor.columnNames.toList()
            val rows = mutableListOf<List<String>>()
            while (cursor.moveToNext()) {
                rows.add(
                    columns.indices.map { index -> readCell(cursor, index) }
                )
            }
            return QueryResult(columns = columns, rows = rows, attempt = attempt, inputRevision = inputRevision)
        }
    }

    private fun readCell(cursor: Cursor, index: Int): String {
        return when (cursor.getType(index)) {
            Cursor.FIELD_TYPE_NULL -> "NULL"
            Cursor.FIELD_TYPE_INTEGER -> cursor.getLong(index).toString()
            Cursor.FIELD_TYPE_FLOAT -> cursor.getDouble(index).toString()
            Cursor.FIELD_TYPE_BLOB -> {
                val blob = cursor.getBlob(index)
                "BLOB(${blob.size})"
            }
            else -> cursor.getString(index) ?: ""
        }
    }

    private fun queryChanges(): Int? {
        return try {
            writableDatabase().query("SELECT changes()").use { cursor ->
                if (cursor.moveToFirst()) cursor.getInt(0) else null
            }
        } catch (error: CancellationException) {
            throw error
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to query SQLite changes", e)
            null
        }
    }

    private fun isQueryStatement(sql: String): Boolean {
        return sql.startsWith("select", ignoreCase = true) ||
            sql.startsWith("with", ignoreCase = true) ||
            sql.startsWith("pragma", ignoreCase = true)
    }

    private fun sanitizeSql(sql: String): String {
        return sql.trim().removeSuffix(";")
    }

    private fun exportProgressText(progress: RawSnapshotBackupManager.ExportProgressInfo): String {
        val suffix =
            progress.percent?.let { percent -> " $percent%" }
                ?: progress.scannedFiles?.let { count -> " $count" }
                ?: ""
        return "导出：${progress.stage.name}$suffix"
    }

    private fun restoreProgressText(progress: RawSnapshotBackupManager.RestoreProgress): String {
        return "导入：${progress.name}"
    }

    class Factory(private val context: Context) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            if (modelClass.isAssignableFrom(DataRecoveryViewModel::class.java)) {
                return DataRecoveryViewModel(context.applicationContext) as T
            }
            throw IllegalArgumentException("Unknown ViewModel class")
        }
    }

    companion object {
        private const val TAG = "DataRecoveryViewModel"

        const val SAFE_MESSAGES_QUERY =
            "SELECT messageId, chatId, timestamp, sender, length(CAST(content AS BLOB)) AS bytes FROM messages ORDER BY bytes DESC LIMIT 50"
        const val SAFE_VARIANTS_QUERY =
            "SELECT variantId, chatId, messageTimestamp, variantIndex, length(CAST(content AS BLOB)) AS bytes FROM message_variants ORDER BY bytes DESC LIMIT 50"
        const val SAFE_CHATS_QUERY =
            "SELECT id, length(CAST(title AS BLOB)) AS titleBytes, length(CAST(ifnull(workspace, '') AS BLOB)) AS workspaceBytes, length(CAST(ifnull(workspaceEnv, '') AS BLOB)) AS workspaceEnvBytes FROM chats ORDER BY max(length(CAST(title AS BLOB)), length(CAST(ifnull(workspace, '') AS BLOB)), length(CAST(ifnull(workspaceEnv, '') AS BLOB))) DESC LIMIT 50"
    }
}
