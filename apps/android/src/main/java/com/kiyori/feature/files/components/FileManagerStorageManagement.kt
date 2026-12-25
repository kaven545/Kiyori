package com.kiyori.feature.files.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.ai.assistance.operit.data.preferences.FileManagerSettings
import com.ai.assistance.operit.data.preferences.validFileManagerStartPath
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTier
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.kiyoriMistBackdrop
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.kiyoriSurfaceTier
import com.kiyori.design.theme.resolveColors
import com.kiyori.design.theme.resolveKiyoriIsDarkSurface
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriOutlinedTextField

/** 与 AI 侧栏一样显式处理遮罩；Material3 的 gesturesEnabled 会同时禁用遮罩关闭。 */
@Composable
internal fun FileManagerModalStorageDrawer(
    isOpen: Boolean,
    width: Dp,
    onDismiss: () -> Unit,
    drawerContent: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    com.kiyori.ui.components.KiyoriModalNavigationDrawer(
        isOpen = isOpen, width = width, onDismiss = onDismiss,
        dismissLabel = "关闭存储侧栏", drawerContent = drawerContent,
        modifier = modifier, content = content,
    )
}

/**
 * 文件管理统一晨雾玻璃侧栏容器：对齐 [com.kiyori.ui.components.KiyoriModalSideDrawer]，
 * 使用不透明 [KiyoriSurfaceTier.SHEET] 回退底 + 晨雾光晕 + 28dp 末端连续圆角 + 0.5dp 边缘发丝线与顶边高光。
 */
@Composable
internal fun FileManagerStorageDrawerSheet(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val isDarkSurface = resolveKiyoriIsDarkSurface(MaterialTheme.colorScheme)
    val sheet = kiyoriSurfaceTier(KiyoriSurfaceTier.SHEET)
    val mist = kiyoriMistBackdropColors()
    val drawerShape = RoundedCornerShape(
        topStart = 0.dp,
        topEnd = 28.dp,
        bottomEnd = 28.dp,
        bottomStart = 0.dp,
    )
    Surface(
        modifier = modifier
            .fillMaxHeight()
            .drawWithContent {
                drawContent()
                val strokePx = KiyoriSurfaceTokens.outlineWidth.toPx().coerceAtLeast(0.5.dp.toPx())
                val edge = if (rtl) strokePx / 2f else size.width - strokePx / 2f
                drawLine(
                    color = sheet.hairline,
                    start = Offset(edge, 28.dp.toPx()),
                    end = Offset(edge, (size.height - 28.dp.toPx()).coerceAtLeast(28.dp.toPx())),
                    strokeWidth = strokePx,
                )
                if (sheet.rim.alpha > 0f) {
                    drawLine(
                        brush = Brush.horizontalGradient(
                            0f to sheet.rim,
                            0.85f to sheet.rim.copy(alpha = sheet.rim.alpha * 0.4f),
                            1f to Color.Transparent,
                        ),
                        start = Offset(0f, strokePx / 2f),
                        end = Offset((size.width - 28.dp.toPx()).coerceAtLeast(0f), strokePx / 2f),
                        strokeWidth = maxOf(strokePx, 0.8.dp.toPx()),
                    )
                }
            },
        shape = drawerShape,
        color = sheet.fallbackFill,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shadowElevation = if (isDarkSurface) 20.dp else 14.dp,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .kiyoriMistBackdrop(mist, glow = true),
        ) {
            content()
        }
    }
}

/** SAF 的 repo 名称是后端身份，侧栏别名只改变显示，不能借重命名撤销授权或改写路径。 */
val FileManagerStorageEntry.storageId: String get() = when {
    network != null -> "network:${network.id}"
    bookmarkUri != null -> "saf:$bookmarkUri"
    isRuntimeCustomWorkspace -> "runtime-workspace:${environment.orEmpty()}:$path"
    isDefaultDirectory || (category == "工作区" && fileBookmark == null) ->
        if (environment == "linux") "linux-workspace" else "default-workspace"
    fileBookmark != null -> com.ai.assistance.operit.data.preferences.fileBookmarkIdentity(fileBookmark, legacyWorkspace || category == "工作区")
    else -> "$category:${environment.orEmpty()}:$path"
}

