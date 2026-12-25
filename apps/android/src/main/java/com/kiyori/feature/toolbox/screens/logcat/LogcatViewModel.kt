package com.kiyori.feature.toolbox.screens.logcat

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.ai.assistance.operit.R
import com.kiyori.platform.util.AppLogger
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val LOG_PREVIEW_TAIL_BYTES = 128 * 1024

private suspend fun readApplicationLogPreview(
    context: Context,
    source: LogConsoleSource = LogConsoleSource.APPLICATION,
): List<String> = withContext(Dispatchers.IO) {
    when (source) {
        LogConsoleSource.APPLICATION -> {
            // 直接在原日志锁下读取有界尾部，消除每 2 秒复制整份应用日志的读写放大。
            val tail = AppLogger.readApplicationLogTail(LOG_PREVIEW_TAIL_BYTES)
            ensureActive()
            parseRedactedLogTail(tail)
        }
        LogConsoleSource.EXTENSIONS -> {
            val tail = AppLogger.readExtensionLogTail(LOG_PREVIEW_TAIL_BYTES)
            ensureActive()
            parseRedactedLogTail(tail)
        }
        LogConsoleSource.READER -> {
            val latest = readerLogsDir(context)
                ?.takeIf { it.isDirectory }
                ?.listFiles { file -> file.isFile && file.length() > 0L }
                ?.maxByOrNull { it.lastModified() }
                ?: return@withContext emptyList()
            ensureActive()
            readLogTail(latest)
        }
        LogConsoleSource.READER_CRASH,
        LogConsoleSource.IMAGE_GENERATION,
        -> emptyList()
    }
}

private suspend fun readReaderCrashItems(context: Context): List<ReaderCrashLogItem> =
    withContext(Dispatchers.IO) {
        readerCrashDir(context)
            ?.takeIf { it.isDirectory }
            ?.listFiles { file -> file.isFile }
            ?.sortedByDescending { it.lastModified() }
            ?.map { file ->
                ReaderCrashLogItem(
                    name = file.name,
                    path = file.absolutePath,
                    sizeBytes = file.length(),
                    lastModified = file.lastModified(),
                )
            }
            .orEmpty()
    }

private suspend fun readImageGenerationItems(context: Context): List<ImageGenerationLogSession> =
    withContext(Dispatchers.IO) {
        readImageGenerationLogSessions(imageGenerationLogsDir(context))
    }

private suspend fun clearReaderDirectory(dir: File?) = withContext(Dispatchers.IO) {
    if (dir == null || !dir.isDirectory) return@withContext
    dir.listFiles()?.forEach { child ->
        if (child.isFile) child.delete()
    }
}

/**
 * 统一日志中心 ViewModel：聚合应用、扩展、阅读、阅读崩溃与只读图片生成日志。
 * 使用代次令牌 [loadGeneration] 保障来源切换与清理期间不会串入过期快照。
 */
