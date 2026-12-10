package com.kiyori.integration.webtoapp

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import com.kiyori.app.theme.KiyoriTheme
import com.kiyori.design.theme.KiyoriSettingsTheme
import com.kiyori.feature.toolbox.screens.htmlpackager.HtmlPackagerScreen
import com.kiyori.ui.components.settings.KiyoriSettingsWorkspacePage
import java.io.File

/**
 * Windows 网页打包沿用既有导出 owner，支持从网页打包工作台的 HTML/前端项目直接交接目录，
 * 无需用户二次导入同一份网页文件。
 */
class WindowsWebExportActivity : ComponentActivity() {
    companion object {
        const val EXTRA_SOURCE_DIR = "kiyori.webtoapp.windows_source_dir"
        const val EXTRA_ENTRY_FILE = "kiyori.webtoapp.windows_entry_file"
        const val EXTRA_APP_NAME = "kiyori.webtoapp.windows_app_name"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val sourceDir = intent?.getStringExtra(EXTRA_SOURCE_DIR)
            ?.takeIf { it.isNotBlank() }
            ?.let(::File)
            ?.takeIf { it.isDirectory }
        val entryFile = intent?.getStringExtra(EXTRA_ENTRY_FILE)?.takeIf { it.isNotBlank() }
        val appName = intent?.getStringExtra(EXTRA_APP_NAME)?.takeIf { it.isNotBlank() }

        setContent {
            KiyoriTheme {
                KiyoriSettingsTheme {
                    KiyoriSettingsWorkspacePage(
                        title = if (appName != null) "导出 Windows · $appName" else "导出 Windows 应用",
                        onBack = ::finish,
                    ) { padding ->
                        Box(Modifier.fillMaxSize().padding(padding)) {
                            HtmlPackagerScreen(
                                onGoBack = ::finish,
                                windowsOnly = true,
                                initialSourceDir = sourceDir,
                                initialEntryFile = entryFile,
                                initialAppName = appName,
                            )
                        }
                    }
                }
            }
        }
    }
}
