package com.webtoapp.ui.navigation

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.withResumed
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.webtoapp.core.host.AdvancedAppTypes
import com.webtoapp.core.i18n.Strings
import com.webtoapp.data.model.AppType
import com.webtoapp.data.model.HtmlLoadMode
import com.webtoapp.embedded.WebToAppDesign
import com.webtoapp.ui.design.WtaAlertDialog
import com.webtoapp.ui.design.WtaLoadingIndicator
import com.webtoapp.ui.gallery.GalleryPlayerActivity
import com.webtoapp.ui.media.MediaAppActivity
import com.webtoapp.ui.screens.AboutScreen
import com.webtoapp.ui.screens.AiSettingsScreen
import com.webtoapp.ui.screens.AppModifierScreen
import com.webtoapp.ui.screens.AppModifyFullScreen
import com.webtoapp.ui.screens.BrowserKernelScreen
import com.webtoapp.ui.screens.BuildApkScreen
import com.webtoapp.ui.screens.CreateAppScreen
import com.webtoapp.ui.screens.CreateFrontendAppScreen
import com.webtoapp.ui.screens.CreateGalleryAppScreenV2
import com.webtoapp.ui.screens.CreateGoAppScreen
import com.webtoapp.ui.screens.CreateHtmlAppScreen
import com.webtoapp.ui.screens.CreateMediaAppScreen
import com.webtoapp.ui.screens.CreateMultiWebAppScreen
import com.webtoapp.ui.screens.CreateNodeJsAppScreen
import com.webtoapp.ui.screens.CreateOfflinePackScreen
import com.webtoapp.ui.screens.CreatePhpAppScreen
import com.webtoapp.ui.screens.CreatePythonAppScreen
import com.webtoapp.ui.screens.CreateWordPressAppScreen
import com.webtoapp.ui.screens.FileManagerScreen
import com.webtoapp.ui.screens.HomeScreen
import com.webtoapp.ui.screens.HostsAdBlockScreen
import com.webtoapp.ui.screens.LinuxEnvironmentScreen
import com.webtoapp.ui.screens.ModuleMarketScreen
import com.webtoapp.ui.screens.PlayStoreScreen
import com.webtoapp.ui.screens.PluginEditorScreen
import com.webtoapp.ui.screens.PluginManagerScreen
import com.webtoapp.ui.screens.PortManagerScreen
import com.webtoapp.ui.screens.RuntimeDepsScreen
import com.webtoapp.ui.screens.SettingsScreen
import com.webtoapp.ui.screens.StatsScreen
import com.webtoapp.ui.viewmodel.EditorSaveState
import com.webtoapp.ui.viewmodel.EditorSaveViewModel
import com.webtoapp.ui.viewmodel.MainViewModel
import com.webtoapp.ui.viewmodel.OfflinePackDraftViewModel
import com.webtoapp.ui.webview.WebViewActivity
import kotlinx.coroutines.launch
import org.koin.compose.viewmodel.koinViewModel

object Routes {
    const val HOME = "home"

    const val CREATE_APP = "create_app"
    const val CREATE_MEDIA_APP = "create_media_app"
    const val CREATE_GALLERY_APP = "create_gallery_app"
    const val CREATE_HTML_APP = "create_html_app"
    const val CREATE_FRONTEND_APP = "create_frontend_app"
    const val CREATE_NODEJS_APP = "create_nodejs_app"
    const val CREATE_WORDPRESS_APP = "create_wordpress_app"
    const val CREATE_PHP_APP = "create_php_app"
    const val CREATE_PYTHON_APP = "create_python_app"
    const val CREATE_GO_APP = "create_go_app"
    const val CREATE_MULTI_WEB_APP = "create_multi_web_app"
    const val CREATE_OFFLINE_PACK = "create_offline_pack"
    const val LINUX_ENVIRONMENT = "linux_environment"

    const val EDIT_APP = "edit_app/{appId}"
    const val EDIT_WEB_APP = "edit_web_app/{appId}"
    const val EDIT_MEDIA_APP = "edit_media_app/{appId}"
    const val EDIT_GALLERY_APP = "edit_gallery_app/{appId}"
    const val EDIT_HTML_APP = "edit_html_app/{appId}"
    const val EDIT_FRONTEND_APP = "edit_frontend_app/{appId}"
    const val EDIT_NODEJS_APP = "edit_nodejs_app/{appId}"
    const val EDIT_PHP_APP = "edit_php_app/{appId}"
    const val EDIT_PYTHON_APP = "edit_python_app/{appId}"
    const val EDIT_GO_APP = "edit_go_app/{appId}"
    const val EDIT_MULTI_WEB_APP = "edit_multi_web_app/{appId}"

