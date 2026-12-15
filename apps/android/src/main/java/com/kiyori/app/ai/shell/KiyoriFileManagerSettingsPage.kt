package com.kiyori.app.ai.shell

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.outlined.AccessTime
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.FilterAlt
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.FolderSpecial
import androidx.compose.material.icons.outlined.FormatLineSpacing
import androidx.compose.material.icons.outlined.HideImage
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.RestoreFromTrash
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.ViewCompact
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.Workspaces
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.data.preferences.*
import com.ai.assistance.operit.data.preferences.FileManagerPreferences
import com.ai.assistance.operit.data.preferences.FileManagerSettings
import com.ai.assistance.operit.data.preferences.FileManagerSortMode
import com.ai.assistance.operit.data.preferences.resetBrowsing
import com.ai.assistance.operit.data.preferences.resetDrawerLayout
import com.ai.assistance.operit.data.preferences.validFileManagerStartPath
import com.kiyori.data.preferences.*
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSettingsTheme
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.feature.files.viewmodel.FileManagerHistoryStore
import com.kiyori.platform.util.AppLogger
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.KiyoriSearchField
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.settings.KiyoriCollapsingSettingsPage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal const val KIYORI_FILE_MANAGER_SETTINGS_PAGE_TITLE = "文件管理器"

/** 状态使用稳定枚举，调整显示文案不会改变操作分派或丢失恢复中的面板。 */
internal enum class FileSettingsPanel(val title: String) {
    LEFT_PATH("左列启动目录"), RIGHT_PATH("右列启动目录"),
    ANDROID_WORKSPACE("Android 工作区"), LINUX_WORKSPACE("Linux 工作区"),
    DENSITY("显示密度"), FILENAME_LINES("文件名行数"),
    IMAGE_FILTER("设置过滤图片大小"), DOCUMENT_FILTER("设置过滤文档大小"),
    SORT_MODE("初始排序依据"), SORT_DIRECTION("初始排序方向"), REFRESH("自动刷新间隔"),
    HIDDEN_ENTRIES("手动隐藏清单"), HIDDEN_LOCATIONS("隐藏的本地入口"),
    RECYCLE_HELP("回收与恢复说明"), CLEAR_SEARCH("清空搜索记录"),
    CLEAR_TASKS("清空已结束的任务记录"), RESET_BROWSING("恢复浏览默认设置"),
    RESET_DRAWER("恢复默认侧栏布局"),
}

internal fun fileManagerSortLabel(mode: FileManagerSortMode): String = when (mode) {
    FileManagerSortMode.NAME -> "名称"
    FileManagerSortMode.SIZE -> "大小"
    FileManagerSortMode.MODIFIED -> "修改时间"
    FileManagerSortMode.FORMAT -> "文件格式"
}

internal fun fileManagerSortDirectionLabel(mode: FileManagerSortMode, descending: Boolean): String = when (mode) {
    FileManagerSortMode.NAME, FileManagerSortMode.FORMAT -> if (descending) "降序" else "升序"
    FileManagerSortMode.SIZE -> if (descending) "从大到小" else "从小到大"
    FileManagerSortMode.MODIFIED -> if (descending) "从新到旧" else "从旧到新"
}

internal fun fileManagerDensityLabel(size: Float): String = when (size) {
    0.8f -> "紧凑"
    1f -> "标准"
    1.2f -> "宽松"
    else -> "自定义 · ${(size * 100).toInt()}%"
}

