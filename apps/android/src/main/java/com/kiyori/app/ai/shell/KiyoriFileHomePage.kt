package com.kiyori.app.ai.shell

import android.os.Environment
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.ai.assistance.operit.data.preferences.*
import com.ai.assistance.operit.data.preferences.FileManagerHomeShortcut
import com.ai.assistance.operit.data.preferences.FileManagerPreferences
import com.ai.assistance.operit.data.preferences.FileManagerSettings
import com.ai.assistance.operit.data.preferences.homeLayout
import com.kiyori.capability.files.FileManagerCategory
import com.kiyori.data.preferences.*
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSettingsHomeIconPalette
import com.kiyori.design.theme.KiyoriSettingsTheme
import com.kiyori.design.theme.KiyoriTopBarGeometry
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.design.theme.resolveSettingsHomeIconColors
import com.kiyori.feature.files.FileManagerScreen
import com.kiyori.feature.files.models.FileManagerShortcutScope
import com.kiyori.feature.files.models.fileManagerShortcutCount
import com.kiyori.feature.files.models.fileManagerShortcutRoots
import com.kiyori.feature.files.prepareFileManagerWorkspace
import com.kiyori.feature.files.viewmodel.FileManagerViewModel
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.KiyoriTopBarIconButton
import com.kiyori.ui.components.kiyoriIconColor
import com.kiyori.ui.components.settings.KiyoriCollapsingSettingsHeader
import com.kiyori.ui.components.settings.KiyoriSettingsGroupCard
import com.kiyori.ui.components.settings.KiyoriSettingsNavigationIcon
import com.kiyori.ui.components.settings.calculateKiyoriSettingsHeaderFrame
import kotlinx.coroutines.*

internal data class KiyoriFileHomeEntry(val id: String, val title: String, val detail: String,
    val icon: ImageVector, val tone: KiyoriSemanticTone, val shortcut: FileManagerHomeShortcut? = null)

internal fun defaultFileHomeShortcuts(root: String) = listOf(
    FileManagerHomeShortcut("downloads", "下载", "$root/Download"),
    FileManagerHomeShortcut("camera", "相机", "$root/DCIM/Camera"),
    FileManagerHomeShortcut("screenshots", "截屏", "$root/Pictures/Screenshots"),
    FileManagerHomeShortcut("documents", "文档目录", "$root/Documents"),
)

