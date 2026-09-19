package com.ai.assistance.operit.ui.main.shell

import com.kiyori.capability.files.FileManagerCategory

import android.content.Context
import android.os.StatFs
import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.Description

import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Image

import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.rounded.RestoreFromTrash
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Workspaces

import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.produceState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.ai.assistance.operit.data.preferences.FileManagerSettings
import com.ai.assistance.operit.data.preferences.FileManagerHomeLayout
import com.ai.assistance.operit.util.AppLogger
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.components.FileManagerStorageEntry
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.components.storageId
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class KiyoriFileEntryItem(
    val title: String,
    val count: String,
    val tone: KiyoriSemanticTone,
    val icon: ImageVector,
    val category: FileManagerCategory? = null,
)

internal val kiyoriFileCategoryItems =
    listOf(
        KiyoriFileEntryItem("图片", "0项", KiyoriSemanticTone.PINK, Icons.Default.Image, FileManagerCategory.IMAGE),
        KiyoriFileEntryItem("视频", "0项", KiyoriSemanticTone.RED, Icons.Default.PlayCircle, FileManagerCategory.VIDEO),
        KiyoriFileEntryItem("音频", "0项", KiyoriSemanticTone.PURPLE, Icons.Default.MusicNote, FileManagerCategory.AUDIO),
        KiyoriFileEntryItem("文档", "0项", KiyoriSemanticTone.ORANGE, Icons.Default.Description, FileManagerCategory.DOCUMENT),
        KiyoriFileEntryItem("安装包", "0项", KiyoriSemanticTone.GREEN, Icons.Default.Android, FileManagerCategory.PACKAGE),
        KiyoriFileEntryItem("压缩包", "0项", KiyoriSemanticTone.ORANGE, Icons.Default.Folder, FileManagerCategory.ARCHIVE),
    )

/** 六类计数来自同一次内部存储扫描，点击身份不依赖中文文案。 */
internal fun kiyoriFileCategoryItems(counts: Map<FileManagerCategory, Int>): List<KiyoriFileEntryItem> =
    kiyoriFileCategoryItems.map { it.copy(count = "${counts[it.category] ?: 0}项") }

/** 首页四个内置存储候选，身份独立于工作区路径及显示名称。 */
internal enum class KiyoriFileStorageKind { INTERNAL, LINUX, WORKSPACE, RECYCLE_BIN }

internal data class KiyoriFileStorageRowItem(
    val kind: KiyoriFileStorageKind,
    val title: String,
    val path: String,
    val environment: String?,
    val storageId: String,
    /** 固定入口不能被隐藏，也不在管理页展示开关。 */
    val fixed: Boolean,
)

/** 四个内置候选的身份与文件侧栏一致；不合并网络、书签或授权目录。 */
internal fun kiyoriFileStorageRowItems(
    internalStoragePath: String,
    workspacePath: String,
    workspaceEnvironment: String = "android",
): List<KiyoriFileStorageRowItem> {
    val internalEntry = FileManagerStorageEntry("内部存储", internalStoragePath)
    val linuxEntry = FileManagerStorageEntry("Linux", "/", environment = "linux")
    val workspaceEntry = FileManagerStorageEntry(if (workspaceEnvironment == "linux") "Linux工作区" else "Android工作区", workspacePath, environment = workspaceEnvironment.takeIf { it == "linux" }, category = "工作区")
    return listOf(
        KiyoriFileStorageRowItem(
            KiyoriFileStorageKind.INTERNAL, internalEntry.title, internalEntry.path,
            internalEntry.environment, internalEntry.storageId, fixed = true,
        ),
        KiyoriFileStorageRowItem(
            KiyoriFileStorageKind.LINUX, linuxEntry.title, linuxEntry.path,
            linuxEntry.environment, linuxEntry.storageId, fixed = false,
        ),
        KiyoriFileStorageRowItem(
            KiyoriFileStorageKind.WORKSPACE, workspaceEntry.title, workspaceEntry.path,
            workspaceEntry.environment, workspaceEntry.storageId, fixed = false,
        ),
        KiyoriFileStorageRowItem(
            KiyoriFileStorageKind.RECYCLE_BIN, "回收站", "/回收站",
            "recycle", "kiyori-shell-recycle-bin", fixed = true,
        ),
    )
}

internal fun kiyoriFileStorageRowVisible(item: KiyoriFileStorageRowItem, settings: FileManagerSettings): Boolean =
    item.fixed || (item.storageId !in settings.drawerHidden &&
        (item.kind == KiyoriFileStorageKind.WORKSPACE || item.storageId !in settings.drawerRemoved) &&
        (item.kind != KiyoriFileStorageKind.WORKSPACE || settings.showWorkspaces))

/** 与侧栏使用相同的隐藏、移除和分类偏好，避免首页显示已被移除的入口。 */
internal fun kiyoriVisibleFileStorageRowItems(
    items: List<KiyoriFileStorageRowItem>,
    settings: FileManagerSettings,
): List<KiyoriFileStorageRowItem> = items.filter { kiyoriFileStorageRowVisible(it, settings) }