    const val APP_MODIFIER = "app_modifier"
    const val APP_MODIFIER_MODIFY = "app_modifier/modify/{packageName}"
    const val AI_SETTINGS = "ai_settings"
    const val AGENT = "agent"
    const val BROWSER_KERNEL = "browser_kernel"
    const val HOSTS_ADBLOCK = "hosts_adblock"
    const val PLUGINS = "plugins"
    const val PLUGIN_MARKET = "plugin_market"
    const val PLUGIN_MARKET_WITH_TAB = "plugin_market?initialTab={initialTab}"
    const val PLUGIN_EDITOR = "plugin_editor"
    const val PLUGIN_EDITOR_EDIT = "plugin_editor/{pluginId}"
    const val RUNTIME_DEPS = "runtime_deps"
    const val PORT_MANAGER = "port_manager"
    const val STATS = "stats"
    const val ABOUT = "about"
    const val SETTINGS = "settings"
    const val PLAY_STORE = "play_store?appId={appId}&autoStart={autoStart}"
    const val FILE_MANAGER = "file_manager"
    const val BUILD_APK = "build_apk/{appId}"

    fun playStore(appId: Long? = null, autoStart: Boolean = false): String {
        val id = appId?.toString() ?: ""
        return "play_store?appId=$id&autoStart=$autoStart"
    }

    fun buildApk(appId: Long) = "build_apk/$appId"
    fun pluginMarket(tab: Int = 0) = "plugin_market?initialTab=$tab"

    fun editApp(appId: Long) = "edit_app/$appId"
    fun editWebApp(appId: Long) = "edit_web_app/$appId"
    fun editMediaApp(appId: Long) = "edit_media_app/$appId"
    fun editGalleryApp(appId: Long) = "edit_gallery_app/$appId"
    fun editHtmlApp(appId: Long) = "edit_html_app/$appId"
    fun editFrontendApp(appId: Long) = "edit_frontend_app/$appId"
    fun editNodeJsApp(appId: Long) = "edit_nodejs_app/$appId"
    fun editPhpApp(appId: Long) = "edit_php_app/$appId"
    fun editPythonApp(appId: Long) = "edit_python_app/$appId"
    fun editGoApp(appId: Long) = "edit_go_app/$appId"
    fun editMultiWebApp(appId: Long) = "edit_multi_web_app/$appId"
    fun editPlugin(pluginId: String) = "plugin_editor/$pluginId"
    fun appModifierModify(packageName: String) = "app_modifier/modify/$packageName"
}

private fun Context.findHostActivity(): Activity? {
    var current = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}

/**
 * 稳定的逐级返回助手：
 * - 120ms 防连点保护，防止快速双击误弹多层或把根页面弹出造成空白屏；
 * - 不要求当前条目必须处于 RESUMED（修复从主进程桥接 Activity 返回时 `onActivityResult` 先于
 *   `onResume` 导致 `popBackStack` 被静默吞掉而卡在全屏空白页的根因）；
 * - 若已在根路由则平滑关闭当前窗口回到工具箱来源。
 */
private class BackNavigationGuard(
    private val navController: NavController,
    private val onExitRoot: () -> Unit,
) {
    private var lastPopAtMs: Long = 0L

    fun popOneStep(force: Boolean = false): Boolean {
        val now = SystemClock.uptimeMillis()
        if (!force && now - lastPopAtMs < 120L) return false
        if (navController.previousBackStackEntry != null) {
            lastPopAtMs = now
            return navController.popBackStack()
        }
        onExitRoot()
        return true
    }

    fun navigateSingleTop(route: String) {
        navController.navigate(route) {
            launchSingleTop = true
        }
    }
}

@Composable
private fun editorSave(
    navController: NavController,
    entry: NavBackStackEntry,
    backGuard: BackNavigationGuard,
): EditorSaveViewModel {
    val save = viewModel<EditorSaveViewModel>(viewModelStoreOwner = entry)
    val state by save.state.collectAsStateWithLifecycle()
    val saving = state as? EditorSaveState.Saving
    BackHandler(enabled = saving?.showProgress == true) {}
    LaunchedEffect(state) {
        if (state == EditorSaveState.Saved) {
            entry.lifecycle.withResumed {
                if (navController.currentBackStackEntry == entry) {
                    backGuard.popOneStep(force = true)
                }
            }
        }
    }
    if (saving?.showProgress == true) {
        WtaAlertDialog(
            onDismissRequest = {},
            title = Strings.saving,
            confirmButton = {},
            content = { WtaLoadingIndicator() },
            properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
        )
    }
    (state as? EditorSaveState.Failed)?.let { failure ->
        WtaAlertDialog(
            onDismissRequest = save::dismissError,
            title = Strings.saveFailed,
            text = failure.message.takeUnless { it == Strings.saveFailed },
            confirmButton = {
                TextButton(onClick = save::dismissError) { Text(Strings.close) }
            },
        )
    }
    return save
}

