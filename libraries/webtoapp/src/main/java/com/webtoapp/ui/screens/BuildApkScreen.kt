package com.webtoapp.ui.screens

import android.content.Intent
import android.text.format.Formatter
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.webtoapp.WebToAppApplication
import com.webtoapp.core.apkbuilder.ApkBuilder
import com.webtoapp.core.apkbuilder.ApkInstaller
import com.webtoapp.core.apkbuilder.BuildHistoryEntry
import com.webtoapp.core.apkbuilder.BuildHistoryReader
import com.webtoapp.core.apkbuilder.GodotAndroidExport
import com.webtoapp.core.engine.EngineType
import com.webtoapp.core.engine.download.EngineFileManager
import com.webtoapp.core.engine.download.GeckoEngineDownloader
import com.webtoapp.core.i18n.Strings
import com.webtoapp.core.privacy.IsolationConfig
import com.webtoapp.core.shell.GodotAndroidRuntime
import com.webtoapp.data.model.ApkEncryptionConfig
import com.webtoapp.data.model.ApkExportConfig
import com.webtoapp.data.model.AppType
import com.webtoapp.data.model.BackgroundRunExportConfig
import com.webtoapp.data.model.NotificationExportConfig
import com.webtoapp.data.model.WebApp
import com.webtoapp.data.model.withRuntimePermissionsSyncedFromFeatures
import com.webtoapp.data.repository.WebAppRepository
import com.webtoapp.embedded.AppStudioArtifacts
import com.webtoapp.embedded.AppStudioOperations
import com.webtoapp.embedded.BuildSessionPhase
import com.webtoapp.embedded.WebToAppBuildSessionManager
import com.webtoapp.embedded.WebToAppDesign
import com.webtoapp.ui.components.AppIconImage
import com.webtoapp.ui.components.AppIconStyleSelector
import com.webtoapp.ui.components.BackgroundRunConfigCard
import com.webtoapp.ui.components.EncryptionConfigCard
import com.webtoapp.ui.components.InstallPermissionDialog
import com.webtoapp.ui.components.IsolationConfigCard
import com.webtoapp.ui.components.NotificationConfigCard
import com.webtoapp.ui.design.WtaAlertDialog
import com.webtoapp.ui.design.WtaCard
import com.webtoapp.ui.design.WtaCardTone
import com.webtoapp.ui.design.WtaLoadingState
import com.webtoapp.ui.design.WtaRadius
import com.webtoapp.ui.design.WtaScreen
import com.webtoapp.ui.design.WtaSettingRow
import com.webtoapp.ui.design.WtaSpacing
import com.webtoapp.ui.design.WtaSwitch
import com.webtoapp.ui.theme.ifDescriptionsShown
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private sealed interface BuildProjectLoadState {
    data object Loading : BuildProjectLoadState
    data object NotFound : BuildProjectLoadState
    data class Ready(val webApp: WebApp) : BuildProjectLoadState
}

/**
 * 全新重构的 Kiyori 风格 APK 构建工作台：
 * - 显式区分 Loading / NotFound / Ready，彻底消除无效项目 ID 无限转圈；
 * - 接入进程级唯一 `WebToAppBuildSessionManager`，支持真实取消、旋转与离开后重入观察；
 * - 统一系统返回、顶栏返回与侧滑返回约束（构建中禁侧滑，弹窗确认“后台继续 / 取消构建 / 留在此页”）；
 * - 统一“安装 / 保存到 Kiyori 导出目录 / 分享 / AAB / Windows 直接交接”结果入口。
 */
@Composable
fun BuildApkScreen(
    appId: Long,
    onBack: () -> Unit,
    onExportAab: (Long) -> Unit = {},
) {
    val repository = remember { WebToAppApplication.repository }
    val loadState by remember(appId, repository) {
        repository.getWebAppById(appId).map { app ->
            if (app == null) BuildProjectLoadState.NotFound else BuildProjectLoadState.Ready(app)
        }
    }.collectAsStateWithLifecycle(initialValue = BuildProjectLoadState.Loading)

    when (val state = loadState) {
        BuildProjectLoadState.Loading -> {
            WtaScreen(title = Strings.buildDialogTitle, onBack = onBack) { _ ->
                WtaLoadingState()
            }
        }
        BuildProjectLoadState.NotFound -> {
            WtaScreen(title = Strings.buildDialogTitle, onBack = onBack) { _ ->
                Column(
                    modifier = Modifier.fillMaxSize().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ErrorOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(44.dp),
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "未找到该项目",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "该项目可能已被删除或标识无效，请返回项目列表重新选择。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(18.dp))
                    Button(
                        onClick = onBack,
                        shape = RoundedCornerShape(WtaRadius.Control),
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text("返回项目列表")
                    }
                }
            }
        }
        is BuildProjectLoadState.Ready -> {
            BuildApkContent(
                webApp = state.webApp,
                onBack = onBack,
                onExportAab = { onExportAab(state.webApp.id) },
            )
        }
    }
}

