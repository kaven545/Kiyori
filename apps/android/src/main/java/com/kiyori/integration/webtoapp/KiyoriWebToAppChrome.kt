package com.kiyori.integration.webtoapp

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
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
import com.kiyori.ui.components.KiyoriTopBarActions
import com.kiyori.ui.components.KiyoriTopBarIconButton
import com.kiyori.ui.components.settings.KiyoriSettingsGroupCard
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
        val context = LocalContext.current
        val initialSnapshot = remember(appearance) {
            com.kiyori.design.theme.KiyoriCrossProcessAppearanceSnapshot.fromIntent(appearance)
                ?: com.kiyori.design.theme.KiyoriCrossProcessAppearanceSnapshot(useSystemTheme = true)
        }
        val snapshotState = remember { mutableStateOf(initialSnapshot) }
        LaunchedEffect(initialSnapshot) {
            if (com.kiyori.design.theme.KiyoriCrossProcessAppearance.shouldAcceptRevision(
                    snapshotState.value.revision,
                    initialSnapshot.revision,
                )
            ) {
                snapshotState.value = initialSnapshot
            }
        }
        DisposableEffect(context) {
            val receiver = object : android.content.BroadcastReceiver() {
                override fun onReceive(ctx: Context?, broadcast: Intent?) {
                    val incoming = com.kiyori.design.theme.KiyoriCrossProcessAppearanceSnapshot.fromIntent(broadcast)
                        ?: return
                    if (com.kiyori.design.theme.KiyoriCrossProcessAppearance.shouldAcceptRevision(
                            snapshotState.value.revision,
                            incoming.revision,
                        )
                    ) {
                        snapshotState.value = incoming
                    }
                }
            }
            androidx.core.content.ContextCompat.registerReceiver(
                context.applicationContext,
                receiver,
                android.content.IntentFilter(com.kiyori.design.theme.KiyoriCrossProcessAppearanceSnapshot.ACTION_APPEARANCE_CHANGED),
                androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            onDispose { runCatching { context.applicationContext.unregisterReceiver(receiver) } }
        }
        val snapshot = snapshotState.value
        val config = remember(snapshot) { snapshot.toGlobalAppearanceConfig() }
        val dark = config.resolveDarkTheme(isSystemInDarkTheme())
        val packLibrary = remember(context) { com.kiyori.design.theme.KiyoriThemePackLibrary.getInstance(context) }
        val targetPackId = config.activeThemePackId
        val fastPathPack = remember(targetPackId, snapshot.themePackFingerprint, config.revision, packLibrary) {
            targetPackId?.let(packLibrary::resolveCachedById)
        }
        val asyncActivePack by produceState<com.kiyori.design.theme.KiyoriThemePack?>(
            initialValue = fastPathPack,
            key1 = targetPackId,
            key2 = snapshot.themePackFingerprint,
            key3 = config.revision,
        ) {
            value = fastPathPack
            if (targetPackId != null && com.kiyori.design.theme.KiyoriThemePack.isUserThemeId(targetPackId)) {
                val resolvedPack = withContext(Dispatchers.IO) {
                    packLibrary.resolveByIdWithFingerprint(targetPackId, snapshot.themePackFingerprint)
                }
                if (resolvedPack != value) {
                    value = resolvedPack
                }
            }
        }
        val activePack = when {
            targetPackId == null -> null
            !com.kiyori.design.theme.KiyoriThemePack.isUserThemeId(targetPackId) -> fastPathPack
            asyncActivePack?.id == targetPackId -> asyncActivePack
            else -> fastPathPack
        }
        val resolved = remember(config, dark, activePack) {
            com.kiyori.design.theme.resolveKiyoriAppearance(config, dark, activePack)
        }
        val typography = remember(
            snapshot,
            activePack?.id,
            activePack?.assetRevision,
            activePack?.folderPath,
            activePack?.typography,
        ) {
            val fontSpec = com.kiyori.design.theme.resolveEffectiveFontSpec(
                useCustomFont = snapshot.useCustomFont,
                fontType = snapshot.fontType,
                systemFontName = snapshot.systemFontName,
                customFontPath = snapshot.customFontPath,
                activePack = activePack,
            )
            createCustomTypography(
                context = context,
                useCustomFont = fontSpec.useCustomFont,
                fontType = fontSpec.fontType,
                systemFontName = fontSpec.systemFontName,
                customFontPath = fontSpec.customFontPath,
                fontScale = snapshot.fontScale,
            )
        }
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
    override fun SearchField(
        value: String,
        onValueChange: (String) -> Unit,
        modifier: Modifier,
        placeholder: String,
    ) {
        val focus = LocalFocusManager.current
        KiyoriSearchField(
            value = value,
            onValueChange = onValueChange,
            modifier = modifier.semantics { contentDescription = placeholder.ifBlank { "搜索" } },
            placeholder = placeholder,
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null, modifier = Modifier.size(20.dp)) },
            trailingIcon = if (value.isNotEmpty()) {
                {
                    IconButton(onClick = { onValueChange("") }) {
                        Icon(Icons.Outlined.Close, contentDescription = "清除搜索", modifier = Modifier.size(20.dp))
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
    override fun FloatingBackdropBox(
        modifier: Modifier,
        content: @Composable BoxScope.() -> Unit,
        overlay: @Composable BoxScope.() -> Unit,
    ) {
        com.kiyori.design.theme.KiyoriLiquidGlassBackdropBox(
            modifier = modifier,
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
            showBottomHairline = true,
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
