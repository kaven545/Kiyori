package com.kiyori.feature.toolbox.screens.logcat

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.ai.assistance.operit.R
import com.kiyori.platform.logging.KiyoriDiagnosticRedactor
import com.kiyori.platform.util.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private suspend fun readApplicationLogPreview(
    context: Context,
    source: LogConsoleSource = LogConsoleSource.APPLICATION,
): List<String> = withContext(Dispatchers.IO) {
    when (source) {
        LogConsoleSource.APPLICATION, LogConsoleSource.EXTENSIONS -> {
            val snapshot = File.createTempFile("kiyori_log_preview_", ".snapshot", context.cacheDir)
            try {
                val copied = if (source == LogConsoleSource.APPLICATION) {
                    AppLogger.copyApplicationLogSnapshot(snapshot)
                } else {
                    AppLogger.copyExtensionLogSnapshot(snapshot)
                }
                if (!copied) emptyList()
                else {
                    ensureActive()
                    readLogTail(snapshot)
                }
            } finally {
                if (!snapshot.delete() && snapshot.exists()) {
                    AppLogger.w("LogcatPreview", "Unable to remove owned temporary snapshot")
                }
            }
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
        LogConsoleSource.READER_CRASH -> emptyList()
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

private suspend fun clearReaderDirectory(dir: File?) = withContext(Dispatchers.IO) {
    if (dir == null || !dir.isDirectory) return@withContext
    dir.listFiles()?.forEach { child ->
        if (child.isFile) child.delete()
    }
}

/**
 * 统一日志控制台 ViewModel：聚合应用模块、扩展脚本、内置阅读日志与阅读崩溃日志。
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

    private val _isReading = MutableStateFlow(false)
    val isReading = _isReading.asStateFlow()

    private var previewGeneration = 0L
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
        KiyoriDiagnosticRedactor.redact(target.readText())
    }

    internal fun selectSource(source: LogConsoleSource) {
        if (_isSaving.value || _isClearing.value || source == _source.value) return
        previewGeneration++
        previewJob?.cancel()
        _isReading.value = false
        _preview.value = emptyList()
        _crashLogs.value = emptyList()
        _source.value = source
        refreshPreview()
    }

    fun refreshPreview() {
        if (_isReading.value || _isClearing.value) return
        val generation = ++previewGeneration
        val source = _source.value
        _isReading.value = true
        previewJob = viewModelScope.launch {
            try {
                if (source == LogConsoleSource.READER_CRASH) {
                    val items = readReaderCrashItems(context)
                    if (generation == previewGeneration) _crashLogs.value = items
                } else {
                    val lines = if (source == LogConsoleSource.APPLICATION) {
                        readPreview()
                    } else {
                        readApplicationLogPreview(context, source)
                    }
                    if (generation == previewGeneration) _preview.value = lines
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                AppLogger.e("LogcatViewModel", "Unable to read application log snapshot", error)
                if (generation == previewGeneration) _saveResult.value = "读取日志失败，请重试。"
            } finally {
                if (generation == previewGeneration) _isReading.value = false
            }
        }.also { job -> job.invokeOnCompletion { if (generation == previewGeneration) _isReading.value = false } }
    }

    fun clearLogs(onSuccess: () -> Unit) {
        if (_isSaving.value || _isClearing.value) return
        _isClearing.value = true
        previewGeneration++
        previewJob?.cancel()
        _isReading.value = false
        val source = _source.value
        _saveResult.value = null
        viewModelScope.launch {
            try {
                when (source) {
                    LogConsoleSource.APPLICATION -> clearApplicationLogs()
                    LogConsoleSource.EXTENSIONS -> AppLogger.clearExtensionLogs()
                    LogConsoleSource.READER -> clearReaderDirectory(readerLogsDir(context))
                    LogConsoleSource.READER_CRASH -> clearReaderDirectory(readerCrashDir(context))
                }
                _preview.value = emptyList()
                _crashLogs.value = emptyList()
                _saveResult.value = context.getString(R.string.logcat_cleared)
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

    fun saveLogsToFile() {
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