@Composable
private fun BuildApkContent(
    webApp: WebApp,
    onBack: () -> Unit,
    onExportAab: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repository = remember { WebToAppApplication.repository }
    val snackbarHostState = remember { SnackbarHostState() }

    val allSessions by WebToAppBuildSessionManager.sessions.collectAsStateWithLifecycle()
    val session = allSessions[webApp.id]
    val isBuilding = session?.isActive == true
    val isCancelling = session?.phase == BuildSessionPhase.CANCELLING

    var androidTvMode by remember(webApp.id) { mutableStateOf(webApp.apkExportConfig?.androidTvMode == true) }
    var forceFullRebuild by remember(webApp.id) { mutableStateOf(webApp.apkExportConfig?.forceFullRebuild ?: false) }
    var preserveIconShape by remember(webApp.id) { mutableStateOf(webApp.apkExportConfig?.preserveIconShape == true) }
    var encryptionConfig by remember(webApp.id) {
        mutableStateOf(webApp.apkExportConfig?.encryptionConfig ?: ApkEncryptionConfig())
    }
    var isolationConfig by remember(webApp.id) {
        mutableStateOf(resolveBuildIsolationDefault(webApp.apkExportConfig?.isolationConfig))
    }
    var backgroundRunEnabled by remember(webApp.id) {
        mutableStateOf(webApp.apkExportConfig?.backgroundRunEnabled ?: false)
    }
    var backgroundRunConfig by remember(webApp.id) {
        mutableStateOf(webApp.apkExportConfig?.backgroundRunConfig ?: BackgroundRunExportConfig())
    }
    var notificationEnabled by remember(webApp.id) {
        mutableStateOf(webApp.apkExportConfig?.notificationEnabled ?: false)
    }
    var notificationConfig by remember(webApp.id) {
        mutableStateOf(webApp.apkExportConfig?.notificationConfig ?: NotificationExportConfig())
    }
    var selectedEngineType by remember(webApp.id) {
        val savedEngine = webApp.apkExportConfig?.engineType.orEmpty()
        mutableStateOf(
            if (webApp.appType == AppType.FRONTEND && savedEngine == GodotAndroidRuntime.engineType) {
                savedEngine
            } else {
                EngineType.fromString(savedEngine).availableForDistribution().name
            },
        )
    }
    var perAppSigningEnabled by remember(webApp.id) {
        mutableStateOf(webApp.apkExportConfig?.perAppSigningEnabled ?: false)
    }
    var saepEnabled by remember(webApp.id) {
        mutableStateOf(webApp.apkExportConfig?.saepEnabled ?: false)
    }
    var showAdvancedOptions by remember(webApp.id) { mutableStateOf(false) }

    val resolvedPackageName = remember(webApp) { ApkBuilder.resolvePackageName(webApp) }
    val buildHistoryReader = remember(context) { BuildHistoryReader(context) }
    var historyTick by remember(webApp.id) { mutableIntStateOf(0) }
    var buildHistory by remember(webApp.id) { mutableStateOf<List<BuildHistoryEntry>>(emptyList()) }
    var historyExpanded by remember(webApp.id) { mutableStateOf(false) }
    var entryPendingDelete by remember { mutableStateOf<BuildHistoryEntry?>(null) }
    var showCleanupBuildsDialog by remember { mutableStateOf(false) }
    var cleanupKeepCount by remember { mutableIntStateOf(3) }
    var showLeaveDuringBuildDialog by remember { mutableStateOf(false) }
    var showInstallPermissionDialog by remember { mutableStateOf(false) }
    var exportingToPublic by remember { mutableStateOf(false) }
    var failureDialogDismissedGen by remember(webApp.id) { mutableLongStateOf(-1L) }
    val clipboardManager = LocalClipboardManager.current
    val publicExportDir = remember(context) { WebToAppDesign.publicExportDirPath(context) }

    LaunchedEffect(session?.phase, session?.generation) {
        if (session?.phase == BuildSessionPhase.SUCCEEDED) {
            historyTick++
        }
    }

    LaunchedEffect(webApp.id, resolvedPackageName, historyTick) {
        buildHistory = withContext(Dispatchers.IO) {
            buildHistoryReader.listFor(resolvedPackageName, webApp.name)
        }
    }

    var targetInstalled by remember(resolvedPackageName) { mutableStateOf(false) }
    var suggestedVersion by remember(resolvedPackageName) { mutableStateOf<Pair<Int, String>?>(null) }
    var installProbeTick by remember(resolvedPackageName) { mutableIntStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, resolvedPackageName) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) installProbeTick++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(resolvedPackageName, webApp.apkExportConfig, installProbeTick) {
        val probe = withContext(Dispatchers.IO) {
            val installed = ApkBuilder.findInstalledVersionCode(context, resolvedPackageName) != null
            val suggested = ApkBuilder.suggestedVersionForInstall(context, webApp)
            installed to suggested
        }
        targetInstalled = probe.first
        suggestedVersion = probe.second
    }

    var isGeckoDownloaded by remember { mutableStateOf(false) }
    var hasGodotPack by remember(webApp.id) { mutableStateOf(false) }
    LaunchedEffect(selectedEngineType, webApp.htmlConfig) {
        isGeckoDownloaded = withContext(Dispatchers.IO) {
            EngineFileManager(context).isEngineDownloaded(
                EngineType.GECKOVIEW,
                GeckoEngineDownloader.DEFAULT_VERSION,
            )
        }
        if (webApp.appType == AppType.FRONTEND) {
            hasGodotPack = withContext(Dispatchers.IO) {
                GodotAndroidExport.findPack(context, webApp.htmlConfig)
                    ?.let(GodotAndroidExport::packMatchesRuntime) == true
            }
        }
    }

    fun buildScreenExportConfig(): ApkExportConfig =
        (webApp.apkExportConfig ?: ApkExportConfig()).copy(
            encryptionConfig = encryptionConfig,
            isolationConfig = isolationConfig,
            backgroundRunEnabled = backgroundRunEnabled,
            backgroundRunConfig = backgroundRunConfig,
            notificationEnabled = notificationEnabled,
            notificationConfig = notificationConfig,
            androidTvMode = androidTvMode,
            engineType = selectedEngineType,
            perAppSigningEnabled = perAppSigningEnabled,
            saepEnabled = saepEnabled,
            forceFullRebuild = forceFullRebuild,
            preserveIconShape = preserveIconShape,
        )

    fun currentBuildConfig(): WebApp =
        webApp.copy(
            apkExportConfig = buildScreenExportConfig().let { cfg ->
                val suggested = suggestedVersion
                if (suggested != null && (cfg.customVersionCode ?: 1) < suggested.first) {
                    cfg.copy(customVersionCode = suggested.first, customVersionName = suggested.second)
                } else {
                    cfg
                }
            },
        ).withRuntimePermissionsSyncedFromFeatures()

    val exportConfigSnapshot = buildScreenExportConfig()
    val initialExportConfig = remember(webApp.id) { exportConfigSnapshot }
    var exportConfigEdited by remember(webApp.id) { mutableStateOf(false) }
    val latestExportConfig by rememberUpdatedState(exportConfigSnapshot)
    LaunchedEffect(exportConfigSnapshot) {
        if (exportConfigSnapshot != initialExportConfig) exportConfigEdited = true
        if (!exportConfigEdited) return@LaunchedEffect
        delay(350)
        persistBuildScreenExportConfig(repository, webApp.id, exportConfigSnapshot)
    }
    DisposableEffect(webApp.id) {
        onDispose {
            val pending = latestExportConfig
            if (exportConfigEdited || pending != initialExportConfig) {
                CoroutineScope(Dispatchers.IO).launch {
                    persistBuildScreenExportConfig(repository, webApp.id, pending)
                }
            }
        }
    }

    fun handleBack() {
        if (isBuilding) {
            showLeaveDuringBuildDialog = true
        } else {
            onBack()
        }
    }

    BackHandler(enabled = isBuilding) {
        showLeaveDuringBuildDialog = true
    }

    fun requestInstall(apkFile: File) {
        if (!ApkInstaller.canInstallFromThisApp(context)) {
            showInstallPermissionDialog = true
            return
        }
        scope.launch {
            val started = withContext(Dispatchers.IO) { ApkBuilder(context).installApk(apkFile) }
            snackbarHostState.showSnackbar(
                if (started) "已发起系统安装请求" else Strings.fileManagerInstallFailed,
            )
        }
    }

    fun shareApkFile(apkFile: File) {
        runCatching {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.webtoapp.fileprovider", apkFile)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "application/vnd.android.package-archive"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, Strings.shareApkTitle.replace("%s", webApp.name))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, Strings.shareApkTitle.replace("%s", webApp.name)))
        }.onFailure { error ->
            scope.launch { snackbarHostState.showSnackbar("分享失败：${error.message ?: Strings.unknownError}") }
        }
    }

    fun triggerBuild() {
        if (isBuilding) return
        failureDialogDismissedGen = -1L
        val snapshotConfig = buildScreenExportConfig()
        val targetBuildApp = currentBuildConfig()
        scope.launch {
            if (exportConfigEdited || snapshotConfig != initialExportConfig) {
                runCatching {
                    withContext(Dispatchers.IO) {
                        persistBuildScreenExportConfig(repository, webApp.id, snapshotConfig)
                    }
                }
            }
            WebToAppBuildSessionManager.startBuild(
                context = context,
                webApp = targetBuildApp,
                forceFullRebuild = forceFullRebuild,
            )
        }
    }

    fun exportApkPublic(apkFile: File, versionName: String? = null) {
        if (exportingToPublic) return
        exportingToPublic = true
        scope.launch {
            try {
                val effectiveVersion = versionName?.takeIf { it.isNotBlank() }
                    ?: session?.actualVersionName
                    ?: webApp.apkExportConfig?.customVersionName
                val displayName = AppStudioArtifacts.formatExportDisplayName(webApp.name, effectiveVersion)
                val result = WebToAppBuildSessionManager.exportToKiyoriPublic(
                    context = context,
                    appId = webApp.id,
                    apkFile = apkFile,
                    displayName = displayName,
                )
                result.onSuccess { path ->
                    snackbarHostState.showSnackbar("已导出至：$path")
                }.onFailure { error ->
                    snackbarHostState.showSnackbar("导出失败：${error.message ?: Strings.unknownError}")
                }
            } finally {
                exportingToPublic = false
            }
        }
    }

    val builtApk = session?.takeIf { it.phase == BuildSessionPhase.SUCCEEDED }?.apkFile?.takeIf { it.isFile }
    val supportsDirectWindows = webApp.appType == AppType.HTML || webApp.appType == AppType.FRONTEND

    WtaScreen(
        title = "构建与应用导出",
        subtitle = webApp.name,
        onBack = ::handleBack,
        canSwipeBack = !isBuilding,
        snackbarHostState = snackbarHostState,
        actions = {
            if (supportsDirectWindows) {
                WebToAppDesign.TopBarIconButton(
                    onClick = {
                        val handedOff = WebToAppBuildSessionManager.resolveLocalHtmlProjectDir(context, webApp)
                        if (handedOff != null) {
                            WebToAppDesign.openWindowsExport(
                                context = context,
                                sourceDir = handedOff.first.absolutePath,
                                entryFile = handedOff.second,
                                appName = webApp.name,
                            )
                        } else {
                            WebToAppDesign.openWindowsExport(context = context, appName = webApp.name)
                        }
                    },
                ) {
                    Icon(Icons.Outlined.DesktopWindows, contentDescription = "导出 Windows 应用")
                }
            }
            WebToAppDesign.TopBarIconButton(
                onClick = {
                    WebToAppDesign.openAiChat(
                        context = context,
                        projectId = webApp.id,
                        projectName = webApp.name,
                        projectType = webApp.appType.name,
                        projectUrl = webApp.url,
                    )
                },
            ) {
                Icon(Icons.Outlined.AutoAwesome, contentDescription = "AI 协助构建")
            }
        },
        bottomBar = {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 0.dp,
            ) {
                Column(Modifier.fillMaxWidth()) {
                    HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (isBuilding) {
                            OutlinedButton(
                                onClick = { WebToAppBuildSessionManager.cancelBuild(webApp.id) },
                                enabled = !isCancelling,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                shape = RoundedCornerShape(WtaRadius.Control),
                            ) {
                                Icon(Icons.Outlined.Close, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(if (isCancelling) "正在安全取消…" else "取消构建")
                            }
                        } else {
                            OutlinedButton(
                                onClick = onExportAab,
                                modifier = Modifier.heightIn(min = 48.dp),
                                shape = RoundedCornerShape(WtaRadius.Control),
                                contentPadding = PaddingValues(horizontal = 14.dp),
                            ) {
                                Text("AAB", maxLines = 1)
                            }
                            if (targetInstalled) {
                                OutlinedButton(
                                    onClick = {
                                        if (!ApkBuilder.launchInstalledPackage(context, resolvedPackageName)) {
                                            Toast.makeText(context, Strings.launchInstalledAppFailed, Toast.LENGTH_SHORT).show()
                                        }
                                    },
                                    modifier = Modifier.heightIn(min = 48.dp),
                                    shape = RoundedCornerShape(WtaRadius.Control),
                                    contentPadding = PaddingValues(horizontal = 14.dp),
                                ) {
                                    Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("打开", maxLines = 1)
                                }
                            }
                            Button(
                                onClick = {
                                    if (builtApk != null) {
                                        requestInstall(builtApk)
                                    } else {
                                        triggerBuild()
                                    }
                                },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                                shape = RoundedCornerShape(WtaRadius.Control),
                            ) {
                                Icon(
                                    imageVector = if (builtApk != null) Icons.Outlined.GetApp else Icons.Outlined.Build,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = when {
                                        builtApk != null -> "安装 APK"
                                        session?.phase == BuildSessionPhase.FAILED -> "重新构建 APK"
                                        else -> "开始构建 APK"
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        },
    ) { _ ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 1. 项目概览卡片
            item(key = "header") {
                WtaCard {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        val iconPath = webApp.iconPath
                        if (!iconPath.isNullOrBlank()) {
                            AppIconImage(
                                model = iconPath,
                                contentDescription = null,
                                modifier = Modifier.size(48.dp).clip(RoundedCornerShape(WtaRadius.IconPlate)),
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(WtaRadius.IconPlate))
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Filled.Android, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                            }
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = webApp.name,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(WtaRadius.Badge))
                                    .clickable {
                                        clipboardManager.setText(AnnotatedString(resolvedPackageName))
                                        scope.launch { snackbarHostState.showSnackbar("已复制包名：$resolvedPackageName") }
                                    }
                                    .padding(vertical = 1.dp),
                            ) {
                                Text(
                                    text = resolvedPackageName,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                Icon(
                                    imageVector = Icons.Outlined.ContentCopy,
                                    contentDescription = "复制包名",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                    modifier = Modifier.size(12.dp),
                                )
                            }
                            val verLabel = suggestedVersion?.let { (code, name) -> "v$name ($code)" }
                                ?: "v${webApp.apkExportConfig?.customVersionName ?: "1.0.0"} (${webApp.apkExportConfig?.customVersionCode ?: 1})"
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                BuildMetaBadge(
                                    text = if (targetInstalled) "$verLabel · 已安装" else verLabel,
                                    highlighted = true,
                                )
                                BuildMetaBadge(
                                    text = if (perAppSigningEnabled) "独立签名" else "共享签名",
                                    highlighted = false,
                                )
                                BuildMetaBadge(
                                    text = when (selectedEngineType) {
                                        EngineType.GECKOVIEW.name -> "GeckoView"
                                        GodotAndroidRuntime.engineType -> "Godot"
                                        else -> "WebView"
                                    },
                                    highlighted = false,
                                )
                            }
                        }
                    }
                }
            }

            // 2. 实时构建进度 / 终态结果卡片
            if (session != null && session.phase != BuildSessionPhase.IDLE) {
                item(key = "session_status") {
                    BuildSessionStatusCard(
                        session = session,
                        exportingToPublic = exportingToPublic,
                        publicExportDir = publicExportDir,
                        onRebuild = ::triggerBuild,
                        onInstall = { file -> requestInstall(file) },
                        onExportPublic = { file -> exportApkPublic(file, session.actualVersionName) },
                        onOpenExportDir = {
                            publicExportDir?.let { dir -> WebToAppDesign.openFileManager(context, dir) }
                        },
                        onShare = { file -> shareApkFile(file) },
                        onShowFailureDetails = { failureDialogDismissedGen = -1L },
                    )
                }
            }

            // 3. 图标形状与浏览器引擎
            if (!webApp.iconPath.isNullOrBlank()) {
                item(key = "icon_style") {
                    WtaCard {
                        AppIconStyleSelector(
                            preserveIconShape = preserveIconShape,
                            onChange = { preserveIconShape = it },
                            enabled = !isBuilding,
                        )
                    }
                }
            }

            if (webApp.appType == AppType.FRONTEND ||
                (EngineType.GECKOVIEW.supported &&
                    (webApp.appType == AppType.WEB || webApp.appType == AppType.MULTI_WEB || webApp.appType == AppType.HTML))
            ) {
                item(key = "engine_selector") {
                    WtaCard {
                        Text(
                            text = "打包运行引擎",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(Modifier.height(8.dp))
                        val engines = buildList {
                            add("SYSTEM_WEBVIEW" to "系统 WebView（轻量推荐）")
                            if (EngineType.GECKOVIEW.supported) {
                                add(
                                    EngineType.GECKOVIEW.name to
                                        if (isGeckoDownloaded) "GeckoView（已就绪）" else "GeckoView（构建时按需下载）",
                                )
                            }
                            if (webApp.appType == AppType.FRONTEND && hasGodotPack) {
                                add(GodotAndroidRuntime.engineType to "Godot Android 运行时")
                            }
                        }
                        engines.forEach { (engineKey, label) ->
                            val selected = selectedEngineType == engineKey
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(WtaRadius.Control))
                                    .clickable(enabled = !isBuilding) { selectedEngineType = engineKey }
                                    .padding(vertical = 8.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                RadioButton(selected = selected, onClick = null, enabled = !isBuilding)
                                Text(label, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
            }

            // 4. 常用打包开关
            item(key = "core_options") {
                WtaCard {
                    Text(
                        text = "构建与签名选项",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(6.dp))
                    if (webApp.appType.usesWebView) {
                        WtaSettingRow(
                            icon = Icons.Outlined.Tv,
                            title = Strings.androidTvMode,
                            subtitle = Strings.androidTvCompatibilityHint.ifDescriptionsShown(),
                            active = androidTvMode,
                            contentPadding = PaddingValues(vertical = 6.dp),
                            onClick = { if (!isBuilding) androidTvMode = !androidTvMode },
                        ) {
                            WtaSwitch(checked = androidTvMode, enabled = !isBuilding, onCheckedChange = { androidTvMode = it })
                        }
                    }
                    WtaSettingRow(
                        icon = Icons.Outlined.Cached,
                        title = Strings.forceFullRebuild,
                        subtitle = Strings.forceFullRebuildDesc.ifDescriptionsShown(),
                        active = forceFullRebuild,
                        contentPadding = PaddingValues(vertical = 6.dp),
                        onClick = { if (!isBuilding) forceFullRebuild = !forceFullRebuild },
                    ) {
                        WtaSwitch(checked = forceFullRebuild, enabled = !isBuilding, onCheckedChange = { forceFullRebuild = it })
                    }
                    WtaSettingRow(
                        icon = Icons.Outlined.VerifiedUser,
                        title = Strings.perAppSigningTitle,
                        subtitle = Strings.perAppSigningHint.ifDescriptionsShown(),
                        active = perAppSigningEnabled,
                        contentPadding = PaddingValues(vertical = 6.dp),
                        onClick = { if (!isBuilding) perAppSigningEnabled = !perAppSigningEnabled },
                    ) {
                        WtaSwitch(checked = perAppSigningEnabled, enabled = !isBuilding, onCheckedChange = { perAppSigningEnabled = it })
                    }
                    WtaSettingRow(
                        icon = Icons.Outlined.Security,
                        title = Strings.saepPolicyTitle,
                        subtitle = Strings.saepPolicyHint.ifDescriptionsShown(),
                        active = saepEnabled,
                        contentPadding = PaddingValues(vertical = 6.dp),
                        onClick = { if (!isBuilding) saepEnabled = !saepEnabled },
                    ) {
                        WtaSwitch(checked = saepEnabled, enabled = !isBuilding, onCheckedChange = { saepEnabled = it })
                    }
                }
            }

            // 5. 渐进式高级导出配置（加密、隔离、后台保活、通知）
            item(key = "advanced_toggle") {
                WtaCard(
                    onClick = { showAdvancedOptions = !showAdvancedOptions },
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = "高级打包配置",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "资源加密、隐私隔离、后台保活与常驻通知",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Icon(
                            imageVector = if (showAdvancedOptions) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                            contentDescription = null,
                        )
                    }
                }
            }

            if (showAdvancedOptions) {
                item(key = "encryption") {
                    EncryptionConfigCard(config = encryptionConfig, onConfigChange = { encryptionConfig = it })
                }
                item(key = "isolation") {
                    IsolationConfigCard(config = isolationConfig, onConfigChange = { isolationConfig = it })
                }
                item(key = "background") {
                    BackgroundRunConfigCard(
                        enabled = backgroundRunEnabled,
                        config = backgroundRunConfig,
                        onEnabledChange = { backgroundRunEnabled = it },
                        onConfigChange = { backgroundRunConfig = it },
                    )
                }
                item(key = "notification") {
                    NotificationConfigCard(
                        enabled = notificationEnabled,
                        config = notificationConfig,
                        onEnabledChange = { notificationEnabled = it },
                        onConfigChange = { notificationConfig = it },
                    )
                }
            }

            // 6. 构建历史产物
            if (buildHistory.isNotEmpty()) {
                val visibleHistory = if (historyExpanded || buildHistory.size <= 8) {
                    buildHistory
                } else {
                    buildHistory.take(8)
                }
                item(key = "history_title") {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 4.dp, top = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "历史构建产物（${buildHistory.size}）",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (buildHistory.size > 1 && !isBuilding) {
                            TextButton(
                                onClick = { showCleanupBuildsDialog = true },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                modifier = Modifier.heightIn(min = 32.dp),
                            ) {
                                Icon(
                                    Icons.Outlined.CleaningServices,
                                    contentDescription = null,
                                    modifier = Modifier.size(15.dp),
                                )
                                Spacer(Modifier.width(4.dp))
                                Text("清理旧包", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
                items(visibleHistory, key = { it.apkFileName + "_" + it.generatedAtMs }) { entry ->
                    BuildHistoryItemCard(
                        entry = entry,
                        onInstall = { entry.apkPath?.let(::File)?.takeIf(File::isFile)?.let(::requestInstall) },
                        onExportPublic = {
                            entry.apkPath?.let(::File)?.takeIf(File::isFile)?.let { file ->
                                exportApkPublic(file, entry.versionName)
                            }
                        },
                        onShare = { entry.apkPath?.let(::File)?.takeIf(File::isFile)?.let(::shareApkFile) },
                        onDelete = {
                            if (isBuilding) {
                                scope.launch { snackbarHostState.showSnackbar("构建进行中，暂不可删除历史产物") }
                            } else {
                                entryPendingDelete = entry
                            }
                        },
                    )
                }
                if (buildHistory.size > 8) {
                    item(key = "history_expand") {
                        TextButton(
                            onClick = { historyExpanded = !historyExpanded },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                if (historyExpanded) {
                                    "收起较早构建记录"
                                } else {
                                    "展开其余 ${buildHistory.size - 8} 条构建记录"
                                },
                            )
                        }
                    }
                }
            }

            item(key = "bottom_spacer") { Spacer(Modifier.height(16.dp)) }
        }
    }

    if (showInstallPermissionDialog) {
        InstallPermissionDialog(onDismiss = { showInstallPermissionDialog = false })
    }

    if (showLeaveDuringBuildDialog) {
        WtaAlertDialog(
            onDismissRequest = { showLeaveDuringBuildDialog = false },
            icon = Icons.Outlined.Build,
            title = "构建仍在进行中",
            text = "你可以返回列表让构建在当前进程继续完成，或者安全取消本次构建。",
            dismissButton = {
                TextButton(
                    onClick = {
                        showLeaveDuringBuildDialog = false
                        WebToAppBuildSessionManager.cancelBuild(webApp.id)
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text("取消构建") }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showLeaveDuringBuildDialog = false
                        onBack()
                    },
                ) { Text("后台继续并返回") }
            },
        )
    }

    entryPendingDelete?.let { entry ->
        WtaAlertDialog(
            onDismissRequest = { entryPendingDelete = null },
            icon = Icons.Outlined.DeleteOutline,
            iconTint = MaterialTheme.colorScheme.error,
            title = "删除构建产物",
            text = "确定删除「${entry.apkFileName}」及其记录吗？",
            dismissButton = {
                TextButton(onClick = { entryPendingDelete = null }) { Text(Strings.btnCancel) }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val target = entry
                        entryPendingDelete = null
                        scope.launch {
                            runCatching {
                                withContext(Dispatchers.IO) {
                                    AppStudioOperations.requireProjectNotBuilding(webApp.id)
                                    AppStudioArtifacts.deleteHistoryEntry(ApkBuilder(context), buildHistoryReader, target)
                                }
                            }.onSuccess {
                                historyTick++
                            }.onFailure { err ->
                                snackbarHostState.showSnackbar("删除失败：${err.message ?: Strings.unknownError}")
                            }
                        }
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text(Strings.btnDelete) }
            },
        )
    }

    if (showCleanupBuildsDialog) {
        val candidateRemoved = remember(buildHistory, cleanupKeepCount) {
            buildHistory.drop(cleanupKeepCount)
        }
        val estimatedBytes = remember(candidateRemoved) {
            candidateRemoved.sumOf { it.sizeBytes ?: 0L }
        }
        WtaAlertDialog(
            onDismissRequest = { showCleanupBuildsDialog = false },
            icon = Icons.Outlined.CleaningServices,
            title = "清理内部旧构建产物",
            content = {
                Text(
                    text = "仅清理当前项目的内部历史 APK 与记录，不会删除已发布到公开导出目录的副本。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(1, 3, 5).forEach { count ->
                        FilterChip(
                            selected = cleanupKeepCount == count,
                            onClick = { cleanupKeepCount = count },
                            label = { Text("保留最近 $count 个") },
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = if (candidateRemoved.isEmpty()) {
                        "当前共 ${buildHistory.size} 条记录，无需清理。"
                    } else {
                        "将清理 ${candidateRemoved.size} 条较早记录，预计释放 ${Formatter.formatFileSize(context, estimatedBytes)}。"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            },
            dismissButton = {
                TextButton(onClick = { showCleanupBuildsDialog = false }) { Text(Strings.btnCancel) }
            },
            confirmButton = {
                TextButton(
                    enabled = candidateRemoved.isNotEmpty() && !isBuilding,
                    onClick = {
                        val keep = cleanupKeepCount
                        showCleanupBuildsDialog = false
                        scope.launch {
                            runCatching {
                                withContext(Dispatchers.IO) {
                                    AppStudioOperations.requireProjectNotBuilding(webApp.id)
                                    AppStudioArtifacts.deleteProjectBuilds(
                                        context = context,
                                        packageName = resolvedPackageName,
                                        appName = webApp.name,
                                        keepCount = keep,
                                    )
                                }
                            }.onSuccess { result ->
                                historyTick++
                                val freed = Formatter.formatFileSize(context, result.freedBytes)
                                snackbarHostState.showSnackbar("已清理 ${result.removedCount} 份旧产物，释放 $freed")
                            }.onFailure { err ->
                                snackbarHostState.showSnackbar("清理失败：${err.message ?: Strings.unknownError}")
                            }
                        }
                    },
                ) { Text("开始清理") }
            },
        )
    }

    val activeFailure = session?.takeIf {
        it.phase == BuildSessionPhase.FAILED && it.generation != failureDialogDismissedGen
    }?.failureReport
    activeFailure?.let { report ->
        BuildFailureReportDialog(
            report = report,
            onDismiss = { failureDialogDismissedGen = session.generation },
        )
    }
}

@Composable
private fun BuildMetaBadge(
    text: String,
    highlighted: Boolean,
) {
    Surface(
        shape = RoundedCornerShape(WtaRadius.Badge),
        color = if (highlighted) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.75f)
        },
        contentColor = if (highlighted) {
            MaterialTheme.colorScheme.onPrimaryContainer
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

@Composable
private fun BuildSessionStatusCard(
    session: com.webtoapp.embedded.BuildSessionSnapshot,
    exportingToPublic: Boolean,
    publicExportDir: String?,
    onRebuild: () -> Unit,
    onInstall: (File) -> Unit,
    onExportPublic: (File) -> Unit,
    onOpenExportDir: () -> Unit,
    onShare: (File) -> Unit,
    onShowFailureDetails: () -> Unit,
) {
    val context = LocalContext.current
    val tone = when (session.phase) {
        BuildSessionPhase.SUCCEEDED -> WtaCardTone.Highlighted
        BuildSessionPhase.FAILED -> WtaCardTone.Critical
        else -> WtaCardTone.Elevated
    }
    WtaCard(tone = tone) {
        when (session.phase) {
            BuildSessionPhase.PREPARING_RUNTIME,
            BuildSessionPhase.PREFLIGHT,
            BuildSessionPhase.BUILDING,
            BuildSessionPhase.CANCELLING -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = when (session.phase) {
                            BuildSessionPhase.PREPARING_RUNTIME -> "正在准备运行环境"
                            BuildSessionPhase.PREFLIGHT -> "正在执行构建预检"
                            BuildSessionPhase.CANCELLING -> "正在安全取消构建"
                            else -> "正在打包签名 APK"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "${session.progress}%",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { (session.progress / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(WtaRadius.Pill)),
                )
                if (session.statusText.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = session.statusText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            BuildSessionPhase.SUCCEEDED -> {
                val apkFile = session.apkFile
                val sizeLabel = apkFile?.takeIf(File::isFile)?.let { Formatter.formatFileSize(context, it.length()) }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Outlined.CheckCircle, contentDescription = null, modifier = Modifier.size(20.dp))
                    Text(
                        text = "APK 构建完成",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Spacer(Modifier.height(6.dp))
                val actualVer = session.actualVersionName?.let { name ->
                    "v$name" + (session.actualVersionCode?.let { " ($it)" } ?: "")
                }
                val durationLabel = session.durationMs?.takeIf { it > 0L }?.let { ms ->
                    if (ms >= 1000L) String.format(Locale.US, "%.1fs", ms / 1000.0) else "${ms}ms"
                }
                val metaLine = buildList {
                    actualVer?.let(::add)
                    sizeLabel?.let { add("大小 $it") }
                    session.buildMode?.let { add(incrementalBuildModeLabel(it)) }
                    durationLabel?.let { add("耗时 $it") }
                }.joinToString(" · ")
                if (metaLine.isNotBlank()) {
                    Text(metaLine, style = MaterialTheme.typography.bodySmall)
                }
                session.apkSha256?.takeIf { it.length >= 12 }?.let { sha ->
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "SHA-256: ${sha.take(12)}…",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                session.publicExportPath?.let { exported ->
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "已导出：$exported",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                    )
                } ?: publicExportDir?.takeIf { it.isNotBlank() }?.let { dir ->
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "导出目录：$dir",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (apkFile != null && apkFile.isFile) {
                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilledTonalButton(
                            onClick = { onExportPublic(apkFile) },
                            enabled = !exportingToPublic,
                            modifier = Modifier.weight(1f).heightIn(min = 44.dp),
                            shape = RoundedCornerShape(WtaRadius.Control),
                        ) {
                            Icon(Icons.Outlined.SaveAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = when {
                                    exportingToPublic -> "导出中…"
                                    session.publicExportPath != null -> "再次导出"
                                    else -> "保存到导出目录"
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        OutlinedButton(
                            onClick = { onShare(apkFile) },
                            modifier = Modifier.heightIn(min = 44.dp),
                            shape = RoundedCornerShape(WtaRadius.Control),
                        ) {
                            Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("分享")
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        TextButton(onClick = { onInstall(apkFile) }) { Text("立即安装") }
                        if (session.publicExportPath != null && publicExportDir != null) {
                            TextButton(onClick = onOpenExportDir) { Text("打开导出目录") }
                        }
                        TextButton(onClick = onRebuild) { Text("再次构建") }
                    }
                }
            }

            BuildSessionPhase.FAILED -> {
                Text(
                    text = session.failureReport?.title ?: Strings.apkBuildFailed,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = session.failureReport?.summary ?: session.statusText,
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = onShowFailureDetails) { Text("查看诊断详情") }
                    TextButton(onClick = onRebuild) { Text("重试") }
                }
            }

            BuildSessionPhase.CANCELLED -> {
                Text(
                    text = "已取消本次构建",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "临时构建文件已清理，可随时调整参数后重新构建。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            BuildSessionPhase.IDLE -> Unit
        }
    }
}

@Composable
private fun BuildHistoryItemCard(
    entry: BuildHistoryEntry,
    onInstall: () -> Unit,
    onExportPublic: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
) {
    val context = LocalContext.current
    val timeLabel = remember(entry.generatedAtMs) {
        SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(entry.generatedAtMs))
    }
    val sizeLabel = entry.sizeBytes?.let { Formatter.formatFileSize(context, it) }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(WtaRadius.Card),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = entry.apkFileName,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val meta = buildList {
                        entry.versionName?.let { v ->
                            add("v$v" + (entry.versionCode?.let { " ($it)" } ?: ""))
                        }
                        sizeLabel?.let(::add)
                        add(timeLabel)
                        if (!entry.apkExists) add("文件已移除")
                    }.joinToString(" · ")
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(40.dp)) {
                    Icon(
                        Icons.Outlined.DeleteOutline,
                        contentDescription = "删除记录",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            if (entry.apkExists) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(
                        onClick = onInstall,
                        modifier = Modifier.heightIn(min = 38.dp),
                        shape = RoundedCornerShape(WtaRadius.Control),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    ) {
                        Text("安装", style = MaterialTheme.typography.labelMedium)
                    }
                    OutlinedButton(
                        onClick = onExportPublic,
                        modifier = Modifier.heightIn(min = 38.dp),
                        shape = RoundedCornerShape(WtaRadius.Control),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    ) {
                        Text("导出", style = MaterialTheme.typography.labelMedium)
                    }
                    OutlinedButton(
                        onClick = onShare,
                        modifier = Modifier.heightIn(min = 38.dp),
                        shape = RoundedCornerShape(WtaRadius.Control),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    ) {
                        Text("分享", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}

private fun resolveBuildIsolationDefault(config: IsolationConfig?): IsolationConfig =
    config ?: IsolationConfig.DISABLED

internal suspend fun persistBuildScreenExportConfig(
    repository: WebAppRepository,
    appId: Long,
    exportConfig: ApkExportConfig,
) {
    val base = repository.getWebApp(appId) ?: return
    if (base.apkExportConfig == exportConfig) return
    repository.updateWebApp(base.copy(apkExportConfig = exportConfig))
}

internal fun incrementalBuildModeLabel(mode: String?): String = when (mode) {
    "CONTENT_OVERLAY" -> Strings.buildModeContentOverlay
    "REUSE_UNSIGNED" -> Strings.buildModeReuseUnsigned
    "FULL" -> Strings.buildModeFull
    else -> mode?.takeIf { it.isNotBlank() } ?: Strings.buildModeFull
}

internal fun buildBuildFailureReport(
    webApp: WebApp,
    error: com.webtoapp.core.apkbuilder.BuildResult.Error,
): BuildFailureReport =
    buildActionFailureReport(
        title = Strings.apkBuildFailed,
        action = BuildFailureAction.BUILD_APK,
        webApp = webApp,
        summary = error.message,
        logPath = error.logPath,
        diagnostic = error.diagnostic,
    )

@Composable
internal fun BuildFailureReportDialog(
    report: BuildFailureReport,
    onDismiss: () -> Unit,
) {
    val clipboardManager = LocalClipboardManager.current
    var showLocalDetails by remember(report) { mutableStateOf(false) }

    WtaAlertDialog(
        onDismissRequest = onDismiss,
        icon = Icons.Outlined.Build,
        iconTint = MaterialTheme.colorScheme.error,
        title = report.title,
        content = {
            Text(
                text = report.summary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(onClick = { showLocalDetails = !showLocalDetails }) {
                Text(if (showLocalDetails) Strings.publicBuildReport else Strings.logDetails)
            }
            Surface(
                modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp),
                shape = RoundedCornerShape(WtaRadius.Control),
                color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.55f),
            ) {
                Box(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = if (showLocalDetails) report.localDetails else report.publicDetails,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp)
                            .padding(bottom = 48.dp)
                            .verticalScroll(rememberScrollState()),
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                    )
                    FilledTonalButton(
                        onClick = { clipboardManager.setText(AnnotatedString(report.publicDetails)) },
                        modifier = Modifier.align(Alignment.BottomEnd).padding(10.dp),
                        shape = RoundedCornerShape(WtaRadius.Control),
                    ) {
                        Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("复制")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(Strings.close) }
        },
    )
}
