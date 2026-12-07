package com.kiyori.feature.documents

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kiyori.ui.components.KiyoriOutlinedTextField

internal val DocumentOfficeTextColors = listOf(
    0x25272B to "深灰黑",
    0xB71C1C to "深红",
    0xE94747 to "朱红",
    0xF57C00 to "橙色",
    0xE6A100 to "琥珀黄",
    0x2E7D32 to "深绿",
    0x2962FF to "经典蓝",
    0x7B1FA2 to "紫色",
    0x757575 to "中性灰",
)

internal val DocumentOfficeHighlightColors = listOf(
    0xFFF176 to "荧光黄",
    0x81C784 to "荧光绿",
    0x80DEEA to "冰青",
    0xF48FB1 to "粉红",
    0xFFCC80 to "浅橙",
    0xCE93D8 to "淡紫",
)

internal val DocumentOfficeFontSizePresets = listOf(8.0, 9.0, 10.0, 10.5, 11.0, 12.0, 14.0, 16.0, 18.0, 20.0, 22.0, 24.0, 28.0, 36.0, 48.0, 72.0)

internal val DocumentOfficeStyleItems = listOf(
    Triple("标题1", "Heading 1", 16),
    Triple("标题2", "Heading 2", 15),
    Triple("标题3", "Heading 3", 14),
    Triple("标题4", "Heading 4", 13),
    Triple("正文", "Standard", 13),
    Triple("文档标题", "Title", 16),
    Triple("副标题", "Subtitle", 13),
    Triple("引用", "Quotations", 13),
)

