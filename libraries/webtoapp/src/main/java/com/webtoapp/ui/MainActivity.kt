package com.webtoapp.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.webtoapp.R
import com.webtoapp.WebToAppApplication
import com.webtoapp.core.agent.mcp.HostMcpController
import com.webtoapp.core.agent.permission.ChoiceRequest
import com.webtoapp.core.agent.permission.PermissionRequest
import com.webtoapp.core.i18n.InitializeLanguage
import com.webtoapp.core.logging.AppLogger
import com.webtoapp.core.onboarding.OnboardingPrefs
import com.webtoapp.embedded.StudioStartupLanguage
import com.webtoapp.embedded.WebToAppComponentActivity
import com.webtoapp.embedded.WebToAppDesign
import com.webtoapp.embedded.studioString
import com.webtoapp.ui.agent.components.ChoiceBottomSheet
import com.webtoapp.ui.agent.components.PermissionDialog
import com.webtoapp.ui.components.FirstLaunchLanguageScreen
import com.webtoapp.ui.components.HostStartupPermissionGuide
import com.webtoapp.ui.navigation.AppNavigation
import com.webtoapp.ui.navigation.Routes
import com.webtoapp.ui.shell.ShellActivity
import com.webtoapp.ui.theme.CircularRevealOverlay
import com.webtoapp.ui.theme.LocalThemeRevealState
import com.webtoapp.ui.theme.WebToAppTheme
import com.webtoapp.ui.theme.rememberThemeRevealState
import com.webtoapp.ui.webview.WebViewActivity
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * 网页打包工作台入口 Activity。
 *
 * 嵌入 Kiyori 时直接同步宿主外观与语言快照并一步进入项目工作台，彻底移除独立应用的首次语言选择、
 * 三页产品引导与启动权限弹窗；仍完整保留独立 Shell 模式与 MCP 权限确认桥接。
 */
class MainActivity : WebToAppComponentActivity() {

    private val requestedInitialRoute = mutableStateOf<String?>(null)