val FileManagerStorageEntry.isDefaultWorkspace: Boolean get() =
    !isRuntimeCustomWorkspace && (isDefaultDirectory || (category == "工作区" && fileBookmark == null))

val FileManagerStorageEntry.isFixedLocal: Boolean get() = category == "本地" &&
    !isDefaultDirectory && bookmarkUri == null && fileBookmark == null && environment.isNullOrBlank()

fun projectFileManagerStorageEntries(entries: List<FileManagerStorageEntry>, settings: FileManagerSettings): List<FileManagerStorageEntry> {
    val order = settings.drawerOrder.withIndex().associate { it.value to it.index }
    return entries.filter { it.isFixedLocal || it.storageId !in settings.drawerHidden && (it.isDefaultWorkspace || it.storageId !in settings.drawerRemoved) }
        .sortedBy { if (it.isFixedLocal) -1 else order[it.storageId] ?: Int.MAX_VALUE }
        .map { entry -> entry.copy(title = if (entry.isDefaultWorkspace) entry.title else settings.drawerNames[entry.storageId] ?: entry.title,
            path = when (entry.storageId) { "default-workspace" -> settings.defaultWorkspacePath.ifBlank { entry.path }; "linux-workspace" -> settings.linuxWorkspacePath; else -> entry.path }) }
}

@Composable
fun FileManagerStorageMenu(entry: FileManagerStorageEntry, onDismiss: () -> Unit, onAction: (String) -> Unit) {
    val actions = if (entry.isDefaultWorkspace) listOf("设置路径", "排序", "创建快捷方式") else if (entry.category == "本地") listOf("重命名", "删除", "隐藏", "排序")
        else listOf("编辑", "删除", "排序", "创建快捷方式")
    KiyoriAlertDialog(onDismissRequest = onDismiss, title = {
        Text(entry.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            actions.forEach { action ->
                val tone = when (action) { "删除" -> KiyoriSemanticTone.RED; "排序" -> KiyoriSemanticTone.ORANGE
                    "隐藏" -> KiyoriSemanticTone.PURPLE; "创建快捷方式" -> KiyoriSemanticTone.GREEN; else -> KiyoriSemanticTone.BLUE }
                Row(Modifier.fillMaxWidth().clickable { onAction(action) }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(when(action) { "删除" -> Icons.Outlined.Delete; "排序" -> Icons.Outlined.SwapVert
                        "隐藏" -> Icons.Outlined.VisibilityOff; "创建快捷方式" -> Icons.AutoMirrored.Outlined.ArrowForward
                        else -> Icons.Outlined.Edit }, null, tint = tone.resolveColors().icon)
                    Spacer(Modifier.width(16.dp)); Text(action)
                }
            }
        }
    }, confirmButton = {}, dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } })
}

@Composable
fun FileManagerStorageEditDialog(entry: FileManagerStorageEntry, busy: Boolean, error: String?, onDismiss: () -> Unit,
    onSave: (String, String) -> Unit) {
    var name by remember(entry.storageId) { mutableStateOf(entry.title) }
    var path by remember(entry.storageId) { mutableStateOf(entry.path) }
    val canEditPath = entry.category != "本地" || entry.isDefaultWorkspace
    val valid = name.trim().isNotEmpty() && name.length <= 80 && name.none { it.isISOControl() } &&
        (!canEditPath || validFileManagerStartPath(path.trim()))
    KiyoriAlertDialog(onDismissRequest = { if (!busy) onDismiss() }, title = { Text(if (canEditPath) "编辑${entry.category}" else "重命名入口") },
        properties = DialogProperties(dismissOnBackPress = !busy, dismissOnClickOutside = false),
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            KiyoriOutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("名称") }, singleLine = true, enabled = !busy,
                supportingText = { Text("最多 80 个字符") })
            if (canEditPath) KiyoriOutlinedTextField(path, { path = it }, Modifier.fillMaxWidth(), label = { Text("绝对路径") }, enabled = !busy,
                isError = !validFileManagerStartPath(path.trim()), supportingText = { Text("沿用此入口的存储环境；不移动文件") })
            else Text("只修改侧栏中的名称，不重命名文件夹或改变存储授权。", style = MaterialTheme.typography.bodySmall)
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        } }, confirmButton = { TextButton(enabled = valid && !busy, onClick = { onSave(name.trim(), path.trim()) }) { Text(if (busy) "保存中…" else "保存") } },
        dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text("取消") } })
}

