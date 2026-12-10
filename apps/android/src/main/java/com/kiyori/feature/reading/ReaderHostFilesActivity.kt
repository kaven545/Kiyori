package com.kiyori.feature.reading

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.ai.assistance.operit.ui.main.MainActivity
import com.kiyori.app.ai.screens.Screen
import com.kiyori.app.ai.screens.ScreenRouteRegistry
import com.kiyori.app.ai.shell.KiyoriFileManagerSettingsPage
import com.kiyori.app.startup.KiyoriMainIntentContract
import com.kiyori.app.theme.KiyoriTheme
import com.kiyori.design.theme.KiyoriSettingsTheme
import com.kiyori.feature.files.FileManagerScreen
import com.kiyori.feature.files.rememberFileManagerViewModel
import com.kiyori.feature.widgets.ToolPkgDesktopWidgetHost
import io.legado.app.embedded.LegadoReaderRuntime

/** 非导出主进程窗口保留下方阅读 Activity，避免 singleTask 主入口清掉阅读返回栈。 */
class ReaderHostFilesActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            KiyoriTheme {
                val session = rememberFileManagerViewModel(this)
                var initialized by remember(session) { mutableStateOf(false) }
                var settings by rememberSaveable { mutableStateOf(false) }
                LaunchedEffect(session) {
                    if (!initialized) {
                        // 会话正在写入时不切换目录，也不取消另一界面的文件任务。
                        if (session.isWriting) {
                            Toast.makeText(this@ReaderHostFilesActivity, "文件任务进行中，请完成后再打开阅读目录", Toast.LENGTH_LONG).show()
                            finish()
                        } else {
                            session.navigateToPath(LegadoReaderRuntime.fileManagerRoot(applicationContext).absolutePath, "android")
                            initialized = true
                        }
                    }
                }
                KiyoriSettingsTheme {
                    if (settings) {
                        BackHandler { settings = false }
                        KiyoriFileManagerSettingsPage(
                            onBack = { settings = false },
                            onOpenPermissions = { startActivity(Intent(this, ReaderHostSettingsActivity::class.java)) },
                        )
                    } else if (initialized) {
                        FileManagerScreen(
                            onBack = ::finish,
                            onOpenSettings = { settings = true },
                            sessionViewModel = session,
                            onOpenAiDialogue = {
                                startActivity(Intent(this, MainActivity::class.java)
                                    .putExtra(ToolPkgDesktopWidgetHost.EXTRA_OPEN_ROUTE_ID,
                                        ScreenRouteRegistry.routeIdOf(Screen.AiChat)))
                            },
                            onOpenBrowser = {
                                startActivity(Intent(this, MainActivity::class.java)
                                    .setAction(KiyoriMainIntentContract.ACTION_OPEN_KIYORI_BROWSER))
                            },
                            onOpenBrowserUrl = { url ->
                                startActivity(Intent(this, MainActivity::class.java)
                                    .setAction(Intent.ACTION_VIEW)
                                    .setData(android.net.Uri.parse(url)))
                            },
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(MaterialTheme.colorScheme.background)
                                .windowInsetsPadding(WindowInsets.safeDrawing),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.semantics { contentDescription = "正在加载阅读目录" },
                            )
                        }
                    }
                }
            }
        }
    }
}
