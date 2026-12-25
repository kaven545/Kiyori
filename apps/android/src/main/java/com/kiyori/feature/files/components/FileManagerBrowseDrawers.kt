package com.kiyori.feature.files.components

import androidx.compose.foundation.BorderStroke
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
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriMistBackdropColors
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
import com.kiyori.ui.components.KiyoriSegmentedOption
import com.kiyori.ui.components.KiyoriSegmentedPill

/** 所有浏览表单共享表面、位置说明、滚动正文及固定底部操作。 */
@Composable
internal fun FileManagerBrowseDrawer(title: String, location: String, onDismiss: () -> Unit,
    footer: @Composable (dismiss: () -> Unit) -> Unit = {},
    content: @Composable ColumnScope.(dismiss: () -> Unit) -> Unit,
) {
    FileManagerCategoryTheme {
        val mist = kiyoriMistBackdropColors()
        KiyoriModalBottomDrawer(onDismissRequest = onDismiss) { dismiss ->
            KiyoriDrawerScaffold(title, dismiss, footer = { footer(dismiss) }, closeIconTint = MaterialTheme.colorScheme.primary) {
                if (location.isNotEmpty()) Surface(
                    color = mist.sunkenFill,
                    shape = KiyoriUiShapes.control,
                    border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.cardHairline),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(location, Modifier.padding(horizontal = 12.dp, vertical = 8.dp), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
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
            OutlinedButton(
                onClick = { draft = FileManagerFilterDraft() },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                shape = KiyoriUiShapes.control,
                enabled = confirmed == null,
            ) { Text("重置") }
            Button(
                onClick = { confirmed = draft; dismiss() },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                shape = KiyoriUiShapes.control,
                enabled = validation == null && confirmed == null,
            ) { Text("应用") }
        }
    }) { _ ->
        FileManagerFormSection("名称与类型")
        KiyoriOutlinedTextField(draft.name, { draft = draft.copy(name = it) }, Modifier.fillMaxWidth(),
            label = { Text("名称包含") }, singleLine = true,)
        if (!filesOnly) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FileManagerItemType.entries.forEach { type -> com.kiyori.ui.components.KiyoriCapsuleChip(label = type.label, selected = draft.type == type, onClick = { draft = draft.copy(type = type) }) }
        }
        FileManagerFormSection("格式")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val chosen = fileManagerFilterFormats(draft.formats)
            val formats = if (filesOnly) categoryFormats
                else listOf("jpg", "png", "mp4", "mp3", "pdf", "zip", "apk")
            formats.forEach { format ->
                com.kiyori.ui.components.KiyoriCapsuleChip(
                    label = format.uppercase(java.util.Locale.ROOT),
                    selected = format in chosen,
                    onClick = {
                        draft = draft.copy(formats = (if (format in chosen) chosen - format else chosen + format).joinToString(", "))
                    },
                )
            }
        }
        KiyoriOutlinedTextField(draft.formats, { draft = draft.copy(formats = it) }, Modifier.fillMaxWidth(),
            label = { Text("扩展名（逗号分隔）") }, placeholder = { Text("如 ${categoryFormats.take(2).joinToString().ifEmpty { "pdf, zip" }}") }, singleLine = true)
        if (allowNoExtension) Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .toggleable(draft.noExtension, role = Role.Checkbox, onValueChange = { draft = draft.copy(noExtension = it) }),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Checkbox(draft.noExtension, null); Text("包含无扩展名文件", style = MaterialTheme.typography.bodyMedium)
        }
        FileManagerFormSection("大小")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FileManagerSizeUnit.entries.forEach { unit -> com.kiyori.ui.components.KiyoriCapsuleChip(label = unit.name, selected = draft.unit == unit, onClick = { draft = draft.copy(unit = unit) }) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            KiyoriOutlinedTextField(draft.minimum, { draft = draft.copy(minimum = it) }, Modifier.weight(1f), label = { Text("最小") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
            KiyoriOutlinedTextField(draft.maximum, { draft = draft.copy(maximum = it) }, Modifier.weight(1f), label = { Text("最大") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
        }
        FileManagerFormSection("修改时间")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(0 to "不限", 1 to "24小时内", 7 to "7天内", 30 to "30天内", -1 to "自定义").forEach { (days, label) ->
                com.kiyori.ui.components.KiyoriCapsuleChip(label = label, selected = draft.days == days, onClick = { draft = draft.copy(days = days) })
            }
        }
        if (draft.days < 0) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                KiyoriOutlinedTextField(draft.from, { draft = draft.copy(from = it) }, Modifier.weight(1f),
                    label = { Text("起始日期") }, placeholder = { Text("yyyy-MM-dd") }, singleLine = true)
                KiyoriOutlinedTextField(draft.to, { draft = draft.copy(to = it) }, Modifier.weight(1f),
                    label = { Text("结束日期") }, placeholder = { Text("yyyy-MM-dd") }, singleLine = true)
            }
        }
        scopeDescription?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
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
        FileManagerSortMode.entries.forEach { item -> com.kiyori.ui.components.KiyoriCapsuleChip(label = sortLabel(item), selected = mode == item, onClick = { onMode(item) }) }
    }
    FileManagerFormSection("排列方向")
    KiyoriSegmentedPill(
        options = listOf(false, true).map { order ->
            KiyoriSegmentedOption(value = order, label = fileManagerSortDirectionLabel(mode, order))
        },
        selectedValue = descending,
        onSelect = onDescending,
        modifier = Modifier.fillMaxWidth(),
    )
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
            if (folderOverride) TextButton({ reset = true; dismiss() }, enabled = submitted == null && !reset, modifier = Modifier.heightIn(min = 48.dp)) { Text("恢复默认排序") }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = { dismiss() }, shape = KiyoriUiShapes.pill, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("取消") }
                Button({ submitted = Triple(mode, descending, folderOnly); dismiss() }, shape = KiyoriUiShapes.pill, modifier = Modifier.weight(1f).heightIn(min = 48.dp), enabled = submitted == null && !reset) { Text("应用") }
            }
        }) { _ ->
        FileManagerSortOptions(mode, descending, { mode = it }, { descending = it })
        FileManagerFormSection("生效范围")
        Row(Modifier.fillMaxWidth().toggleable(folderOnly, role = Role.Switch, onValueChange = { folderOnly = it }),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("仅对此文件夹生效", style = MaterialTheme.typography.bodyMedium)
                Text(if (folderOnly) "单独记住此目录排序" else "设为全局默认排序",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            com.kiyori.ui.components.KiyoriSwitch(checked = folderOnly, onCheckedChange = null)
        }
    }
}