@Composable
fun FileManagerStorageSortDialog(entries: List<FileManagerStorageEntry>, category: String, onDismiss: () -> Unit, onSave: (List<String>) -> Unit) {
    var ordered by remember { mutableStateOf(entries.filter { it.category == category && !it.isFixedLocal }) }
    KiyoriAlertDialog(onDismissRequest = onDismiss, title = { Text("排序 · $category") }, text = {
        Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
            Text("使用上下箭头调整顺序，保存后应用。根目录与内部存储保持固定。", style = MaterialTheme.typography.bodySmall)
            ordered.forEachIndexed { index, entry ->
                Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(entry.title, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    IconButton(enabled = index > 0, onClick = { ordered = ordered.toMutableList().apply { add(index - 1, removeAt(index)) } }) {
                        Icon(Icons.Outlined.KeyboardArrowUp, "上移${entry.title}")
                    }
                    IconButton(enabled = index < ordered.lastIndex, onClick = { ordered = ordered.toMutableList().apply { add(index + 1, removeAt(index)) } }) {
                        Icon(Icons.Outlined.KeyboardArrowDown, "下移${entry.title}")
                    }
                }
            }
        }
    }, confirmButton = { TextButton(onClick = { onSave(ordered.map { it.storageId }) }) { Text("保存") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } })
}

