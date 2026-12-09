package com.ai.assistance.operit.ui.error

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ai.assistance.operit.R
import com.ai.assistance.operit.util.crash.CrashReportFormatter
import com.ai.assistance.operit.util.crash.CrashReportRecord
import com.ai.assistance.operit.util.crash.CrashReportType
import com.kiyori.feature.toolbox.screens.logcat.LogcatExportHelper
import com.kiyori.platform.logging.KiyoriDiagnosticRedactor
import com.kiyori.platform.util.crash.CrashReportStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal sealed interface CrashReportLoadState {
    data object Loading : CrashReportLoadState
    data object Missing : CrashReportLoadState
    data object Failed : CrashReportLoadState
    data class Ready(val details: CrashReportDetails) : CrashReportLoadState
}

internal class CrashReportDetails(val record: CrashReportRecord) {
    val restartPlayerGeneration = record.runtimeGeneration?.takeIf { it > 0 }
    val exportText = KiyoriDiagnosticRedactor.redact(CrashReportFormatter.format(record))
    val exception = KiyoriDiagnosticRedactor.redact(record.throwableText)
    val playerJournal = KiyoriDiagnosticRedactor.redact(record.playerJournal)
    val exitDescription = record.exitDescription?.let(KiyoriDiagnosticRedactor::redact)
    val processState = record.processStateSummary?.let(KiyoriDiagnosticRedactor::redact)
    val process = KiyoriDiagnosticRedactor.redact(record.processName)
    val thread = record.threadName?.let(KiyoriDiagnosticRedactor::redact)
    val attachmentNames = record.attachmentNames.map(KiyoriDiagnosticRedactor::redact)
}

internal enum class CrashReportOperation { CHOOSING_DESTINATION, SAVING_REPORT, EXPORTING_LOGS, RECOVERING }

internal data class CrashReportNotice(val message: String, val isError: Boolean = false)

internal class CrashReportViewModel(
    private val context: Context,
    private val reportId: String?,
    private val expectedType: CrashReportType,
) : ViewModel() {
    var loadState: CrashReportLoadState by mutableStateOf(CrashReportLoadState.Loading)
        private set
    var operation: CrashReportOperation? by mutableStateOf(null)
        private set
    var notice: CrashReportNotice? by mutableStateOf(null)
        private set

    val report get() = (loadState as? CrashReportLoadState.Ready)?.details
    val isPlayer get() = (report?.record?.type ?: expectedType) == CrashReportType.PLAYER_RUNTIME_FATAL

    init {
        loadReport()
    }

    fun loadReport() {
        loadState = CrashReportLoadState.Loading
        viewModelScope.launch {
            loadState = try {
                withContext(Dispatchers.IO) {
                    reportId?.let { CrashReportStore.markDisplayed(context, it) }
                        ?.let { CrashReportLoadState.Ready(CrashReportDetails(it)) }
                        ?: CrashReportLoadState.Missing
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Log.e(TAG, "Unable to load crash report", error)
                CrashReportLoadState.Failed
            }
        }
    }

    fun beginChoosingDestination(): Boolean {
        if (operation != null || report == null) return false
        notice = null
        operation = CrashReportOperation.CHOOSING_DESTINATION
        return true
    }

    fun onReportDestination(uri: Uri?) {
        if (operation == CrashReportOperation.CHOOSING_DESTINATION) operation = null
        if (uri == null) return

        val text = report?.exportText
        runOperation(CrashReportOperation.SAVING_REPORT, R.string.crash_report_save_error) {
            withContext(Dispatchers.IO) {
                // ActivityResultRegistry can deliver a URI before the report finishes reloading.
                val exportText = text ?: requireNotNull(reportId?.let { id ->
                    CrashReportStore.markDisplayed(context, id)?.let(::CrashReportDetails)?.exportText
                })
                requireNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { output ->
                    output.write(exportText.toByteArray(Charsets.UTF_8))
                }
            }
            showNotice(context.getString(R.string.crash_report_saved))
        }
    }

    fun exportLogs() = runOperation(CrashReportOperation.EXPORTING_LOGS, R.string.crash_report_logs_error) {
        val result = LogcatExportHelper.exportLogs(context)
        showNotice(result.message, isError = !result.success)
    }

    fun recover(handoff: () -> Unit) =
        runOperation(CrashReportOperation.RECOVERING, R.string.crash_report_recovery_error) {
            handoff()
            // CLEAR_TASK or finish() can destroy the report Activity after a successful handoff.
            // A rejected launch must leave the report unresolved so the user can retry.
            withContext(NonCancellable + Dispatchers.IO) {
                try {
                    reportId?.let { CrashReportStore.markResolved(context, it) }
                } catch (error: Exception) {
                    Log.e(TAG, "Could not record the completed handoff", error)
                }
            }
        }

    fun showNotice(message: String, isError: Boolean = false) {
        notice = CrashReportNotice(message, isError)
    }

    fun dismissNotice() {
        notice = null
    }

    private fun runOperation(
        action: CrashReportOperation,
        @StringRes failureMessage: Int,
        block: suspend () -> Unit,
    ) {
        if (operation != null) return
        operation = action
        notice = null
        viewModelScope.launch {
            try {
                block()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Log.e(TAG, "Crash report operation failed: $action", error)
                showNotice(context.getString(failureMessage), isError = true)
            } finally {
                operation = null
            }
        }
    }

    private companion object {
        const val TAG = "CrashReport"
    }
}