/** 只在没有首页配置时迁移旧可见性，之后侧栏修改不能覆盖用户的首页布局。 */
internal fun FileManagerSettings.withMigratedFileHomeStorage(entries: List<KiyoriFileStorageRowItem>): FileManagerSettings =
    if ("storage" in homeLayouts) this else copy(homeLayouts = homeLayouts + ("storage" to FileManagerHomeLayout(
        hidden = entries.filterNot { kiyoriFileStorageRowVisible(it, this) }.mapTo(mutableSetOf()) { it.kind.name })))

/**
 * 首页与真实文件管理器共享同一个默认工作区路径来源，管理页开关才会同时对两处生效。
 * [fallbackPath] 由调用方解析（Android 路径 API 不便于纯单测），未配置时才会用到。
 */
internal fun kiyoriDefaultWorkspacePath(configuredPath: String, fallbackPath: String): String =
    configuredPath.ifBlank { fallbackPath }

internal fun kiyoriFileStorageIcon(kind: KiyoriFileStorageKind): ImageVector = when (kind) {
    KiyoriFileStorageKind.INTERNAL -> Icons.Filled.Smartphone
    KiyoriFileStorageKind.LINUX -> Icons.Rounded.Terminal
    KiyoriFileStorageKind.WORKSPACE -> Icons.Rounded.Workspaces
    KiyoriFileStorageKind.RECYCLE_BIN -> Icons.Rounded.RestoreFromTrash
}

internal fun kiyoriFileStorageTone(kind: KiyoriFileStorageKind): KiyoriSemanticTone = when (kind) {
    KiyoriFileStorageKind.INTERNAL -> KiyoriSemanticTone.BLUE
    KiyoriFileStorageKind.LINUX -> KiyoriSemanticTone.GREEN
    KiyoriFileStorageKind.WORKSPACE -> KiyoriSemanticTone.PURPLE
    KiyoriFileStorageKind.RECYCLE_BIN -> KiyoriSemanticTone.RED
}

@Composable
internal fun KiyoriFileStorageCapacityCard(
    capacity: KiyoriDeviceStorageCapacityState,
    onRefresh: () -> Unit,
) {
    val context = LocalContext.current
    Surface(shape = KiyoriUiShapes.card, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("内部存储空间", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(capacity.label(context), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = onRefresh, enabled = !capacity.loading) {
                    Icon(Icons.Outlined.Refresh, "刷新内部存储容量", modifier = Modifier.size(18.dp))
                }
            }
            if (capacity.loading) {
                LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 8.dp))
            }
            capacity.capacity?.let { storage ->
                LinearProgressIndicator(
                    progress = { storage.usedFraction },
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                )
                Text("已用 ${Formatter.formatFileSize(context, storage.usedBytes)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp, bottom = 4.dp))
            }
        }
    }
}

internal data class KiyoriDeviceStorageCapacity(val totalBytes: Long, val availableBytes: Long) {
    init {
        require(totalBytes > 0 && availableBytes in 0..totalBytes)
    }
    val usedBytes: Long get() = totalBytes - availableBytes
    val usedFraction: Float get() = (usedBytes.toDouble() / totalBytes).toFloat()
}

internal data class KiyoriDeviceStorageCapacityState(
    val loading: Boolean = true,
    val capacity: KiyoriDeviceStorageCapacity? = null,
) {
    fun label(context: Context): String = when {
        loading -> "正在读取容量…"
        capacity == null -> "容量暂不可用"
        else -> "可用 ${Formatter.formatFileSize(context, capacity.availableBytes)} / 共 ${Formatter.formatFileSize(context, capacity.totalBytes)}"
    }
}

@Composable
internal fun rememberDeviceStorageCapacity(
    path: String,
    refreshKey: Int,
    locationsPageVisible: Boolean,
): KiyoriDeviceStorageCapacityState {
    val lifecycleOwner = LocalLifecycleOwner.current
    var resumeKey by remember { mutableStateOf(0) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) resumeKey++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    // 查询目标共享卷，而不是 filesDir 所在卷；在 IO 线程执行，重试/恢复/进页取消旧查询的发布。
    val state by produceState(KiyoriDeviceStorageCapacityState(), path, refreshKey, resumeKey, locationsPageVisible) {
        value = KiyoriDeviceStorageCapacityState()
        value = withContext(Dispatchers.IO) {
            try {
                val storage = StatFs(path)
                KiyoriDeviceStorageCapacityState(false, KiyoriDeviceStorageCapacity(storage.totalBytes, storage.availableBytes))
            } catch (failure: IllegalArgumentException) {
                AppLogger.e("KiyoriFileStorage", "无法读取内部存储容量", failure)
                KiyoriDeviceStorageCapacityState(loading = false)
            } catch (failure: SecurityException) {
                AppLogger.e("KiyoriFileStorage", "读取内部存储容量被拒绝", failure)
                KiyoriDeviceStorageCapacityState(loading = false)
            }
        }
    }
    return state
}