@Composable
internal fun KiyoriFileManagementPage(
    onOpenFileManagerLocation: (String, String?) -> Unit,
    onOpenCategory: (FileManagerCategory) -> Unit,
    categoryCounts: Map<FileManagerCategory, Int>,
    manager: FileManagerViewModel?, page: String?, onPage: (String?) -> Unit, active: Boolean,
    onOpenSettings: () -> Unit, modifier: Modifier = Modifier,
    onOpenBrowserUrl: (String) -> Unit,
    onOpenAiDialogue: () -> Unit,
    onOpenBrowser: () -> Unit,
) {
    val context = LocalContext.current
    val preferences = remember(context) { FileManagerPreferences.getInstance(context) }
    val settings by preferences.state.collectAsState()
    // 来源保持的设置覆盖在首页上方；Activity 不会重新 RESUME，必须显式核对隐藏策略。
    // ensureLoaded 自身去重，布局开关和排序不会触发额外整盘扫描。
    LaunchedEffect(active, manager, settings.showHiddenFiles, settings.showSystemHiddenFiles, settings.showManuallyHiddenFiles, settings.manuallyHiddenFiles) {
        if (active) manager?.categoryCatalog?.ensureLoaded(
            com.kiyori.feature.files.models.fileManagerCategoryAccessKey(context))
    }
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }
    var opening by remember { mutableStateOf(false) }
    var configureApplication by remember { mutableStateOf<FileManagerHomeShortcut?>(null) }
    var capacityRefresh by remember { mutableIntStateOf(0) }
    val root = remember { Environment.getExternalStorageDirectory().absolutePath }
    val capacity = rememberDeviceStorageCapacity(root, capacityRefresh,
        active && (page == null || page == "storage"), manager?.isWriting == true)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val recycleLabel by produceState("统计中…", manager, lifecycle, active && page == null, manager?.isWriting) {
        if (manager == null || !active || page != null || manager.isWriting) return@produceState
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            value = "统计中…"
            value = try { manager.readRecycleSummary().label }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (failure: Exception) {
                    com.kiyori.platform.util.AppLogger.e("KiyoriFileHome", "无法统计回收站", failure)
                    "统计暂不可用"
                }
            awaitCancellation()
        }
    }
    val workspace = kiyoriDefaultWorkspacePath(settings.defaultWorkspacePath, "$root/Download/Kiyori/workspace")
    val storage = remember(root, workspace, settings.linuxWorkspacePath) {
        kiyoriFileStorageRowItems(root, workspace, settings.linuxWorkspacePath)
    }
    // 旧首页和侧栏共享开关；首次迁移保留已隐藏项目，之后首页布局由同一偏好库的独立分组配置持有。
    val homeSettings = settings.withMigratedFileHomeStorage(storage)
    LaunchedEffect(preferences) { preferences.update { it.withMigratedFileHomeStorage(storage) } }
    val shortcuts = remember(root, settings.homeShortcuts) { defaultFileHomeShortcuts(root) + settings.homeShortcuts }
    val types = kiyoriFileCategoryItems(categoryCounts).map {
        KiyoriFileHomeEntry(it.category!!.name, it.title,
            when { manager?.categoryCatalog?.loading == true -> "统计中"
                manager?.categoryCatalog?.loaded != true -> "待统计"
                else -> it.count }, it.icon, it.tone)
    }
    val snapshot = manager?.categoryCatalog?.allIndex
    val shortcutCounts = remember(shortcuts, snapshot?.let { com.kiyori.platform.util.ReferentialKey(it) }) {
        shortcuts.associate { entry -> entry.id to if (snapshot == null || entry.application && entry.directories.isEmpty()) null
            else runCatching { fileManagerShortcutCount(snapshot, if (entry.application) entry.directories else listOf(entry.target)) }.getOrNull() }
    }
    val quick = shortcuts.map { entry -> KiyoriFileHomeEntry(entry.id, entry.title,
        when {
            entry.application && entry.directories.isEmpty() -> "待设置目录"
            manager?.categoryCatalog?.loading == true -> "统计中"
            manager?.categoryCatalog?.error != null -> "统计失败"
            manager?.categoryCatalog?.loaded != true -> "待统计"
            shortcutCounts[entry.id] == null -> "路径待检查"
            else -> "${shortcutCounts[entry.id]}项"
        }, when (entry.id) {
            "downloads" -> Icons.Outlined.Download
            "camera" -> Icons.Outlined.PhotoCamera
            "screenshots" -> Icons.Outlined.Screenshot
            "documents" -> Icons.Outlined.Description
            else -> if (entry.application) Icons.Outlined.Apps else Icons.Outlined.Folder
        }, if (entry.application) KiyoriSemanticTone.BLUE else KiyoriSemanticTone.ORANGE, entry) }
    val locations = storage.map { KiyoriFileHomeEntry(it.kind.name, it.title,
        when (it.kind) {
            KiyoriFileStorageKind.INTERNAL -> capacity.compactLabel()
            KiyoriFileStorageKind.RECYCLE_BIN -> recycleLabel
            else -> ""
        }, kiyoriFileStorageIcon(it.kind), kiyoriFileStorageTone(it.kind)) }
    fun openQuick(entry: FileManagerHomeShortcut) {
        if (opening) return
        opening = true
        scope.launch {
            try {
                if (entry.application && entry.directories.isEmpty()) {
                    configureApplication = entry
                } else {
                    val paths = withContext(Dispatchers.IO) {
                        validateFileShortcutDirectories(root, if (entry.application) entry.directories else listOf(entry.target))
                    }
                    checkNotNull(manager) { "文件索引尚未就绪，请稍后重试" }
                    manager.categoryCatalog.enterShortcut(FileManagerShortcutScope(entry.id, entry.title, fileManagerShortcutRoots(root, paths)))
                    onPage("${if (page == "quick") "quick-files:" else "files:"}${entry.id}")
                }
            } catch (cancelled: CancellationException) { throw cancelled
            } catch (failure: Exception) { error = failure.message ?: "无法打开快捷入口"
            } finally { opening = false }
        }
    }
    fun openLocation(id: String) {
        if (opening) return
        val item = storage.first { it.kind.name == id }
        opening = true
        scope.launch {
            try {
                if (item.isWorkspace) prepareFileManagerWorkspace(context, item.path, item.environment)
                onOpenFileManagerLocation(item.path, item.environment)
            } catch (cancelled: CancellationException) { throw cancelled
            } catch (failure: Exception) { error = failure.message ?: "无法打开位置"
            } finally { opening = false }
        }
    }
    KiyoriSettingsTheme {
        Surface(modifier.fillMaxSize(), color = if (page == "search") MaterialTheme.colorScheme.surface
            else LocalKiyoriSettingsColors.current.pageBackground) {
            // 管理页自行绘制顶部安全区，避免外层先留出灰色状态栏；首页与搜索保留原 inset 契约。
            val managing = page in setOf("types", "quick", "storage")
            val browsingShortcut = page?.startsWith("files:") == true || page?.startsWith("quick-files:") == true
            Column(Modifier.fillMaxSize().windowInsetsPadding(if (page == "search" || browsingShortcut) WindowInsets(0, 0, 0, 0) else if (managing)
                WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)
                else WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))) {
                if (!managing && !browsingShortcut && page != "search") {
                    // 顶栏和系统栏属于同一白色表面，列表仍使用分组画布。
                    com.kiyori.ui.components.KiyoriStatusBarSurface()
                }
                if (browsingShortcut) {
                    val entry = shortcuts.firstOrNull { it.id == page.substringAfter(':') }
                    val paths = entry?.let { if (it.application) it.directories else listOf(it.target) }.orEmpty()
                    val shortcutScope = remember(entry, root) {
                        runCatching { entry?.let { FileManagerShortcutScope(it.id, it.title, fileManagerShortcutRoots(root, paths)) } }.getOrNull()
                    }
                    if (shortcutScope != null && manager != null && active) FileManagerScreen(
                        onBack = { onPage(if (page.startsWith("quick-files:")) "quick" else null) },
                        onOpenSettings = onOpenSettings, sessionViewModel = manager, shortcutStart = shortcutScope,
                        onOpenAiDialogue = onOpenAiDialogue, onOpenBrowser = onOpenBrowser, onOpenBrowserUrl = onOpenBrowserUrl)
                    else if (shortcutScope == null || manager == null) {
                        // 失效入口仍沿用文件页的表面与安全区，避免错误状态露出灰色系统栏。
                        com.kiyori.ui.components.KiyoriStatusBarSurface()
                        KiyoriCollapsingSettingsHeader(
                            title = "快捷访问", onBack = { onPage("quick") },
                            navigationIcon = KiyoriSettingsNavigationIcon.BACK,
                            headerAction = null, headerActionWidth = 0.dp, statusBarHeight = 0.dp,
                            frame = calculateKiyoriSettingsHeaderFrame(1f))
                        Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(
                            WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)).padding(16.dp)) {
                            Text("快捷入口已移除或尚未设置保存目录")
                            TextButton({ onPage("quick") }) { Text("返回快捷访问") }
                        }
                    }
                } else when (page) {
                    "search" -> if (manager != null) KiyoriFileSearchPage(manager, active, { onPage(null) },
                        onOpenSettings, onOpenFileManagerLocation, onOpenBrowserUrl, onOpenAiDialogue, onOpenBrowser)
                    "types", "quick", "storage" -> {
                        val entries = when (page) { "types" -> types; "quick" -> quick; else -> locations }
                        key(page) { KiyoriFileHomeManager(page, entries, preferences, homeSettings, { onPage(null) },
                            onOpen = { entry -> when (page) {
                                "types" -> onOpenCategory(FileManagerCategory.valueOf(entry.id))
                                "quick" -> entry.shortcut?.let(::openQuick)
                                else -> openLocation(entry.id)
                            } }, storageExtras = {
                                KiyoriFileStorageCapacityCard(capacity) { capacityRefresh++ }
                            }) }
                    }
                    else -> {
                        KiyoriCollapsingSettingsHeader("文件管理", {}, KiyoriSettingsNavigationIcon.BACK,
                            headerAction = { Row {
                                KiyoriTopBarIconButton({ onPage("search") }) { Icon(Icons.Outlined.Search, "搜索文件", tint = kiyoriIconColor(Icons.Outlined.Search)) }
                                KiyoriTopBarIconButton(onOpenSettings) { Icon(Icons.Outlined.Settings, "文件管理器设置",
                                    tint = KiyoriSettingsHomeIconPalette.AI_ASSISTANT.resolveSettingsHomeIconColors().icon) }
                            } }, headerActionWidth = (KiyoriTopBarGeometry.action * 2).dp, statusBarHeight = 0.dp,
                            frame = calculateKiyoriSettingsHeaderFrame(1f), navigationIconVisible = false)
                        LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 96.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.weight(1f)) {
                            item("types") { FileHomeSection("文件类型", "types", types, settings, 8, onPage,
                                { onOpenCategory(FileManagerCategory.valueOf(it.id)) }) }
                            item("quick") { FileHomeSection("快捷访问", "quick", quick, settings, 8, onPage,
                                { it.shortcut?.let(::openQuick) }, !opening) }
                            item("storage") { FileHomeSection("存储位置", "storage", locations, homeSettings, Int.MAX_VALUE, onPage,
                                { openLocation(it.id) }, !opening, listLayout = true) }
                            manager?.categoryCatalog?.error?.let { message -> item("error") {
                                Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                                TextButton(onClick = manager.categoryCatalog::refresh) { Text("重新统计") }
                            } }
                        }
                    }
                }
            }
        }
        configureApplication?.let { entry -> FileHomeShortcutEditor(entry, shortcuts,
            { configureApplication = null }) { updated ->
            preferences.update { current -> current.copy(homeShortcuts = current.homeShortcuts.map { if (it.id == updated.id) updated else it }) }
            configureApplication = null
            openQuick(updated)
        } }
        error?.let { message -> KiyoriAlertDialog(onDismissRequest = { error = null }, title = { Text("无法打开") },
            text = { Text(message) }, confirmButton = { TextButton({ error = null }) { Text("知道了") } }) }
    }
}

