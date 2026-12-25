package com.kiyori.feature.files.components

import android.os.Environment
import android.os.StatFs
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FlipToBack
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.models.*
import com.kiyori.design.theme.KIYORI_DRAWER_HEADER_TOP_SPACING_DP
import com.kiyori.design.theme.KIYORI_SECONDARY_BAR_CONTENT_HEIGHT_DP
import com.kiyori.design.theme.KIYORI_SECONDARY_BAR_VERTICAL_PADDING_DP
import com.kiyori.design.theme.KiyoriSearchGeometry
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriTextStyles
import com.kiyori.design.theme.KiyoriTopBarGeometry
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.kiyoriSurfaceColors
import com.kiyori.design.theme.rememberKiyoriUiTokens
import com.kiyori.design.theme.resolveColors
import com.kiyori.feature.browser.chrome.*
import com.kiyori.feature.browser.chrome.BrowserBottomBarAction
import com.kiyori.feature.browser.chrome.BrowserBottomBarSlot
import com.kiyori.feature.browser.chrome.WEB_SESSION_BROWSER_BOTTOM_ICON_SIZE_DP
import com.kiyori.feature.files.models.*
import com.kiyori.feature.files.models.FileManagerPane
import com.kiyori.ui.components.KiyoriActionRole
import com.kiyori.ui.components.KiyoriBottomBarRow
import com.kiyori.ui.components.KiyoriContentTheme
import com.kiyori.ui.components.KiyoriFolderIcon
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.KiyoriToolbarAction
import com.kiyori.ui.components.KiyoriTopBarActions
import com.kiyori.ui.components.kiyoriIconColor
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun FileManagerTopBar(
    currentPath: String,
    folderCount: Int, fileCount: Int, selectedCount: Int, storageLabel: String,
    isSearching: Boolean, refreshing: Boolean, hasFilter: Boolean, totalCount: Int,
    onExitFileManager: () -> Unit, onPathClick: () -> Unit, onOpenStorageDrawer: () -> Unit,
    onShowSearchDialog: () -> Unit, onShowFilter: () -> Unit, onShowSort: () -> Unit,
    canNavigateUp: Boolean, onNavigateUp: () -> Unit, onRefresh: () -> Unit,
) {
    // 文件工具继承产品画布和强调色；状态栏消费仍由原文件宿主持有。
    KiyoriContentTheme {
        val mist = kiyoriMistBackdropColors()
        Column(Modifier.fillMaxWidth()) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val title = "文件管理"
                val titleStyle = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
                val titleWidth = with(LocalDensity.current) {
                    rememberTextMeasurer().measure(title, style = titleStyle, maxLines = 1).size.width.toDp()
                }
                // 按实际字号给标题留位。换行后补回 Material 顶栏自带的 4dp 末端间距。
                val actionSize = KiyoriTopBarGeometry.action.dp
                val inlineWidth = titleWidth + actionSize * 6 + 16.dp
                val stackedActions = maxWidth < maxOf(352.dp, inlineWidth)
                val toolbarActions: @Composable () -> Unit = {
                    KiyoriTopBarActions {
                        KiyoriToolbarAction(Icons.Outlined.Search, "搜索当前列", KiyoriActionRole.NAVIGATE,
                            badge = isSearching, onClick = onShowSearchDialog)
                        KiyoriToolbarAction(Icons.Outlined.Tune, "筛选当前列", KiyoriActionRole.ORGANIZE,
                            selected = hasFilter, badge = hasFilter, onClick = onShowFilter)
                        KiyoriToolbarAction(Icons.AutoMirrored.Outlined.Sort, "排序当前列", KiyoriActionRole.ARRANGE, onClick = onShowSort)
                        KiyoriToolbarAction(Icons.Outlined.ArrowUpward, "上一级", KiyoriActionRole.NAVIGATE,
                            enabled = canNavigateUp, onClick = onNavigateUp)
                        KiyoriToolbarAction(Icons.Outlined.Refresh, "刷新当前列", KiyoriActionRole.EXECUTE,
                            loading = refreshing, onClick = onRefresh)
                    }
                }
                Column {
                    TopAppBar(
                        windowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
                        title = { Text(title, Modifier.semantics { heading() }, style = titleStyle, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        navigationIcon = {
                            IconButton(onClick = onExitFileManager) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回文件管理首页", Modifier.size(KiyoriSearchGeometry.icon.dp))
                            }
                        },
                        actions = { if (!stackedActions) toolbarActions() },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = mist.chromeFill,
                            scrolledContainerColor = mist.chromeFill,
                            titleContentColor = MaterialTheme.colorScheme.onSurface,
                            navigationIconContentColor = MaterialTheme.colorScheme.onSurface,
                            actionIconContentColor = MaterialTheme.colorScheme.onSurface,
                        ),
                    )
                    if (stackedActions) {
                        Row(
                            Modifier.fillMaxWidth().height(actionSize).background(mist.chromeFill)
                                .padding(end = (KiyoriTopBarGeometry.endPadding - KiyoriTopBarGeometry.materialEndPadding).dp),
                            horizontalArrangement = Arrangement.End,
                        ) {
                            toolbarActions()
                        }
                    }
                }
            }
            HorizontalDivider(thickness = KiyoriSurfaceTokens.outlineWidth, color = mist.chromeHairline)
            // 与 AI 第二栏一致：晨雾凹槽条，36dp 内容加上下各 2dp；背景铺满全宽，内容避让横屏安全区。
            Surface(color = mist.sunkenFill, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                    .padding(vertical = KIYORI_SECONDARY_BAR_VERTICAL_PADDING_DP.dp)
                    .heightIn(min = KIYORI_SECONDARY_BAR_CONTENT_HEIGHT_DP.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onOpenStorageDrawer, modifier = Modifier.padding(start = 4.dp).requiredSize(KIYORI_SECONDARY_BAR_CONTENT_HEIGHT_DP.dp)) {
                        Icon(Icons.Rounded.Storage, "切换存储位置", tint = kiyoriIconColor(Icons.Rounded.Storage))
                    }
                    // 点击区域随紧凑栏高布局，避免 clickable Surface 的默认最小高度将第二栏撑回 48dp。
                    Column(Modifier.weight(1f).heightIn(min = KIYORI_SECONDARY_BAR_CONTENT_HEIGHT_DP.dp)
                        .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onPathClick)
                        .padding(horizontal = 4.dp), verticalArrangement = Arrangement.Center) {
                        LeadingEllipsisPath(currentPath, MaterialTheme.typography.labelMedium)
                        FileManagerFittedText(
                            text = buildString {
                                append("文件夹: $folderCount 文件: $fileCount")
                                if (hasFilter) append(" 显示: ${folderCount + fileCount}/$totalCount")
                                if (selectedCount > 0) append(" 已选: $selectedCount")
                                if (storageLabel.isNotBlank()) append(" $storageLabel")
                            },
                            modifier = Modifier.fillMaxWidth(),
                            style = KiyoriTextStyles.tabular(MaterialTheme.typography.labelSmall),
                        )
                    }
                }
            }
            HorizontalDivider(thickness = KiyoriSurfaceTokens.outlineWidth, color = mist.chromeHairline)
        }
    }
}

