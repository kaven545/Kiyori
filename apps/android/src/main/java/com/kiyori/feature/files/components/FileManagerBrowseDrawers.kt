package com.kiyori.feature.files.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.models.*
import com.kiyori.feature.files.models.*
import com.kiyori.feature.files.models.FileManagerFilterDraft
import com.kiyori.feature.files.models.FileManagerItemType
import com.kiyori.feature.files.models.FileManagerLocation
import com.kiyori.feature.files.models.FileManagerPane
import com.kiyori.feature.files.models.FileManagerPaneState
import com.kiyori.feature.files.models.FileManagerSizeUnit
import com.kiyori.feature.files.models.FileManagerSortMode
import com.kiyori.feature.files.models.fileManagerFilterFormats
import com.kiyori.feature.files.models.fileManagerLocationLabel
import com.kiyori.feature.files.models.from
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.KiyoriOutlinedTextField

/** 所有浏览表单共享表面、位置说明、滚动正文及固定底部操作。 */
@Composable
internal fun FileManagerBrowseDrawer(title: String, location: String, onDismiss: () -> Unit,
    footer: @Composable (dismiss: () -> Unit) -> Unit = {},
    content: @Composable ColumnScope.(dismiss: () -> Unit) -> Unit,
) {
    FileManagerCategoryTheme {
        KiyoriModalBottomDrawer(onDismissRequest = onDismiss) { dismiss ->
            KiyoriDrawerScaffold(title, dismiss, footer = { footer(dismiss) }, closeIconTint = MaterialTheme.colorScheme.primary) {
                if (location.isNotEmpty()) Surface(color = MaterialTheme.colorScheme.primaryContainer,
                    shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
                    Text(location, Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer)
                }
                content(dismiss)
            }
        }
    }
}