/** 长按左抽屉「项目」主行弹窗：区分项目级管理（置顶 / 排序 / 改名 / 管理绑定目录 / 快捷方式 / 删除项目）。 */
@Composable
fun FileManagerProjectMenu(
    project: FileManagerAiProjectEntry,
    onDismiss: () -> Unit,
    onAction: (String) -> Unit,
) {
    val actions = listOf(
        if (project.pinned) "取消置顶" else "置顶项目",
        "排序",
        "管理绑定目录",
        "重命名",
        "创建快捷方式",
        "删除项目",
    )
    KiyoriAlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(project.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    text = "共 ${project.folders.size} 个绑定目录",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                actions.forEach { action ->
                    val tone = when (action) {
                        "删除项目" -> KiyoriSemanticTone.RED
                        "排序" -> KiyoriSemanticTone.ORANGE
                        "置顶项目", "取消置顶" -> KiyoriSemanticTone.PURPLE
                        "创建快捷方式" -> KiyoriSemanticTone.GREEN
                        else -> KiyoriSemanticTone.BLUE
                    }
                    val icon = when (action) {
                        "置顶项目", "取消置顶" -> Icons.Outlined.PushPin
                        "排序" -> Icons.Outlined.SwapVert
                        "管理绑定目录" -> Icons.Outlined.FolderOpen
                        "创建快捷方式" -> Icons.AutoMirrored.Outlined.ArrowForward
                        "删除项目" -> Icons.Outlined.Delete
                        else -> Icons.Outlined.Edit
                    }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { onAction(action) }
                            .heightIn(min = 48.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(icon, null, tint = tone.resolveColors().icon)
                        Spacer(Modifier.width(16.dp))
                        Text(
                            action,
                            color = if (action == "删除项目") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

/** 长按多目录项目展开后的单个子目录弹窗：精细处理单目录操作（设为主目录 / 在另一栏打开 / 复制路径 / 快捷方式 / 移除目录）。 */
@Composable
fun FileManagerProjectFolderMenu(
    project: FileManagerAiProjectEntry,
    folder: FileManagerAiProjectFolderItem,
    onDismiss: () -> Unit,
    onAction: (String) -> Unit,
) {
    val label = folder.path.trimEnd('/').substringAfterLast('/').ifBlank { folder.path }
    val canRemove = project.folders.size > 1
    val actions = buildList {
        if (!folder.isPrimary) add("设为主目录")
        add("在另一栏打开")
        add("复制路径")
        add("创建快捷方式")
        if (canRemove) add("从项目移除")
    }
    KiyoriAlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    text = "${project.title} · ${folder.path}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                actions.forEach { action ->
                    val tone = when (action) {
                        "从项目移除" -> KiyoriSemanticTone.RED
                        "设为主目录" -> KiyoriSemanticTone.PURPLE
                        "创建快捷方式" -> KiyoriSemanticTone.GREEN
                        else -> KiyoriSemanticTone.BLUE
                    }
                    val icon = when (action) {
                        "设为主目录" -> Icons.Outlined.StarOutline
                        "在另一栏打开" -> Icons.AutoMirrored.Outlined.OpenInNew
                        "复制路径" -> Icons.Outlined.ContentCopy
                        "创建快捷方式" -> Icons.AutoMirrored.Outlined.ArrowForward
                        else -> Icons.Outlined.LinkOff
                    }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { onAction(action) }
                            .heightIn(min = 48.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(icon, null, tint = tone.resolveColors().icon)
                        Spacer(Modifier.width(16.dp))
                        Text(
                            action,
                            color = if (action == "从项目移除") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

/** 排序全部项目，保存后全局同步至文件管理器左抽屉、文件首页与 AI 对话左抽屉。 */
@Composable
fun FileManagerProjectSortDialog(
    projects: List<FileManagerAiProjectEntry>,
    onDismiss: () -> Unit,
    onSave: (List<String>) -> Unit,
) {
    var ordered by remember(projects) { mutableStateOf(projects) }
    KiyoriAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("排序 · 项目") },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                Text(
                    "使用上下箭头调整项目顺序，保存后与 AI 对话侧栏同步生效。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ordered.forEachIndexed { index, project ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 52.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = if (project.pinned) "${project.title}（已置顶）" else project.title,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${project.folders.size} 个绑定目录",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(
                            enabled = index > 0 && ordered[index - 1].pinned == project.pinned,
                            onClick = { ordered = ordered.toMutableList().apply { add(index - 1, removeAt(index)) } },
                        ) {
                            Icon(Icons.Outlined.KeyboardArrowUp, "上移${project.title}")
                        }
                        IconButton(
                            enabled = index < ordered.lastIndex && ordered[index + 1].pinned == project.pinned,
                            onClick = { ordered = ordered.toMutableList().apply { add(index + 1, removeAt(index)) } },
                        ) {
                            Icon(Icons.Outlined.KeyboardArrowDown, "下移${project.title}")
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(ordered.map { it.projectId }) }) { Text("保存") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

/** 管理单个项目绑定的 1..N 个目录：调整主目录、移除目录或一键加入当前浏览目录。 */
@Composable
fun FileManagerProjectFoldersDialog(
    project: FileManagerAiProjectEntry,
    currentPath: String,
    canAddCurrentPath: Boolean,
    busy: Boolean,
    onDismiss: () -> Unit,
    onSetPrimary: (String) -> Unit,
    onRemoveFolder: (String) -> Unit,
    onAddCurrentPath: () -> Unit,
) {
    val alreadyHasCurrent = project.folders.any { it.path.trimEnd('/') == currentPath.trimEnd('/') }
    KiyoriAlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("绑定目录 · ${project.title}") },
        text = {
            Column(
                Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    "每个项目至少保留 1 个目录；第 1 个目录为主目录，创建新对话时默认作为活动工作目录。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                project.folders.forEach { folder ->
                    val label = folder.path.trimEnd('/').substringAfterLast('/').ifBlank { folder.path }
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = if (folder.isPrimary) "$label（主目录）" else label,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = folder.path,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (!folder.isPrimary) {
                            IconButton(enabled = !busy, onClick = { onSetPrimary(folder.path) }) {
                                Icon(Icons.Outlined.StarOutline, "设为主目录", tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                        if (project.folders.size > 1) {
                            IconButton(enabled = !busy, onClick = { onRemoveFolder(folder.path) }) {
                                Icon(Icons.Outlined.LinkOff, "移除目录", tint = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
                if (canAddCurrentPath && !alreadyHasCurrent) {
                    TextButton(
                        enabled = !busy,
                        onClick = onAddCurrentPath,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Outlined.Add, null)
                        Spacer(Modifier.width(6.dp))
                        Text("将当前目录加入本项目", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        confirmButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text("完成") } },
    )
}
