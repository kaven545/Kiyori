package com.kiyori.feature.documents

import android.content.ClipData
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriTextStyles
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriGlassCard
import com.kiyori.ui.components.KiyoriInlineNotice
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.KiyoriSegmentedPill
import com.kiyori.ui.components.KiyoriSlider
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import org.json.JSONObject

internal fun documentNovelColorHex(value: Long): String = "#" + (value and 0xFFFFFFFF).toString(16).padStart(8, '0').uppercase()

internal fun documentNovelParseColor(value: String): Long? {
    val digits = value.trim().removePrefix("#")
    if (digits.length != 6 && digits.length != 8 || digits.any { it !in '0'..'9' && it.lowercaseChar() !in 'a'..'f' }) return null
    val color = digits.toLongOrNull(16) ?: return null
    return if (digits.length == 6) color or 0xFF000000 else color
}

/** 本地剪贴板交换只包含预设，不导出书名、正文或任何 Workspace 状态。 */
internal fun documentNovelPresetJson(name: String, day: DocumentPaperColors, night: DocumentPaperColors): String {
    fun encode(paper: DocumentPaperColors) = JSONObject().put("background", documentNovelColorHex(paper.background))
        .put("text", documentNovelColorHex(paper.text)).put("secondary", documentNovelColorHex(paper.secondary))
        .put("accent", paper.accent?.let(::documentNovelColorHex)).put("darkStatusIcons", paper.darkStatusIcons)
    return JSONObject().put("format", "kiyori-reader-preset").put("version", 1).put("name", name)
        .put("day", encode(day)).put("night", encode(night)).toString(2)
}

internal fun documentNovelParsePreset(value: String): DocumentNovelPreset {
    require(value.length <= 4096) { "预设文本超过 4096 字符" }
    val json = JSONObject(value)
    require(json.optString("format") == "kiyori-reader-preset" && json.optInt("version") == 1) { "不是支持的 Kiyori 阅读预设" }
    val name = json.getString("name").trim()
    require(name.isNotBlank() && name.length <= 24) { "预设名称需为 1–24 字符" }
    fun decode(key: String): DocumentPaperColors {
        val paper = json.getJSONObject(key)
        fun color(field: String): Long = requireNotNull(documentNovelParseColor(paper.getString(field))) { "$key 的 $field 颜色无效" }
        return DocumentPaperColors(color("background"), color("text"), color("secondary"),
            if (paper.has("accent") && !paper.isNull("accent")) color("accent") else null,
            if (paper.has("darkStatusIcons") && !paper.isNull("darkStatusIcons")) paper.getBoolean("darkStatusIcons") else null)
    }
    return DocumentNovelPreset(name, decode("day"), decode("night"))
}

