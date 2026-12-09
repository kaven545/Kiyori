package com.ai.assistance.operit.ui.error

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.PersistableBundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.viewModels
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.luminance
import androidx.core.view.WindowCompat
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.ai.assistance.operit.R
import com.ai.assistance.operit.ui.main.MainActivity
import com.ai.assistance.operit.util.crash.CrashReportType
import com.kiyori.ui.common.KiyoriUtilityTheme

class CrashReportActivity : ComponentActivity() {
    private val model: CrashReportViewModel by viewModels {
        viewModelFactory {
            initializer {
                val expectedType = when (intent.getStringExtra(EXTRA_REPORT_TYPE)) {
                    CrashReportType.PLAYER_RUNTIME_FATAL.name -> CrashReportType.PLAYER_RUNTIME_FATAL
                    else -> CrashReportType.APP_FATAL
                }
                CrashReportViewModel(application, intent.getStringExtra(EXTRA_REPORT_ID), expectedType)
            }
        }
    }
    private val createDocument = registerForActivityResult(CreateDocument("text/plain")) { uri ->
        model.onReportDestination(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            KiyoriUtilityTheme {
                val lightBars = MaterialTheme.colorScheme.surface.luminance() > 0.5f
                SideEffect {
                    WindowCompat.getInsetsController(window, window.decorView).apply {
                        isAppearanceLightStatusBars = lightBars
                        isAppearanceLightNavigationBars = lightBars
                    }
                }
                BackHandler(enabled = model.operation != null || model.isPlayer) {
                    if (model.isPlayer && model.operation == null) returnToKiyori()
                }
                CrashReportScreen(
                    loadState = model.loadState,
                    isPlayer = model.isPlayer,
                    operation = model.operation,
                    notice = model.notice,
                    onRetry = model::loadReport,
                    onRestart = ::restart,
                    onReturn = ::returnToKiyori,
                    onCopy = ::copyReport,
                    onShare = ::shareReport,
                    onSave = ::chooseReportDestination,
                    onExportLogs = model::exportLogs,
                    onDismissNotice = model::dismissNotice,
                )
            }
        }
    }

    private fun restart() {
        if (model.isPlayer) {
            val generation = model.report?.restartPlayerGeneration ?: return
            model.recover {
                startActivity(
                    Intent(this, MainActivity::class.java)
                        .setAction(MainActivity.ACTION_RESTART_PLAYER_AFTER_CRASH)
                        .putExtra(MainActivity.EXTRA_PLAYER_RUNTIME_GENERATION, generation)
                        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                )
                finish()
            }
        } else {
            model.recover {
                startActivity(Intent.makeRestartActivityTask(ComponentName(this, MainActivity::class.java)))
                finish()
            }
        }
    }

    private fun returnToKiyori() = model.recover(::finish)

    private fun chooseReportDestination() {
        val report = model.report ?: return
        if (!model.beginChoosingDestination()) return
        try {
            createDocument.launch("kiyori-crash-${report.record.reportId}.txt")
        } catch (error: Exception) {
            model.onReportDestination(null)
            showActionFailure(R.string.crash_report_save_error, error)
        }
    }

    private fun copyReport() {
        val text = model.report?.exportText ?: return
        try {
            val clip = ClipData.newPlainText(getString(R.string.title_activity_crash_report), text)
            clip.description.extras = PersistableBundle().apply {
                putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
            }
            requireNotNull(getSystemService(ClipboardManager::class.java)).setPrimaryClip(clip)
            model.showNotice(getString(R.string.crash_report_copy_success))
        } catch (error: Exception) {
            showActionFailure(R.string.crash_report_copy_error, error)
        }
    }

    private fun shareReport() {
        val text = model.report?.exportText ?: return
        try {
            startActivity(
                Intent.createChooser(
                    Intent(Intent.ACTION_SEND)
                        .setType("text/plain")
                        .putExtra(Intent.EXTRA_SUBJECT, getString(R.string.title_activity_crash_report))
                        .putExtra(Intent.EXTRA_TEXT, text),
                    getString(R.string.crash_report_share),
                ),
            )
        } catch (error: Exception) {
            showActionFailure(R.string.crash_report_share_error, error)
        }
    }

    private fun showActionFailure(message: Int, error: Exception) {
        Log.e(TAG, "Crash report action failed", error)
        model.showNotice(getString(message), isError = true)
    }

    companion object {
        private const val TAG = "CrashReportActivity"
        private const val EXTRA_REPORT_ID = "extra_crash_report_id"
        private const val EXTRA_REPORT_TYPE = "extra_crash_report_type"

        internal fun createIntent(
            context: Context,
            reportId: String?,
            type: CrashReportType,
        ): Intent =
            Intent(context, CrashReportActivity::class.java).apply {
                reportId?.let { putExtra(EXTRA_REPORT_ID, it) }
                putExtra(EXTRA_REPORT_TYPE, type.name)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (type == CrashReportType.APP_FATAL) addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK)
            }
    }
}
