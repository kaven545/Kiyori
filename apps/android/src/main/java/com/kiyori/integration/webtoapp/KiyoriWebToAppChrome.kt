package com.kiyori.integration.webtoapp

import com.kiyori.design.theme.kiyoriMistBackdrop

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import com.kyant.backdrop.backdrops.layerBackdrop
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.ai.assistance.operit.ui.main.MainActivity as HostMainActivity
import com.kiyori.design.theme.KiyoriSettingsTheme
import com.kiyori.design.theme.createCustomTypography
import com.kiyori.design.theme.kiyoriSurfaceColors
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.design.theme.resolveKiyoriColorScheme
import com.kiyori.feature.chat.components.WorkspaceExportFile
import com.kiyori.platform.storage.KiyoriExportPreferences
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriFloatingCapsuleBottomBar
import com.kiyori.ui.components.KiyoriFloatingCapsuleBottomBarItem
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.KiyoriSearchField
import com.kiyori.ui.components.KiyoriSettingsIconBadge
import com.kiyori.ui.components.KiyoriSwitchImpl
import com.kiyori.ui.components.KiyoriTopBarActions
import com.kiyori.ui.components.KiyoriTopBarIconButton
import com.kiyori.ui.components.settings.KiyoriSettingsGroupCard
import com.kiyori.ui.components.settings.KiyoriSettingsNavRow
import com.webtoapp.R as WtaR
import com.webtoapp.embedded.StudioStartupLanguage
import com.webtoapp.embedded.WebToAppChrome
import com.webtoapp.embedded.WebToAppDesign
import java.io.File
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private object WebToAppNoOpHapticFeedback : androidx.compose.ui.hapticfeedback.HapticFeedback {
    override fun performHapticFeedback(hapticFeedbackType: androidx.compose.ui.hapticfeedback.HapticFeedbackType) = Unit
}

/**
 * 网页打包工具的纯 Kiyori UI 与宿主能力桥接实现。
 *
 * 严格复用 Kiyori 的主题、字号/字体、动效退化、弹窗、抽屉、底栏、设置卡片与非导出主进程桥接窗口，
 * 不在 `:webtoapp` 进程中复制任何宿主 DataStore 或业务状态所有者。
 */