@Composable
fun FileManagerBottomBar(
    canGoBack: Boolean, canGoForward: Boolean, activePane: FileManagerPane,
    onBack: () -> Unit, onForward: () -> Unit, onNew: () -> Unit,
    onMirrorPath: () -> Unit, onOpenMenu: () -> Unit, canCreate: Boolean,
    selectionMode: Boolean = false,
    allSelected: Boolean = false,
    onSelectAll: () -> Unit = {},
    onInvertSelection: () -> Unit = {},
    onCancelSelection: () -> Unit = {},
    onMoreSelection: () -> Unit = {},
) {
    KiyoriContentTheme {
        val mist = kiyoriMistBackdropColors()
        Column(Modifier.fillMaxWidth()) {
            HorizontalDivider(thickness = KiyoriSurfaceTokens.outlineWidth, color = mist.chromeHairline)
            Surface(color = mist.chromeFill, contentColor = MaterialTheme.colorScheme.onSurface) {
                KiyoriBottomBarRow {
                if (selectionMode) {
                    BrowserBottomBarSlot(if (allSelected) "已全选" else "全选", onSelectAll) {
                        Icon(
                            Icons.Outlined.SelectAll,
                            null,
                            Modifier.size(WEB_SESSION_BROWSER_BOTTOM_ICON_SIZE_DP.dp),
                            tint = if (allSelected) MaterialTheme.colorScheme.primary else LocalContentColor.current,
                        )
                    }
                    BrowserBottomBarSlot("反选", onInvertSelection) {
                        Icon(Icons.Outlined.FlipToBack, null, Modifier.size(WEB_SESSION_BROWSER_BOTTOM_ICON_SIZE_DP.dp))
                    }
                    BrowserBottomBarSlot("取消选择", onCancelSelection) {
                        Icon(Icons.Outlined.Close, null, Modifier.size(WEB_SESSION_BROWSER_BOTTOM_ICON_SIZE_DP.dp))
                    }
                    BrowserBottomBarSlot("更多选择", onMoreSelection) {
                        Icon(Icons.Outlined.Tune, null, Modifier.size(WEB_SESSION_BROWSER_BOTTOM_ICON_SIZE_DP.dp))
                    }
                    BrowserBottomBarAction(R.drawable.ic_kiyori_tool_toolbox, "菜单", onOpenMenu)
                } else {
                    BrowserBottomBarAction(R.drawable.ic_kiyori_browser_bottom_back, "后退", onBack, canGoBack)
                    BrowserBottomBarAction(R.drawable.ic_kiyori_browser_bottom_forward, "前进", onForward, canGoForward)
                    BrowserBottomBarSlot("新建", onNew, canCreate) {
                        Icon(Icons.Outlined.Add, null, Modifier.size(WEB_SESSION_BROWSER_BOTTOM_ICON_SIZE_DP.dp))
                    }
                    BrowserBottomBarSlot(if (activePane == FileManagerPane.LEFT) "将左栏位置同步到右栏" else "将右栏位置同步到左栏", onMirrorPath) {
                        // 同一 SyncAlt 图标分上下半部着色，保持原有箭头轮廓及位置。
                        val ink = LocalContentColor.current
                        val upper = if (activePane == FileManagerPane.LEFT) ink else ink.copy(alpha = 0.38f)
                        val lower = if (activePane == FileManagerPane.RIGHT) ink else ink.copy(alpha = 0.38f)
                        Box(Modifier.size(WEB_SESSION_BROWSER_BOTTOM_ICON_SIZE_DP.dp)) {
                            Icon(Icons.Rounded.SyncAlt, null, Modifier.fillMaxSize().drawWithContent {
                                clipRect(bottom = size.height / 2f) { this@drawWithContent.drawContent() }
                            }, tint = upper)
                            Icon(Icons.Rounded.SyncAlt, null, Modifier.fillMaxSize().drawWithContent {
                                clipRect(top = size.height / 2f) { this@drawWithContent.drawContent() }
                            }, tint = lower)
                        }
                    }
                    BrowserBottomBarAction(R.drawable.ic_kiyori_tool_toolbox, "菜单", onOpenMenu)
                }
            }
            }
        }
    }
}