    private fun acceptEntry(entryIntent: Intent?) {
        val admittedTag = WebToAppDesign.acceptAdmittedLanguageTag(entryIntent)
        if (WebToAppDesign.isInstalled) {
            if (admittedTag != null) {
                StudioStartupLanguage.acceptHost(
                    application,
                    WebToAppDesign.resolveHostAppLanguage(admittedTag),
                )
            }
            entryIntent?.getStringExtra(WebToAppDesign.EXTRA_INITIAL_ROUTE)?.takeIf { it.isNotBlank() }?.let {
                requestedInitialRoute.value = it
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        acceptEntry(intent)
        super.onCreate(savedInstanceState)
        AppLogger.lifecycle("MainActivity", "onCreate", "savedInstanceState=${savedInstanceState != null}")

        if (!isTaskRoot &&
            intent?.action == Intent.ACTION_MAIN &&
            intent?.hasCategory(Intent.CATEGORY_LAUNCHER) == true
        ) {
            finish()
            return
        }

        val isShell = try {
            WebToAppApplication.shellMode.isShellMode()
        } catch (e: Throwable) {
            AppLogger.e("MainActivity", "Shell mode check failed", e as? Exception)
            false
        }

        if (isShell) {
            try {
                startActivity(Intent(this, ShellActivity::class.java))
                finish()
                return
            } catch (e: Exception) {
                AppLogger.e("MainActivity", "Failed to start ShellActivity", e)
            }
        }

        if (handleIncomingUrlIntent(intent)) {
            return
        }

        runCatching { enableEdgeToEdge() }
        runCatching { WindowCompat.setDecorFitsSystemWindows(window, false) }

        setContent {
            val embedded = WebToAppDesign.isInstalled
            val context = LocalContext.current
            val embeddedLanguageReady by StudioStartupLanguage.ready.collectAsState()
            val embeddedLanguageError by StudioStartupLanguage.readError.collectAsState()

            val hasSelectedLanguage = if (embedded) embeddedLanguageReady != null else InitializeLanguage()
            val themeRevealState = rememberThemeRevealState()

            WebToAppTheme { isDarkTheme ->
                val themeColors = MaterialTheme.colorScheme
                // 嵌入模式由宿主统一管理透明系统栏，不能再用工坊底色覆盖状态栏。
                if (!embedded) LaunchedEffect(isDarkTheme, themeColors.background) {
                    val bg = themeColors.background.toArgb()
                    val lightSurface = com.webtoapp.ui.shared.WindowHelper.isColorLight(bg)
                    val style = if (lightSurface) {
                        SystemBarStyle.light(bg, bg)
                    } else {
                        SystemBarStyle.dark(bg)
                    }
                    enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                        window.isStatusBarContrastEnforced = false
                        window.isNavigationBarContrastEnforced = false
                    }
                    window.decorView.setBackgroundColor(bg)
                }

                val onboardingPrefs = remember { OnboardingPrefs.getInstance(context) }
                val onboardingCompleted by remember(embedded) {
                    if (embedded) kotlinx.coroutines.flow.flowOf(true)
                    else onboardingPrefs.completedFlow.map<Boolean, Boolean?> { it }
                }.collectAsState(initial = if (embedded) true else null)
                val onboardingScope = rememberCoroutineScope()
                val startupReady = if (embedded) {
                    embeddedLanguageReady != null
                } else {
                    hasSelectedLanguage == true && onboardingCompleted == true
                }
                val initialRoute by requestedInitialRoute

                CompositionLocalProvider(LocalThemeRevealState provides themeRevealState) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        Surface(
                            modifier = Modifier.fillMaxSize(),
                            color = MaterialTheme.colorScheme.background,
                        ) {
                            when {
                                embedded && !startupReady -> {
                                    // 无语言快照冷启动时等待 IO 首读完成，避免渲染错误语言或默认中文。
                                    Column(
                                        modifier = Modifier.fillMaxSize().padding(24.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                                    ) {
                                        val err = embeddedLanguageError
                                        if (err != null) {
                                            Text(
                                                text = studioString(R.string.wta_studio_load_failed, err),
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.error,
                                            )
                                            FilledTonalButton(onClick = { StudioStartupLanguage.begin(application) }) {
                                                Text(studioString(R.string.wta_studio_retry))
                                            }
                                        } else {
                                            CircularProgressIndicator()
                                        }
                                    }
                                }
                                !embedded && hasSelectedLanguage == false -> FirstLaunchLanguageScreen()
                                !embedded && hasSelectedLanguage == true && onboardingCompleted == false -> {
                                    com.webtoapp.ui.components.OnboardingScreen(
                                        onFinished = {
                                            onboardingScope.launch { onboardingPrefs.setCompleted(true) }
                                        },
                                    )
                                }
                                startupReady -> {
                                    AppNavigation(
                                        initialRoute = initialRoute?.takeIf { it.isNotBlank() } ?: Routes.HOME,
                                    )
                                }
                            }
                        }

                        if (!embedded) {
                            CircularRevealOverlay(revealState = themeRevealState)
                        }
                    }
                }

                var mcpPermission by remember { mutableStateOf<PermissionRequest?>(null) }
                var mcpChoice by remember { mutableStateOf<ChoiceRequest?>(null) }
                LaunchedEffect(Unit) {
                    launch {
                        HostMcpController.prompter.requests.collect { mcpPermission = it }
                    }
                    launch {
                        HostMcpController.prompter.choices.collect { mcpChoice = it }
                    }
                }
                mcpPermission?.let { req ->
                    PermissionDialog(req) { response ->
                        mcpPermission = null
                        HostMcpController.prompter.respond(req.toolCallId, response)
                    }
                }
                mcpChoice?.let { req ->
                    ChoiceBottomSheet(req) { response ->
                        mcpChoice = null
                        HostMcpController.prompter.respondChoice(req.id, response)
                    }
                }

                if (!embedded && startupReady) {
                    HostStartupPermissionGuide(onboardingPrefs)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        acceptEntry(intent)
        super.onNewIntent(intent)
        setIntent(intent)

        val isShell = try {
            WebToAppApplication.shellMode.isShellMode()
        } catch (_: Throwable) {
            false
        }
        if (isShell) {
            runCatching {
                startActivity(
                    Intent(this, ShellActivity::class.java).apply {
                        action = intent.action
                        data = intent.data
                        flags = intent.flags
                        intent.extras?.let { putExtras(it) }
                    },
                )
                finish()
                return
            }
        }
        handleIncomingUrlIntent(intent)
    }

    private fun handleIncomingUrlIntent(intent: Intent?): Boolean {
        if (intent == null) return false
        val url: String? = when (intent.action) {
            Intent.ACTION_VIEW -> intent.data?.toString()
            Intent.ACTION_SEND -> extractUrlFromText(intent.getStringExtra(Intent.EXTRA_TEXT))
            else -> null
        }
        if (!url.isNullOrBlank() && (url.startsWith("http://") || url.startsWith("https://"))) {
            WebViewActivity.startWithUrl(this, url)
            return true
        }
        return false
    }

    private fun extractUrlFromText(text: String?): String? {
        if (text.isNullOrBlank()) return null
        val trimmed = text.trim()
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            return trimmed.split("\\s".toRegex()).firstOrNull()
        }
        return Regex("https?://[^\\s]+").find(text)?.value
    }
}