@Composable
internal fun FileManagerFormSection(title: String, hint: String? = null) {
    Column(Modifier.fillMaxWidth().padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        hint?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable
fun FileManagerFilterDrawer(pane: FileManagerPane, state: FileManagerPaneState, onDismiss: () -> Unit,
    onApply: (FileManagerFilterDraft) -> Unit,
) = FileManagerFilterFormDrawer("筛选 · ${paneLabel(pane)}",
    fileManagerLocationLabel(FileManagerLocation(state.path, state.environment)), state.filterDraft, false, onDismiss, onApply)

/** 图片和目录共用一份表单；编辑只是草稿，关闭不提交，重置后仍需明确应用。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FileManagerFilterFormDrawer(title: String, location: String, initial: FileManagerFilterDraft,
    filesOnly: Boolean, onDismiss: () -> Unit, onApply: (FileManagerFilterDraft) -> Unit,
    categoryFormats: List<String> = emptyList(),
    allowNoExtension: Boolean = !filesOnly,
    scopeDescription: String? = null,
) {
    var draft by remember { mutableStateOf(initial) }
    var confirmed by remember { mutableStateOf<FileManagerFilterDraft?>(null) }
    val validation = remember(draft) { runCatching { draft.compile() }.exceptionOrNull()?.message }
    FileManagerBrowseDrawer(title, location, { onDismiss(); confirmed?.let(onApply) }, footer = { dismiss ->
        validation?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(bottom = 8.dp)) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = { draft = FileManagerFilterDraft() }, modifier = Modifier.weight(1f), enabled = confirmed == null) { Text("重置条件") }
            Button(onClick = { confirmed = draft; dismiss() }, modifier = Modifier.weight(1f),
                enabled = validation == null && confirmed == null) { Text("应用筛选") }
        }
    }) { _ ->
        Text("多个条件需同时满足；修改后点击应用生效，返回不保存。", style = MaterialTheme.typography.bodySmall)
        FileManagerFormSection("名称与类型")
        KiyoriOutlinedTextField(draft.name, { draft = draft.copy(name = it) }, Modifier.fillMaxWidth(),
            label = { Text("名称包含") }, singleLine = true,)
        if (!filesOnly) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FileManagerItemType.entries.forEach { type -> FilterChip(draft.type == type, { draft = draft.copy(type = type) }, label = { Text(type.label) }) }
        }
        FileManagerFormSection("文件格式", "可多选；不选表示不限格式。")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val chosen = fileManagerFilterFormats(draft.formats)
            val formats = if (filesOnly) categoryFormats
                else listOf("jpg", "png", "mp4", "mp3", "pdf", "zip", "apk")
            formats.forEach { format ->
                FilterChip(format in chosen, {
                    draft = draft.copy(formats = (if (format in chosen) chosen - format else chosen + format).joinToString(", "))
                }, label = { Text(format.uppercase(java.util.Locale.ROOT)) })
            }
        }
        KiyoriOutlinedTextField(draft.formats, { draft = draft.copy(formats = it) }, Modifier.fillMaxWidth(),
            label = { Text("扩展名，用逗号分隔") }, placeholder = { Text("例如 ${categoryFormats.take(2).joinToString().ifEmpty { "pdf, tar.gz" }}") }, singleLine = true)
        if (allowNoExtension) Row(Modifier.fillMaxWidth().toggleable(draft.noExtension, role = Role.Checkbox,
            onValueChange = { draft = draft.copy(noExtension = it) }), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(draft.noExtension, null); Text("包含无扩展名文件")
        }
        FileManagerFormSection("文件大小", "最小值和最大值都包含在范围内，留空表示不限。")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FileManagerSizeUnit.entries.forEach { unit -> FilterChip(draft.unit == unit, { draft = draft.copy(unit = unit) }, label = { Text(unit.name) }) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            KiyoriOutlinedTextField(draft.minimum, { draft = draft.copy(minimum = it) }, Modifier.weight(1f), label = { Text("最小值") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
            KiyoriOutlinedTextField(draft.maximum, { draft = draft.copy(maximum = it) }, Modifier.weight(1f), label = { Text("最大值") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
        }
        FileManagerFormSection("修改时间", "依据文件最后修改时间，不读取照片拍摄时间。")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(0 to "不限", 1 to "最近24小时", 7 to "最近7天", 30 to "最近30天", -1 to "自定义").forEach { (days, label) ->
                FilterChip(draft.days == days, { draft = draft.copy(days = days) }, label = { Text(label) })
            }
        }
        if (draft.days < 0) {
            KiyoriOutlinedTextField(draft.from, { draft = draft.copy(from = it) }, Modifier.fillMaxWidth(),
                label = { Text("起始日期") }, placeholder = { Text("yyyy-MM-dd，留空不限") }, singleLine = true)
            KiyoriOutlinedTextField(draft.to, { draft = draft.copy(to = it) }, Modifier.fillMaxWidth(),
                label = { Text("结束日期（包含当天）") }, placeholder = { Text("yyyy-MM-dd，留空不限") }, singleLine = true)
        }
        Text(scopeDescription ?: if (filesOnly) "只筛选当前分类已索引的文件，不重新扫描或修改文件。" else "只改变当前列的显示范围；文件大小和格式条件不匹配文件夹。",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

internal fun paneLabel(pane: FileManagerPane) = if (pane == FileManagerPane.LEFT) "左列" else "右列"
internal fun sortLabel(mode: FileManagerSortMode) = when (mode) {
    FileManagerSortMode.NAME -> "名称"; FileManagerSortMode.SIZE -> "大小"
    FileManagerSortMode.MODIFIED -> "修改时间"; FileManagerSortMode.FORMAT -> "文件格式"
}

internal fun fileManagerSortDirectionLabel(mode: FileManagerSortMode, descending: Boolean): String = when (mode) {
    FileManagerSortMode.MODIFIED -> if (descending) "最新在前" else "最早在前"
    FileManagerSortMode.SIZE -> if (descending) "从大到小" else "从小到大"
    FileManagerSortMode.NAME, FileManagerSortMode.FORMAT -> if (descending) "降序 Z → A" else "升序 A → Z"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FileManagerSortOptions(mode: FileManagerSortMode, descending: Boolean,
    onMode: (FileManagerSortMode) -> Unit, onDescending: (Boolean) -> Unit,
) {
    FileManagerFormSection("排序依据")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FileManagerSortMode.entries.forEach { item -> FilterChip(mode == item, { onMode(item) }, label = { Text(sortLabel(item)) }) }
    }
    FileManagerFormSection("排列方向")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(false, true).forEach { order -> FilterChip(descending == order, { onDescending(order) }, label = { Text(fileManagerSortDirectionLabel(mode, order)) }) }
    }
}

@Composable
fun FileManagerSortDrawer(pane: FileManagerPane, state: FileManagerPaneState, onDismiss: () -> Unit,
    onApply: (FileManagerSortMode, Boolean, Boolean) -> Unit, folderOverride: Boolean = false, onReset: () -> Unit = {},
) {
    var mode by remember { mutableStateOf(state.sortMode) }
    var descending by remember { mutableStateOf(state.sortDescending) }
    var submitted by remember { mutableStateOf<Triple<FileManagerSortMode, Boolean, Boolean>?>(null) }
    var reset by remember { mutableStateOf(false) }
    var folderOnly by remember { mutableStateOf(folderOverride) }
    FileManagerBrowseDrawer("排序 · ${paneLabel(pane)}", fileManagerLocationLabel(FileManagerLocation(state.path, state.environment)),
        { onDismiss(); if (reset) onReset() else submitted?.let { onApply(it.first, it.second, it.third) } }, footer = { dismiss ->
            if (folderOverride) TextButton({ reset = true; dismiss() }, enabled = submitted == null && !reset) { Text("恢复全局默认排序") }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = { dismiss() }, modifier = Modifier.weight(1f)) { Text("取消") }
                Button({ submitted = Triple(mode, descending, folderOnly); dismiss() }, Modifier.weight(1f), enabled = submitted == null && !reset) { Text("应用排序") }
            }
        }) { _ ->
        FileManagerSortOptions(mode, descending, { mode = it }, { descending = it })
        FileManagerFormSection("保存范围")
        Row(Modifier.fillMaxWidth().toggleable(folderOnly, role = Role.Switch, onValueChange = { folderOnly = it }),
            verticalAlignment = Alignment.CenterVertically) {
            Text("仅应用于此文件夹", Modifier.weight(1f)); Switch(folderOnly, null)
        }
        Text(if (folderOnly) "记住当前文件夹的排序，重新进入仍生效。" else "更新默认排序，并清除当前文件夹的单独设置；其他文件夹的单独设置不变。",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("文件夹始终排在文件前。返回或取消不改变排序。", style = MaterialTheme.typography.bodySmall)
    }
}
