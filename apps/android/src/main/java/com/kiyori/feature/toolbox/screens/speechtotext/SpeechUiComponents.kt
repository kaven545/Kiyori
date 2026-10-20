package com.kiyori.feature.toolbox.screens.speechtotext

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.ui.components.ToolboxSection

/** 语音配置使用工具箱共享分区，选择器沿用统一表单形状与色彩。 */
@Composable
internal fun SpeechConfigCard(content: @Composable ColumnScope.() -> Unit) {
    ToolboxSection(content = content)
}

@Composable
internal fun SpeechProfileDropdown(
    value: String,
    enabled: Boolean,
    options: List<Pair<String, String>>,
    onSelect: (String) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    LaunchedEffect(enabled) { if (!enabled) expanded = false }
    Box {
        Surface(
            modifier = Modifier.fillMaxWidth().clickable(enabled = enabled, role = Role.Button) { expanded = true },
            shape = KiyoriUiShapes.field,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            color = MaterialTheme.colorScheme.surface, tonalElevation = 0.dp,
        ) {
            Row(Modifier.heightIn(min = 44.dp).padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(value, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                    color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
                Icon(Icons.Default.KeyboardArrowDown, contentDescription = null)
            }
        }
        DropdownMenu(expanded && enabled, onDismissRequest = { expanded = false }) {
            options.forEach { (id, label) ->
                DropdownMenuItem(text = { Text(label) }, onClick = { expanded = false; onSelect(id) })
            }
        }
    }
}