@Composable
private fun FileHomeSection(title: String, group: String, entries: List<KiyoriFileHomeEntry>, settings: FileManagerSettings,
    limit: Int, onPage: (String?) -> Unit, onOpen: (KiyoriFileHomeEntry) -> Unit, enabled: Boolean = true,
    listLayout: Boolean = false) {
    val shown = settings.homeLayout(group).visible(entries.map { it.id }, limit).map { id -> entries.first { it.id == id } }
    KiyoriSettingsGroupCard {
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                    color = LocalKiyoriSettingsColors.current.accent,
                    modifier = Modifier.weight(1f).semantics { heading() })
                TextButton({ onPage(group) }, contentPadding = PaddingValues(start = 12.dp, end = 0.dp)) {
                    Text("全部", style = MaterialTheme.typography.bodySmall)
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "管理$title", Modifier.size(18.dp))
                }
            }
            if (shown.isEmpty()) TextButton({ onPage(group) }, Modifier.fillMaxWidth()) { Text("添加或显示$title") }
            else if (listLayout) Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                shown.forEach { entry -> Row(Modifier.fillMaxWidth().clip(KiyoriUiShapes.card)
                    .clickable(enabled = enabled, role = Role.Button, onClickLabel = "打开${entry.title}") { onOpen(entry) }
                    .heightIn(min = 48.dp).padding(horizontal = 4.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    FileHomeEntryIcon(entry, 32.dp, 20.dp)
                    Text(entry.title, Modifier.weight(1f).padding(start = 12.dp, end = 4.dp),
                        style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (entry.detail.isNotEmpty()) Text(entry.detail, Modifier.weight(1.8f).padding(end = 4.dp),
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = androidx.compose.ui.text.style.TextAlign.End, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant)
                } }
            }
            else Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                shown.chunked(4).forEach { row -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    row.forEach { entry -> Column(Modifier.weight(1f).clip(KiyoriUiShapes.card)
                        .clickable(enabled = enabled, role = Role.Button) { onOpen(entry) },
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        FileHomeEntryIcon(entry, 36.dp, 16.dp)
                        Spacer(Modifier.height(5.dp))
                        Text(entry.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                        if (entry.detail.isNotEmpty()) Text(entry.detail, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } }
                    repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                } }
            }
        }
    }
}

