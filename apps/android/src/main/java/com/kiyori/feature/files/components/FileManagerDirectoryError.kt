package com.kiyori.feature.files.components

import android.content.ClipData
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.FolderOff
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriFolderIcon
import kotlinx.coroutines.launch

internal enum class DirectoryErrorCategory {
    REQUIRES_ROOT,
    NOT_FOUND,
    PERMISSION_DENIED,
    GENERAL,
}

internal data class DirectoryErrorSummary(
    val category: DirectoryErrorCategory,
    val title: String,
    val description: String,
)

internal fun classifyDirectoryError(path: String, detail: String): DirectoryErrorSummary {
    val isPermissionDenied =
        detail.contains("Permission denied", ignoreCase = true) ||
            detail.contains("EACCES", ignoreCase = true) ||
            detail.contains("系统拒绝访问")
    val isShizukuAdb =
        detail.contains("shizukuUid=2000") ||
            detail.contains("Shizuku ADB (UID 2000)")
    val isNotFound =
        detail.contains("No such file or directory", ignoreCase = true) ||
            detail.contains("Directory does not exist", ignoreCase = true)

    return when {
        isPermissionDenied && isShizukuAdb -> DirectoryErrorSummary(
            category = DirectoryErrorCategory.REQUIRES_ROOT,
            title = "需要 Root 权限",
            description = "当前 Shizuku 以 ADB 身份（UID 2000）运行，Android 内核禁止非 Root 列出此受保护目录。如需访问，请授予 Root 或以 Root 模式启动 Shizuku。",
        )
        isNotFound -> DirectoryErrorSummary(
            category = DirectoryErrorCategory.NOT_FOUND,
            title = "目录不存在",
            description = "路径“$path”不存在，可能已被移动、删除，或所在存储卷尚未挂载。",
        )
        isPermissionDenied -> DirectoryErrorSummary(
            category = DirectoryErrorCategory.PERMISSION_DENIED,
            title = "无权访问此目录",
            description = "当前访问身份被系统拒绝，请检查所有文件访问、Shizuku 或 Root 权限后重试。",
        )
        else -> DirectoryErrorSummary(
            category = DirectoryErrorCategory.GENERAL,
            title = "无法读取目录",
            description = "请重新读取；若仍失败，可查看详情并检查存储权限。",
        )
    }
}

@Composable
internal fun FileManagerDirectoryError(path: String, detail: String, onRetry: () -> Unit) {
    var showDetails by remember(path, detail) { mutableStateOf(false) }
    var copied by remember(path, detail) { mutableStateOf(false) }
    val summary = remember(path, detail) { classifyDirectoryError(path, detail) }
    val icon: ImageVector = when (summary.category) {
        DirectoryErrorCategory.REQUIRES_ROOT -> Icons.Outlined.AdminPanelSettings
        DirectoryErrorCategory.PERMISSION_DENIED -> Icons.Outlined.Lock
        DirectoryErrorCategory.NOT_FOUND, DirectoryErrorCategory.GENERAL -> Icons.Outlined.FolderOff
    }
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        KiyoriFolderIcon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.error)
        Text(
            summary.title,
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.padding(top = 12.dp),
            textAlign = TextAlign.Center,
        )
        Text(
            summary.description,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp),
            textAlign = TextAlign.Center,
        )
        Row(
            modifier = Modifier.padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            TextButton(onClick = onRetry) { Text("重新读取") }
            TextButton(onClick = { copied = false; showDetails = true }) { Text("查看详情") }
        }
    }
    if (showDetails) {
        KiyoriAlertDialog(
            onDismissRequest = { showDetails = false },
            title = { Text("目录读取详情") },
            text = {
                SelectionContainer {
                    Column(
                        Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(path, style = MaterialTheme.typography.bodyMedium)
                        Text(detail, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showDetails = false }) { Text("关闭") } },
            dismissButton = {
                TextButton(onClick = {
                    scope.launch {
                        clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("目录读取详情", "$path\n$detail")))
                        copied = true
                    }
                }) { Text(if (copied) "已复制" else "复制详情") }
            },
        )
    }
}
