package com.kiyori.feature.files.components

import android.os.Environment
import android.os.StatFs
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.DeleteOutline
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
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
import com.kiyori.design.theme.kiyoriPressScale
import com.kiyori.design.theme.kiyoriSurfaceColors
import com.kiyori.design.theme.rememberKiyoriUiTokens
import com.kiyori.design.theme.resolveColors
import com.kiyori.feature.files.models.*
import com.kiyori.feature.files.models.FileManagerPane
import com.kiyori.ui.components.KIYORI_ACTION_BAR_ICON_SIZE_DP
import com.kiyori.ui.components.KiyoriActionRole
import com.kiyori.ui.components.KiyoriContentTheme
import com.kiyori.ui.components.KiyoriFloatingCapsuleBottomBar
import com.kiyori.ui.components.KiyoriFloatingCapsuleBottomBarItem
import com.kiyori.ui.components.KiyoriFolderIcon
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.KiyoriToolbarAction
import com.kiyori.ui.components.KiyoriTopBarActions
import com.kiyori.ui.components.kiyoriIconColor
import androidx.compose.ui.res.painterResource
import kotlinx.coroutines.withContext

internal data class FileBreadcrumbSegment(
    val label: String,
    val targetPath: String,
)

/**
 * 将本地 Android/Linux 路径、回收站路径或压缩包虚拟路径（含嵌套 `!/`）拆解为可点面包屑胶囊序列，
 * 折叠 `/storage/emulated/0` 与 `/sdcard` 为友好根标签「内部存储」，并保留每一级的精确跳转路径。
 * 注意：仅在整段路径全为空白时回退至根目录，绝不对有效路径调用 `.trim()`，以完整保留含首尾空格的真实目录名。
 */