/**
 * WPS 风格「开始」页字体与高亮卡片组：
 * 7 格文字样式条 + 分级标题样式 + 字体选择行 + 预设/自定义字号步进器 + 文字颜色条 + 高亮色板。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DocumentOfficeCharacterTools(
    enabled: Boolean,
    lastTextColor: Int,
    lastHighlightColor: Int,
    onTextColorSelected: (Int) -> Unit,
    onHighlightColorSelected: (Int) -> Unit,
    execute: (String, Map<String, DocumentOfficeArgument>) -> Unit,
) {
    val palette = rememberDocumentOfficePalette()
    var selectedFont by remember { mutableStateOf<String?>(null) }
    var fontsExpanded by remember { mutableStateOf(false) }
    var sizeExpanded by remember { mutableStateOf(false) }
    var lastSize by remember { mutableStateOf<Double?>(null) }
    var customSize by remember { mutableStateOf("") }

    Text("字体格式", Modifier.padding(start = 6.dp), color = palette.secondaryInk, style = MaterialTheme.typography.labelMedium)
    Surface(shape = RoundedCornerShape(16.dp), color = palette.card) {
        Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
            // 1. 7 格字符修饰行：B / I / U / 删除线 / 上标 / 下标 / 清除格式
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val modifiers = listOf(
                    Triple("加粗", Icons.Outlined.FormatBold, ".uno:Bold"),
                    Triple("斜体", Icons.Outlined.FormatItalic, ".uno:Italic"),
                    Triple("下划线", Icons.Outlined.FormatUnderlined, ".uno:Underline"),
                    Triple("删除线", Icons.Outlined.FormatStrikethrough, ".uno:Strikeout"),
                    Triple("上标", Icons.Outlined.Superscript, ".uno:SuperScript"),
                    Triple("下标", Icons.Outlined.Subscript, ".uno:SubScript"),
                    Triple("清除格式", Icons.Outlined.FormatClear, ".uno:ResetAttributes"),
                )
                modifiers.forEach { (label, icon, command) ->
                    Box(
                        Modifier
                            .size(42.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(enabled = enabled) { execute(command, emptyMap()) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(icon, label, Modifier.size(21.dp), tint = if (enabled) palette.ink else palette.disabled)
                    }
                }
            }
            HorizontalDivider(Modifier.padding(horizontal = 14.dp, vertical = 6.dp), color = palette.divider)

            // 2. 分级段落样式横滑胶囊（标题1 / 标题2 / 标题3 / 标题4 / 正文 / 文档标题 / 副标题 / 引用）
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                DocumentOfficeStyleItems.forEach { (label, style, sp) ->
                    val isHeading = style.startsWith("Heading") || style == "Title"
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = palette.panel,
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(enabled = enabled) {
                                execute(
                                    ".uno:StyleApply",
                                    mapOf(
                                        "Style" to DocumentOfficeArgument.Text(style),
                                        "FamilyName" to DocumentOfficeArgument.Text("ParagraphStyles"),
                                    ),
                                )
                            },
                    ) {
                        Text(
                            label,
                            Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            fontSize = sp.sp,
                            fontWeight = if (isHeading) FontWeight.Bold else FontWeight.Normal,
                            color = if (enabled) palette.ink else palette.disabled,
                        )
                    }
                }
            }
            HorizontalDivider(Modifier.padding(horizontal = 14.dp, vertical = 6.dp), color = palette.divider)

            // 3. 字体族选择行（WPS 经典行式交互）
            Box(Modifier.fillMaxWidth()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable(enabled = enabled) { fontsExpanded = true }
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Outlined.FontDownload, null, Modifier.size(20.dp), tint = if (enabled) palette.ink else palette.disabled)
                    Spacer(Modifier.width(10.dp))
                    Text("字体", Modifier.weight(1f), color = if (enabled) palette.ink else palette.disabled, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        selectedFont ?: "选择已捆绑字体",
                        color = if (enabled) palette.secondaryInk else palette.disabled,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Icon(Icons.Outlined.ChevronRight, null, Modifier.size(18.dp), tint = palette.secondaryInk)
                }
                DropdownMenu(expanded = fontsExpanded && enabled, onDismissRequest = { fontsExpanded = false }) {
                    DocumentOfficeFontFamilies.forEach { family ->
                        DropdownMenuItem(
                            text = { Text(family, fontWeight = if (selectedFont == family) FontWeight.SemiBold else FontWeight.Normal) },
                            trailingIcon = if (selectedFont == family) {
                                { Icon(Icons.Outlined.Check, null, Modifier.size(18.dp), tint = palette.accent) }
                            } else null,
                            onClick = {
                                fontsExpanded = false
                                selectedFont = family
                                execute(".uno:CharFontName", mapOf("CharFontName.FamilyName" to DocumentOfficeArgument.Text(family)))
                            },
                        )
                    }
                }
            }
            HorizontalDivider(Modifier.padding(horizontal = 14.dp), color = palette.divider)

            // 4. 字号步进与预设展开行（- / 字号胶囊 / +）
            Row(
                Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Outlined.FormatSize, null, Modifier.size(20.dp), tint = if (enabled) palette.ink else palette.disabled)
                Spacer(Modifier.width(10.dp))
                Text("字号", Modifier.weight(1f), color = if (enabled) palette.ink else palette.disabled, style = MaterialTheme.typography.bodyMedium)
                IconButton(
                    onClick = { execute(".uno:Shrink", emptyMap()) },
                    enabled = enabled,
                    modifier = Modifier.size(36.dp),
                ) { Icon(Icons.Outlined.Remove, "减小字号", Modifier.size(18.dp), tint = if (enabled) palette.ink else palette.disabled) }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = palette.panel,
                    modifier = Modifier
                        .padding(horizontal = 4.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(enabled = enabled) { sizeExpanded = !sizeExpanded },
                ) {
                    Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            lastSize?.let { formatPointSize(it) } ?: "字号",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = if (enabled) palette.ink else palette.disabled,
                        )
                        Icon(
                            if (sizeExpanded) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                            "展开字号预设",
                            Modifier.size(16.dp),
                            tint = palette.secondaryInk,
                        )
                    }
                }
                IconButton(
                    onClick = { execute(".uno:Grow", emptyMap()) },
                    enabled = enabled,
                    modifier = Modifier.size(36.dp),
                ) { Icon(Icons.Outlined.Add, "增大字号", Modifier.size(18.dp), tint = if (enabled) palette.ink else palette.disabled) }
            }
            if (sizeExpanded && enabled) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        DocumentOfficeFontSizePresets.forEach { pt ->
                            val active = lastSize == pt
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (active) palette.accentSoft else palette.panel,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        lastSize = pt
                                        customSize = formatPointSize(pt).removeSuffix(" pt")
                                        execute(".uno:FontHeight", mapOf("FontHeight.Height" to DocumentOfficeArgument.DoubleNumber(pt)))
                                    },
                            ) {
                                Text(
                                    formatPointSize(pt).removeSuffix(" pt"),
                                    Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                    color = if (active) palette.accent else palette.ink,
                                )
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        KiyoriOutlinedTextField(
                            value = customSize,
                            onValueChange = { if (it.length <= 5) customSize = it },
                            modifier = Modifier.weight(1f),
                            label = { Text("自定义字号（1–200 pt，支持 .5）") },
                            singleLine = true,
                            enabled = enabled,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        )
                        val pts = customSize.toDoubleOrNull()
                        val ptValid = pts != null && pts in 1.0..200.0 && pts * 2 == kotlin.math.floor(pts * 2)
                        FilledTonalButton(
                            onClick = {
                                pts?.let {
                                    lastSize = it
                                    execute(".uno:FontHeight", mapOf("FontHeight.Height" to DocumentOfficeArgument.DoubleNumber(it)))
                                }
                            },
                            enabled = ptValid,
                        ) { Text("应用") }
                    }
                }
            }
            HorizontalDivider(Modifier.padding(horizontal = 14.dp, vertical = 4.dp), color = palette.divider)

            // 5. WPS 风格文字颜色行（彩色 A 字形 + 选中底部色条）
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                DocumentOfficeTextColors.forEach { (rgb, label) ->
                    val active = lastTextColor == rgb
                    val swatch = Color(0xFF000000L or rgb.toLong())
                    Column(
                        Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (active) palette.selectedPill else Color.Transparent)
                            .clickable(enabled = enabled) {
                                onTextColorSelected(rgb)
                                execute(".uno:Color", mapOf("Color" to DocumentOfficeArgument.IntegerNumber(rgb)))
                            },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(
                            "A",
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (enabled) swatch else palette.disabled,
                        )
                        Spacer(Modifier.height(2.dp))
                        Box(Modifier.width(16.dp).height(2.5.dp).background(if (enabled) swatch else palette.disabled, RoundedCornerShape(2.dp)))
                    }
                }
            }
            Text(
                "字体族使用随包西文字体；中文字形仍由设备系统字体提供。",
                Modifier.padding(horizontal = 14.dp, vertical = 2.dp),
                style = MaterialTheme.typography.labelSmall,
                color = palette.secondaryInk,
            )
        }
    }

    // 6. WPS 风格高亮显示卡片
    Text("高亮显示", Modifier.padding(start = 6.dp, top = 2.dp), color = palette.secondaryInk, style = MaterialTheme.typography.labelMedium)
    Surface(shape = RoundedCornerShape(16.dp), color = palette.card) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .border(
                        width = if (lastHighlightColor == -1) 2.dp else 1.2.dp,
                        color = if (lastHighlightColor == -1) palette.accent else palette.border,
                        shape = CircleShape,
                    )
                    .clickable(enabled = enabled) {
                        onHighlightColorSelected(-1)
                        execute(".uno:CharBackColor", mapOf("CharBackColor" to DocumentOfficeArgument.IntegerNumber(-1)))
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Outlined.Block, "无高亮", Modifier.size(18.dp), tint = if (enabled) palette.secondaryInk else palette.disabled)
            }
            DocumentOfficeHighlightColors.forEach { (rgb, label) ->
                val active = lastHighlightColor == rgb
                Box(
                    Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF000000L or rgb.toLong()))
                        .then(if (active) Modifier.border(2.2.dp, palette.accent, CircleShape) else Modifier.border(0.8.dp, palette.border, CircleShape))
                        .clickable(enabled = enabled) {
                            onHighlightColorSelected(rgb)
                            execute(".uno:CharBackColor", mapOf("CharBackColor" to DocumentOfficeArgument.IntegerNumber(rgb)))
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    if (active) Icon(Icons.Outlined.Check, label, Modifier.size(16.dp), tint = Color(0xFF1F2329))
                }
            }
        }
    }
}

private fun formatPointSize(value: Double): String =
    if (value == kotlin.math.floor(value)) "${value.toInt()} pt" else "$value pt"