@Composable
fun AppNavigation(initialRoute: String = Routes.HOME) {
    val navController = rememberNavController()
    val viewModel: MainViewModel = koinViewModel()
    val context = LocalContext.current
    val previewScope = rememberCoroutineScope()
    val backGuard = remember(navController, context) {
        BackNavigationGuard(
            navController = navController,
            onExitRoot = { context.findHostActivity()?.finish() },
        )
    }

    var consumedInitialRoute by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(initialRoute) {
        val target = initialRoute.trim()
        if (target.isNotBlank() && target != Routes.HOME && consumedInitialRoute != target) {
            consumedInitialRoute = target
            runCatching { backGuard.navigateSingleTop(target) }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        NavHost(
            navController = navController,
            startDestination = Routes.HOME,
            modifier = Modifier.fillMaxSize(),
            enterTransition = com.webtoapp.ui.animation.pageEnterTransition,
            exitTransition = com.webtoapp.ui.animation.pageExitTransition,
            popEnterTransition = com.webtoapp.ui.animation.pagePopEnterTransition,
            popExitTransition = com.webtoapp.ui.animation.pagePopExitTransition,
        ) {
            composable(Routes.HOME) {
                HomeScreen(
                    viewModel = viewModel,
                    onCreateApp = {
                        viewModel.createNewApp()
                        backGuard.navigateSingleTop(Routes.CREATE_APP)
                    },
                    onCreateMediaApp = { backGuard.navigateSingleTop(Routes.CREATE_MEDIA_APP) },
                    onCreateGalleryApp = { backGuard.navigateSingleTop(Routes.CREATE_GALLERY_APP) },
                    onCreateHtmlApp = { backGuard.navigateSingleTop(Routes.CREATE_HTML_APP) },
                    onCreateFrontendApp = { backGuard.navigateSingleTop(Routes.CREATE_FRONTEND_APP) },
                    onCreateNodeJsApp = { backGuard.navigateSingleTop(Routes.CREATE_NODEJS_APP) },
                    onCreateWordPressApp = { backGuard.navigateSingleTop(Routes.CREATE_WORDPRESS_APP) },
                    onCreatePhpApp = { backGuard.navigateSingleTop(Routes.CREATE_PHP_APP) },
                    onCreatePythonApp = { backGuard.navigateSingleTop(Routes.CREATE_PYTHON_APP) },
                    onCreateGoApp = { backGuard.navigateSingleTop(Routes.CREATE_GO_APP) },
                    onCreateMultiWebApp = { backGuard.navigateSingleTop(Routes.CREATE_MULTI_WEB_APP) },
                    onCreateOfflinePack = { backGuard.navigateSingleTop(Routes.CREATE_OFFLINE_PACK) },
                    onEditApp = { webApp ->
                        viewModel.editApp(webApp)
                        backGuard.navigateSingleTop(Routes.editApp(webApp.id))
                    },
                    onEditAppCore = { webApp ->
                        when (webApp.appType) {
                            AppType.WEB -> {
                                viewModel.editApp(webApp)
                                backGuard.navigateSingleTop(Routes.editWebApp(webApp.id))
                            }
                            AppType.IMAGE,
                            AppType.VIDEO -> backGuard.navigateSingleTop(Routes.editMediaApp(webApp.id))
                            AppType.GALLERY -> backGuard.navigateSingleTop(Routes.editGalleryApp(webApp.id))
                            AppType.HTML -> backGuard.navigateSingleTop(Routes.editHtmlApp(webApp.id))
                            AppType.FRONTEND -> backGuard.navigateSingleTop(Routes.editFrontendApp(webApp.id))
                            AppType.NODEJS_APP -> backGuard.navigateSingleTop(Routes.editNodeJsApp(webApp.id))
                            AppType.WORDPRESS -> {
                                viewModel.editApp(webApp)
                                backGuard.navigateSingleTop(Routes.editApp(webApp.id))
                            }
                            AppType.PHP_APP -> backGuard.navigateSingleTop(Routes.editPhpApp(webApp.id))
                            AppType.PYTHON_APP -> backGuard.navigateSingleTop(Routes.editPythonApp(webApp.id))
                            AppType.GO_APP -> backGuard.navigateSingleTop(Routes.editGoApp(webApp.id))
                            AppType.MULTI_WEB -> backGuard.navigateSingleTop(Routes.editMultiWebApp(webApp.id))
                        }
                    },
                    onPreviewApp = { summary ->
                        if (!AdvancedAppTypes.isUsable(context, summary.appType)) {
                            Toast.makeText(context, Strings.advancedFeaturesOff, Toast.LENGTH_SHORT).show()
                        } else {
                            when (summary.appType) {
                                AppType.GALLERY -> previewScope.launch {
                                    val config = viewModel.getWebApp(summary.id)?.galleryConfig ?: return@launch
                                    GalleryPlayerActivity.launch(context, config, 0, summary.id)
                                }
                                AppType.IMAGE, AppType.VIDEO -> previewScope.launch {
                                    val app = viewModel.getWebApp(summary.id) ?: return@launch
                                    MediaAppActivity.startForPreview(context, app)
                                }
                                else -> WebViewActivity.start(context, summary.id)
                            }
                        }
                    },
                    onOpenAppModifier = { backGuard.navigateSingleTop(Routes.APP_MODIFIER) },
                    onOpenAiSettings = { WebToAppDesign.openAiChat(context = context) },
                    onOpenAgent = { WebToAppDesign.openAiChat(context = context) },
                    onOpenPlugins = { backGuard.navigateSingleTop(Routes.PLUGINS) },
                    onOpenLinuxEnvironment = { backGuard.navigateSingleTop(Routes.LINUX_ENVIRONMENT) },
                    onOpenBrowserKernel = { backGuard.navigateSingleTop(Routes.BROWSER_KERNEL) },
                    onOpenHostsAdBlock = { backGuard.navigateSingleTop(Routes.HOSTS_ADBLOCK) },
                    onOpenRuntimeDeps = { backGuard.navigateSingleTop(Routes.RUNTIME_DEPS) },
                    onOpenPortManager = { backGuard.navigateSingleTop(Routes.PORT_MANAGER) },
                    onOpenStats = { backGuard.navigateSingleTop(Routes.STATS) },
                    onOpenAbout = { WebToAppDesign.openOpenSourceLicenses(context) },
                    onOpenSettings = { backGuard.navigateSingleTop(Routes.SETTINGS) },
                    onOpenPlayStore = { backGuard.navigateSingleTop(Routes.playStore()) },
                    onExportAabForApp = { appId ->
                        backGuard.navigateSingleTop(Routes.playStore(appId = appId, autoStart = true))
                    },
                    onOpenFileManager = { backGuard.navigateSingleTop(Routes.FILE_MANAGER) },
                    onBuildApk = { appId -> backGuard.navigateSingleTop(Routes.buildApk(appId)) },
                )
            }

            composable(Routes.STATS) {
                val statsRepository: com.webtoapp.core.stats.AppStatsRepository =
                    org.koin.java.KoinJavaComponent.get(com.webtoapp.core.stats.AppStatsRepository::class.java)
                val healthMonitor: com.webtoapp.core.stats.AppHealthMonitor =
                    org.koin.java.KoinJavaComponent.get(com.webtoapp.core.stats.AppHealthMonitor::class.java)
                val statsScope = rememberCoroutineScope()

                val apps by viewModel.webApps.collectAsStateWithLifecycle()
                val allStats by statsRepository.allStats.collectAsState(initial = emptyList())
                val healthRecords by healthMonitor.allHealthRecords.collectAsState(initial = emptyList())
                val overallStats = remember { mutableStateOf(com.webtoapp.core.stats.OverallStats()) }

                LaunchedEffect(Unit) {
                    overallStats.value = statsRepository.getOverallStats()
                }

                StatsScreen(
                    apps = apps,
                    allStats = allStats,
                    healthRecords = healthRecords,
                    overallStats = overallStats.value,
                    onBack = { backGuard.popOneStep() },
                    onCheckHealth = { app ->
                        statsScope.launch { healthMonitor.checkUrl(app.id, app.url) }
                    },
                    onCheckAllHealth = {
                        statsScope.launch {
                            healthMonitor.checkApps(apps)
                            overallStats.value = statsRepository.getOverallStats()
                        }
                    },
                    onClearAllStats = {
                        statsRepository.clearAllStats()
                        overallStats.value = statsRepository.getOverallStats()
                    },
                    onRefreshOverall = {
                        overallStats.value = statsRepository.getOverallStats()
                    },
                )
            }

            composable(Routes.CREATE_APP) {
                CreateAppScreen(
                    viewModel = viewModel,
                    isEdit = false,
                    onBack = { backGuard.popOneStep() },
                    onSaved = { backGuard.popOneStep(force = true) },
                    onOpenBrowserKernel = { backGuard.navigateSingleTop(Routes.BROWSER_KERNEL) },
                )
            }

            composable(Routes.CREATE_MEDIA_APP) { backStackEntry ->
                val save = editorSave(navController, backStackEntry, backGuard)
                CreateMediaAppScreen(
                    onBack = { if (!save.isSaving) backGuard.popOneStep() },
                    onCreated = { name, appType, mediaUri, mediaConfig, iconUri, themeType ->
                        save.submit {
                            viewModel.saveMediaApp(name, appType, mediaUri, mediaConfig, iconUri, themeType)
                        }
                    },
                )
            }

            composable(Routes.CREATE_GALLERY_APP) { backStackEntry ->
                val save = editorSave(navController, backStackEntry, backGuard)
                CreateGalleryAppScreenV2(
                    onBack = { if (!save.isSaving) backGuard.popOneStep() },
                    onCreated = { name, galleryConfig, iconUri, themeType, onFinished ->
                        save.submit(onFinished = onFinished) {
                            viewModel.saveGalleryApp(name, galleryConfig, iconUri, themeType)
                        }
                    },
                )
            }

            composable(
                route = "${Routes.CREATE_HTML_APP}?importDir={importDir}&projectName={projectName}",
                arguments = listOf(
                    navArgument("importDir") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    },
                    navArgument("projectName") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    },
                ),
            ) { backStackEntry ->
                val save = editorSave(navController, backStackEntry, backGuard)
                val importDir = backStackEntry.arguments?.getString("importDir")?.let {
                    runCatching { java.net.URLDecoder.decode(it, "UTF-8") }.getOrNull()
                }
                val projectName = backStackEntry.arguments?.getString("projectName")?.let {
                    runCatching { java.net.URLDecoder.decode(it, "UTF-8") }.getOrNull()
                }
                CreateHtmlAppScreen(
                    onBack = { if (!save.isSaving) backGuard.popOneStep() },
                    onCreated = { name, htmlConfig, iconUri, themeType ->
                        save.submit {
                            viewModel.saveHtmlApp(name, htmlConfig, iconUri, themeType)
                        }
                    },
                    onZipCreated = {
                        name: String,
                        extractedDir: String,
                        entryFile: String,
                        iconUri: Uri?,
                        enableJs: Boolean,
                        enableStorage: Boolean,
                        loadMode: HtmlLoadMode,
                        port: Int,
                        portConflictMode: com.webtoapp.data.model.PortConflictMode ->
                        save.submit {
                            viewModel.saveZipHtmlApp(
                                name = name,
                                extractedDir = extractedDir,
                                entryFile = entryFile,
                                iconUri = iconUri,
                                enableJavaScript = enableJs,
                                enableLocalStorage = enableStorage,
                                loadMode = loadMode,
                                port = port,
                                portConflictMode = portConflictMode,
                            )
                        }
                    },
                    importDir = importDir,
                    importProjectName = projectName,
                )
            }

            composable(Routes.CREATE_FRONTEND_APP) { backStackEntry ->
                val save = editorSave(navController, backStackEntry, backGuard)
                CreateFrontendAppScreen(
                    onBack = { if (!save.isSaving) backGuard.popOneStep() },
                    onCreated = { name, outputPath, iconUri, framework ->
                        save.submit {
                            viewModel.saveFrontendApp(
                                name = name,
                                outputPath = outputPath,
                                iconUri = iconUri,
                                framework = framework.name,
                            )
                        }
                    },
                    onNavigateToLinuxEnv = { backGuard.navigateSingleTop(Routes.LINUX_ENVIRONMENT) },
                )
            }

            composable(Routes.CREATE_WORDPRESS_APP) { backStackEntry ->
                val save = editorSave(navController, backStackEntry, backGuard)
                CreateWordPressAppScreen(
                    onBack = { if (!save.isSaving) backGuard.popOneStep() },
                    onCreated = { name, wordpressConfig, iconUri, themeType ->
                        save.submit {
                            viewModel.saveWordPressApp(name, wordpressConfig, iconUri, themeType)
                        }
                    },
                )
            }

            composable(Routes.CREATE_NODEJS_APP) { backStackEntry ->
                val save = editorSave(navController, backStackEntry, backGuard)
                CreateNodeJsAppScreen(
                    onBack = { if (!save.isSaving) backGuard.popOneStep() },
                    onCreated = { name, nodejsConfig, iconUri, themeType ->
                        save.submit {
                            viewModel.saveNodeJsApp(name, nodejsConfig, iconUri, themeType)
                        }
                    },
                    onOpenLinuxEnv = { backGuard.navigateSingleTop(Routes.LINUX_ENVIRONMENT) },
                )
            }

            composable(Routes.CREATE_PHP_APP) { backStackEntry ->
                val save = editorSave(navController, backStackEntry, backGuard)
                CreatePhpAppScreen(
                    onBack = { if (!save.isSaving) backGuard.popOneStep() },
                    onCreated = { name, phpAppConfig, iconUri, themeType ->
                        save.submit {
                            viewModel.savePhpApp(name, phpAppConfig, iconUri, themeType)
                        }
                    },
                    onOpenLinuxEnv = { backGuard.navigateSingleTop(Routes.LINUX_ENVIRONMENT) },
                )
            }

            composable(Routes.CREATE_PYTHON_APP) { backStackEntry ->
                val save = editorSave(navController, backStackEntry, backGuard)
                CreatePythonAppScreen(
                    onBack = { if (!save.isSaving) backGuard.popOneStep() },
                    onCreated = { name, pythonAppConfig, iconUri, themeType ->
                        save.submit {
                            viewModel.savePythonApp(name, pythonAppConfig, iconUri, themeType)
                        }
                    },
                    onOpenLinuxEnv = { backGuard.navigateSingleTop(Routes.LINUX_ENVIRONMENT) },
                )
            }

            composable(Routes.CREATE_GO_APP) { backStackEntry ->
                val save = editorSave(navController, backStackEntry, backGuard)
                CreateGoAppScreen(
                    onBack = { if (!save.isSaving) backGuard.popOneStep() },
                    onCreated = { name, goAppConfig, iconUri, themeType ->
                        save.submit {
                            viewModel.saveGoApp(name, goAppConfig, iconUri, themeType)
                        }
                    },
                )
            }

            composable(
                route = Routes.EDIT_PHP_APP,
                arguments = listOf(navArgument("appId") { type = NavType.LongType }),
            ) { backStackEntry ->
                val save = editorSave(navController, backStackEntry, backGuard)
                val appId = backStackEntry.arguments?.getLong("appId") ?: 0L
                CreatePhpAppScreen(
                    existingAppId = appId,
                    onBack = { if (!save.isSaving) backGuard.popOneStep() },
                    onCreated = { name, phpAppConfig, iconUri, themeType ->
                        save.submit {
                            viewModel.updatePhpApp(appId, name, phpAppConfig, iconUri, themeType)
                        }
                    },
                    onOpenLinuxEnv = { backGuard.navigateSingleTop(Routes.LINUX_ENVIRONMENT) },
                )
            }

            composable(
                route = Routes.EDIT_PYTHON_APP,
                arguments = listOf(navArgument("appId") { type = NavType.LongType }),
            ) { backStackEntry ->
                val save = editorSave(navController, backStackEntry, backGuard)
                val appId = backStackEntry.arguments?.getLong("appId") ?: 0L
                CreatePythonAppScreen(
                    existingAppId = appId,
                    onBack = { if (!save.isSaving) backGuard.popOneStep() },
                    onCreated = { name, pythonAppConfig, iconUri, themeType ->
                        save.submit {
                            viewModel.updatePythonApp(appId, name, pythonAppConfig, iconUri, themeType)
                        }
                    },
                    onOpenLinuxEnv = { backGuard.navigateSingleTop(Routes.LINUX_ENVIRONMENT) },
                )
            }

            composable(
                route = Routes.EDIT_GO_APP,
                arguments = listOf(navArgument("appId") { type = NavType.LongType }),
            ) { backStackEntry ->
                val save = editorSave(navController, backStackEntry, backGuard)
                val appId = backStackEntry.arguments?.getLong("appId") ?: 0L
                CreateGoAppScreen(
                    existingAppId = appId,
                    onBack = { if (!save.isSaving) backGuard.popOneStep() },
                    onCreated = { name, goAppConfig, iconUri, themeType ->
                        save.submit {
                            viewModel.updateGoApp(appId, name, goAppConfig, iconUri, themeType)
                        }
                    },
                )
            }

            composable(Routes.CREATE_MULTI_WEB_APP) { backStackEntry ->
                val save = editorSave(navController, backStackEntry, backGuard)
                CreateMultiWebAppScreen(
                    onBack = { if (!save.isSaving) backGuard.popOneStep() },
                    onCreated = { name, multiWebConfig, iconUri, injectScripts, themeType, pluginsEnabled, pluginIds, preserveIconShape, nativeLaunchSceneJson ->
                        save.submit {
                            viewModel.saveMultiWebApp(
                                name, multiWebConfig, iconUri, injectScripts, themeType,
                                pluginsEnabled, pluginIds.toList(), preserveIconShape, nativeLaunchSceneJson,
                            )
                        }
                    },
                )
            }

            composable(
                route = Routes.EDIT_MULTI_WEB_APP,
                arguments = listOf(navArgument("appId") { type = NavType.LongType }),
            ) { backStackEntry ->
                val save = editorSave(navController, backStackEntry, backGuard)
                val appId = backStackEntry.arguments?.getLong("appId") ?: 0L
                CreateMultiWebAppScreen(
                    existingAppId = appId,
                    onBack = { if (!save.isSaving) backGuard.popOneStep() },
                    onCreated = { name, multiWebConfig, iconUri, injectScripts, themeType, pluginsEnabled, pluginIds, preserveIconShape, nativeLaunchSceneJson ->
                        save.submit {
                            viewModel.updateMultiWebApp(
                                appId, name, multiWebConfig, iconUri, injectScripts, themeType,
                                pluginsEnabled, pluginIds.toList(), preserveIconShape, nativeLaunchSceneJson,
                            )
                        }
                    },
                )
            }

            composable(Routes.CREATE_OFFLINE_PACK) { backStackEntry ->
                val save = editorSave(navController, backStackEntry, backGuard)
                val draft = viewModel<OfflinePackDraftViewModel>(viewModelStoreOwner = backStackEntry)
                val state by draft.state.collectAsStateWithLifecycle()
                CreateOfflinePackScreen(
                    state = state,
                    onBack = { if (!save.isSaving) backGuard.popOneStep() },
                    onStartScrape = draft::prepare,
                    onClosePreview = { if (!save.isSaving) draft.discard() },
                    onDismissError = draft::discard,
                    onSavePack = { pack ->
                        if (draft.beginSaving()) {
                            val accepted = save.submit(onFinished = draft::finishSaving) {
                                viewModel.saveOfflinePack(pack)
                            }
                            if (!accepted) draft.finishSaving(false)
                        }
                    },
                )
            }

            composable(Routes.LINUX_ENVIRONMENT) {
                LinuxEnvironmentScreen(onBack = { backGuard.popOneStep() })
            }

            composable(
                route = Routes.EDIT_APP,
                arguments = listOf(navArgument("appId") { type = NavType.LongType }),
            ) {
                CreateAppScreen(
                    viewModel = viewModel,
                    isEdit = true,
                    onBack = { backGuard.popOneStep() },
                    onSaved = { backGuard.popOneStep(force = true) },
                    onOpenBrowserKernel = { backGuard.navigateSingleTop(Routes.BROWSER_KERNEL) },
                )
            }

            composable(
                route = Routes.EDIT_WEB_APP,
                arguments = listOf(navArgument("appId") { type = NavType.LongType }),
            ) {
                CreateAppScreen(
                    viewModel = viewModel,
                    isEdit = true,
                    onBack = { backGuard.popOneStep() },
                    onSaved = { backGuard.popOneStep(force = true) },
                    onOpenBrowserKernel = { backGuard.navigateSingleTop(Routes.BROWSER_KERNEL) },
                )
            }

            composable(
                route = Routes.EDIT_MEDIA_APP,
                arguments = listOf(navArgument("appId") { type = NavType.LongType }),
            ) { backStackEntry ->
                val save = editorSave(navController, backStackEntry, backGuard)
                val appId = backStackEntry.arguments?.getLong("appId") ?: 0L
                CreateMediaAppScreen(
                    existingAppId = appId,
                    onBack = { if (!save.isSaving) backGuard.popOneStep() },
                    onCreated = { name, appType, mediaUri, mediaConfig, iconUri, themeType ->
                        save.submit {
                            viewModel.updateMediaApp(appId, name, appType, mediaUri, mediaConfig, iconUri, themeType)
                        }
                    },
                )
            }

            composable(
                route = Routes.EDIT_GALLERY_APP,
                arguments = listOf(navArgument("appId") { type = NavType.LongType }),
            ) { backStackEntry ->
                val save = editorSave(navController, backStackEntry, backGuard)
                val appId = backStackEntry.arguments?.getLong("appId") ?: 0L
                CreateGalleryAppScreenV2(
                    existingAppId = appId,
                    onBack = { if (!save.isSaving) backGuard.popOneStep() },
                    onCreated = { name, galleryConfig, iconUri, themeType, onFinished ->
                        save.submit(onFinished = onFinished) {
                            viewModel.updateGalleryApp(appId, name, galleryConfig, iconUri, themeType)
                        }
                    },
                )
            }

            composable(
                route = Routes.EDIT_HTML_APP,
                arguments = listOf(navArgument("appId") { type = NavType.LongType }),
            ) { backStackEntry ->
                val save = editorSave(navController, backStackEntry, backGuard)
                val appId = backStackEntry.arguments?.getLong("appId") ?: 0L
                CreateHtmlAppScreen(
                    existingAppId = appId,
                    onBack = { if (!save.isSaving) backGuard.popOneStep() },
                    onCreated = { name, htmlConfig, iconUri, themeType ->
                        save.submit {
                            viewModel.updateHtmlApp(appId, name, htmlConfig, iconUri, themeType)
                        }
                    },
                    onZipCreated = { name, extractedDir, entryFile, iconUri, enableJs, enableStorage, loadMode, port, portConflictMode ->
                        save.submit {
                            viewModel.updateZipHtmlApp(
                                appId = appId,
                                name = name,
                                extractedDir = extractedDir,
                                entryFile = entryFile,
                                iconUri = iconUri,
                                enableJavaScript = enableJs,
                                enableLocalStorage = enableStorage,
                                loadMode = loadMode,
                                port = port,
                                portConflictMode = portConflictMode,
                            )
                        }
                    },
                )
            }

            composable(
                route = Routes.EDIT_FRONTEND_APP,
                arguments = listOf(navArgument("appId") { type = NavType.LongType }),
            ) { backStackEntry ->
                val save = editorSave(navController, backStackEntry, backGuard)
                val appId = backStackEntry.arguments?.getLong("appId") ?: 0L
                CreateFrontendAppScreen(
                    existingAppId = appId,
                    onBack = { if (!save.isSaving) backGuard.popOneStep() },
                    onCreated = { name, outputPath, iconUri, framework ->
                        save.submit {
                            viewModel.updateFrontendApp(appId, name, outputPath, iconUri, framework.name)
                        }
                    },
                    onNavigateToLinuxEnv = { backGuard.navigateSingleTop(Routes.LINUX_ENVIRONMENT) },
                )
            }

            composable(
                route = Routes.EDIT_NODEJS_APP,
                arguments = listOf(navArgument("appId") { type = NavType.LongType }),
            ) { backStackEntry ->
                val save = editorSave(navController, backStackEntry, backGuard)
                val appId = backStackEntry.arguments?.getLong("appId") ?: 0L
                CreateNodeJsAppScreen(
                    existingAppId = appId,
                    onBack = { if (!save.isSaving) backGuard.popOneStep() },
                    onCreated = { name, nodejsConfig, iconUri, themeType ->
                        save.submit {
                            viewModel.updateNodeJsApp(appId, name, nodejsConfig, iconUri, themeType)
                        }
                    },
                    onOpenLinuxEnv = { backGuard.navigateSingleTop(Routes.LINUX_ENVIRONMENT) },
                )
            }

            composable(Routes.APP_MODIFIER) {
                AppModifierScreen(
                    onBack = { backGuard.popOneStep() },
                    onSelectApp = { packageName ->
                        backGuard.navigateSingleTop(Routes.appModifierModify(packageName))
                    },
                )
            }

            composable(
                route = Routes.APP_MODIFIER_MODIFY,
                arguments = listOf(navArgument("packageName") { type = NavType.StringType }),
            ) { backStackEntry ->
                val packageName = backStackEntry.arguments?.getString("packageName").orEmpty()
                AppModifyFullScreen(
                    packageName = packageName,
                    onBack = { backGuard.popOneStep() },
                )
            }

            composable(
                route = "${Routes.AI_SETTINGS}?addModel={addModel}",
                arguments = listOf(
                    navArgument("addModel") {
                        type = NavType.BoolType
                        defaultValue = false
                    },
                ),
            ) { entry ->
                AiSettingsScreen(
                    onBack = { backGuard.popOneStep(force = true) },
                    startAddingModel = entry.arguments?.getBoolean("addModel") == true,
                )
            }

            composable(Routes.AGENT) {
                LaunchedEffect(Unit) {
                    WebToAppDesign.openAiChat(context = context)
                    backGuard.popOneStep(force = true)
                }
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background))
            }

            composable(Routes.BROWSER_KERNEL) {
                BrowserKernelScreen(onBack = { backGuard.popOneStep() })
            }

            composable(Routes.HOSTS_ADBLOCK) {
                HostsAdBlockScreen(onBack = { backGuard.popOneStep() })
            }

            composable(Routes.RUNTIME_DEPS) {
                RuntimeDepsScreen(onBack = { backGuard.popOneStep() })
            }

            composable(Routes.PORT_MANAGER) {
                PortManagerScreen(onBack = { backGuard.popOneStep() })
            }

            composable(
                route = Routes.PLAY_STORE,
                arguments = listOf(
                    navArgument("appId") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = ""
                    },
                    navArgument("autoStart") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = "false"
                    },
                ),
            ) { backStackEntry ->
                val rawAppId = backStackEntry.arguments?.getString("appId").orEmpty()
                val initialAppId = rawAppId.toLongOrNull()
                val autoStart = backStackEntry.arguments?.getString("autoStart")?.equals("true", ignoreCase = true) == true
                PlayStoreScreen(
                    onBack = { backGuard.popOneStep() },
                    initialAppId = initialAppId,
                    autoStartExport = autoStart,
                    viewModel = viewModel,
                )
            }

            composable(Routes.FILE_MANAGER) {
                FileManagerScreen(onBack = { backGuard.popOneStep() })
            }

            composable(
                route = Routes.BUILD_APK,
                arguments = listOf(navArgument("appId") { type = NavType.LongType }),
            ) { backStackEntry ->
                val appId = backStackEntry.arguments?.getLong("appId") ?: 0L
                BuildApkScreen(
                    appId = appId,
                    onBack = { backGuard.popOneStep() },
                    onExportAab = { id ->
                        backGuard.navigateSingleTop(Routes.playStore(appId = id, autoStart = true))
                    },
                )
            }

            composable(Routes.ABOUT) {
                AboutScreen(onBack = { backGuard.popOneStep(force = true) })
            }

            composable(Routes.SETTINGS) {
                SettingsScreen(onBack = { backGuard.popOneStep(force = true) })
            }

            composable(Routes.PLUGINS) {
                PluginManagerScreen(
                    onNavigateBack = { backGuard.popOneStep() },
                    onNavigateToEditor = { pluginId ->
                        if (pluginId == null) {
                            backGuard.navigateSingleTop(Routes.PLUGIN_EDITOR)
                        } else {
                            backGuard.navigateSingleTop(Routes.editPlugin(pluginId))
                        }
                    },
                    onNavigateToMarket = { backGuard.navigateSingleTop(Routes.pluginMarket(0)) },
                )
            }

            composable(
                route = "${Routes.PLUGIN_MARKET}?initialTab={initialTab}",
                arguments = listOf(
                    navArgument("initialTab") {
                        type = NavType.StringType
                        defaultValue = "0"
                        nullable = true
                    },
                ),
            ) { backStackEntry ->
                val rawTab = backStackEntry.arguments?.getString("initialTab") ?: "0"
                val initialTab = rawTab.toIntOrNull() ?: 0
                ModuleMarketScreen(
                    onNavigateBack = { backGuard.popOneStep() },
                    initialTab = initialTab,
                    onOpenHostsAdBlock = { backGuard.navigateSingleTop(Routes.HOSTS_ADBLOCK) },
                )
            }

            composable(Routes.PLUGIN_EDITOR) {
                PluginEditorScreen(
                    pluginId = null,
                    onNavigateBack = { backGuard.popOneStep() },
                )
            }

            composable(
                route = Routes.PLUGIN_EDITOR_EDIT,
                arguments = listOf(navArgument("pluginId") { type = NavType.StringType }),
            ) { backStackEntry ->
                val pluginId = backStackEntry.arguments?.getString("pluginId")
                PluginEditorScreen(
                    pluginId = pluginId,
                    onNavigateBack = { backGuard.popOneStep() },
                )
            }
        }
    }
}