internal fun resolveFileBreadcrumbSegments(path: String): List<FileBreadcrumbSegment> {
    if (path.isBlank() || path == "/") {
        return listOf(FileBreadcrumbSegment(label = "/", targetPath = "/"))
    }
    if (path == "/回收站" || path == "/回收站/") {
        return listOf(FileBreadcrumbSegment(label = "回收站", targetPath = "/回收站"))
    }

    val archiveParts = path.split("!/")
    val segments = mutableListOf<FileBreadcrumbSegment>()
    val basePart = archiveParts.first()

    fun normalizeSlashesPreservingSpaces(rawPath: String): String {
        val collapsed = rawPath.replace(Regex("/+"), "/")
        return if (collapsed.length > 1) collapsed.trimEnd('/') else collapsed
    }

    fun appendFsSegments(rawPath: String, isArchiveFileLeaf: Boolean) {
        val normalized = normalizeSlashesPreservingSpaces(rawPath)
        val (rootPrefix, rootLabel, remainder) = when {
            normalized == "/storage/emulated/0" ->
                Triple("/storage/emulated/0", "内部存储", "")
            normalized.startsWith("/storage/emulated/0/") ->
                Triple("/storage/emulated/0", "内部存储", normalized.removePrefix("/storage/emulated/0/"))
            normalized == "/sdcard" ->
                Triple("/sdcard", "内部存储", "")
            normalized.startsWith("/sdcard/") ->
                Triple("/sdcard", "内部存储", normalized.removePrefix("/sdcard/"))
            normalized.startsWith("/") ->
                Triple("/", "/", normalized.removePrefix("/"))
            else ->
                Triple("", "", normalized)
        }

        if (rootLabel.isNotEmpty()) {
            segments += FileBreadcrumbSegment(label = rootLabel, targetPath = rootPrefix)
        }
        val children = remainder.split('/').filter { it.isNotEmpty() }
        var current = rootPrefix
        children.forEachIndexed { index, part ->
            current = when {
                current.isEmpty() -> part
                current == "/" -> "/$part"
                else -> "$current/$part"
            }
            val isLeaf = isArchiveFileLeaf && index == children.lastIndex
            segments += FileBreadcrumbSegment(
                label = part,
                targetPath = if (isLeaf) "$current!/" else current,
            )
        }
    }

    if (archiveParts.size == 1) {
        appendFsSegments(basePart, isArchiveFileLeaf = false)
    } else {
        appendFsSegments(basePart, isArchiveFileLeaf = true)
        var archivePrefix = normalizeSlashesPreservingSpaces(basePart) + "!/"
        for (i in 1 until archiveParts.size) {
            val isLastChunk = i == archiveParts.lastIndex
            val innerParts = archiveParts[i].split('/').filter { it.isNotEmpty() }
            var relPath = ""
            innerParts.forEachIndexed { idx, part ->
                relPath = if (relPath.isEmpty()) part else "$relPath/$part"
                val isNestedArchiveLeaf = !isLastChunk && idx == innerParts.lastIndex
                val target = if (isNestedArchiveLeaf) "$archivePrefix$relPath!/" else "$archivePrefix$relPath"
                segments += FileBreadcrumbSegment(label = part, targetPath = target)
            }
            if (!isLastChunk) {
                archivePrefix = "$archivePrefix$relPath!/"
            }
        }
    }

    return segments.ifEmpty { listOf(FileBreadcrumbSegment(label = "/", targetPath = "/")) }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
fun FileManagerTopBar(
    currentPath: String,
    folderCount: Int, fileCount: Int, selectedCount: Int, storageLabel: String,
    isSearching: Boolean, refreshing: Boolean, hasFilter: Boolean, totalCount: Int,
    onExitFileManager: () -> Unit, onPathClick: () -> Unit, onOpenStorageDrawer: () -> Unit,
    onShowSearchDialog: () -> Unit, onShowFilter: () -> Unit, onShowSort: () -> Unit,
    canNavigateUp: Boolean, onNavigateUp: () -> Unit, onRefresh: () -> Unit,
    onNavigateToPath: ((String) -> Unit)? = null,
) {
    // 文件工具继承产品画布和强调色；状态栏消费仍由原文件宿主持有。
    KiyoriContentTheme {
        val mist = kiyoriMistBackdropColors()
        val haptic = LocalHapticFeedback.current
        var overflowMenuExpanded by remember { mutableStateOf(false) }
        Column(Modifier.fillMaxWidth()) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val title = if (selectedCount > 0) "已选 $selectedCount 项" else "文件管理"
                val titleStyle = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
                val titleWidth = with(LocalDensity.current) {
                    rememberTextMeasurer().measure(title, style = titleStyle, maxLines = 1).size.width.toDp()
                }
                // 刷新已移入底部抽屉「工具箱」，顶栏按全站 T2 规范统一为左侧液态磨砂圆钮 + 右侧 4 枚图标液态磨砂合并胶囊。
                val actionSize = KiyoriTopBarGeometry.action.dp
                val inlineWidth = titleWidth + actionSize * 4 + 56.dp
                val compactActions = maxWidth < maxOf(320.dp, inlineWidth)
                com.kiyori.ui.components.KiyoriCompactTopBar(
                    title = title,
                    onBack = onExitFileManager,
                    backContentDescription = "返回文件管理首页",
                    encapsulateActions = true,
                    usePlainNavigationIcon = false,
                    actions = {
                        KiyoriToolbarAction(Icons.Outlined.Search, "搜索当前列", KiyoriActionRole.NAVIGATE,
                            badge = isSearching, onClick = onShowSearchDialog)
                        if (!compactActions) {
                            KiyoriToolbarAction(Icons.Outlined.Tune, "筛选当前列", KiyoriActionRole.ORGANIZE,
                                selected = hasFilter, badge = hasFilter, onClick = onShowFilter)
                            KiyoriToolbarAction(Icons.AutoMirrored.Outlined.Sort, "排序当前列", KiyoriActionRole.ARRANGE, onClick = onShowSort)
                            KiyoriToolbarAction(Icons.Outlined.ArrowUpward, "上一级", KiyoriActionRole.NAVIGATE,
                                enabled = canNavigateUp, onClick = onNavigateUp)
                        } else {
                            KiyoriToolbarAction(Icons.Outlined.ArrowUpward, "上一级", KiyoriActionRole.NAVIGATE,
                                enabled = canNavigateUp, onClick = onNavigateUp)
                            Box {
                                KiyoriToolbarAction(
                                    Icons.Outlined.MoreVert,
                                    "更多视图操作",
                                    KiyoriActionRole.ORGANIZE,
                                    selected = hasFilter,
                                    badge = hasFilter,
                                    loading = refreshing,
                                    onClick = { overflowMenuExpanded = true },
                                )
                                DropdownMenu(
                                    expanded = overflowMenuExpanded,
                                    onDismissRequest = { overflowMenuExpanded = false },
                                    shape = KiyoriUiShapes.card,
                                    containerColor = kiyoriSurfaceColors().popup,
                                ) {
                                    DropdownMenuItem(
                                        text = { Text(if (hasFilter) "筛选当前列（已启用）" else "筛选当前列") },
                                        leadingIcon = { Icon(Icons.Outlined.Tune, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                        onClick = { overflowMenuExpanded = false; onShowFilter() },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("排序当前列") },
                                        leadingIcon = { Icon(Icons.AutoMirrored.Outlined.Sort, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                        onClick = { overflowMenuExpanded = false; onShowSort() },
                                    )
                                    DropdownMenuItem(
                                        text = { Text(if (refreshing) "正在刷新…" else "刷新当前列") },
                                        leadingIcon = { Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                        onClick = { overflowMenuExpanded = false; onRefresh() },
                                    )
                                }
                            }
                        }
                    },
                )
            }
            // 路径与面包屑导航条：48dp 存储抽屉热区 + 尾段优先横向滚动胶囊面包屑 + 48dp 路径编辑按钮。
            Surface(color = mist.sunkenFill, modifier = Modifier.fillMaxWidth()) {
                val segments = remember(currentPath) { resolveFileBreadcrumbSegments(currentPath) }
                val breadcrumbScroll = rememberScrollState()
                LaunchedEffect(currentPath, breadcrumbScroll.maxValue) {
                    breadcrumbScroll.scrollTo(breadcrumbScroll.maxValue)
                }
                val storageInteraction = remember { MutableInteractionSource() }
                val editPathInteraction = remember { MutableInteractionSource() }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                        .padding(vertical = KIYORI_SECONDARY_BAR_VERTICAL_PADDING_DP.dp)
                        .heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = onOpenStorageDrawer,
                        interactionSource = storageInteraction,
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .kiyoriPressScale(storageInteraction),
                    ) {
                        Icon(
                            Icons.Rounded.Storage,
                            "切换存储位置",
                            tint = kiyoriIconColor(Icons.Rounded.Storage),
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Column(
                        Modifier
                            .weight(1f)
                            .padding(vertical = 2.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(breadcrumbScroll),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            segments.forEachIndexed { index, segment ->
                                val isTail = index == segments.lastIndex
                                if (index > 0) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                                        modifier = Modifier.size(14.dp),
                                    )
                                }
                                Surface(
                                    shape = KiyoriUiShapes.pill,
                                    color = if (isTail) mist.chromeFill else mist.pillFill,
                                    border = BorderStroke(
                                        KiyoriSurfaceTokens.outlineWidth,
                                        if (isTail) mist.chromeHairline else mist.pillHairline,
                                    ),
                                    modifier = Modifier
                                        .clip(KiyoriUiShapes.pill)
                                        .combinedClickable(
                                            role = Role.Button,
                                            onClickLabel = if (isTail) "编辑当前路径" else "跳转到 ${segment.label}",
                                            onLongClickLabel = "编辑路径",
                                            onClick = {
                                                if (isTail || onNavigateToPath == null) {
                                                    onPathClick()
                                                } else {
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    onNavigateToPath(segment.targetPath)
                                                }
                                            },
                                            onLongClick = {
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                onPathClick()
                                            },
                                        ),
                                ) {
                                    Text(
                                        text = segment.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = if (isTail) FontWeight.SemiBold else FontWeight.Medium,
                                        color = if (isTail) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier
                                            .widthIn(max = 168.dp)
                                            .padding(horizontal = 8.dp, vertical = 3.dp),
                                    )
                                }
                            }
                        }
                        FileManagerFittedText(
                            text = buildString {
                                append("文件夹: $folderCount · 文件: $fileCount")
                                if (hasFilter) append(" · 显示: ${folderCount + fileCount}/$totalCount")
                                if (selectedCount > 0) append(" · 已选: $selectedCount")
                                if (storageLabel.isNotBlank()) append(" · $storageLabel")
                            },
                            modifier = Modifier.fillMaxWidth().padding(start = 2.dp),
                            style = KiyoriTextStyles.tabular(MaterialTheme.typography.labelSmall),
                        )
                    }
                    IconButton(
                        onClick = onPathClick,
                        interactionSource = editPathInteraction,
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .kiyoriPressScale(editPathInteraction),
                    ) {
                        Icon(
                            Icons.Outlined.Edit,
                            "编辑路径",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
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
    selectedCount: Int = 0,
    onCopySelection: (() -> Unit)? = null,
    onMoveSelection: (() -> Unit)? = null,
    onDeleteSelection: (() -> Unit)? = null,
) {
    KiyoriContentTheme {
        val mist = kiyoriMistBackdropColors()
        val hasDirectTransferActions =
            onCopySelection != null && onMoveSelection != null && onDeleteSelection != null
        val mirrorDescription =
            if (activePane == FileManagerPane.LEFT) {
                "将左栏位置同步到右栏"
            } else {
                "将右栏位置同步到左栏"
            }
        Column(Modifier.fillMaxWidth()) {
            if (selectionMode && selectedCount > 0) {
                FileManagerSelectionStatusStrip(
                    selectedCount = selectedCount,
                    onCancelSelection = onCancelSelection,
                )
            }
            KiyoriFloatingCapsuleBottomBar {
                if (selectionMode && hasDirectTransferActions) {
                    val hasSelected = selectedCount > 0
                    KiyoriFloatingCapsuleBottomBarItem(
                        contentDescription = if (hasSelected) "复制所选项目" else "复制（请先选择项目）",
                        label = "复制",
                        enabled = hasSelected,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        onClick = onCopySelection,
                        iconSize = 20.dp,
                    ) { iconModifier ->
                        Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = iconModifier)
                    }
                    KiyoriFloatingCapsuleBottomBarItem(
                        contentDescription = if (hasSelected) "移动所选项目" else "移动（请先选择项目）",
                        label = "移动",
                        enabled = hasSelected,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        onClick = onMoveSelection,
                        iconSize = 20.dp,
                    ) { iconModifier ->
                        Icon(Icons.AutoMirrored.Outlined.DriveFileMove, contentDescription = null, modifier = iconModifier)
                    }
                    KiyoriFloatingCapsuleBottomBarItem(
                        contentDescription = if (hasSelected) "删除所选项目" else "删除（请先选择项目）",
                        label = "删除",
                        enabled = hasSelected,
                        contentColor = KiyoriSemanticTone.RED.resolveColors().icon,
                        onClick = onDeleteSelection,
                        iconSize = 20.dp,
                    ) { iconModifier ->
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = null, modifier = iconModifier)
                    }
                    KiyoriFloatingCapsuleBottomBarItem(
                        contentDescription = "更多操作",
                        label = "更多",
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        onClick = onOpenMenu,
                        iconSize = 20.dp,
                    ) { iconModifier ->
                        Icon(Icons.Outlined.MoreVert, contentDescription = null, modifier = iconModifier)
                    }
                } else if (selectionMode) {
                    KiyoriFloatingCapsuleBottomBarItem(
                        contentDescription = if (allSelected) "已全选" else "全选",
                        label = if (allSelected) "已全选" else "全选",
                        selected = allSelected,
                        contentColor = if (allSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        onClick = onSelectAll,
                        iconSize = 20.dp,
                    ) { iconModifier ->
                        Icon(Icons.Outlined.SelectAll, contentDescription = null, modifier = iconModifier)
                    }
                    KiyoriFloatingCapsuleBottomBarItem(
                        contentDescription = "反选",
                        label = "反选",
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        onClick = onInvertSelection,
                        iconSize = 20.dp,
                    ) { iconModifier ->
                        Icon(Icons.Outlined.FlipToBack, contentDescription = null, modifier = iconModifier)
                    }
                    KiyoriFloatingCapsuleBottomBarItem(
                        contentDescription = "取消选择",
                        label = "取消",
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        onClick = onCancelSelection,
                        iconSize = 20.dp,
                    ) { iconModifier ->
                        Icon(Icons.Outlined.Close, contentDescription = null, modifier = iconModifier)
                    }
                    KiyoriFloatingCapsuleBottomBarItem(
                        contentDescription = "更多选择",
                        label = "更多",
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        onClick = onMoreSelection,
                        iconSize = 20.dp,
                    ) { iconModifier ->
                        Icon(Icons.Outlined.Tune, contentDescription = null, modifier = iconModifier)
                    }
                    KiyoriFloatingCapsuleBottomBarItem(
                        contentDescription = "菜单",
                        label = "菜单",
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        onClick = onOpenMenu,
                        iconSize = 20.dp,
                    ) { iconModifier ->
                        Icon(
                            painter = painterResource(R.drawable.ic_kiyori_tool_toolbox),
                            contentDescription = null,
                            modifier = iconModifier,
                        )
                    }
                } else {
                    KiyoriFloatingCapsuleBottomBarItem(
                        contentDescription = if (canGoBack) "后退" else "后退（无上一页历史）",
                        label = "后退",
                        enabled = canGoBack,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        onClick = onBack,
                        iconSize = 20.dp,
                    ) { iconModifier ->
                        Icon(
                            painter = painterResource(R.drawable.ic_kiyori_browser_bottom_back),
                            contentDescription = null,
                            modifier = iconModifier,
                        )
                    }
                    KiyoriFloatingCapsuleBottomBarItem(
                        contentDescription = if (canGoForward) "前进" else "前进（无下一页历史）",
                        label = "前进",
                        enabled = canGoForward,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        onClick = onForward,
                        iconSize = 20.dp,
                    ) { iconModifier ->
                        Icon(
                            painter = painterResource(R.drawable.ic_kiyori_browser_bottom_forward),
                            contentDescription = null,
                            modifier = iconModifier,
                        )
                    }
                    KiyoriFloatingCapsuleBottomBarItem(
                        contentDescription = if (canCreate) "新建" else "新建（当前目录不可写入）",
                        label = "新建",
                        enabled = canCreate,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        onClick = onNew,
                        iconSize = 20.dp,
                    ) { iconModifier ->
                        Icon(Icons.Outlined.Add, contentDescription = null, modifier = iconModifier)
                    }
                    KiyoriFloatingCapsuleBottomBarItem(
                        contentDescription = mirrorDescription,
                        label = "同步",
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        onClick = onMirrorPath,
                        iconSize = 20.dp,
                    ) { iconModifier ->
                        // 同一 SyncAlt 图标分上下半部着色，保持原有箭头轮廓及位置，清晰表达双栏同步方向。
                        val ink = LocalContentColor.current
                        val upper = if (activePane == FileManagerPane.LEFT) ink else ink.copy(alpha = 0.38f)
                        val lower = if (activePane == FileManagerPane.RIGHT) ink else ink.copy(alpha = 0.38f)
                        Box(iconModifier.size(KIYORI_ACTION_BAR_ICON_SIZE_DP.dp)) {
                            Icon(Icons.Rounded.SyncAlt, null, Modifier.fillMaxSize().drawWithContent {
                                clipRect(bottom = size.height / 2f) { this@drawWithContent.drawContent() }
                            }, tint = upper)
                            Icon(Icons.Rounded.SyncAlt, null, Modifier.fillMaxSize().drawWithContent {
                                clipRect(top = size.height / 2f) { this@drawWithContent.drawContent() }
                            }, tint = lower)
                        }
                    }
                    KiyoriFloatingCapsuleBottomBarItem(
                        contentDescription = "菜单",
                        label = "菜单",
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        onClick = onOpenMenu,
                        iconSize = 20.dp,
                    ) { iconModifier ->
                        Icon(
                            painter = painterResource(R.drawable.ic_kiyori_tool_toolbox),
                            contentDescription = null,
                            modifier = iconModifier,
                        )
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
                                        leadingContent = {
                                            val drawerIcon = Icons.Rounded.Workspaces
                                            val iconColors = com.kiyori.ui.components.kiyoriResolvedFeatureIconColors(
                                                com.kiyori.ui.components.kiyoriIconColors(drawerIcon, KiyoriSemanticTone.PURPLE),
                                            )
                                            KiyoriFolderIcon(drawerIcon, null, tint = iconColors.icon)
                                        },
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
                                    leadingContent = {
                                        val drawerIcon = Icons.Rounded.Workspaces
                                        val iconColors = com.kiyori.ui.components.kiyoriResolvedFeatureIconColors(
                                            com.kiyori.ui.components.kiyoriIconColors(drawerIcon, KiyoriSemanticTone.PURPLE),
                                        )
                                        KiyoriFolderIcon(drawerIcon, null, tint = iconColors.icon)
                                    },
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
                                                val drawerIcon = if (folder.environment == "linux") Icons.Rounded.Terminal else Icons.Rounded.Folder
                                                val iconColors = com.kiyori.ui.components.kiyoriResolvedFeatureIconColors(
                                                    com.kiyori.ui.components.kiyoriIconColors(drawerIcon),
                                                )
                                                Icon(
                                                    drawerIcon,
                                                    null,
                                                    modifier = Modifier.size(18.dp),
                                                    tint = iconColors.icon,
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
                        leadingContent = {
                            val drawerIcon = when {
                                entry.isDefaultDirectory && entry.environment == "linux" -> Icons.Rounded.Terminal
                                entry.isDefaultDirectory || category == "工作区" -> Icons.Rounded.Workspaces
                                category == "网络" -> Icons.Rounded.Cloud
                                category == "书签" -> Icons.Rounded.Bookmark
                                entry.environment.equals("sandbox:codex", ignoreCase = true) -> Icons.Rounded.Terminal
                                entry.environment.equals("sandbox:antigravity", ignoreCase = true) -> Icons.Rounded.RocketLaunch
                                else -> if (entry.environment == "linux") Icons.Rounded.Terminal else Icons.Rounded.Folder
                            }
                            val fallbackTone = if (entry.environment.equals("sandbox:antigravity", ignoreCase = true)) {
                                KiyoriSemanticTone.PURPLE
                            } else {
                                KiyoriSemanticTone.BLUE
                            }
                            val iconColors = com.kiyori.ui.components.kiyoriResolvedFeatureIconColors(
                                com.kiyori.ui.components.kiyoriIconColors(drawerIcon, fallbackTone),
                            )
                            KiyoriFolderIcon(drawerIcon, null, tint = iconColors.icon)
                        },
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
                            leadingContent = {
                                val iconColors = com.kiyori.ui.components.kiyoriResolvedFeatureIconColors(
                                    com.kiyori.ui.components.kiyoriIconColors(Icons.Rounded.Cloud),
                                )
                                Icon(Icons.Rounded.Cloud, null, tint = iconColors.icon)
                            },
                            modifier = Modifier.padding(start = 20.dp).combinedClickable(
                                onClick = { onSelect(entry) }, onLongClick = { onManageEntry(entry) }, onLongClickLabel = "管理${entry.title}",
                            ),
                        ) }
                    }
                    if (items.isEmpty()) TextButton(onClick = onAddNetwork, shape = KiyoriUiShapes.control, modifier = Modifier.padding(start = 16.dp)) { Text("添加网络存储") }
                }
                if (category == "书签" && items.isEmpty()) Text("长按项目 → 加书签", Modifier.padding(start = 28.dp, bottom = 12.dp), style = MaterialTheme.typography.bodySmall)
                if (category == "工具") CompactStorageRow(
                    headlineContent = { Text("回收站", style = MaterialTheme.typography.bodySmall) },
                    leadingContent = {
                        val dangerColors = com.kiyori.ui.components.kiyoriResolvedFeatureIconColors(
                            KiyoriSemanticTone.RED.resolveColors(),
                            isSafetyStatus = true,
                        )
                        Icon(Icons.Rounded.RestoreFromTrash, null, tint = dangerColors.icon)
                    },
                    supportingContent = { Text("恢复或彻底删除", style = MaterialTheme.typography.labelSmall) },
                    modifier = Modifier.padding(start = 12.dp).clickable(onClick = onRecycleBin),
                )
                if (category == "工具") CompactStorageRow(
                    headlineContent = { Text("密码管理箱", style = MaterialTheme.typography.bodySmall) },
                    leadingContent = {
                        val iconColors = com.kiyori.ui.components.kiyoriResolvedFeatureIconColors(
                            com.kiyori.ui.components.kiyoriIconColors(Icons.Rounded.Key),
                        )
                        Icon(Icons.Rounded.Key, null, tint = iconColors.icon)
                    },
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

/** 选择模式底部状态胶囊条：在操作底栏正上方展示清晰计数徽标与一键取消按钮。 */
@Composable
private fun FileManagerSelectionStatusStrip(
    selectedCount: Int,
    onCancelSelection: () -> Unit,
) {
    val mist = kiyoriMistBackdropColors()
    val badgeTone = KiyoriSemanticTone.BLUE.resolveColors()
    val cancelInteraction = remember { MutableInteractionSource() }
    Column(Modifier.fillMaxWidth()) {
        HorizontalDivider(thickness = KiyoriSurfaceTokens.outlineWidth, color = mist.chromeHairline)
        Surface(
            color = mist.sunkenFill,
            contentColor = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Surface(
                    shape = KiyoriUiShapes.pill,
                    color = badgeTone.container,
                    border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, badgeTone.icon.copy(alpha = 0.28f)),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = badgeTone.icon,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = "已选 $selectedCount 项",
                            style = KiyoriTextStyles.tabular(MaterialTheme.typography.labelMedium),
                            fontWeight = FontWeight.SemiBold,
                            color = badgeTone.content,
                            maxLines = 1,
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .heightIn(min = 40.dp)
                        .clip(KiyoriUiShapes.pill)
                        .kiyoriPressScale(cancelInteraction)
                        .clickable(
                            interactionSource = cancelInteraction,
                            indication = ripple(bounded = true),
                            role = Role.Button,
                            onClick = onCancelSelection,
                        )
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(15.dp),
                        )
                        Text(
                            text = "取消",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}
