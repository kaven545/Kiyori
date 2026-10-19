package com.kiyori.feature.toolbox.screens.logcat

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.ai.assistance.operit.R
import com.kiyori.platform.util.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File

private suspend fun readApplicationLogPreview(context: Context): List<String> = withContext(Dispatchers.IO) {
    val snapshot = File.createTempFile("kiyori_log_preview_", ".snapshot", context.cacheDir)
    try {
        if (!AppLogger.copyApplicationLogSnapshot(snapshot)) emptyList()
        else { ensureActive(); readLogTail(snapshot) }
    } finally {
        if (!snapshot.delete() && snapshot.exists()) AppLogger.w("LogcatPreview", "Unable to remove owned temporary snapshot")
    }
}

/**
 * 日志查看器ViewModel - 使用AppLogger文件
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
    private val _isReading = MutableStateFlow(false)
    val isReading = _isReading.asStateFlow()
    private var previewGeneration = 0L

    fun refreshPreview() {
        if (_isReading.value || _isClearing.value) return
        val generation = ++previewGeneration
        _isReading.value = true
        viewModelScope.launch {
            try {
                val lines = readPreview()
                if (generation == previewGeneration) _preview.value = lines
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                AppLogger.e("LogcatViewModel", "Unable to read application log snapshot", error)
                if (generation == previewGeneration) _saveResult.value = "读取日志失败，请重试。"
            } finally { _isReading.value = false }
        }.invokeOnCompletion { _isReading.value = false }
    }

    fun clearLogs(onSuccess: () -> Unit) {
        if (_isSaving.value || _isClearing.value) return
        _isClearing.value = true
        previewGeneration++
        _saveResult.value = null
        viewModelScope.launch {
            try {
                clearApplicationLogs()
                _preview.value = emptyList()
                _saveResult.value = context.getString(R.string.logcat_cleared)
                onSuccess()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _saveResult.value = context.getString(R.string.logcat_clear_failed, error.message ?: error.javaClass.simpleName)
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

        viewModelScope.launch {
            try {
                val result = exportLogs()
                _saveResult.value = result.message
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                _saveResult.value = context.getString(
                    R.string.logcat_save_failed,
                    e.message ?: context.getString(R.string.logcat_unknown_error)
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
