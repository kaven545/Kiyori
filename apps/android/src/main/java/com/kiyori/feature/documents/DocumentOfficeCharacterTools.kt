package com.kiyori.feature.documents

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.kiyori.ui.components.KiyoriOutlinedTextField

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DocumentOfficeCharacterTools(enabled: Boolean, execute: (String, Map<String, DocumentOfficeArgument>) -> Unit) {
    var height by remember { mutableStateOf("") }
    var fontsExpanded by remember { mutableStateOf(false) }
    Surface(shape = RoundedCornerShape(14.dp), color = Color.White) {
        Column(Modifier.fillMaxWidth().padding(12.dp)) {
            Box {
                TextButton(onClick = { fontsExpanded = true }, enabled = enabled) { Text("选择字体") }
                DropdownMenu(expanded = fontsExpanded && enabled, onDismissRequest = { fontsExpanded = false }) {
                    DocumentOfficeFontFamilies.forEach { family ->
                        DropdownMenuItem(text = { Text(family) }, onClick = {
                            fontsExpanded = false
                            execute(".uno:CharFontName", mapOf("CharFontName.FamilyName" to DocumentOfficeArgument.Text(family)))
                        })
                    }
                }
            }
            Text("已捆绑的西文字体；中文显示仍取决于设备字体。", style = MaterialTheme.typography.bodySmall)
        }
    }
    OfficeToolCard("段落样式") {
        listOf("标题 1" to "Heading 1", "标题 2" to "Heading 2", "标题 3" to "Heading 3", "正文" to "Standard").forEach { (label, style) ->
            TextButton(onClick = { execute(".uno:StyleApply", mapOf("Style" to DocumentOfficeArgument.Text(style), "FamilyName" to DocumentOfficeArgument.Text("ParagraphStyles"))) }, enabled = enabled) { Text(label) }
        }
    }
    Surface(shape = RoundedCornerShape(14.dp), color = Color.White) {
        Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            IconButton(onClick = { execute(".uno:Shrink", emptyMap()) }, enabled = enabled) { Icon(Icons.Outlined.TextDecrease, "减小字号") }
            KiyoriOutlinedTextField(height, { if (it.length <= 5) height = it }, Modifier.weight(1f), label = { Text("设置字号 pt") },
                singleLine = true, enabled = enabled, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
            val points = height.toDoubleOrNull()
            TextButton(onClick = { points?.let { execute(".uno:FontHeight", mapOf("FontHeight.Height" to DocumentOfficeArgument.DoubleNumber(it))) } },
                enabled = enabled && points != null && points in 1.0..200.0 && points * 2 == kotlin.math.floor(points * 2)) { Text("应用") }
            IconButton(onClick = { execute(".uno:Grow", emptyMap()) }, enabled = enabled) { Icon(Icons.Outlined.TextIncrease, "增大字号") }
        }
    }
    OfficeToolCard("上下标") {
        OfficeBarAction("上标", Icons.Outlined.Superscript, enabled) { execute(".uno:SuperScript", emptyMap()) }
        OfficeBarAction("下标", Icons.Outlined.Subscript, enabled) { execute(".uno:SubScript", emptyMap()) }
    }
    listOf("文字颜色" to "Color", "高亮显示" to "CharBackColor").forEach { (title, command) ->
        OfficeToolCard(title) {
            if (command == "CharBackColor") IconButton(onClick = { execute(".uno:$command", mapOf(command to DocumentOfficeArgument.IntegerNumber(-1))) }, enabled = enabled) {
                Icon(Icons.Outlined.FormatColorReset, "无高亮")
            }
            listOf(0x25272B, 0x2979FF, 0xE94747, 0x39A76B, 0xFFC928).forEach { color ->
                Box(Modifier.padding(5.dp).size(36.dp).background(Color(0xFF000000L or color.toLong()), CircleShape)
                    .clickable(enabled = enabled) { execute(".uno:$command", mapOf(command to DocumentOfficeArgument.IntegerNumber(color))) }, contentAlignment = Alignment.Center) {
                    Icon(if (command == "Color") Icons.Outlined.FormatColorText else Icons.Outlined.Highlight, "$title ${color.toString(16)}", Modifier.size(22.dp), tint = Color.White)
                }
            }
        }
    }
}