@Composable
internal fun DocumentNovelPresetEditor(workspace: DocumentWorkspace, index: Int, onDismiss: () -> Unit) {
    val original = remember(index) { workspace.editorPreferences.novel }
    var serialized by rememberSaveable(index) { mutableStateOf(documentNovelPresetJson(original.presetName(index),
        original.copy(preset = index, night = false).colors(), original.copy(preset = index, night = true).colors())) }
    val draft = remember(serialized) { documentNovelParsePreset(serialized) }
    var name by rememberSaveable(index) { mutableStateOf(draft.name) }
    var night by rememberSaveable(index) { mutableStateOf(original.night) }
    var colorField by rememberSaveable { mutableStateOf<String?>(null) }
    var importing by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    var importText by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var copied by remember { mutableStateOf(false) }
    val paper = if (night) draft.night else draft.day
    val accent = paper.accent ?: MaterialTheme.colorScheme.primary.toArgb().toLong().and(0xFFFFFFFF)
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    fun update(colors: DocumentPaperColors) {
        serialized = documentNovelPresetJson(draft.name, if (night) draft.day else colors, if (night) colors else draft.night)
    }
    KiyoriAlertDialog(onDismissRequest = onDismiss, title = { Text("编辑预设") }, text = {
        DocumentReaderDialogStyle(workspace)
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            KiyoriOutlinedTextField(name, { name = it.take(24) }, label = { Text("预设名称") }, singleLine = true, isError = name.isBlank())
            KiyoriSegmentedPill(
                segments = listOf(false to "日间", true to "夜间"),
                selected = night,
                enabled = true,
                onSelect = { night = it },
            )
            Surface(color = Color(paper.background), shape = KiyoriUiShapes.card) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("第一章 · 旅途", color = Color(accent), style = MaterialTheme.typography.titleMedium)
                    Text("　　风吹过林间，书页在手中轻轻翻动。阅读，让文字安静地流动。", color = Color(paper.text))
                    Text("本章 36% · 1 / 12", color = Color(paper.secondary), style = KiyoriTextStyles.tabular(MaterialTheme.typography.labelSmall))
                }
            }
            KiyoriGlassCard(cornerRadius = 16.dp) {
                listOf("背景" to paper.background, "正文" to paper.text, "次要文字" to paper.secondary, "强调色" to accent).forEach { (label, color) ->
                    ListItem(
                        headlineContent = { Text(label) },
                        supportingContent = { Text(documentNovelColorHex(color), style = KiyoriTextStyles.tabular(MaterialTheme.typography.bodySmall)) },
                        trailingContent = { Box(Modifier.size(28.dp).background(Color(color), KiyoriUiShapes.small)) },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier.clickable { colorField = label },
                    )
                }
            }
            Text("状态栏图标", style = MaterialTheme.typography.labelLarge)
            listOf(null to "自动", true to "深色", false to "浅色").forEach { (value, label) ->
                DocumentNovelChoice(label, paper.darkStatusIcons == value) { update(paper.copy(darkStatusIcons = value)) }
            }
            if (kotlin.math.abs(Color(paper.background).luminance() - Color(paper.text).luminance()) < .2f)
                Text("正文与背景接近，请检查阅读对比度。", color = MaterialTheme.colorScheme.error)
            TextButton({ update(if (night) original.presets()[index].night else original.presets()[index].day) }) {
                Text("恢复当前${if (night) "夜间" else "日间"}配色")
            }
            if (index >= documentNovelPresets.size) TextButton({ deleting = true }) { Text("删除此预设", color = MaterialTheme.colorScheme.error) }
            Row {
                TextButton({ importing = true; error = null }) { Text("导入预设") }
                TextButton(enabled = name.isNotBlank(), onClick = {
                    scope.launch {
                        clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("阅读预设", documentNovelPresetJson(name.trim(), draft.day, draft.night))))
                        copied = true
                    }
                }) { Text(if (copied) "已复制" else "复制预设") }
            }
            Text("保存后应用到此预设；取消会放弃本次全部修改。", style = MaterialTheme.typography.bodySmall)
        }
    }, confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = {
        val prefs = workspace.editorPreferences
        workspace.updateEditorPreferences(prefs.copy(novel = prefs.novel.copy(
            presetNames = prefs.novel.presetNames + (index to name.trim()),
            customColors = prefs.novel.customColors + mapOf(index * 2 to draft.day, index * 2 + 1 to draft.night))))
        onDismiss()
    }) { Text("保存") } }, dismissButton = { TextButton(onDismiss) { Text("取消") } })
    if (deleting) KiyoriAlertDialog(onDismissRequest = { deleting = false }, title = { Text("删除阅读预设") },
        text = { Text("删除“${original.presetName(index)}”及其独立排版；其他预设和原书保持不变。") },
        confirmButton = { TextButton({
            val prefs = workspace.editorPreferences
            workspace.updateEditorPreferences(prefs.copy(novel = prefs.novel.removePreset(index)))
            onDismiss()
        }, colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = androidx.compose.material3.MaterialTheme.colorScheme.error)) { Text("删除") } }, dismissButton = { TextButton({ deleting = false }) { Text("取消") } })
    colorField?.let { label ->
        val color = when (label) { "背景" -> paper.background; "正文" -> paper.text; "次要文字" -> paper.secondary; else -> accent }
        DocumentNovelColorPicker(workspace, label, color, onDismiss = { colorField = null }) { chosen ->
            update(when (label) { "背景" -> paper.copy(background = chosen); "正文" -> paper.copy(text = chosen)
                "次要文字" -> paper.copy(secondary = chosen); else -> paper.copy(accent = chosen) })
            colorField = null
        }
    }
    if (importing) KiyoriAlertDialog(onDismissRequest = { importing = false }, title = { Text("导入阅读预设") }, text = {
        DocumentReaderDialogStyle(workspace)
        Column(Modifier.verticalScroll(rememberScrollState())) {
            KiyoriOutlinedTextField(importText, { importText = it.take(4097); error = null }, label = { Text("粘贴 Kiyori 预设 JSON") },
                minLines = 4, maxLines = 8, isError = error != null)
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Text("仅导入名称和日夜配色，保存后生效。", style = MaterialTheme.typography.bodySmall)
        }
    }, confirmButton = { TextButton({
        try {
            val imported = documentNovelParsePreset(importText)
            name = imported.name; serialized = documentNovelPresetJson(imported.name, imported.day, imported.night); importing = false
        } catch (_: Exception) { error = "预设格式或颜色无效，请粘贴完整的 Kiyori 阅读预设。" }
    }) { Text("读取") } }, dismissButton = { TextButton({ importing = false }) { Text("取消") } })
}

@Composable
internal fun DocumentNovelColorPicker(workspace: DocumentWorkspace, label: String, original: Long, onDismiss: () -> Unit, onSave: (Long) -> Unit) {
    var hex by rememberSaveable(original) { mutableStateOf(documentNovelColorHex(original)) }
    val parsed = documentNovelParseColor(hex)
    val color = parsed ?: original
    KiyoriAlertDialog(onDismissRequest = onDismiss, title = { Text(label) }, text = {
        DocumentReaderDialogStyle(workspace)
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.fillMaxWidth().height(48.dp).background(Color(color), KiyoriUiShapes.card))
            KiyoriOutlinedTextField(hex, { hex = it.take(9) }, label = { Text("HEX · RGB / ARGB") }, singleLine = true, isError = parsed == null)
            listOf(
                Triple("红", 16, Color(0xFFE53935)),
                Triple("绿", 8, Color(0xFF43A047)),
                Triple("蓝", 0, Color(0xFF1E88E5)),
            ).forEach { (channel, shift, channelTint) ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(channel, style = MaterialTheme.typography.labelLarge)
                    Text("${(color shr shift) and 255}", style = KiyoriTextStyles.tabular(MaterialTheme.typography.labelLarge), color = channelTint)
                }
                KiyoriSlider(
                    value = ((color shr shift) and 255).toFloat(),
                    onValueChange = { value ->
                        hex = documentNovelColorHex((color and (255L shl shift).inv()) or (value.roundToInt().toLong() shl shift))
                    },
                    valueRange = 0f..255f,
                    accentColor = channelTint,
                    compact = true,
                )
            }
        }
    }, confirmButton = { TextButton(enabled = parsed != null, onClick = { parsed?.let(onSave) }) { Text("使用颜色") } },
        dismissButton = { TextButton(onDismiss) { Text("取消") } })
}
