package com.kiyori.feature.files.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.feature.files.models.FileItem
import com.kiyori.feature.files.models.FileManagerPane
import com.kiyori.feature.files.models.FileManagerSizeUnit
import com.kiyori.feature.files.models.FileManagerSmartSelectionCriteria
import com.kiyori.feature.files.models.SmartSelectApplyMode
import com.kiyori.feature.files.models.SmartSelectItemKind
import com.kiyori.feature.files.models.SmartSelectKeywordMode
import com.kiyori.feature.files.models.SmartSelectRelativeTime
import com.kiyori.feature.files.models.SmartSelectSizePreset
import com.kiyori.feature.files.models.SmartSelectTimePreset
import com.kiyori.feature.files.models.applySmartSelection
import com.kiyori.feature.files.models.evaluateSmartSelection
import com.kiyori.feature.files.models.fileItemExtensionLower
import com.kiyori.feature.files.models.topDirectoryExtensions
import com.kiyori.feature.files.models.validateSmartSelectionCriteria
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.KiyoriSegmentedOption
import com.kiyori.ui.components.KiyoriSegmentedPill
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * 文件管理器多选态「更多选择」智能条件选择抽屉：
 * 支持按参照文件同日/同周/同月/同年/同扩展名、按文件修改时间、按文件大小、按关键词/正则、按类型与扩展名组合批量选择，
 * 并实时预览命中数量与最终选中数量。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FileManagerSmartSelectionDrawer(
    pane: FileManagerPane,
    files: List<FileItem>,
    currentSelection: List<FileItem>,
    onDismiss: () -> Unit,
    onApply: (List<FileItem>) -> Unit,
) {
    var criteria by remember { mutableStateOf(FileManagerSmartSelectionCriteria()) }
    var submitted by remember { mutableStateOf<List<FileItem>?>(null) }
    val referenceItem = remember(currentSelection) { currentSelection.lastOrNull() }
    val refDateLabel = remember(referenceItem) {
        referenceItem?.lastModified?.takeIf { it > 0L }?.let { millis ->
            Instant.ofEpochMilli(millis)
                .atZone(ZoneId.systemDefault())
                .toLocalDate()
                .format(DateTimeFormatter.ISO_LOCAL_DATE)
        }
    }
    val refExtLabel = remember(referenceItem) {
        when {
            referenceItem == null -> null
            referenceItem.isDirectory -> "文件夹"
            else -> fileItemExtensionLower(referenceItem).takeIf { it.isNotEmpty() }?.uppercase(Locale.ROOT) ?: "无扩展名"
        }
    }
    val validationError = remember(criteria) { validateSmartSelectionCriteria(criteria) }
    val matched = remember(files, referenceItem, criteria) {
        evaluateSmartSelection(files, referenceItem, criteria)
    }
    val resultPreview = remember(currentSelection, matched, criteria.applyMode) {
        applySmartSelection(currentSelection, matched, criteria.applyMode)
    }
    val topExts = remember(files) { topDirectoryExtensions(files, limit = 8) }

    FileManagerBrowseDrawer(
        title = "更多选择 · ${paneLabel(pane)}",
        location = if (referenceItem != null) {
            "当前已选 ${currentSelection.size} 项 · 基准：${referenceItem.displayName}" +
                (refDateLabel?.let { " ($it)" }.orEmpty())
        } else {
            "当前已选 ${currentSelection.size} 项 · 当前列表共 ${files.count { it.name != ".." }} 项"
        },
        onDismiss = {
            onDismiss()
            submitted?.let(onApply)
        },
        footer = { dismiss ->
            validationError?.let {
                Text(
                    text = it,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(bottom = 6.dp),
                )
            }
            val mist = kiyoriMistBackdropColors()
            Surface(
                shape = KiyoriUiShapes.control,
                color = mist.cardFill,
                border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.cardHairline),
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = if (criteria.isEmpty) "请至少设置一项选择条件" else "条件命中 ${matched.size} 项",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (matched.isNotEmpty()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (!criteria.isEmpty) {
                        Text(
                            text = "应用后共选 ${resultPreview.size} 项",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(
                    onClick = { criteria = FileManagerSmartSelectionCriteria() },
                    shape = KiyoriUiShapes.pill,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    enabled = !criteria.isEmpty && submitted == null,
                ) { Text("重置") }
                Button(
                    onClick = {
                        submitted = resultPreview
                        dismiss()
                    },
                    shape = KiyoriUiShapes.pill,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    enabled = !criteria.isEmpty && validationError == null && submitted == null,
                ) { Text("应用选择 (${resultPreview.size})") }
            }
        },
    ) { _ ->
        // 0. 结果应用模式（替换 / 追加 / 排除）
        FileManagerFormSection("选择方式")
        KiyoriSegmentedPill(
            options = SmartSelectApplyMode.entries.map { mode ->
                KiyoriSegmentedOption(value = mode, label = mode.label)
            },
            selectedValue = criteria.applyMode,
            onSelect = { criteria = criteria.copy(applyMode = it) },
            modifier = Modifier.fillMaxWidth(),
        )

        // 1. 按当前参照文件快捷选（同一天 / 同一周 / 同一月 / 同一年 / 同类型）
        if (referenceItem != null) {
            FileManagerFormSection(
                title = "参照当前选中项快捷选择",
                hint = "基准文件：${referenceItem.displayName}" + (refDateLabel?.let { " · $it" } ?: " · 无时间信息"),
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    SmartSelectRelativeTime.SAME_DAY,
                    SmartSelectRelativeTime.SAME_WEEK,
                    SmartSelectRelativeTime.SAME_MONTH,
                    SmartSelectRelativeTime.SAME_YEAR,
                ).forEach { preset ->
                    val selected = criteria.relativeTime == preset
                    com.kiyori.ui.components.KiyoriCapsuleChip(
                        label = preset.label,
                        selected = selected,
                        enabled = refDateLabel != null,
                        onClick = {
                            criteria = criteria.copy(
                                relativeTime = if (selected) SmartSelectRelativeTime.NONE else preset,
                            )
                        },
                    )
                }
                if (refExtLabel != null) {
                    com.kiyori.ui.components.KiyoriCapsuleChip(
                        label = "同类 · $refExtLabel",
                        selected = criteria.sameExtensionAsReference,
                        onClick = {
                            criteria = criteria.copy(sameExtensionAsReference = !criteria.sameExtensionAsReference)
                        },
                    )
                }
            }
        }

        // 2. 按文件时间选择
        FileManagerFormSection("按文件时间选择")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SmartSelectTimePreset.entries.forEach { preset ->
                com.kiyori.ui.components.KiyoriCapsuleChip(
                    label = preset.label,
                    selected = criteria.timePreset == preset,
                    onClick = { criteria = criteria.copy(timePreset = preset) },
                )
            }
        }
        if (criteria.timePreset == SmartSelectTimePreset.CUSTOM) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                KiyoriOutlinedTextField(
                    value = criteria.customDateFrom,
                    onValueChange = { criteria = criteria.copy(customDateFrom = it) },
                    modifier = Modifier.weight(1f),
                    label = { Text("起始日期") },
                    placeholder = { Text("yyyy-MM-dd") },
                    singleLine = true,
                )
                KiyoriOutlinedTextField(
                    value = criteria.customDateTo,
                    onValueChange = { criteria = criteria.copy(customDateTo = it) },
                    modifier = Modifier.weight(1f),
                    label = { Text("结束日期") },
                    placeholder = { Text("yyyy-MM-dd") },
                    singleLine = true,
                )
            }
        }

        // 3. 按文件大小选择
        FileManagerFormSection("按文件大小选择")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SmartSelectSizePreset.entries.forEach { preset ->
                com.kiyori.ui.components.KiyoriCapsuleChip(
                    label = preset.label,
                    selected = criteria.sizePreset == preset,
                    onClick = { criteria = criteria.copy(sizePreset = preset) },
                )
            }
        }
        if (criteria.sizePreset == SmartSelectSizePreset.CUSTOM) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FileManagerSizeUnit.entries.forEach { unit ->
                    com.kiyori.ui.components.KiyoriCapsuleChip(
                        label = unit.name,
                        selected = criteria.sizeUnit == unit,
                        onClick = { criteria = criteria.copy(sizeUnit = unit) },
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                KiyoriOutlinedTextField(
                    value = criteria.customMinSize,
                    onValueChange = { criteria = criteria.copy(customMinSize = it) },
                    modifier = Modifier.weight(1f),
                    label = { Text("最小 (${criteria.sizeUnit.name})") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                KiyoriOutlinedTextField(
                    value = criteria.customMaxSize,
                    onValueChange = { criteria = criteria.copy(customMaxSize = it) },
                    modifier = Modifier.weight(1f),
                    label = { Text("最大 (${criteria.sizeUnit.name})") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
            }
        }

        // 4. 按关键词与类型/扩展名选择
        FileManagerFormSection("按关键词与类型选择")
        KiyoriOutlinedTextField(
            value = criteria.keyword,
            onValueChange = { criteria = criteria.copy(keyword = it) },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("名称关键词") },
            placeholder = {
                Text(
                    if (criteria.keywordMode == SmartSelectKeywordMode.REGEX) "输入正则表达式，如 ^IMG_\\d+"
                    else "输入文件名关键词",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            singleLine = true,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SmartSelectKeywordMode.entries.forEach { mode ->
                com.kiyori.ui.components.KiyoriCapsuleChip(
                    label = mode.label,
                    selected = criteria.keywordMode == mode,
                    onClick = { criteria = criteria.copy(keywordMode = mode) },
                )
            }
        }
        if (criteria.keyword.isNotBlank()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .toggleable(
                        value = criteria.caseSensitive,
                        role = Role.Checkbox,
                        onValueChange = { criteria = criteria.copy(caseSensitive = it) },
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(checked = criteria.caseSensitive, onCheckedChange = null)
                Text("区分大小写", style = MaterialTheme.typography.bodyMedium)
            }
        }

        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SmartSelectItemKind.entries.forEach { kind ->
                com.kiyori.ui.components.KiyoriCapsuleChip(
                    label = kind.label,
                    selected = criteria.itemKind == kind,
                    onClick = { criteria = criteria.copy(itemKind = kind) },
                )
            }
        }

        if (topExts.isNotEmpty()) {
            FileManagerFormSection("当前目录常见扩展名")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                topExts.forEach { (ext, count) ->
                    val chosen = ext in criteria.extensions
                    com.kiyori.ui.components.KiyoriCapsuleChip(
                        label = "${ext.uppercase(Locale.ROOT)} ($count)",
                        selected = chosen,
                        onClick = {
                            criteria = criteria.copy(
                                extensions = if (chosen) criteria.extensions - ext else criteria.extensions + ext,
                            )
                        },
                    )
                }
            }
        }
    }
}
