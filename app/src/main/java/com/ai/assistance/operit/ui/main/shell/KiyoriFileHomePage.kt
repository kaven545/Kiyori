package com.ai.assistance.operit.ui.main.shell

import android.content.Intent
import android.os.Environment
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import com.ai.assistance.operit.data.preferences.*
import com.ai.assistance.operit.ui.components.KiyoriSemanticIconBadge
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.prepareFileManagerWorkspace
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.viewmodel.FileManagerViewModel
import com.kiyori.capability.files.FileManagerCategory
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSettingsTheme
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.design.theme.KiyoriSettingsHomeIconPalette
import com.kiyori.design.theme.resolveSettingsHomeIconColors
import kotlinx.coroutines.*
import java.io.File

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
) {
    val context = LocalContext.current
    val preferences = remember(context) { FileManagerPreferences.getInstance(context) }
    val settings by preferences.state.collectAsState()
    // 来源保持的设置覆盖在首页上方；Activity 不会重新 RESUME，必须显式核对隐藏策略。
    // ensureLoaded 自身去重，布局开关和排序不会触发额外整盘扫描。
    LaunchedEffect(active, manager, settings.showHiddenFiles, settings.showManuallyHiddenFiles, settings.manuallyHiddenFiles) {
        if (active) manager?.categoryCatalog?.ensureLoaded(
            com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.models.fileManagerCategoryAccessKey(context))
    }
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }
    var opening by remember { mutableStateOf(false) }
    var capacityRefresh by remember { mutableIntStateOf(0) }
    val root = remember { Environment.getExternalStorageDirectory().absolutePath }
    val capacity = rememberDeviceStorageCapacity(root, capacityRefresh, page == "storage")
    val workspace = if (settings.homeWorkspaceEnvironment == "linux") settings.linuxWorkspacePath
        else kiyoriDefaultWorkspacePath(settings.defaultWorkspacePath, "$root/Download/Kiyori/workspace")
    val storage = remember(root, workspace, settings.homeWorkspaceEnvironment) {
        kiyoriFileStorageRowItems(root, workspace, settings.homeWorkspaceEnvironment)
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
    val quick = shortcuts.map { entry -> KiyoriFileHomeEntry(entry.id, entry.title,
        if (entry.application) "应用" else "目录", if (entry.application) Icons.Outlined.Apps else Icons.Outlined.Folder,
        if (entry.application) KiyoriSemanticTone.BLUE else KiyoriSemanticTone.ORANGE, entry) }
    val locations = storage.map { KiyoriFileHomeEntry(it.kind.name, it.title, "", kiyoriFileStorageIcon(it.kind), kiyoriFileStorageTone(it.kind)) }
    fun openQuick(entry: FileManagerHomeShortcut) {
        if (opening) return
        opening = true
        scope.launch {
            try {
                if (entry.application) {
                    val intent = withContext(Dispatchers.IO) { context.packageManager.getLaunchIntentForPackage(entry.target) }
                    checkNotNull(intent) { "应用已卸载或没有可用的启动入口，请在快捷访问中移除或重新添加。" }
                    context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } else {
                    withContext(Dispatchers.IO) {
                        val folder = File(entry.target)
                        check(folder.isDirectory && folder.canRead()) { "目录不存在或没有读取权限，请检查路径或文件访问权限。" }
                    }
                    onOpenFileManagerLocation(entry.target, null)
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
                if (item.kind == KiyoriFileStorageKind.WORKSPACE) prepareFileManagerWorkspace(context, item.path, item.environment)
                onOpenFileManagerLocation(item.path, item.environment)
            } catch (cancelled: CancellationException) { throw cancelled
            } catch (failure: Exception) { error = failure.message ?: "无法打开位置"
            } finally { opening = false }
        }
    }
    KiyoriSettingsTheme {
        Surface(modifier.fillMaxSize(), color = LocalKiyoriSettingsColors.current.pageBackground) {
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                when (page) {
                    "search" -> if (manager != null) KiyoriFileSearchPage(manager, active, { onPage(null) },
                        onOpenSettings, onOpenFileManagerLocation, onOpenBrowserUrl)
                    "types", "quick", "storage" -> {
                        val entries = when (page) { "types" -> types; "quick" -> quick; else -> locations }
                        KiyoriFileHomeManager(page, entries, preferences, homeSettings, { onPage(null) },
                            onOpen = { entry -> when (page) {
                                "types" -> onOpenCategory(FileManagerCategory.valueOf(entry.id))
                                "quick" -> entry.shortcut?.let(::openQuick)
                                else -> openLocation(entry.id)
                            } }, storageExtras = {
                                KiyoriFileStorageCapacityCard(capacity) { capacityRefresh++ }
                                Text("首页工作区", style = MaterialTheme.typography.titleSmall)
                                listOf("android" to "Android 工作区", "linux" to "Linux 工作区").forEach { (value, title) ->
                                    Row(Modifier.fillMaxWidth().clickable { preferences.update { it.copy(homeWorkspaceEnvironment = value) } },
                                        verticalAlignment = Alignment.CenterVertically) {
                                        RadioButton(settings.homeWorkspaceEnvironment == value, { preferences.update { it.copy(homeWorkspaceEnvironment = value) } })
                                        Text(title)
                                    }
                                }
                            })
                    }
                    else -> {
                        KiyoriCollapsingSettingsHeader("文件管理", {}, KiyoriSettingsNavigationIcon.BACK,
                            headerAction = { Row {
                                IconButton({ onPage("search") }) { Icon(Icons.Outlined.Search, "搜索文件", tint = MaterialTheme.colorScheme.primary) }
                                IconButton(onOpenSettings) { Icon(Icons.Outlined.Settings, "文件管理器设置",
                                    tint = KiyoriSettingsHomeIconPalette.AI_ASSISTANT.resolveSettingsHomeIconColors().icon) }
                            } }, headerActionWidth = 96.dp, statusBarHeight = 0.dp,
                            frame = calculateKiyoriSettingsHeaderFrame(1f), navigationIconVisible = false)
                        LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 96.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.weight(1f)) {
                            item("types") { FileHomeSection("文件类型", "types", types, settings, 8, onPage,
                                { onOpenCategory(FileManagerCategory.valueOf(it.id)) }) }
                            item("quick") { FileHomeSection("快捷访问", "quick", quick, settings, 8, onPage,
                                { it.shortcut?.let(::openQuick) }, !opening) }
                            item("storage") { FileHomeSection("存储位置", "storage", locations, homeSettings, Int.MAX_VALUE, onPage,
                                { openLocation(it.id) }, !opening) }
                            manager?.categoryCatalog?.error?.let { message -> item("error") {
                                Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                                TextButton(onClick = manager.categoryCatalog::refresh) { Text("重新统计") }
                            } }
                        }
                    }
                }
            }
        }
        error?.let { message -> AlertDialog(onDismissRequest = { error = null }, title = { Text("无法打开") },
            text = { Text(message) }, confirmButton = { TextButton({ error = null }) { Text("知道了") } }) }
    }
}