class LogcatViewModel(
    private val context: Context,
    private val exportLogs: suspend () -> LogcatExportResult = { LogcatExportHelper.exportLogs(context) },
    private val clearApplicationLogs: suspend () -> Unit = { AppLogger.clearApplicationLog() },
    private val readPreview: suspend () -> List<String> = { readApplicationLogPreview(context) },
) : ViewModel() {

    private val _isSaving = MutableStateFlow(false)
    val isSaving: StateFlow<Boolean> = _isSaving.asStateFlow()

    private val _saveResult = MutableStateFlow<String?>(null)
    val saveResult: StateFlow<String?> = _saveResult.asStateFlow()

    private val _isClearing = MutableStateFlow(false)
    val isClearing = _isClearing.asStateFlow()

    private val _preview = MutableStateFlow<List<String>>(emptyList())
    val preview = _preview.asStateFlow()

    private val _crashLogs = MutableStateFlow<List<ReaderCrashLogItem>>(emptyList())
    internal val crashLogs = _crashLogs.asStateFlow()

    private val _imageGenerationSessions = MutableStateFlow<List<ImageGenerationLogSession>>(emptyList())
    internal val imageGenerationSessions = _imageGenerationSessions.asStateFlow()

    private val _isReading = MutableStateFlow(false)
    val isReading = _isReading.asStateFlow()

    private var loadGeneration = 0L
    private var previewJob: kotlinx.coroutines.Job? = null
    private val _source = MutableStateFlow(LogConsoleSource.APPLICATION)
    internal val source = _source.asStateFlow()

    internal val packageLoggingEnabled get() = AppLogger.packageLoggingEnabled

    internal suspend fun setExtensionCapture(enabled: Boolean) {
        try {
            AppLogger.setPackageLoggingEnabled(enabled)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            AppLogger.e("LogConsole", "Unable to change extension logging", error)
            throw error
        }
    }

    internal suspend fun readCrashLogContent(item: ReaderCrashLogItem): String = withContext(Dispatchers.IO) {
        val dir = readerCrashDir(context)?.canonicalFile ?: return@withContext ""
        val target = File(item.path).canonicalFile
        if (target.parentFile != dir || !target.isFile) return@withContext ""
        LogcatExportHelper.redactSensitiveLogText(target.readText())
    }

    internal suspend fun readImageGenerationSessionEntries(
        session: ImageGenerationLogSession,
    ): List<ImageGenerationLogEntry> = withContext(Dispatchers.IO) {
        val dir = imageGenerationLogsDir(context).canonicalFile
        val target = File(session.path).canonicalFile
        if (target.parentFile != dir || !target.isFile) return@withContext emptyList()
        readImageGenerationLogEntries(
            file = target,
            includeParameters = false,
            redact = LogcatExportHelper::redactSensitiveLogText,
        )
    }

    internal fun selectSource(source: LogConsoleSource) {
        if (_isSaving.value || _isClearing.value || source == _source.value) return
        loadGeneration++
        previewJob?.cancel()
        _isReading.value = false
        _preview.value = emptyList()
        _crashLogs.value = emptyList()
        _imageGenerationSessions.value = emptyList()
        _source.value = source
        refreshPreview()
    }

    fun refreshPreview() {
        if (_isReading.value || _isClearing.value) return
        val generation = ++loadGeneration
        val source = _source.value
        _isReading.value = true
        previewJob = viewModelScope.launch {
            try {
                when (source) {
                    LogConsoleSource.READER_CRASH -> {
                        val items = readReaderCrashItems(context)
                        if (generation == loadGeneration) _crashLogs.value = items
                    }
                    LogConsoleSource.IMAGE_GENERATION -> {
                        val sessions = readImageGenerationItems(context)
                        if (generation == loadGeneration) _imageGenerationSessions.value = sessions
                    }
                    else -> {
                        val lines = if (source == LogConsoleSource.APPLICATION) {
                            readPreview()
                        } else {
                            readApplicationLogPreview(context, source)
                        }
                        if (generation == loadGeneration) _preview.value = lines
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                AppLogger.e("LogcatViewModel", "Unable to read application log snapshot", error)
                if (generation == loadGeneration) _saveResult.value = "读取日志失败，请重试。"
            } finally {
                if (generation == loadGeneration) _isReading.value = false
            }
        }.also { job -> job.invokeOnCompletion { if (generation == loadGeneration) _isReading.value = false } }
    }

    fun clearLogs(
        targetImageTaskId: String? = null,
        onSuccess: () -> Unit,
    ) {
        if (_isSaving.value || _isClearing.value) return
        _isClearing.value = true
        loadGeneration++
        previewJob?.cancel()
        _isReading.value = false
        val source = _source.value
        _saveResult.value = null
        viewModelScope.launch {
            try {
                when (source) {
                    LogConsoleSource.APPLICATION -> {
                        clearApplicationLogs()
                        _preview.value = emptyList()
                        _saveResult.value = context.getString(R.string.logcat_cleared)
                    }
                    LogConsoleSource.EXTENSIONS -> {
                        AppLogger.clearExtensionLogs()
                        _preview.value = emptyList()
                        _saveResult.value = context.getString(R.string.logcat_cleared)
                    }
                    LogConsoleSource.READER -> {
                        clearReaderDirectory(readerLogsDir(context))
                        _preview.value = emptyList()
                        _saveResult.value = context.getString(R.string.logcat_cleared)
                    }
                    LogConsoleSource.READER_CRASH -> {
                        clearReaderDirectory(readerCrashDir(context))
                        _crashLogs.value = emptyList()
                        _saveResult.value = context.getString(R.string.logcat_cleared)
                    }
                    LogConsoleSource.IMAGE_GENERATION -> {
                        val clearResult = withContext(Dispatchers.IO) {
                            clearArchivedImageGenerationLogs(
                                directory = imageGenerationLogsDir(context),
                                targetTaskId = targetImageTaskId,
                            )
                        }
                        _imageGenerationSessions.value = readImageGenerationItems(context)
                        _saveResult.value = when {
                            clearResult.skippedActiveCount > 0 && clearResult.deletedCount > 0 ->
                                "已清理 ${clearResult.deletedCount} 个已结束任务，已保护 ${clearResult.skippedActiveCount} 个运行中任务。"
                            clearResult.skippedActiveCount > 0 ->
                                "正在运行的 ${clearResult.skippedActiveCount} 个图片生成任务受保护，未被删除。"
                            clearResult.failedCount > 0 ->
                                "部分已归档日志未能删除，请重试。"
                            else -> context.getString(R.string.logcat_cleared)
                        }
                    }
                }
                onSuccess()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _saveResult.value = context.getString(
                    R.string.logcat_clear_failed,
                    error.message ?: error.javaClass.simpleName,
                )
            } finally {
                _isClearing.value = false
            }
        }.invokeOnCompletion { _isClearing.value = false }
    }

    fun dismissResult() { _saveResult.value = null }

    internal fun saveLogsToFile(selectedImageSession: ImageGenerationLogSession? = null) {
        if (_isSaving.value || _isClearing.value) return

        _isSaving.value = true
        _saveResult.value = null

        val source = _source.value
        viewModelScope.launch {
            try {
                val result = when (source) {
                    LogConsoleSource.APPLICATION -> exportLogs()
                    LogConsoleSource.EXTENSIONS -> LogcatExportHelper.exportExtensionLogs(context)
                    LogConsoleSource.READER -> LogcatExportHelper.exportReaderLogs(context)
                    LogConsoleSource.READER_CRASH -> LogcatExportHelper.exportReaderCrashLogs(context)
                    LogConsoleSource.IMAGE_GENERATION ->
                        LogcatExportHelper.exportImageGenerationLogs(context, selectedImageSession)
                }
                _saveResult.value = result.message
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                _saveResult.value = context.getString(
                    R.string.logcat_save_failed,
                    e.message ?: context.getString(R.string.logcat_unknown_error),
                )
            } finally {
                _isSaving.value = false
            }
        }.invokeOnCompletion { _isSaving.value = false }
    }

    class Factory(private val context: Context) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            if (modelClass.isAssignableFrom(LogcatViewModel::class.java)) {
                return LogcatViewModel(context) as T
            }
            throw IllegalArgumentException("Unknown ViewModel class")
        }
    }
}
