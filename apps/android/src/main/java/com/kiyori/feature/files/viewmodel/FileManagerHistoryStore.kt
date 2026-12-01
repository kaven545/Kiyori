package com.kiyori.feature.files.viewmodel

import android.content.Context
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.models.*
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.models.FileManagerHistory
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.models.FileManagerSearchRecord
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.models.FileManagerTaskRecord
import com.kiyori.feature.files.models.*
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** 只保存私有历史，不执行文件任务。单实例串行原子发布，避免关闭/重开会话覆盖迟到结果。 */
class FileManagerHistoryStore(private val file: File, private val dispatcher: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.IO) {
    private val mutex = Mutex()
    private val mutableState = MutableStateFlow(FileManagerHistory())
    val state = mutableState.asStateFlow()
    private var loaded = false
    private val deletedSearches = mutableSetOf<String>()
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    suspend fun load() = update { it }

    private suspend fun update(
        onCommitted: (FileManagerHistory) -> Unit = {},
        transform: (FileManagerHistory) -> FileManagerHistory,
    ) = withContext(dispatcher) {
        mutex.withLock {
            val saved = if (loaded) mutableState.value else read()
            val current = if (loaded) saved else recoverInterrupted(saved)
            val next = transform(current)
            // 与已保存的状态比较，确保首次恢复的终态也先落盘后发布。
            if (next != saved) write(next)
            // 删除标记与磁盘提交在同一锁内发布；写盘失败不能阻止后续结果保存。
            onCommitted(current)
            mutableState.value = next
            loaded = true
        }
    }

    private fun read(): FileManagerHistory {
        val size = try {
            Files.size(file.toPath())
        } catch (_: NoSuchFileException) {
            return FileManagerHistory()
        }
        require(size <= 32L * 1024 * 1024) { "文件历史过大，请先清空历史" }
        return json.decodeFromString<FileManagerHistory>(file.readText(Charsets.UTF_8)).also {
            require(it.version == 1) { "文件历史版本不受支持" }
        }
    }

    private fun recoverInterrupted(saved: FileManagerHistory) = saved.copy(
        tasks = saved.tasks.map {
            if (it.finishedAt == null) it.copy(status = "结果待确认", finishedAt = System.currentTimeMillis()) else it
        },
        searches = saved.searches.map {
            if (it.status == "搜索中") it.copy(status = "已中断") else it
        },
    )

    private fun write(history: FileManagerHistory) {
        require(file.parentFile?.let { it.isDirectory || it.mkdirs() } == true) { "无法创建文件历史目录" }
        val temporary = File(file.parentFile, file.name + ".tmp")
        val bytes = json.encodeToString(history).toByteArray(Charsets.UTF_8)
        require(bytes.size <= 32 * 1024 * 1024) { "文件历史过大，请先清空历史" }
        FileOutputStream(temporary).use { it.write(bytes); it.fd.sync() }
        Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    }

    suspend fun putSearch(record: FileManagerSearchRecord) = update { history ->
        if (record.id in deletedSearches) return@update history
        val saved = record.copy(results = record.results.take(1000), limitations = record.limitations +
            if (record.total > 1000) listOf("保存前 1000 项，共找到 ${record.total} 项；重新搜索可获取当前结果") else emptyList())
        history.copy(searches = (listOf(saved) + history.searches.filterNot { it.id == record.id }).sortedByDescending { it.time }.take(20))
    }
    suspend fun putTask(record: FileManagerTaskRecord) = update { history ->
        history.copy(tasks = (listOf(record.copy(results = record.results.take(1000), resultCount = record.results.size)) + history.tasks.filterNot { it.id == record.id })
            .sortedByDescending { it.time }.take(100))
    }
    suspend fun removeSearch(id: String?) = update(onCommitted = {
        deletedSearches.addAll(if (id == null) it.searches.map { record -> record.id } else listOf(id))
    }) {
        it.copy(searches = if (id == null) emptyList() else it.searches.filterNot { record -> record.id == id })
    }
    suspend fun removeTask(id: String?) = update { it.copy(tasks = it.tasks.filter { record -> record.finishedAt == null || (id != null && record.id != id) }) }

    companion object {
        @Volatile private var instance: FileManagerHistoryStore? = null
        fun getInstance(context: Context): FileManagerHistoryStore = instance ?: synchronized(this) {
            instance ?: FileManagerHistoryStore(File(context.applicationContext.noBackupFilesDir, "file-manager/history.json"))
                .also { instance = it }
        }
    }
}