@Composable
private fun FileHomeSection(title: String, group: String, entries: List<KiyoriFileHomeEntry>, settings: FileManagerSettings,
    limit: Int, onPage: (String?) -> Unit, onOpen: (KiyoriFileHomeEntry) -> Unit, enabled: Boolean = true) {
    val shown = settings.homeLayout(group).visible(entries.map { it.id }, limit).map { id -> entries.first { it.id == id } }
    Column {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f).semantics { heading() })
            TextButton({ onPage(group) }) { Text("全部"); Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "管理$title", Modifier.size(18.dp)) }
        }
        KiyoriSettingsGroupCard {
            if (shown.isEmpty()) TextButton({ onPage(group) }, Modifier.fillMaxWidth().heightIn(min = 80.dp)) { Text("添加或显示$title") }
            else Column(Modifier.padding(horizontal = 8.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                shown.chunked(4).forEach { row -> Row(Modifier.fillMaxWidth()) {
                    row.forEach { entry -> Column(Modifier.weight(1f).clip(KiyoriUiShapes.card)
                        .clickable(enabled = enabled, role = Role.Button) { onOpen(entry) }.padding(vertical = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        FileHomeEntryIcon(entry)
                        Text(entry.title, maxLines = 2, minLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                        if (entry.detail.isNotEmpty()) Text(entry.detail, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } }
                    repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                } }
            }
        }
    }
}

@Composable
internal fun FileHomeEntryIcon(entry: KiyoriFileHomeEntry) {
    val context = LocalContext.current
    val target = entry.shortcut?.takeIf { it.application }?.target
    val bitmap by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, target) {
        if (target != null) value = withContext(Dispatchers.IO) {
            try { context.packageManager.getApplicationIcon(target).toBitmap(96, 96).asImageBitmap() }
            catch (_: android.content.pm.PackageManager.NameNotFoundException) { null }
        }
    }
    val icon = bitmap
    if (icon != null) androidx.compose.foundation.Image(icon, null, Modifier.size(40.dp).clip(KiyoriUiShapes.card))
    else KiyoriSemanticIconBadge(entry.icon, entry.tone, null, containerSize = 40.dp, iconSize = 23.dp)
}