/** 页面仅投影两个既有存储；不接管浏览位置、权限或正在执行的任务。 */
@Composable
internal fun KiyoriFileManagerSettingsPage(onBack: () -> Unit, onOpenPermissions: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val preferences = remember(context) { FileManagerPreferences.getInstance(context) }
    val historyStore = remember(context) { FileManagerHistoryStore.getInstance(context) }
    val settings by preferences.state.collectAsState()
    val history by historyStore.state.collectAsState()
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var openDefaults by remember { mutableStateOf(false) }
    if (openDefaults) com.kiyori.feature.files.FileOpenDefaultsDialog { openDefaults = false }
    var panel by rememberSaveable { mutableStateOf<FileSettingsPanel?>(null) }
    var busy by remember { mutableStateOf(false) }
    var operationError by remember { mutableStateOf<String?>(null) }
    var historyReady by remember { mutableStateOf(false) }
    var historyError by remember { mutableStateOf(false) }
    var historyAttempt by remember { mutableIntStateOf(0) }

    LaunchedEffect(historyStore, historyAttempt) {
        historyReady = false
        historyError = false
        try {
            historyStore.load()
            historyReady = true
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) {
            historyError = true
            AppLogger.e("FileManagerSettings", "读取文件历史失败", failure)
        }
    }
    fun open(target: FileSettingsPanel) { if (!busy) { operationError = null; panel = target } }
    fun complete(message: String) {
        panel = null
        scope.launch { snackbar.currentSnackbarData?.dismiss(); snackbar.showSnackbar(message) }
    }
    val endedTasks = history.tasks.count { it.finishedAt != null }
    val runningTasks = history.tasks.size - endedTasks

    KiyoriSettingsTheme {
        Box(modifier.fillMaxSize()) {
            KiyoriCollapsingSettingsPage(title = KIYORI_FILE_MANAGER_SETTINGS_PAGE_TITLE, onBack = onBack) {
                item(key = "display") {
                    KiyoriSettingsGroupSection("浏览显示", "立即应用于双栏文件列表。") {
                        FileSettingsRow("显示密度", "同时调整文字、图标与行高", value = fileManagerDensityLabel(settings.itemSize), icon = Icons.Outlined.ViewCompact, iconTone = KiyoriSemanticTone.BLUE) { open(FileSettingsPanel.DENSITY) }
                        KiyoriSettingsDivider()
                        FileSettingsRow("文件名行数", "超过上限的名称省略显示", value = "最多 ${settings.filenameLines} 行", icon = Icons.Outlined.FormatLineSpacing, iconTone = KiyoriSemanticTone.PURPLE) { open(FileSettingsPanel.FILENAME_LINES) }
                        KiyoriSettingsDivider()
                        FileSettingsRow("时间显示到秒", "关闭后显示到分钟，始终保留完整年月日", checked = settings.showSeconds, icon = Icons.Outlined.AccessTime, iconTone = KiyoriSemanticTone.CYAN) { preferences.update { it.copy(showSeconds = !it.showSeconds) } }
                        KiyoriSettingsDivider()
                        FileSettingsRow("统计文件夹大小", "关闭可减少目录扫描；大型目录统计需要更多时间", checked = settings.showDirectorySizes, icon = Icons.Outlined.FolderOpen, iconTone = KiyoriSemanticTone.ORANGE) { preferences.update { it.copy(showDirectorySizes = !it.showDirectorySizes) } }
                    }
                }
                item(key = "hidden") {
                    KiyoriSettingsGroupSection("过滤与隐藏", "只控制显示，不删除或加密文件。") {
                        FileSettingsRow("过滤小图片", "只影响图片分类；实际目录和搜索仍可找到", value = fileSizeFilterLabel(settings.imageMinBytes), icon = Icons.Outlined.HideImage, iconTone = KiyoriSemanticTone.PINK) { open(FileSettingsPanel.IMAGE_FILTER) }
                        KiyoriSettingsDivider()
                        FileSettingsRow("过滤小文档", "只影响文档分类；实际目录和搜索仍可找到", value = fileSizeFilterLabel(settings.documentMinBytes), icon = Icons.Outlined.Description, iconTone = KiyoriSemanticTone.BLUE) { open(FileSettingsPanel.DOCUMENT_FILTER) }
                        KiyoriSettingsDivider()
                        FileSettingsRow("显示隐藏文件", "显示以“.”开头的文件和文件夹", checked = settings.showHiddenFiles, icon = Icons.Outlined.VisibilityOff, iconTone = KiyoriSemanticTone.PURPLE) { preferences.update { it.copy(showHiddenFiles = !it.showHiddenFiles) } }
                        KiyoriSettingsDivider()
                        FileSettingsRow("显示系统隐藏文件", "显示含“.nomedia”的文件夹中的媒体文件", checked = settings.showSystemHiddenFiles, icon = Icons.Outlined.FilterAlt, iconTone = KiyoriSemanticTone.CYAN) { preferences.update { it.copy(showSystemHiddenFiles = !it.showSystemHiddenFiles) } }
                        KiyoriSettingsDivider()
                        FileSettingsRow("显示手动隐藏文件", "临时查看隐藏清单中的项目，清单仍保留", checked = settings.showManuallyHiddenFiles, icon = Icons.Outlined.VisibilityOff, iconTone = KiyoriSemanticTone.ORANGE) { preferences.update { it.copy(showManuallyHiddenFiles = !it.showManuallyHiddenFiles) } }
                        KiyoriSettingsDivider()
                        FileSettingsRow("手动隐藏清单", "按路径或存储环境查找，取消单项或全部隐藏", value = "${settings.manuallyHiddenFiles.size} 项", icon = Icons.Outlined.FolderSpecial, iconTone = KiyoriSemanticTone.GREEN) { open(FileSettingsPanel.HIDDEN_ENTRIES) }
                    }
                }
                item(key = "browsing") {
                    KiyoriSettingsGroupSection("排序与刷新", "初始排序用于新会话，当前列表可单独调整。") {
                        FileSettingsRow("初始排序依据", "文件夹始终优先排列", value = fileManagerSortLabel(settings.sortMode), icon = Icons.AutoMirrored.Outlined.Sort, iconTone = KiyoriSemanticTone.BLUE) { open(FileSettingsPanel.SORT_MODE) }
                        KiyoriSettingsDivider()
                        FileSettingsRow("初始排序方向", "对文件夹和文件分别排序", value = fileManagerSortDirectionLabel(settings.sortMode, settings.sortDescending), icon = Icons.Outlined.SwapVert, iconTone = KiyoriSemanticTone.CYAN) { open(FileSettingsPanel.SORT_DIRECTION) }
                        KiyoriSettingsDivider()
                        FileSettingsRow("自动刷新间隔", "仅在文件管理器前台检查；网络存储至少间隔 30 秒", value = if (settings.refreshIntervalSeconds == 0) "关闭" else "${settings.refreshIntervalSeconds} 秒", icon = Icons.Outlined.Refresh, iconTone = KiyoriSemanticTone.GREEN) { open(FileSettingsPanel.REFRESH) }
                    }
                }
                item(key = "open-defaults") {
                    KiyoriSettingsGroupSection("文件打开", "音频与视频分别使用音乐和视频播放器。") {
                        FileSettingsRow("按格式设置默认打开方式", "可自定义、每次询问或恢复推荐方式", value = "${settings.openDefaults.size} 项", icon = Icons.Outlined.OpenInBrowser, iconTone = KiyoriSemanticTone.PURPLE) { openDefaults = true }
                    }
                }
                item(key = "paths") {
                    KiyoriSettingsGroupSection(
                        "目录与工作区",
                        "启动目录用于文件管理器新会话；Android/Linux 工作区与 AI 项目外聊天及产物默认根同步生效（项目内对话始终优先使用项目目录）。",
                    ) {
                        FileSettingsPathRow("左列启动目录", settings.leftStartPath.ifBlank { "默认打开手机内部存储" }, icon = Icons.Outlined.Folder, iconTone = KiyoriSemanticTone.BLUE) { open(FileSettingsPanel.LEFT_PATH) }
                        KiyoriSettingsDivider()
                        FileSettingsPathRow("右列启动目录", settings.rightStartPath.ifBlank { "默认打开手机内部存储" }, icon = Icons.Outlined.Folder, iconTone = KiyoriSemanticTone.CYAN) { open(FileSettingsPanel.RIGHT_PATH) }
                        KiyoriSettingsDivider()
                        FileSettingsPathRow("Android 工作区", settings.defaultWorkspacePath.ifBlank { android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS).resolve("Kiyori/workspace").absolutePath }, icon = Icons.Outlined.Workspaces, iconTone = KiyoriSemanticTone.GREEN) { open(FileSettingsPanel.ANDROID_WORKSPACE) }
                        KiyoriSettingsDivider()
                        FileSettingsPathRow("Linux 工作区", settings.linuxWorkspacePath, icon = Icons.Outlined.Terminal, iconTone = KiyoriSemanticTone.ORANGE) { open(FileSettingsPanel.LINUX_WORKSPACE) }
                    }
                }
                item(key = "drawer") {
                    KiyoriSettingsGroupSection("侧栏与书签", "管理常用入口的显示和排列。") {
                        FileSettingsRow("显示书签分类", "关闭不会删除书签或使桌面快捷方式失效", checked = settings.showBookmarks, icon = Icons.Outlined.BookmarkBorder, iconTone = KiyoriSemanticTone.ORANGE) { preferences.update { it.copy(showBookmarks = !it.showBookmarks) } }
                        KiyoriSettingsDivider()
                        FileSettingsRow("显示 AI 项目与工作区", "只控制侧栏与首页，不改变 AI 对话关联的项目目录", checked = settings.showWorkspaces, icon = Icons.Outlined.Workspaces, iconTone = KiyoriSemanticTone.BLUE) { preferences.update { it.copy(showWorkspaces = !it.showWorkspaces) } }
                        KiyoriSettingsDivider()
                        FileSettingsRow("新书签放在顶部", "只影响以后添加的书签", checked = settings.newBookmarksOnTop, icon = Icons.Outlined.BookmarkBorder, iconTone = KiyoriSemanticTone.PURPLE) { preferences.update { it.copy(newBookmarksOnTop = !it.newBookmarksOnTop) } }
                        KiyoriSettingsDivider()
                        FileSettingsRow("隐藏的本地入口", "逐项恢复到侧栏，保留名称与授权", value = "${settings.drawerHidden.size} 项", icon = Icons.Outlined.VisibilityOff, iconTone = KiyoriSemanticTone.CYAN) { open(FileSettingsPanel.HIDDEN_LOCATIONS) }
                    }
                }
                item(key = "storage") {
                    KiyoriSettingsGroupSection("存储与回收", "文件访问遵循系统授权；删除与永久删除分别确认。") {
                        FileSettingsRow("管理访问权限", "查看存储、Shizuku 与 Root 的授权状态", icon = Icons.Outlined.Security, iconTone = KiyoriSemanticTone.GREEN, onClick = onOpenPermissions)
                        KiyoriSettingsDivider()
                        FileSettingsRow("回收与恢复说明", "了解回收位置、同名冲突与永久删除", icon = Icons.Outlined.RestoreFromTrash, iconTone = KiyoriSemanticTone.BLUE) { open(FileSettingsPanel.RECYCLE_HELP) }
                    }
                }
                item(key = "history") {
                    KiyoriSettingsGroupSection("记录与重置", "历史仅保存在本机；清理不会删除实际文件或停止任务。") {
                        if (!historyReady) {
                            FileSettingsRow(if (historyError) "历史记录读取失败" else "正在读取历史记录",
                                if (historyError) "点按重试，原记录未被清空" else "读取完成后显示可清理数量",
                                icon = Icons.Outlined.History, iconTone = KiyoriSemanticTone.ORANGE,
                                enabled = historyError) { historyAttempt++ }
                            KiyoriSettingsDivider()
                        }
                        FileSettingsRow("清空搜索记录", "删除已保存的搜索条件与结果", value = if (historyReady) "${history.searches.size} 条" else "未读取",
                            icon = Icons.Outlined.DeleteSweep, iconTone = KiyoriSemanticTone.RED,
                            enabled = historyReady && history.searches.isNotEmpty()) { open(FileSettingsPanel.CLEAR_SEARCH) }
                        KiyoriSettingsDivider()
                        FileSettingsRow("清空已结束的任务记录", if (runningTasks > 0) "保留 $runningTasks 条进行中的任务记录" else "保留实际文件，不影响后续任务",
                            value = if (historyReady) "$endedTasks 条" else "未读取",
                            icon = Icons.Outlined.DeleteSweep, iconTone = KiyoriSemanticTone.RED,
                            enabled = historyReady && endedTasks > 0) { open(FileSettingsPanel.CLEAR_TASKS) }
                        KiyoriSettingsDivider()
                        FileSettingsRow("恢复浏览默认设置", "重置启动、显示、过滤、排序与刷新；保留侧栏、清单和历史", icon = Icons.Outlined.RestartAlt, iconTone = KiyoriSemanticTone.ORANGE) { open(FileSettingsPanel.RESET_BROWSING) }
                        KiyoriSettingsDivider()
                        FileSettingsRow("恢复默认侧栏布局", "恢复分类、内置入口与顺序，保留自建入口", icon = Icons.Outlined.RestartAlt, iconTone = KiyoriSemanticTone.CYAN) { open(FileSettingsPanel.RESET_DRAWER) }
                    }
                }
            }
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(16.dp))
        }
        panel?.let { current ->
            when (current) {
                FileSettingsPanel.IMAGE_FILTER, FileSettingsPanel.DOCUMENT_FILTER -> FileSizeFilterSheet(
                    title = current.title,
                    minimum = if (current == FileSettingsPanel.IMAGE_FILTER) settings.imageMinBytes else settings.documentMinBytes,
                    onDismiss = { panel = null },
                    onConfirm = { bytes ->
                        preferences.update { if (current == FileSettingsPanel.IMAGE_FILTER) it.copy(imageMinBytes = bytes)
                            else it.copy(documentMinBytes = bytes) }
                    },
                )
                FileSettingsPanel.LEFT_PATH, FileSettingsPanel.RIGHT_PATH, FileSettingsPanel.ANDROID_WORKSPACE, FileSettingsPanel.LINUX_WORKSPACE -> FileSettingsPathDialog(
                    panel = current, settings = settings, onDismiss = { panel = null },
                    onSave = { path ->
                        if (current == FileSettingsPanel.ANDROID_WORKSPACE || current == FileSettingsPanel.LINUX_WORKSPACE) {
                            val policy = com.kiyori.platform.storage.KiyoriArtifactStoragePolicy
                            val currentRoots = policy.roots(context)
                            val defaults = policy.normalizeRoots(null, null)
                            val nextAndroid = if (current == FileSettingsPanel.ANDROID_WORKSPACE) {
                                path.ifBlank { defaults.android }
                            } else {
                                currentRoots.android
                            }
                            val nextLinux = if (current == FileSettingsPanel.LINUX_WORKSPACE) {
                                path.ifBlank { defaults.linux }
                            } else {
                                currentRoots.linux
                            }
                            // Validate both stores before either write so an invalid root cannot split them.
                            val normalized = policy.normalizeRoots(nextAndroid, nextLinux)
                            policy.setRoots(context, normalized.android, normalized.linux)
                            try {
                                preferences.update { it.copy(
                                    defaultWorkspacePath = if (current == FileSettingsPanel.ANDROID_WORKSPACE) path else it.defaultWorkspacePath,
                                    linuxWorkspacePath = if (current == FileSettingsPanel.LINUX_WORKSPACE) path.ifBlank { "/workspace" } else it.linuxWorkspacePath,
                                ) }
                            } catch (failure: Exception) {
                                runCatching { policy.setRoots(context, currentRoots.android, currentRoots.linux) }
                                    .onFailure(failure::addSuppressed)
                                throw failure
                            }
                            complete("默认工作目录已保存，并与 AI 项目外默认目录同步")
                        } else {
                            preferences.update { when (current) {
                                FileSettingsPanel.LEFT_PATH -> it.copy(leftStartPath = path)
                                else -> it.copy(rightStartPath = path)
                            } }
                            complete("路径已保存；启动目录仅对新会话生效，已有文件不移动")
                        }
                    },
                )
                FileSettingsPanel.DENSITY, FileSettingsPanel.FILENAME_LINES, FileSettingsPanel.SORT_MODE,
                FileSettingsPanel.SORT_DIRECTION, FileSettingsPanel.REFRESH -> KiyoriSettingsSelectionSheet(
                    selection = fileSettingsSelection(current, settings, preferences),
                    onDismiss = { panel = null }, onSelect = { it.onSelect() },
                )
                FileSettingsPanel.HIDDEN_ENTRIES, FileSettingsPanel.HIDDEN_LOCATIONS -> FileSettingsHiddenSheet(
                    locations = current == FileSettingsPanel.HIDDEN_LOCATIONS,
                    settings = settings, preferences = preferences, onDismiss = { panel = null },
                )
                FileSettingsPanel.RECYCLE_HELP -> FileSettingsHelpDialog(onDismiss = { panel = null })
                else -> FileSettingsConfirmation(
                    panel = current, settings = settings, searchCount = history.searches.size, endedTasks = endedTasks,
                    busy = busy, error = operationError, onDismiss = { if (!busy) panel = null },
                    onConfirm = {
                        if (!busy) {
                            busy = true
                            operationError = null
                            scope.launch {
                                var success = false
                                try {
                                    when (current) {
                                        FileSettingsPanel.CLEAR_SEARCH -> historyStore.removeSearch(null)
                                        FileSettingsPanel.CLEAR_TASKS -> historyStore.removeTask(null)
                                        FileSettingsPanel.RESET_BROWSING -> preferences.update { it.resetBrowsing() }
                                        FileSettingsPanel.RESET_DRAWER -> preferences.update { it.resetDrawerLayout() }
                                    }
                                    success = true
                                } catch (cancelled: CancellationException) { throw cancelled }
                                catch (failure: Exception) {
                                    operationError = "操作未完成，请重试。原文件不受影响。"
                                    AppLogger.e("FileManagerSettings", "清理或重置失败", failure)
                                } finally { busy = false }
                                // 写入状态先结束，避免旧 Snackbar 的挂起回调清除下一次操作的 busy。
                                if (success) complete(when (current) {
                                    FileSettingsPanel.CLEAR_SEARCH -> "搜索记录已清空"
                                    FileSettingsPanel.CLEAR_TASKS -> "已结束的任务记录已清空"
                                    FileSettingsPanel.RESET_DRAWER -> "默认侧栏布局已恢复"
                                    else -> "浏览默认设置已恢复；启动位置与排序在新会话生效"
                                })
                            }
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun FileSettingsPathRow(
    title: String,
    path: String,
    icon: ImageVector? = null,
    iconTone: KiyoriSemanticTone = KiyoriSemanticTone.BLUE,
    onClick: () -> Unit,
) {
    val colors = LocalKiyoriSettingsColors.current
    // 路径使用整行宽度，避免与右侧“编辑”争抢空间；点击仍进入原路径编辑与校验流程。
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(
                horizontal = 16.dp,
                vertical = KIYORI_SETTINGS_ROW_VERTICAL_PADDING_DP.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icon?.let {
            KiyoriSemanticIconBadge(
                imageVector = it,
                tone = iconTone,
                contentDescription = null,
                containerSize = 32.dp,
                iconSize = 20.dp,
                toneIsAuthoritative = true,
            )
            Spacer(Modifier.width(12.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                title,
                color = colors.primaryText,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                path,
                Modifier.fillMaxWidth().padding(top = 4.dp),
                color = colors.secondaryText,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(5.dp))
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            "编辑$title",
            Modifier.size(18.dp),
            tint = colors.mutedIcon,
        )
    }
}

@Composable
internal fun FileSettingsRow(
    title: String,
    description: String,
    value: String? = null,
    checked: Boolean? = null,
    icon: ImageVector? = null,
    iconTone: KiyoriSemanticTone = KiyoriSemanticTone.BLUE,
    enabled: Boolean = true,
    onClick: () -> Unit,
) = KiyoriSettingsRow(
    title = title,
    description = description,
    value = value,
    icon = icon,
    iconTone = iconTone,
    kind = if (checked == null) KiyoriSettingsRowKind.NAVIGATION else KiyoriSettingsRowKind.TOGGLE,
    checked = checked == true,
    enabled = enabled,
    onClick = onClick,
)

private fun fileSettingsSelection(panel: FileSettingsPanel, settings: FileManagerSettings, preferences: FileManagerPreferences): KiyoriSettingsSelection {
    val options = when (panel) {
        FileSettingsPanel.DENSITY -> listOf(0.8f, 1f, 1.2f).let { sizes ->
            if (settings.itemSize in sizes) sizes else (sizes + settings.itemSize).sorted()
        }.map { size -> KiyoriSettingsSelectionOption(fileManagerDensityLabel(size),
            "文字、图标与行高缩放为 ${(size * 100).toInt()}%", settings.itemSize == size) { preferences.update { it.copy(itemSize = size) } } }
        FileSettingsPanel.FILENAME_LINES -> (1..6).map { lines -> KiyoriSettingsSelectionOption("最多 $lines 行",
            if (lines == 1) "列表更紧凑，长名称省略显示" else "显示更多名称内容，行高随内容增长", settings.filenameLines == lines) { preferences.update { it.copy(filenameLines = lines) } } }
        FileSettingsPanel.SORT_MODE -> FileManagerSortMode.entries.map { mode -> KiyoriSettingsSelectionOption(fileManagerSortLabel(mode),
            "文件夹优先；下次新建文件会话生效", settings.sortMode == mode) { preferences.update { it.copy(sortMode = mode) } } }
        FileSettingsPanel.SORT_DIRECTION -> listOf(false, true).map { descending -> KiyoriSettingsSelectionOption(fileManagerSortDirectionLabel(settings.sortMode, descending),
            "下次新建文件会话生效", settings.sortDescending == descending) { preferences.update { it.copy(sortDescending = descending) } } }
        FileSettingsPanel.REFRESH -> listOf(0, 3, 10, 30).map { seconds -> KiyoriSettingsSelectionOption(if (seconds == 0) "关闭" else "$seconds 秒",
            if (seconds == 0) "仍可从工具栏或下拉手动刷新" else "仅前台检查；网络存储至少间隔 30 秒", settings.refreshIntervalSeconds == seconds) { preferences.update { it.copy(refreshIntervalSeconds = seconds) } } }
        else -> error("Unsupported selection: $panel")
    }
    return KiyoriSettingsSelection(panel.title, options.first { it.selected }.label, options)
}

@Composable
private fun FileSettingsPathDialog(panel: FileSettingsPanel, settings: FileManagerSettings, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var value by rememberSaveable(panel) { mutableStateOf(when (panel) { FileSettingsPanel.LEFT_PATH -> settings.leftStartPath; FileSettingsPanel.RIGHT_PATH -> settings.rightStartPath; FileSettingsPanel.ANDROID_WORKSPACE -> settings.defaultWorkspacePath; else -> settings.linuxWorkspacePath }) }
    var error by remember { mutableStateOf<String?>(null) }
    KiyoriAlertDialog(onDismissRequest = onDismiss, title = { Text(panel.title) }, text = {
        Column(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val workspace = panel in setOf(FileSettingsPanel.ANDROID_WORKSPACE, FileSettingsPanel.LINUX_WORKSPACE)
            Text(if (workspace) "留空恢复默认路径；保存后同时更新文件管理器入口与 AI 项目外默认目录，不会迁移已有文件。" else
                "留空使用手机内部存储。只在下次新建文件会话时生效，不会移动文件。", style = MaterialTheme.typography.bodySmall)
            KiyoriOutlinedTextField(value, { value = it; error = null }, Modifier.fillMaxWidth(), singleLine = false,
                label = { Text("绝对目录路径") }, placeholder = { Text(if (panel == FileSettingsPanel.LINUX_WORKSPACE) "/workspace" else "/storage/emulated/0/Download") },
                isError = error != null, supportingText = { Text(error ?: "不使用 .、.. 或控制字符") })
        }
    }, confirmButton = { TextButton(onClick = {
        val input = value.trim()
        val clean = if (input == "/") "/" else input.trimEnd('/')
        if (clean.isNotEmpty() && !validFileManagerStartPath(clean)) error = "请输入以 / 开头的有效路径"
        else try {
            if (panel == FileSettingsPanel.LINUX_WORKSPACE && clean.isNotEmpty())
                com.kiyori.platform.storage.ArtifactPathRules.linuxRoot(clean)
            onSave(clean)
        } catch (failure: Exception) { error = failure.message ?: "保存失败" }
    }) { Text("保存") } }, dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } })
}

@Composable
private fun FileSettingsHiddenSheet(locations: Boolean, settings: FileManagerSettings, preferences: FileManagerPreferences, onDismiss: () -> Unit) {
    val entries = if (locations) settings.drawerHidden.toList().sorted() else settings.manuallyHiddenFiles.map { it.path }.sorted()
    var query by remember { mutableStateOf("") }
    val visible = entries.filter { it.contains(query.trim(), ignoreCase = true) }
    KiyoriAlertDialog(onDismissRequest = onDismiss, title = { Text(if (locations) "隐藏的本地入口" else "手动隐藏清单") }, text = {
        Column(Modifier.heightIn(max = 440.dp)) {
            Text("${entries.size} 项 · 只改变侧栏或列表显示，不修改文件", style = MaterialTheme.typography.bodySmall)
            KiyoriSearchField(query, { query = it }, Modifier.fillMaxWidth().padding(vertical = 8.dp), singleLine = true, label = { Text("筛选路径或名称") })
            if (visible.isEmpty()) Text(if (entries.isEmpty()) "暂无记录" else "没有匹配项", color = MaterialTheme.colorScheme.onSurfaceVariant)
            else androidx.compose.foundation.lazy.LazyColumn(Modifier.weight(1f, fill = false)) {
                items(visible) { entry ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(entry, Modifier.weight(1f), maxLines = 2)
                        TextButton(onClick = { preferences.update { current -> if (locations) current.copy(drawerHidden = current.drawerHidden - entry) else current.copy(manuallyHiddenFiles = current.manuallyHiddenFiles.filterNot { it.path == entry }.toSet()) } }) { Text("恢复") }
                    }
                }
            }
        }
    }, confirmButton = {
        TextButton(onClick = onDismiss) { Text("完成") }
    }, dismissButton = if (entries.isNotEmpty()) {
        {
            TextButton(
                onClick = {
                    preferences.update { current ->
                        if (locations) current.copy(drawerHidden = emptySet())
                        else current.copy(manuallyHiddenFiles = emptySet())
                    }
                },
            ) { Text("全部恢复") }
        }
    } else null)
}

@Composable
private fun FileSettingsHelpDialog(onDismiss: () -> Unit) = KiyoriAlertDialog(onDismissRequest = onDismiss, title = { Text("回收与恢复说明") }, text = {
    Column(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("本地删除会先移到源存储卷的回收目录，保留原始位置；回收失败会显示原因，不会静默改为永久删除。")
        Text("恢复时若原位置已有同名文件会停止操作，不覆盖现有文件。永久删除需再次确认，且无法恢复。")
        Text("网络和授权目录的能力由存储后端决定，未支持的操作会明确提示。")
    }
}, confirmButton = { TextButton(onClick = onDismiss) { Text("知道了") } })

@Composable
private fun FileSettingsConfirmation(panel: FileSettingsPanel, settings: FileManagerSettings, searchCount: Int, endedTasks: Int,
    busy: Boolean, error: String?, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val message = when (panel) {
        FileSettingsPanel.CLEAR_SEARCH -> "将清空 $searchCount 条搜索记录。当前目录和实际文件不会改变。"
        FileSettingsPanel.CLEAR_TASKS -> "将清空 $endedTasks 条已结束任务记录，进行中的任务和实际文件会保留。"
        FileSettingsPanel.RESET_DRAWER -> "将恢复分类、内置入口和顺序，保留自建入口、别名、授权和书签。"
        else -> "将恢复启动位置、显示、小文件过滤、排序和刷新偏好；侧栏、隐藏清单与历史记录会保留。"
    }
    KiyoriAlertDialog(onDismissRequest = { if (!busy) onDismiss() }, title = { Text(panel.title) }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { Text(message); error?.let { Text(it, color = MaterialTheme.colorScheme.error) } }
    }, confirmButton = { TextButton(enabled = !busy, onClick = onConfirm, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text(if (busy) "处理中…" else "确认") } },
        dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text("取消") } })
}
