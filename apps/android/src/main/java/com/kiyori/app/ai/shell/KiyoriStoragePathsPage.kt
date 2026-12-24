package com.kiyori.app.ai.shell

import android.os.Environment
import android.text.format.Formatter
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.data.preferences.FileManagerPreferences
import com.kiyori.capability.settings.navigation.KiyoriSettingsRoute
import com.kiyori.data.backup.RoomDatabaseBackupPreferences
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSettingsTheme
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.design.theme.resolveColors
import com.kiyori.integration.ai.engines.RuntimeSandboxOverview
import com.kiyori.integration.ai.engines.RuntimeSandboxStorageRepository
import com.kiyori.integration.ai.engines.SandboxStorageAvailability
import com.kiyori.feature.files.components.RuntimeSandboxStorageSheet
import com.kiyori.platform.logging.KiyoriLogger
import com.kiyori.platform.storage.KiyoriArtifactStoragePolicy
import com.kiyori.platform.storage.KiyoriExportPreferences
import com.kiyori.platform.storage.KiyoriPaths
import com.kiyori.runtime.browser.browser.BrowserDownloadSettingsStore
import com.kiyori.runtime.player.PlayerSettingsStore
import com.kiyori.ui.common.copyPlainTextToClipboard
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriDialogConfirmButton
import com.kiyori.ui.components.KiyoriDialogDismissButton
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.rememberKiyoriSnackbarFeedback
import com.kiyori.ui.components.settings.KiyoriCollapsingSettingsPage
import com.kiyori.ui.components.settings.KiyoriSettingsGroupCard
import com.kiyori.ui.components.settings.kiyoriSettingsOutlinedTextFieldColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 统一发现入口，不另建下载、工作区或 AI 输出偏好。 */
@Composable
internal fun KiyoriStoragePathsPage(
    onBack: () -> Unit,
    onNavigate: (KiyoriSettingsRoute) -> Unit,
    onOpenBackup: () -> Unit,
) {
    val context = LocalContext.current
    val settings by remember(context) { FileManagerPreferences.getInstance(context) }.state.collectAsState()
    val downloadSettings by remember(context) { BrowserDownloadSettingsStore.getInstance(context) }.state.collectAsState()
    val playerSettings by remember(context) { PlayerSettingsStore.getInstance(context) }.state.collectAsState()
    val scope = rememberCoroutineScope()
    val feedback = rememberKiyoriSnackbarFeedback()
    val externalRoot = remember { Environment.getExternalStorageDirectory().absolutePath }
    var capacityRefresh by remember { mutableIntStateOf(0) }
    val capacity = rememberDeviceStorageCapacity(externalRoot, capacityRefresh, locationsPageVisible = true)

    var exports by remember { mutableStateOf(KiyoriExportPreferences.savedInput(context)) }
    val defaultExportRoot = remember { KiyoriExportPreferences.defaultRoot() }
    var editing by rememberSaveable { mutableStateOf(false) }
    var draft by rememberSaveable { mutableStateOf(exports) }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    val artifactInputs = KiyoriArtifactStoragePolicy.savedInputs(context)
    val defaults = KiyoriArtifactStoragePolicy.normalizeRoots(null, null)
    val backupPreferences = remember(context) { RoomDatabaseBackupPreferences.getInstance(context) }
    val dailyBackup by backupPreferences.enableDailyBackupFlow.collectAsState(initial = null)
    val packageLogging by KiyoriLogger.packageLoggingEnabled.collectAsState()
    var savingAutomaticFiles by remember { mutableStateOf(false) }
    var automaticFilesError by remember { mutableStateOf<String?>(null) }
    val sandboxRepository = remember(context) { RuntimeSandboxStorageRepository(context) }
    var sandboxOverviews by remember { mutableStateOf<List<RuntimeSandboxOverview>>(emptyList()) }
    var sandboxLoading by remember { mutableStateOf(true) }
    var showSandboxSheet by remember { mutableStateOf(false) }
    LaunchedEffect(showSandboxSheet) {
        if (!showSandboxSheet) {
            sandboxLoading = true
            sandboxOverviews = sandboxRepository.inspectAll()
            sandboxLoading = false
        }
    }
    val sandboxSummary = remember(sandboxOverviews, sandboxLoading) {
        if (sandboxLoading && sandboxOverviews.isEmpty()) {
            "正在检查 Codex 与 Antigravity 配套沙箱占用…"
        } else {
            val ready = sandboxOverviews.filter { it.availability == SandboxStorageAvailability.READY && it.snapshot != null }
            if (ready.isNotEmpty()) {
                val total = ready.sumOf { it.snapshot?.totalBytes ?: 0L }
                val cleanable = ready.sumOf { it.snapshot?.cleanableBytes ?: 0L }
                val files = ready.sumOf { it.snapshot?.files?.size ?: 0 }
                "共占用 ${Formatter.formatShortFileSize(context, total)} · 可清理 ${Formatter.formatShortFileSize(context, cleanable)} · 可导出文件 $files 项"
            } else if (sandboxOverviews.any { it.availability == SandboxStorageAvailability.UPGRADE_REQUIRED }) {
                "配套组件需更新以启用沙箱空间查看与清理"
            } else {
                "点击查看、导出或清理 Codex / Antigravity 隔离沙箱文件"
            }
        }
    }

    val androidWorkspaceDisplay = artifactInputs.android.ifBlank {
        settings.defaultWorkspacePath.ifBlank { defaults.android }
    }
    val linuxWorkspaceDisplay = artifactInputs.linux.ifBlank {
        settings.linuxWorkspacePath.ifBlank { defaults.linux }
    }
    val packageLogPath = remember { KiyoriPaths.packageLogsPath().absolutePath }
    val roomDbBackupPath = remember { KiyoriPaths.roomDbPath().absolutePath }

    val downloadSummary = remember(downloadSettings) {
        downloadDirectoryLabel(downloadSettings)
    }
    val playerPathsSummary = remember(playerSettings) {
        val shot = if (playerSettings.screenshotDirectoryUri.isBlank()) "跟随下载" else playerSettings.screenshotDirectoryName
        val video = if (playerSettings.videoDownloadDirectoryUri.isBlank()) "跟随下载" else playerSettings.videoDownloadDirectoryName
        "截图：$shot · 视频：$video"
    }

    fun copyPath(label: String, path: String) {
        context.copyPlainTextToClipboard(label, path)
        scope.launch { feedback.show("已复制$label") }
    }

    fun saveAutomaticFiles(action: suspend () -> Unit) {
        savingAutomaticFiles = true
        automaticFilesError = null
        scope.launch {
            try {
                action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                KiyoriLogger.e("StorageSettings", "Cannot save automatic file settings", failure)
                automaticFilesError = "设置未完全生效，请重试。${failure.localizedMessage.orEmpty()}"
            } finally {
                savingAutomaticFiles = false
            }
        }
    }

    KiyoriSettingsTheme {
        KiyoriCollapsingSettingsPage(
            title = "存储与路径",
            onBack = onBack,
            snackbarHostState = feedback.hostState,
        ) {
                item(key = "storage_overview") {
                    StorageCapacityOverviewCard(
                        capacity = capacity,
                        onRefresh = { capacityRefresh++ },
                    )
                }
                item(key = "storage_workspaces") {
                    KiyoriSettingsGroupSection(
                        title = "工作区目录（项目外对话 & AI 产物）",
                        description = "项目内对话始终优先使用项目目录；项目外对话、新建模板、AI 默认产物与文件管理器工作区入口统一共用以下目录。",
                    ) {
                        StoragePathRow(
                            title = "Android 工作区",
                            path = androidWorkspaceDisplay,
                            icon = Icons.Outlined.Workspaces,
                            iconTone = KiyoriSemanticTone.PURPLE,
                            badge = if (androidWorkspaceDisplay == defaults.android) "默认" else "自定义",
                            onCopy = { copyPath("Android 工作区", androidWorkspaceDisplay) },
                            onClick = { onNavigate(KiyoriSettingsRoute.ARTIFACT_STORAGE) },
                        )
                        KiyoriSettingsDivider()
                        StoragePathRow(
                            title = "Linux 工作区",
                            path = linuxWorkspaceDisplay,
                            icon = Icons.Outlined.Terminal,
                            iconTone = KiyoriSemanticTone.GREEN,
                            badge = if (linuxWorkspaceDisplay == defaults.linux) "默认" else "自定义",
                            onCopy = { copyPath("Linux 工作区", linuxWorkspaceDisplay) },
                            onClick = { onNavigate(KiyoriSettingsRoute.ARTIFACT_STORAGE) },
                        )
                        KiyoriSettingsDivider()
                        StoragePathRow(
                            title = "运行时沙箱存储（Codex / Antigravity）",
                            path = sandboxSummary,
                            icon = Icons.Outlined.CleaningServices,
                            iconTone = KiyoriSemanticTone.CYAN,
                            monospacePath = false,
                            onClick = { showSandboxSheet = true },
                        )
                    }
                }
                item(key = "storage_downloads_media") {
                    KiyoriSettingsGroupSection(
                        title = "下载与媒体",
                        description = "系统下载、内置下载与播放器各有明确目标；配置只影响新任务。",
                    ) {
                        StoragePathRow(
                            title = "文件下载位置",
                            path = "当前：$downloadSummary · 点击前往下载设置管理引擎或授权目录",
                            icon = Icons.Outlined.Download,
                            iconTone = KiyoriSemanticTone.ORANGE,
                            monospacePath = false,
                            onClick = { onNavigate(KiyoriSettingsRoute.DOWNLOAD) },
                        )
                        KiyoriSettingsDivider()
                        StoragePathRow(
                            title = "播放器截图与视频",
                            path = playerPathsSummary,
                            icon = Icons.Outlined.PlayCircle,
                            iconTone = KiyoriSemanticTone.RED,
                            monospacePath = false,
                            onClick = { onNavigate(KiyoriSettingsRoute.PLAYER) },
                        )
                    }
                }
                item(key = "storage_exports") {
                    KiyoriSettingsGroupSection(
                        title = "主动导出",
                        description = "浏览器、配置、备份、审计与工作区打包使用此根目录并按分类建子目录；图片保存仍沿用图片集合或播放器设置。",
                    ) {
                        StoragePathRow(
                            title = "导出根目录",
                            path = exports,
                            icon = Icons.Outlined.SaveAlt,
                            iconTone = KiyoriSemanticTone.BLUE,
                            badge = if (exports == defaultExportRoot) "默认" else "自定义",
                            onCopy = { copyPath("导出根目录", exports) },
                            onClick = {
                                draft = exports
                                error = null
                                editing = true
                            },
                        )
                    }
                }
                item(key = "storage_logs_backup") {
                    KiyoriSettingsGroupSection(
                        title = "日志与自动备份",
                        description = "默认关闭，按需开启。关闭仅停止后续自动保存，已有文件保留；应用内部运行日志和对话详情不受影响。",
                    ) {
                        KiyoriSettingsRow(
                            title = "自动保存扩展诊断日志",
                            description = "排查扩展加载与运行问题时开启。最多保留 5 份，每份不超过 2 MiB。",
                            kind = KiyoriSettingsRowKind.TOGGLE,
                            icon = Icons.Outlined.BugReport,
                            iconTone = KiyoriSemanticTone.CYAN,
                            checked = packageLogging,
                            enabled = !savingAutomaticFiles,
                            onClick = { saveAutomaticFiles { KiyoriLogger.setPackageLoggingEnabled(!packageLogging) } },
                        )
                        StorageInlinePathStrip(
                            label = "日志目录",
                            path = packageLogPath,
                            onCopy = { copyPath("扩展日志路径", packageLogPath) },
                        )
                        KiyoriSettingsDivider()
                        KiyoriSettingsRow(
                            title = "每日自动备份数据库",
                            description = "保存聊天等数据库内容用于恢复；关闭后仍可手动备份。",
                            kind = KiyoriSettingsRowKind.TOGGLE,
                            icon = Icons.Outlined.Backup,
                            iconTone = KiyoriSemanticTone.GREEN,
                            checked = dailyBackup == true,
                            enabled = dailyBackup != null && !savingAutomaticFiles,
                            onClick = { saveAutomaticFiles { backupPreferences.setDailyBackupEnabled(dailyBackup != true) } },
                        )
                        StorageInlinePathStrip(
                            label = "备份目录",
                            path = roomDbBackupPath,
                            onCopy = { copyPath("数据库备份路径", roomDbBackupPath) },
                        )
                        KiyoriSettingsDivider()
                        StoragePathRow(
                            title = "管理数据库备份",
                            path = "立即备份、从文件恢复与管理保留份数",
                            icon = Icons.Outlined.Restore,
                            iconTone = KiyoriSemanticTone.BLUE,
                            monospacePath = false,
                            onClick = onOpenBackup,
                        )
                        Surface(
                            shape = KiyoriUiShapes.control,
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                        ) {
                            Text(
                                text = "提示：公共目录中的日志和备份文件可能包含对话或扩展运行内容，分享前请检查；以上目录位置固定，不随导出根目录改变。",
                                style = MaterialTheme.typography.bodySmall,
                                color = LocalKiyoriSettingsColors.current.secondaryText,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            )
                        }
                        automaticFilesError?.let {
                            Text(
                                text = it,
                                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
                item(key = "storage_rules") {
                    KiyoriSettingsGroupCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Info,
                                    contentDescription = null,
                                    tint = LocalKiyoriSettingsColors.current.accent,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = "路径生效规则",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = LocalKiyoriSettingsColors.current.primaryText,
                                )
                            }
                            Text(
                                text = "• 修改路径仅对新产生的任务生效，不会移动、合并或删除已有文件，也不会自动取得存储授权。",
                                style = MaterialTheme.typography.bodySmall,
                                color = LocalKiyoriSettingsColors.current.secondaryText,
                            )
                            Text(
                                text = "• 运行环境、依赖缓存、端侧模型、ToolPkg 私有数据与应用备份暂存由各模块独立管理，不随输出路径变更。",
                                style = MaterialTheme.typography.bodySmall,
                                color = LocalKiyoriSettingsColors.current.secondaryText,
                            )
                        }
                    }
                }
        }
        if (editing) {
            val previewValidationError = remember(draft) {
                runCatching { KiyoriExportPreferences.normalize(draft) }.exceptionOrNull()?.message
            }
            KiyoriAlertDialog(
                onDismissRequest = { if (!saving) editing = false },
                title = { Text("修改导出根目录") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        KiyoriOutlinedTextField(
                            value = draft,
                            onValueChange = {
                                draft = it
                                error = null
                            },
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !saving,
                            label = { Text("绝对路径") },
                            isError = error != null || (draft.isNotBlank() && previewValidationError != null),
                            supportingText = {
                                Text(
                                    error
                                        ?: previewValidationError
                                        ?: "须位于公共 Download 下的专用目录，以保持 Android MediaStore 导出兼容。",
                                )
                            },
                            colors = kiyoriSettingsOutlinedTextFieldColors(),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                        ) {
                            TextButton(
                                enabled = !saving && draft != defaultExportRoot,
                                onClick = {
                                    draft = defaultExportRoot
                                    error = null
                                },
                            ) {
                                Text("填入默认路径")
                            }
                        }
                    }
                },
                confirmButton = {
                    KiyoriDialogConfirmButton(
                        text = "保存",
                        enabled = !saving && previewValidationError == null,
                        busy = saving,
                        onClick = {
                            saving = true
                            scope.launch {
                                try {
                                    withContext(Dispatchers.IO) { KiyoriExportPreferences.save(context, draft) }
                                    exports = KiyoriExportPreferences.root(context)
                                    editing = false
                                    feedback.show("导出根目录已更新")
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (failure: Exception) {
                                    error = failure.message ?: "保存失败"
                                } finally {
                                    saving = false
                                }
                            }
                        },
                    )
                },
                dismissButton = {
                    KiyoriDialogDismissButton(
                        text = "取消",
                        enabled = !saving,
                        onClick = { editing = false },
                    )
                },
            )
        }
        if (showSandboxSheet) {
            RuntimeSandboxStorageSheet(
                onDismiss = { showSandboxSheet = false },
            )
        }
    }
}