internal object KiyoriWebToAppChrome : WebToAppChrome {
    @Composable
    override fun Theme(
        appearance: Intent?,
        content: @Composable (isDark: Boolean, reducedMotion: Boolean, hapticsEnabled: Boolean) -> Unit,
    ) {
        val inheritedFrame = com.kiyori.design.theme.LocalToolAppearanceFrame.current
        if (inheritedFrame != null) {
            RenderStudioFrame(frame = inheritedFrame, content = content)
            return
        }
        val context = LocalContext.current
        val coordinator = com.kiyori.design.theme.ToolAppearanceCoordinator.ProcessInstance
        val launchIdentity = remember(appearance) { appearance?.let(System::identityHashCode) }
        val onBroadcast = remember(context.applicationContext) {
            { broadcastIntent: Intent, incoming: com.kiyori.design.theme.KiyoriCrossProcessAppearanceSnapshot ->
                WebToAppDesign.accept(broadcastIntent)
                val app = context.applicationContext as? android.app.Application
                if (app != null && incoming.languageCode.isNotBlank()) {
                    StudioStartupLanguage.acceptHost(
                        app,
                        WebToAppDesign.resolveHostAppLanguage(incoming.languageCode),
                    )
                }
                Unit
            }
        }
        DisposableEffect(context.applicationContext, onBroadcast) {
            coordinator.acquireBroadcastReceiver(context, onAdmittedBroadcast = onBroadcast)
            onDispose { coordinator.releaseBroadcastReceiver(onAdmittedBroadcast = onBroadcast) }
        }
        SideEffect {
            coordinator.acceptIntent(appearance, launchIdentity = launchIdentity)
        }
        val admittedSnapshot by coordinator.snapshot.collectAsState()
        val effectiveSnapshot = admittedSnapshot
            ?: remember(appearance) {
                com.kiyori.design.theme.KiyoriCrossProcessAppearanceSnapshot.fromIntent(appearance)
                    ?: com.kiyori.design.theme.KiyoriCrossProcessAppearanceSnapshot(useSystemTheme = true)
            }
        val dark = effectiveSnapshot.toGlobalAppearanceConfig().resolveDarkTheme(isSystemInDarkTheme())
        val requestKey = remember(effectiveSnapshot, dark) {
            com.kiyori.design.theme.ToolAppearanceKey(
                snapshot = effectiveSnapshot,
                dark = dark,
                resourcesEpoch = 0L,
            )
        }
        LaunchedEffect(requestKey) {
            coordinator.request(requestKey)
        }
        val state by coordinator.state.collectAsState()
        val readyFrame = (state as? com.kiyori.design.theme.ToolAppearanceState.Ready)
            ?.frame
            ?.takeIf { it.key == requestKey }
        when {
            readyFrame != null -> {
                RenderStudioFrame(frame = readyFrame, content = content)
            }
            coordinator.isPureMemoryKey(requestKey) -> {
                SideEffect { coordinator.request(requestKey) }
                val fallbackResolved = remember(requestKey) {
                    val cfg = effectiveSnapshot.toGlobalAppearanceConfig()
                    val builtIn = cfg.activeThemePackId?.let(com.kiyori.design.theme.KiyoriThemePack::builtInById)
                    com.kiyori.design.theme.resolveKiyoriAppearance(cfg, dark, builtIn)
                }
                val fallbackFrame = remember(requestKey, fallbackResolved) {
                    com.kiyori.design.theme.ToolAppearanceFrame(
                        key = requestKey,
                        resolved = fallbackResolved,
                        typography = com.kiyori.design.theme.KiyoriTypography,
                    )
                }
                RenderStudioFrame(frame = fallbackFrame, content = content)
            }
            state is com.kiyori.design.theme.ToolAppearanceState.Failed &&
                (state as com.kiyori.design.theme.ToolAppearanceState.Failed).key == requestKey -> {
                val failed = state as com.kiyori.design.theme.ToolAppearanceState.Failed
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = if (dark) Color(0xFF121212) else Color(0xFFF6F7FC),
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        androidx.compose.material3.Text(
                            text = failed.code,
                            color = if (dark) Color.White else Color(0xFF1E232E),
                        )
                        androidx.compose.material3.Button(
                            onClick = { coordinator.request(requestKey, revalidate = true) },
                        ) {
                            androidx.compose.material3.Text(
                                StudioStartupLanguage.studioString(context, WtaR.string.wta_studio_retry),
                            )
                        }
                    }
                }
            }
            else -> {
                val previous = (state as? com.kiyori.design.theme.ToolAppearanceState.Loading)?.previous
                    ?: coordinator.currentReadyFrame()
                if (previous != null) {
                    Box {
                        RenderStudioFrame(frame = previous, content = content)
                        Surface(
                            color = (if (dark) Color(0xFF121212) else Color(0xFFF6F7FC)).copy(alpha = 0.72f),
                        ) {}
                    }
                } else {
                    Surface(
                        color = if (dark) Color(0xFF121212) else Color(0xFFF6F7FC),
                    ) {}
                }
            }
        }
    }

    @Composable
    private fun RenderStudioFrame(
        frame: com.kiyori.design.theme.ToolAppearanceFrame,
        content: @Composable (isDark: Boolean, reducedMotion: Boolean, hapticsEnabled: Boolean) -> Unit,
    ) {
        val resolved = frame.resolved
        val config = resolved.config
        val snapshot = frame.key.snapshot
        val dark = frame.key.dark
        val typography = frame.typography
        val colors = resolved.colorScheme
        val systemReducedMotion = rememberKiyoriReducedMotion()
        val effectiveReducedMotion = config.reduceMotion || systemReducedMotion
        val defaultHapticFeedback = androidx.compose.ui.platform.LocalHapticFeedback.current
        val effectiveHapticFeedback = if (config.hapticsEnabled) defaultHapticFeedback else WebToAppNoOpHapticFeedback
        com.kiyori.design.theme.ProvideKiyoriReducedMotion(effectiveReducedMotion) {
            com.kiyori.platform.window.KiyoriStatusBarAppearanceScope {
                com.kiyori.platform.window.KiyoriApplicationSystemBars(
                    darkTheme = dark,
                    navigationBarColor = colors.background,
                    statusBarHidden = snapshot.statusBarHidden,
                )
                androidx.compose.runtime.CompositionLocalProvider(
                    com.kiyori.design.theme.LocalToolAppearanceFrame provides frame,
                    com.kiyori.design.theme.LocalKiyoriResolvedAppearance provides resolved,
                    androidx.compose.ui.platform.LocalHapticFeedback provides effectiveHapticFeedback,
                ) {
                    com.kiyori.design.theme.KiyoriTheme(
                        colorScheme = colors,
                        typography = typography,
                    ) {
                        val applyContent: @Composable () -> Unit = {
                            KiyoriSettingsTheme {
                                content(dark, effectiveReducedMotion, config.hapticsEnabled)
                            }
                        }
                        if (resolved.shapes != com.kiyori.design.theme.KiyoriMaterialShapes) {
                            MaterialTheme(
                                colorScheme = colors,
                                typography = typography,
                                shapes = resolved.shapes,
                                content = applyContent,
                            )
                        } else {
                            applyContent()
                        }
                    }
                }
            }
        }
    }

    @Composable
    override fun AlertDialog(
        onDismissRequest: () -> Unit,
        confirmButton: @Composable () -> Unit,
        modifier: Modifier,
        dismissButton: (@Composable () -> Unit)?,
        icon: (@Composable () -> Unit)?,
        title: (@Composable () -> Unit)?,
        text: (@Composable () -> Unit)?,
        properties: DialogProperties,
    ) {
        KiyoriAlertDialog(
            onDismissRequest = onDismissRequest,
            confirmButton = confirmButton,
            modifier = modifier,
            dismissButton = dismissButton,
            icon = icon,
            title = title,
            text = text,
            properties = properties,
        )
    }

    @Composable
    override fun ModalBottomDrawer(
        onDismissRequest: () -> Unit,
        gesturesEnabled: Boolean,
        content: @Composable ColumnScope.(dismiss: () -> Unit) -> Unit,
    ) {
        KiyoriModalBottomDrawer(
            onDismissRequest = onDismissRequest,
            gesturesEnabled = gesturesEnabled,
            content = content,
        )
    }

    @Composable
    override fun GuardedDrawer(
        onDismiss: () -> Unit,
        enabled: Boolean,
        body: @Composable ColumnScope.(() -> Unit) -> Unit,
    ) {
        val canClose by rememberUpdatedState(enabled)
        KiyoriModalBottomDrawer(
            onDismissRequest = onDismiss,
            gesturesEnabled = enabled,
            confirmDismiss = { canClose },
            content = body,
        )
    }

    @Composable
    override fun ToolRow(
        icon: ImageVector,
        title: String,
        subtitle: String,
        onClick: () -> Unit,
    ) {
        KiyoriSettingsNavRow(
            title = title,
            subtitle = subtitle,
            icon = icon,
            tinted = true,
            onClick = onClick,
        )
    }

    @Composable
    override fun StudioSwitch(
        checked: Boolean,
        change: (Boolean) -> Unit,
        modifier: Modifier,
        enabled: Boolean,
        thumb: (@Composable () -> Unit)?,
        source: androidx.compose.foundation.interaction.MutableInteractionSource,
    ) {
        KiyoriSwitchImpl(
            checked = checked,
            onCheckedChange = change,
            modifier = modifier,
            enabled = enabled,
            thumbContent = thumb,
            interactionSource = source,
        )
    }

    @Composable
    override fun SearchField(
        value: String,
        onValueChange: (String) -> Unit,
        modifier: Modifier,
        placeholder: String,
    ) {
        val focus = LocalFocusManager.current
        val context = LocalContext.current
        val config = androidx.compose.ui.platform.LocalConfiguration.current
        val langTag = WebToAppDesign.currentHostLanguageTag
        val searchLabel = remember(context, config, langTag) {
            StudioStartupLanguage.studioString(context, WtaR.string.wta_studio_search)
        }
        val clearLabel = remember(context, config, langTag) {
            StudioStartupLanguage.studioString(context, WtaR.string.wta_studio_clear_search)
        }
        KiyoriSearchField(
            value = value,
            onValueChange = onValueChange,
            modifier = modifier.semantics { contentDescription = placeholder.ifBlank { searchLabel } },
            placeholder = placeholder,
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null, modifier = Modifier.size(com.kiyori.design.theme.KiyoriSearchGeometry.icon.dp)) },
            trailingIcon = if (value.isNotEmpty()) {
                {
                    IconButton(onClick = { onValueChange("") }) {
                        Icon(Icons.Outlined.Close, contentDescription = clearLabel, modifier = Modifier.size(com.kiyori.design.theme.KiyoriSearchGeometry.icon.dp))
                    }
                }
            } else {
                null
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
        )
    }

    @Composable
    override fun MistPageBackdrop(
        modifier: Modifier,
        content: @Composable BoxScope.() -> Unit,
    ) {
        val mist = com.kiyori.design.theme.kiyoriMistBackdropColors()
        val resolved = com.kiyori.design.theme.LocalKiyoriResolvedAppearance.current
        val shouldCapture = com.kiyori.design.theme.rememberShouldRenderRealtimeLiquidGlass()
        val backdrop = if (shouldCapture) com.kiyori.design.theme.rememberKiyoriSolidLayerBackdrop() else null
        // A 类整页沉浸晨雾画布：从物理顶边 y=0 延伸至底栏，并通过兄弟 layerBackdrop 供给顶/底栏玻璃折射，
        // 彻底消除状态栏白条、顶栏灰蓝条与正文晨雾的三层割裂。
        Box(modifier = modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .then(if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier)
                    .background(MaterialTheme.colorScheme.background)
                    .kiyoriMistBackdrop(mist, appearance = resolved),
            )
            androidx.compose.runtime.CompositionLocalProvider(
                com.kiyori.design.theme.LocalLiquidGlassBackdrop provides backdrop,
                androidx.compose.material3.LocalContentColor provides MaterialTheme.colorScheme.onSurface,
            ) {
                content()
            }
        }
    }

    @Composable
    override fun FloatingBackdropBox(
        modifier: Modifier,
        content: @Composable BoxScope.() -> Unit,
        overlay: @Composable BoxScope.() -> Unit,
    ) {
        // 若外层 WtaScreen 已提供全屏兄弟采样层，则直接复用避免在顶栏下方重绘第二层渐变；
        // 独立调用时再自建液态玻璃采样容器。
        if (com.kiyori.design.theme.LocalLiquidGlassBackdrop.current != null) {
            Box(modifier = modifier) {
                content()
                overlay()
            }
            return
        }
        com.kiyori.design.theme.KiyoriLiquidGlassBackdropBox(
            modifier = modifier.kiyoriMistBackdrop(com.kiyori.design.theme.kiyoriMistBackdropColors()),
            content = content,
            overlay = overlay,
        )
    }

    @Composable
    override fun BottomBar(
        modifier: Modifier,
        content: @Composable RowScope.() -> Unit,
    ) {
        KiyoriFloatingCapsuleBottomBar(
            modifier = modifier,
            content = content,
        )
    }

    @Composable
    override fun RowScope.BottomBarItem(
        selected: Boolean,
        onClick: () -> Unit,
        label: String,
        modifier: Modifier,
        icon: @Composable () -> Unit,
    ) {
        KiyoriFloatingCapsuleBottomBarItem(
            contentDescription = label,
            onClick = onClick,
            modifier = modifier,
            label = label,
            selected = selected,
            role = Role.Tab,
            contentColor = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        ) { size ->
            Box(size, contentAlignment = Alignment.Center) { icon() }
        }
    }

    @Composable
    override fun TopBarIconButton(
        onClick: () -> Unit,
        modifier: Modifier,
        enabled: Boolean,
        content: @Composable () -> Unit,
    ) {
        KiyoriTopBarIconButton(onClick = onClick, modifier = modifier, enabled = enabled, content = content)
    }

    @Composable
    override fun TopBarActions(
        modifier: Modifier,
        content: @Composable RowScope.() -> Unit,
    ) {
        com.kiyori.ui.components.KiyoriTopBarActionCapsule(modifier = modifier, content = content)
    }

    @Composable
    override fun CompactTopBar(
        title: String,
        modifier: Modifier,
        subtitle: String?,
        onBack: (() -> Unit)?,
        titleContent: (@Composable () -> Unit)?,
        actions: (@Composable RowScope.() -> Unit)?,
    ) {
        com.kiyori.ui.components.KiyoriCompactTopBar(
            title = title,
            subtitle = subtitle,
            onBack = onBack,
            titleContent = titleContent,
            showBottomHairline = false,
            actions = actions,
            modifier = modifier,
        )
    }

    @Composable
    override fun ExtendedFab(
        icon: ImageVector,
        label: String,
        onClick: () -> Unit,
        modifier: Modifier,
    ) {
        com.kiyori.ui.components.KiyoriLiquidGlassExtendedFab(
            icon = icon,
            label = label,
            onClick = onClick,
            modifier = modifier,
        )
    }

    @Composable
    override fun SettingsIconBadge(icon: ImageVector) {
        KiyoriSettingsIconBadge(icon)
    }

    @Composable
    override fun SettingsGroupCard(
        modifier: Modifier,
        content: @Composable ColumnScope.() -> Unit,
    ) {
        KiyoriSettingsGroupCard(modifier = modifier, content = content)
    }

    @Composable
    override fun groupedPageBackgroundColor(): Color = kiyoriSurfaceColors().groupedPage

    @Composable
    override fun AppearanceSettings(onBack: () -> Unit) {
        val context = LocalContext.current
        val latestBack by rememberUpdatedState(onBack)
        var launched by rememberSaveable { mutableStateOf(false) }
        var finished by rememberSaveable { mutableStateOf(false) }
        val launcher = rememberLauncherForActivityResult(
            ActivityResultContracts.StartActivityForResult(),
        ) { result ->
            result.data?.let(WebToAppDesign::accept)
            finished = true
        }
        LaunchedEffect(finished) {
            if (finished) {
                latestBack()
            }
        }
        LaunchedEffect(Unit) {
            if (!launched) {
                launched = true
                launcher.launch(
                    Intent(context, WebToAppAppearanceActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION),
                )
            }
        }
    }

    override fun openWindowsExport(
        context: Context,
        sourceDir: String?,
        entryFile: String?,
        appName: String?,
    ) {
        launchHostActivity(
            context,
            Intent(context, WindowsWebExportActivity::class.java).apply {
                if (!sourceDir.isNullOrBlank()) putExtra(WindowsWebExportActivity.EXTRA_SOURCE_DIR, sourceDir)
                if (!entryFile.isNullOrBlank()) putExtra(WindowsWebExportActivity.EXTRA_ENTRY_FILE, entryFile)
                if (!appName.isNullOrBlank()) putExtra(WindowsWebExportActivity.EXTRA_APP_NAME, appName)
            },
        )
    }

    override fun openAiChat(
        context: Context,
        projectId: Long?,
        projectName: String?,
        projectType: String?,
        projectUrl: String?,
    ) {
        launchHostActivity(
            context,
            Intent(context, WebToAppHostAiChatActivity::class.java).apply {
                if (projectId != null && projectId > 0L) putExtra(WebToAppHostAiChatActivity.EXTRA_PROJECT_ID, projectId)
                if (!projectName.isNullOrBlank()) putExtra(WebToAppHostAiChatActivity.EXTRA_PROJECT_NAME, projectName)
                if (!projectType.isNullOrBlank()) putExtra(WebToAppHostAiChatActivity.EXTRA_PROJECT_TYPE, projectType)
                if (!projectUrl.isNullOrBlank()) putExtra(WebToAppHostAiChatActivity.EXTRA_PROJECT_URL, projectUrl)
            },
        )
    }

    override fun openFileManager(context: Context, initialPath: String?) {
        launchHostActivity(
            context,
            Intent(context, WebToAppHostFilesActivity::class.java).apply {
                if (!initialPath.isNullOrBlank()) putExtra(WebToAppHostFilesActivity.EXTRA_INITIAL_PATH, initialPath)
            },
        )
    }

    override fun openPermissions(context: Context) {
        launchHostActivity(
            context,
            Intent(context, WebToAppHostUtilitiesActivity::class.java).putExtra(
                WebToAppHostUtilitiesActivity.EXTRA_PAGE,
                WebToAppHostUtilitiesActivity.PAGE_PERMISSIONS,
            ),
        )
    }

    override fun openOpenSourceLicenses(context: Context) {
        launchHostActivity(
            context,
            Intent(context, WebToAppHostUtilitiesActivity::class.java).putExtra(
                WebToAppHostUtilitiesActivity.EXTRA_PAGE,
                WebToAppHostUtilitiesActivity.PAGE_LICENSES,
            ),
        )
    }

    override fun openUrlInBrowser(context: Context, url: String) {
        val trimmed = url.trim()
        if (trimmed.isBlank()) return
        launchHostActivity(
            context,
            Intent(context, HostMainActivity::class.java)
                .setAction(Intent.ACTION_VIEW)
                .setData(Uri.parse(trimmed)),
        )
    }

    override fun publicExportDirPath(context: Context): String =
        File(KiyoriExportPreferences.directory(context.applicationContext), "WebApps").absolutePath

    override suspend fun exportApkToPublic(
        context: Context,
        apkFile: File,
        displayName: String,
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            com.webtoapp.embedded.AppStudioArtifacts.verifyApk(apkFile)
            val exportRoot = File(KiyoriExportPreferences.directory(context.applicationContext), "WebApps")
            val safePrefix = displayName.trim()
                .replace(Regex("[^\\p{L}\\p{N}_-]+"), "_")
                .trim('_')
                .ifBlank { "WebApp" }
                .take(48)
            check(exportRoot.isDirectory || exportRoot.mkdirs()) { "无法创建导出目录" }
            val sha = com.webtoapp.embedded.AppStudioArtifacts.sha256(apkFile)
            val destination = File(exportRoot, "${safePrefix}_${sha}.apk")
            if (destination.isFile) {
                check(com.webtoapp.embedded.AppStudioArtifacts.sha256(destination) == sha) { "已有导出文件损坏，请先移除损坏副本" }
                return@runCatching destination.absolutePath
            }
            val temporary = File.createTempFile(".studio-export-", ".apk", exportRoot)
            try {
                apkFile.inputStream().use { input ->
                    temporary.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            kotlinx.coroutines.currentCoroutineContext().ensureActive()
                            val count = input.read(buffer)
                            if (count < 0) break
                            output.write(buffer, 0, count)
                        }
                    }
                }
                check(com.webtoapp.embedded.AppStudioArtifacts.sha256(temporary) == sha) { "导出校验失败" }
                try {
                    java.nio.file.Files.move(temporary.toPath(), destination.toPath())
                } catch (duplicate: java.nio.file.FileAlreadyExistsException) {
                    check(com.webtoapp.embedded.AppStudioArtifacts.sha256(destination) == sha) { "并发导出的文件内容不一致" }
                }
                destination.absolutePath
            } catch (error: Throwable) {
                throw error
            } finally {
                temporary.delete()
            }
        }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
    }

    private fun launchHostActivity(context: Context, intent: Intent) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION)
        var current = context
        while (current is ContextWrapper && current !is Activity) {
            current = current.baseContext
        }
        if (current !is Activity) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}
