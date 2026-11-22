package com.kiyori.feature.files

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.data.preferences.FileManagerPreferences
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.models.*
import com.kiyori.feature.files.models.*
import com.kiyori.feature.files.models.FileManagerOpenKind
import com.kiyori.feature.files.models.fileOpenDefault
import com.kiyori.feature.files.models.fileOpenFormat
import com.kiyori.feature.files.models.fileOpenFormatLabel
import com.kiyori.feature.files.models.resolveFileOpenKind
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriOutlinedTextField

/** 所有文件列表共用选择与默认规则，点击只执行一次；设置入口不执行文件。 */
@Composable
internal fun FileOpenWithDialog(
    name: String, mimeType: String? = null, onDismiss: () -> Unit,
    onOpen: (FileManagerOpenKind) -> Unit, onLocate: (() -> Unit)? = null,
    settingsOnly: Boolean = false,
) {
    val context = LocalContext.current
    val preferences = remember(context) { FileManagerPreferences.getInstance(context) }
    val settings by preferences.state.collectAsState()
    val key = fileOpenFormat(name, mimeType)
    val recommended = fileOpenDefault(name, mimeType)
    val saved = settings.openDefaults[key]
    var selected by remember(name, mimeType) { mutableStateOf(resolveFileOpenKind(name, mimeType, settings.openDefaults).takeUnless { it == FileManagerOpenKind.CHOOSE }) }
    var rememberChoice by remember(name) { mutableStateOf(settingsOnly) }
    val choices = FileManagerOpenKind.entries.filter { settingsOnly || it != FileManagerOpenKind.CHOOSE }
        .sortedBy { if (it == recommended) 0 else 1 }
    KiyoriAlertDialog(onDismissRequest = onDismiss,
        title = { Text(if (settingsOnly) "默认打开方式" else "打开方式") },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) {
            Text(name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(key?.let { "${fileOpenFormatLabel(it)} 文件" } ?: "未知格式 · 仅应用于本次打开",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp, bottom = 12.dp))
            choices.forEach { kind ->
                Surface(color = if (selected == kind) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface,
                    shape = MaterialTheme.shapes.medium) {
                    Row(Modifier.fillMaxWidth().clickable { selected = kind }.padding(horizontal = 8.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Icon(when (kind) {
                            FileManagerOpenKind.MUSIC -> Icons.Filled.MusicNote
                            FileManagerOpenKind.MEDIA -> Icons.Filled.Movie
                            FileManagerOpenKind.IMAGE -> Icons.Filled.Image
                            FileManagerOpenKind.DOCUMENT -> Icons.Filled.Description
                            FileManagerOpenKind.TEXT -> Icons.Filled.Code
                            FileManagerOpenKind.BROWSER -> Icons.Filled.Language
                            else -> Icons.AutoMirrored.Filled.OpenInNew
                        }, null, Modifier.size(24.dp))
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Text(kind.label, style = MaterialTheme.typography.bodyLarge)
                            Text(if (saved == kind.name) "当前默认" else if (kind == recommended) "推荐 · ${kind.description}" else kind.description,
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        RadioButton(selected == kind, onClick = null)
                    }
                }
            }
            if (key != null && !settingsOnly) Row(Modifier.fillMaxWidth().clickable { rememberChoice = !rememberChoice }, verticalAlignment = Alignment.CenterVertically) {
                Checkbox(rememberChoice, onCheckedChange = { rememberChoice = it })
                Text("始终用此方式打开 ${fileOpenFormatLabel(key)} 文件", style = MaterialTheme.typography.bodySmall)
            }
            if (saved != null && key != null) TextButton(onClick = {
                preferences.update { it.copy(openDefaults = it.openDefaults - key) }
                selected = recommended.takeUnless { it == FileManagerOpenKind.CHOOSE }
                rememberChoice = settingsOnly
            }) { Text("恢复此格式的推荐方式") }
            onLocate?.let { locate -> TextButton(onClick = { onDismiss(); locate() }) { Text("打开所在文件夹") } }
        } },
        confirmButton = { TextButton(enabled = selected != null && (!settingsOnly || key != null), onClick = {
            val kind = selected ?: return@TextButton
            if ((settingsOnly || rememberChoice) && key != null) preferences.update { it.copy(openDefaults = it.openDefaults + (key to kind.name)) }
            onDismiss()
            if (!settingsOnly) onOpen(kind)
        }) { Text(if (settingsOnly) "保存" else if (rememberChoice && key != null) "始终打开" else "仅此一次") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } })
}

@Composable
internal fun FileOpenDefaultsDialog(onDismiss: () -> Unit) {
    val preferences = FileManagerPreferences.getInstance(LocalContext.current)
    val settings by preferences.state.collectAsState()
    var format by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<String?>(null) }
    KiyoriAlertDialog(onDismissRequest = onDismiss, title = { Text("按格式设置打开方式") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text("应用于文件管理、下载和系统交给 Kiyori 的文件。不会改变 Android 对其他应用的默认设置。", style = MaterialTheme.typography.bodySmall)
            KiyoriOutlinedTextField(format, { format = it.trim().removePrefix(".").lowercase().take(20) }, label = { Text("文件扩展名，例如 mp3") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            TextButton(enabled = format.matches(Regex("[a-z0-9][a-z0-9_+-]{0,19}")), onClick = { editing = "ext:$format" }) { Text("设置此格式") }
            if (settings.openDefaults.isEmpty()) Text("尚未自定义：音频用音乐播放器，视频用视频播放器。", Modifier.padding(vertical = 12.dp))
            settings.openDefaults.toSortedMap().forEach { (key, kind) ->
                ListItem(headlineContent = { Text(fileOpenFormatLabel(key)) }, supportingContent = { Text(FileManagerOpenKind.entries.firstOrNull { it.name == kind }?.label ?: "推荐方式") },
                    modifier = Modifier.clickable { editing = key }, trailingContent = {
                        IconButton(onClick = { preferences.update { it.copy(openDefaults = it.openDefaults - key) } }) { Icon(Icons.Filled.Restore, "恢复 ${fileOpenFormatLabel(key)} 的推荐方式") }
                    })
            }
        }
    }, confirmButton = { TextButton(onClick = onDismiss) { Text("完成") } })
    editing?.let { key -> FileOpenWithDialog(
        name = if (key.startsWith("ext:")) "文件.${key.removePrefix("ext:")}" else "无扩展名文件",
        mimeType = key.takeIf { it.startsWith("mime:") }?.removePrefix("mime:"),
        onDismiss = { editing = null }, onOpen = {}, settingsOnly = true) }
}