@Composable
private fun StorageCapacityOverviewCard(
    capacity: KiyoriDeviceStorageCapacityState,
    onRefresh: () -> Unit,
) {
    val context = LocalContext.current
    val colors = LocalKiyoriSettingsColors.current
    val storage = capacity.capacity
    val highUsage = storage != null && storage.usedFraction >= 0.85f
    val barColor = if (highUsage) MaterialTheme.colorScheme.error else colors.accent

    KiyoriSettingsGroupCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                KiyoriSemanticIconBadge(
                    imageVector = Icons.Outlined.SdStorage,
                    tone = if (highUsage) KiyoriSemanticTone.RED else KiyoriSemanticTone.BLUE,
                    contentDescription = null,
                    containerSize = 38.dp,
                    iconSize = 20.dp,
                    toneIsAuthoritative = true,
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "设备内部存储",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.primaryText,
                        )
                        if (storage != null) {
                            val badgeColors = (if (highUsage) KiyoriSemanticTone.RED else KiyoriSemanticTone.BLUE).resolveColors()
                            Surface(shape = KiyoriUiShapes.small, color = badgeColors.container) {
                                Text(
                                    text = "已用 ${(storage.usedFraction * 100).toInt()}%",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = badgeColors.icon,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                    Text(
                        text = capacity.label(context),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryText,
                    )
                }
                IconButton(onClick = onRefresh, enabled = !capacity.loading) {
                    Icon(Icons.Outlined.Refresh, contentDescription = "刷新内部存储容量", modifier = Modifier.size(20.dp))
                }
            }
            if (capacity.loading) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(6.dp).clip(KiyoriUiShapes.pill))
            } else if (storage != null) {
                LinearProgressIndicator(
                    progress = { storage.usedFraction },
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(KiyoriUiShapes.pill),
                    color = barColor,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "已用 ${Formatter.formatFileSize(context, storage.usedBytes)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.secondaryText,
                    )
                    Text(
                        text = "剩余 ${Formatter.formatFileSize(context, storage.availableBytes)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.secondaryText,
                    )
                }
            }
        }
    }
}