data class FileManagerStorageEntry(
    val title: String,
    val path: String,

    val environment: String? = null,
    val subtitle: String? = null,
    val bookmarkUri: String? = null,
    val fileBookmark: com.ai.assistance.operit.data.preferences.ApiPreferences.FileBookmark? = null,
    val category: String = "本地",
    val network: com.ai.assistance.operit.core.tools.defaultTool.standard.NetworkStorageProfile? = null,
    val isDefaultDirectory: Boolean = false,
    val legacyWorkspace: Boolean = false,
    val isRuntimeCustomWorkspace: Boolean = false,
)

data class FileManagerAiProjectFolderItem(
    val path: String,
    val environment: String?,
    val isPrimary: Boolean,
)

data class FileManagerAiProjectEntry(
    val projectId: String,
    val title: String,
    val folders: List<FileManagerAiProjectFolderItem>,
    val pinned: Boolean = false,
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FileManagerStorageDrawer(
    entries: List<FileManagerStorageEntry>,
    onSelect: (FileManagerStorageEntry) -> Unit,
    onAddBookmark: () -> Unit,
    onManageEntry: (FileManagerStorageEntry) -> Unit,
    onDismiss: () -> Unit,
    onRecycleBin: () -> Unit,
    onArchivePasswords: () -> Unit = {},
    currentPath: String,
    currentEnvironment: String?,
    showBookmarks: Boolean = true,
    showWorkspaces: Boolean = true,
    onAddNetwork: () -> Unit = {},
    onAddNetworkGroup: () -> Unit = {},
    networkGroups: List<String> = emptyList(),
    aiProjects: List<FileManagerAiProjectEntry> = emptyList(),
    onOpenAiProjectFolder: (path: String, environment: String?) -> Unit = { _, _ -> },
    onManageAiProject: (FileManagerAiProjectEntry) -> Unit = {},
    onManageAiProjectFolder: (FileManagerAiProjectEntry, FileManagerAiProjectFolderItem) -> Unit = { _, _ -> },
) {
    var showAdd by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
        .padding(end = 8.dp).verticalScroll(rememberScrollState())) {
        Spacer(Modifier.height(KIYORI_DRAWER_HEADER_TOP_SPACING_DP.dp))
        KiyoriContentTheme {
            val network = com.kiyori.ui.components.LocalKiyoriDrawerNetworkStatus.current
            com.kiyori.ui.components.KiyoriDrawerStatusHeader(
                section = "文件管理器", isNetworkAvailable = network.isAvailable, networkType = network.type,
            ) {
                // 操作按钮保留完整触摸区，但不撑高标题行、改变标题的顶部基线。
                Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
                    IconButton(onClick = { showAdd = true }, modifier = Modifier.requiredSize(48.dp)) { Icon(Icons.Outlined.MoreVert, "添加存储或分组") }
                    DropdownMenu(
                        expanded = showAdd,
                        onDismissRequest = { showAdd = false },
                        shape = KiyoriUiShapes.card,
                        containerColor = kiyoriSurfaceColors().popup,
                    ) {
                        DropdownMenuItem(text = { Text("本地存储") }, onClick = { showAdd = false; onAddBookmark() })
                        DropdownMenuItem(text = { Text("网络存储") }, onClick = { showAdd = false; onAddNetwork() })
                        DropdownMenuItem(text = { Text("网络分组") }, onClick = { showAdd = false; onAddNetworkGroup() })
                    }
                }
            }
        }
        listOf("本地", "工作区", "项目", "网络", "书签", "工具").filter {
            (it != "书签" || showBookmarks) && ((it != "项目" && it != "工作区") || showWorkspaces)
        }.forEach { category ->
            var expanded by androidx.compose.runtime.saveable.rememberSaveable(category) { mutableStateOf(true) }
            CompactStorageRow(
                headlineContent = { Text(category, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium) },
                trailingContent = { Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, if (expanded) "收起$category" else "展开$category") },
                modifier = Modifier.clickable { expanded = !expanded },
            )
            if (expanded) {
                val items = entries.filter { it.category == category }
                if (category == "项目") {
                    if (aiProjects.isEmpty()) {
                        Text(
                            "长按目录 → 加项目",
                            Modifier.padding(start = 28.dp, bottom = 12.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        aiProjects.forEach { project ->
                            if (project.folders.size <= 1) {
                                val folder = project.folders.firstOrNull()
                                if (folder != null) {
                                    CompactStorageRow(
                                        headlineContent = {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                            ) {
                                                Text(
                                                    project.title,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f, fill = false),
                                                )
                                                if (project.pinned) {
                                                    Icon(
                                                        Icons.Outlined.PushPin,
                                                        contentDescription = null,
                                                        modifier = Modifier.size(12.dp),
                                                        tint = MaterialTheme.colorScheme.primary,
                                                    )
                                                }
                                            }
                                        },
                                        supportingContent = { LeadingEllipsisPath(folder.path) },
                                        leadingContent = { KiyoriFolderIcon(Icons.Rounded.Workspaces, null, tint = KiyoriSemanticTone.PURPLE.resolveColors().icon) },
                                        selected = folder.path == currentPath && folder.environment.orEmpty().removePrefix("android") == currentEnvironment.orEmpty().removePrefix("android"),
                                        modifier = Modifier.padding(start = 12.dp, end = 8.dp).combinedClickable(
                                            onClick = { onOpenAiProjectFolder(folder.path, folder.environment) },
                                            onLongClick = { onManageAiProject(project) },
                                            onLongClickLabel = "管理项目 ${project.title}",
                                        ),
                                    )
                                }
                            } else {
                                var projectExpanded by androidx.compose.runtime.saveable.rememberSaveable("ai-proj-${project.projectId}") { mutableStateOf(false) }
                                CompactStorageRow(
                                    headlineContent = {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            Text(
                                                project.title,
                                                style = MaterialTheme.typography.bodySmall,
                                                fontWeight = FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f, fill = false),
                                            )
                                            if (project.pinned) {
                                                Icon(
                                                    Icons.Outlined.PushPin,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(12.dp),
                                                    tint = MaterialTheme.colorScheme.primary,
                                                )
                                            }
                                        }
                                    },
                                    supportingContent = { Text("${project.folders.size} 个绑定目录 · 长按管理", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) },
                                    leadingContent = { KiyoriFolderIcon(Icons.Rounded.Workspaces, null, tint = KiyoriSemanticTone.PURPLE.resolveColors().icon) },
                                    trailingContent = { Icon(if (projectExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null) },
                                    modifier = Modifier.padding(start = 12.dp, end = 8.dp).combinedClickable(
                                        onClick = { projectExpanded = !projectExpanded },
                                        onLongClick = { onManageAiProject(project) },
                                        onLongClickLabel = "管理项目 ${project.title}",
                                    ),
                                )
                                if (projectExpanded) {
                                    project.folders.forEach { folder ->
                                        val label = folder.path.trimEnd('/').substringAfterLast('/').ifBlank { folder.path }
                                        CompactStorageRow(
                                            headlineContent = {
                                                Text(
                                                    if (folder.isPrimary) "$label · 主目录" else label,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            },
                                            supportingContent = { LeadingEllipsisPath(folder.path) },
                                            leadingContent = {
                                                Icon(
                                                    if (folder.environment == "linux") Icons.Rounded.Terminal else Icons.Rounded.Folder,
                                                    null,
                                                    modifier = Modifier.size(18.dp),
                                                    tint = (if (folder.environment == "linux") KiyoriSemanticTone.GREEN else KiyoriSemanticTone.BLUE).resolveColors().icon,
                                                )
                                            },
                                            selected = folder.path == currentPath && folder.environment.orEmpty().removePrefix("android") == currentEnvironment.orEmpty().removePrefix("android"),
                                            modifier = Modifier.padding(start = 28.dp, end = 8.dp).combinedClickable(
                                                onClick = { onOpenAiProjectFolder(folder.path, folder.environment) },
                                                onLongClick = { onManageAiProjectFolder(project, folder) },
                                                onLongClickLabel = "管理目录 $label",
                                            ),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                items.filter { category != "网络" && category != "项目" && (!it.isDefaultDirectory || showWorkspaces) }.forEach { entry ->
                    CompactStorageRow(
                        headlineContent = { Text(entry.title, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                        supportingContent = {
                            LeadingEllipsisPath(entry.subtitle ?: entry.path)
                            if (category == "本地" && !entry.isDefaultDirectory && entry.environment.isNullOrBlank()) StorageUsageIndicator(entry.path)
                        },
                        leadingContent = { KiyoriFolderIcon(when {
                            entry.isDefaultDirectory && entry.environment == "linux" -> Icons.Rounded.Terminal
                            entry.isDefaultDirectory || category == "工作区" -> Icons.Rounded.Workspaces
                            category == "网络" -> Icons.Rounded.Cloud
                            category == "书签" -> Icons.Rounded.Bookmark
                            entry.environment.equals("sandbox:codex", ignoreCase = true) -> Icons.Rounded.Terminal
                            entry.environment.equals("sandbox:antigravity", ignoreCase = true) -> Icons.Rounded.RocketLaunch
                            else -> if (entry.environment == "linux") Icons.Rounded.Terminal else Icons.Rounded.Folder
                        }, null, tint = when {
                            entry.isDefaultDirectory && entry.environment == "linux" -> KiyoriSemanticTone.GREEN
                            entry.isDefaultDirectory || category == "工作区" -> KiyoriSemanticTone.PURPLE
                            category == "书签" -> KiyoriSemanticTone.ORANGE
                            entry.environment.equals("sandbox:codex", ignoreCase = true) -> KiyoriSemanticTone.GREEN
                            entry.environment.equals("sandbox:antigravity", ignoreCase = true) -> KiyoriSemanticTone.PURPLE
                            else -> if (entry.environment == "linux") KiyoriSemanticTone.GREEN else KiyoriSemanticTone.BLUE
                        }.resolveColors().icon) },
                        selected = entry.path == currentPath && entry.environment.orEmpty().removePrefix("android") == currentEnvironment.orEmpty().removePrefix("android"),
                            modifier = Modifier.padding(start = 12.dp, end = 8.dp).combinedClickable(
                                onClick = { onSelect(entry) },
                                onLongClick = if (entry.isFixedLocal || entry.isRuntimeCustomWorkspace) null else ({ onManageEntry(entry) }),
                                onLongClickLabel = "管理${entry.title}",
                            ),
                        )
                }
                if (category == "网络") {
                    (listOf("") + networkGroups + items.mapNotNull { it.network?.group }).distinct().forEach { group ->
                        var groupExpanded by androidx.compose.runtime.saveable.rememberSaveable(group) { mutableStateOf(true) }
                        val grouped = items.filter { it.network?.group == group }
                        if (group.isNotEmpty()) CompactStorageRow(
                            headlineContent = { Text(group, style = MaterialTheme.typography.labelLarge) },
                            trailingContent = { Icon(if (groupExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null) },
                            modifier = Modifier.padding(start = 20.dp).clickable { groupExpanded = !groupExpanded },
                        )
                        if (groupExpanded) grouped.forEach { entry -> CompactStorageRow(
                            headlineContent = { Text(entry.title, style = MaterialTheme.typography.bodySmall) },
                            supportingContent = { LeadingEllipsisPath(entry.subtitle.orEmpty(), MaterialTheme.typography.bodySmall) },
                            leadingContent = { Icon(Icons.Rounded.Cloud, null, tint = KiyoriSemanticTone.CYAN.resolveColors().icon) },
                            modifier = Modifier.padding(start = 20.dp).combinedClickable(
                                onClick = { onSelect(entry) }, onLongClick = { onManageEntry(entry) }, onLongClickLabel = "管理${entry.title}",
                            ),
                        ) }
                    }
                    if (items.isEmpty()) TextButton(onClick = onAddNetwork, shape = KiyoriUiShapes.control, modifier = Modifier.padding(start = 16.dp)) { Text("添加网络存储") }
                }
                if (category == "书签" && items.isEmpty()) Text("长按项目 → 加书签", Modifier.padding(start = 28.dp, bottom = 12.dp), style = MaterialTheme.typography.bodySmall)
                if (category == "工具") CompactStorageRow(
                    headlineContent = { Text("回收站", style = MaterialTheme.typography.bodySmall) }, leadingContent = { Icon(Icons.Rounded.RestoreFromTrash, null, tint = KiyoriSemanticTone.RED.resolveColors().icon) },
                    supportingContent = { Text("恢复或彻底删除", style = MaterialTheme.typography.labelSmall) },
                    modifier = Modifier.padding(start = 12.dp).clickable(onClick = onRecycleBin),
                )
                if (category == "工具") CompactStorageRow(
                    headlineContent = { Text("密码管理箱", style = MaterialTheme.typography.bodySmall) },
                    leadingContent = { Icon(Icons.Rounded.Key, null, tint = MaterialTheme.colorScheme.primary) },
                    supportingContent = { Text("压缩包密码与自动匹配", style = MaterialTheme.typography.labelSmall) },
                    modifier = Modifier.padding(start = 12.dp).clickable(onClick = onArchivePasswords),
                )
            }
        }
    }
}

/** 路径从左侧省略，保留末级目录，便于区分相同名称的存储位置。 */
@Composable
private fun LeadingEllipsisPath(path: String, style: TextStyle = LocalTextStyle.current) {
    // 交给文本布局按真实可用宽度省略，避免固定字符数截断、宽字体溢出或拆断 Unicode。
    Text(path, modifier = Modifier.fillMaxWidth(), style = style, maxLines = 1, softWrap = false,
        overflow = TextOverflow.StartEllipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** 不使用 Material ListItem 的多行最小高度，视觉紧凑，同时保留完整行的 48dp 触摸区；未选中行透出侧栏晨雾玻璃底。 */
@Composable
private fun CompactStorageRow(
    headlineContent: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    supportingContent: (@Composable () -> Unit)? = null,
    leadingContent: (@Composable () -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null,
    selected: Boolean = false,
) {
    val mist = kiyoriMistBackdropColors()
    val scheme = MaterialTheme.colorScheme
    val rowTokens = if (selected) {
        resolveFileItemVisualTokens(
            state = FileItemVisualState.SELECTED,
            scheme = scheme,
            mist = mist,
        )
    } else {
        null
    }
    Row(
        modifier
            .fillMaxWidth()
            .clip(KiyoriUiShapes.control)
            .background(rowTokens?.containerColor ?: androidx.compose.ui.graphics.Color.Transparent)
            .then(
                if (rowTokens != null) {
                    Modifier.drawWithContent {
                        drawContent()
                        val strokePx = KiyoriSurfaceTokens.outlineWidth.toPx().coerceAtLeast(1.dp.toPx())
                        val half = strokePx / 2f
                        val radiusPx = 14.dp.toPx()
                        drawRoundRect(
                            color = rowTokens.borderColor,
                            topLeft = androidx.compose.ui.geometry.Offset(half, half),
                            size = androidx.compose.ui.geometry.Size(
                                (size.width - strokePx).coerceAtLeast(0f),
                                (size.height - strokePx).coerceAtLeast(0f),
                            ),
                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(radiusPx, radiusPx),
                            style = androidx.compose.ui.graphics.drawscope.Stroke(width = strokePx),
                        )
                    }
                } else {
                    Modifier
                },
            )
            .heightIn(min = 48.dp)
            .padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (leadingContent != null) Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) { leadingContent() }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (rowTokens != null) {
                CompositionLocalProvider(LocalContentColor provides rowTokens.titleColor) {
                    headlineContent()
                }
            } else {
                headlineContent()
            }
            if (supportingContent != null) ProvideTextStyle(MaterialTheme.typography.labelSmall) { supportingContent() }
        }
        trailingContent?.invoke()
    }
}

fun defaultFileManagerStorageEntries(
    workspacePath: String,
    externalStoragePath: String = Environment.getExternalStorageDirectory().absolutePath,
): List<FileManagerStorageEntry> = listOf(
    FileManagerStorageEntry("根目录", "/", subtitle = "/"),
    FileManagerStorageEntry("内部存储", externalStoragePath, subtitle = externalStoragePath),
    FileManagerStorageEntry("Linux", "/", environment = "linux", subtitle = "/"),
    FileManagerStorageEntry("Codex", "/", environment = "sandbox:codex", subtitle = "/ · Codex 运行时"),
    FileManagerStorageEntry("Antigravity", "/", environment = "sandbox:antigravity", subtitle = "/ · Antigravity 运行时"),
    FileManagerStorageEntry("Android 工作区", workspacePath, category = "工作区", isDefaultDirectory = true),
    FileManagerStorageEntry("Linux 工作区", "/workspace", environment = "linux", category = "工作区", isDefaultDirectory = true),
)

@Composable
private fun StorageUsageIndicator(path: String) {
    val usage by produceState<Pair<Long, Long>?>(null, path) {
        value = withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { StatFs(path).let { it.totalBytes - it.availableBytes to it.totalBytes } }.getOrNull()
        }
    }
    usage?.let { (used, total) ->
        val fraction = if (total > 0) (used.toFloat() / total).coerceIn(0f, 1f) else 0f
        Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
            Text("已用 ${compactStorageSize(used)} / ${compactStorageSize(total)} · ${(fraction * 100).toInt()}%", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            LinearProgressIndicator(progress = { fraction }, Modifier.fillMaxWidth().height(3.dp).clip(KiyoriUiShapes.extraSmall))
        }
    } ?: Text("容量暂不可用", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

private fun compactStorageSize(bytes: Long): String {
    val units = arrayOf("B", "K", "M", "G", "T")
    var value = bytes.toDouble(); var index = 0
    while (value >= 1024 && index < units.lastIndex) { value /= 1024; index++ }
    return if (index == 0) "${value.toLong()}B" else String.format(java.util.Locale.US, "%.2f%s", value, units[index])
}