@Composable
internal fun FileHomeEntryIcon(entry: KiyoriFileHomeEntry, containerSize: Dp = 32.dp, iconSize: Dp = 20.dp) {
    val context = LocalContext.current
    val shortcut = entry.shortcut
    // 内置目录使用统一功能图形；只有用户添加的应用快捷入口显示原始品牌图。
    val bitmap by key(shortcut?.target, entry.id) {
        produceState<androidx.compose.ui.graphics.ImageBitmap?>(null) {
            if (shortcut?.application != true) return@produceState
            value = withContext(Dispatchers.IO) {
                try {
                    val drawable = context.packageManager.getApplicationIcon(shortcut.target)
                    drawable.toBitmap(96, 96).asImageBitmap()
                } catch (_: android.content.pm.PackageManager.NameNotFoundException) { null }
            }
        }
    }
    val icon = bitmap
    if (icon != null) androidx.compose.foundation.Image(icon, null, Modifier.size(containerSize).clip(KiyoriUiShapes.card))
    else KiyoriSemanticIconBadge(
        entry.icon,
        entry.tone,
        null,
        containerSize = containerSize,
        iconSize = iconSize,
        toneIsAuthoritative = entry.id == KiyoriFileStorageKind.RECYCLE_BIN.name,
    )
}