@Composable
private fun StoragePathRow(
    title: String,
    path: String,
    icon: ImageVector,
    iconTone: KiyoriSemanticTone,
    badge: String? = null,
    monospacePath: Boolean = true,
    onCopy: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val colors = LocalKiyoriSettingsColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(start = 16.dp, end = 12.dp, top = 11.dp, bottom = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        KiyoriSemanticIconBadge(
            imageVector = icon,
            tone = iconTone,
            contentDescription = null,
            containerSize = 32.dp,
            iconSize = 18.dp,
            toneIsAuthoritative = true,
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    color = colors.primaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (badge != null) {
                    Surface(
                        shape = KiyoriUiShapes.small,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {
                        Text(
                            text = badge,
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.secondaryText,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                        )
                    }
                }
            }
            Text(
                text = path,
                style = if (monospacePath) {
                    MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
                } else {
                    MaterialTheme.typography.bodySmall
                },
                color = colors.secondaryText,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (onCopy != null) {
            IconButton(onClick = onCopy) {
                Icon(
                    imageVector = Icons.Outlined.ContentCopy,
                    contentDescription = "复制${title}路径",
                    tint = colors.mutedIcon,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = colors.mutedIcon,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun StorageInlinePathStrip(
    label: String,
    path: String,
    onCopy: () -> Unit,
) {
    val colors = LocalKiyoriSettingsColors.current
    Surface(
        shape = KiyoriUiShapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
                color = colors.accent,
            )
            Text(
                text = path,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                color = colors.secondaryText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onCopy, modifier = Modifier.size(44.dp)) {
                Icon(
                    imageVector = Icons.Outlined.ContentCopy,
                    contentDescription = "复制$label",
                    tint = colors.mutedIcon,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}
