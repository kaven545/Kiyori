package com.kiyori.app.ai.shell

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.KiyoriOutlinedTextField

internal val fileSizeFilterPresets = listOf(0L, 30L * 1024, 100L * 1024, 500L * 1024, 1024L * 1024)

internal fun fileSizeFilterLabel(bytes: Long): String = when {
    bytes == 0L -> "不过滤"
    bytes % (1024 * 1024) == 0L -> "小于${bytes / (1024 * 1024)}MB"
    bytes % 1024 == 0L -> "小于${bytes / 1024}KB"
    else -> "小于${bytes}B"
}

/** 输入按 KB 存储；除法检查先于乘法，避免超大输入溢出变成负数或关闭过滤。 */
internal fun customFileSizeFilterBytes(text: String): Long? = text.trim().toLongOrNull()
    ?.takeIf { it > 0 && it <= Long.MAX_VALUE / 1024 }?.times(1024)

@Composable
internal fun FileSizeFilterSheet(title: String, minimum: Long, onDismiss: () -> Unit, onConfirm: (Long) -> Unit) {
    var selected by rememberSaveable { mutableStateOf(minimum.takeIf { it in fileSizeFilterPresets }) }
    var custom by rememberSaveable { mutableStateOf(if (minimum > 0) (minimum / 1024).toString() else "") }
    val customBytes = customFileSizeFilterBytes(custom)
    var confirmed by remember { mutableStateOf(false) }
    KiyoriModalBottomDrawer(onDismissRequest = onDismiss) { dismiss ->
        KiyoriDrawerScaffold(title, dismiss, footer = {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)) {
                TextButton(onClick = dismiss) { Text("取消") }
                Button(enabled = selected != null || customBytes != null, onClick = {
                    // 确认只提交一次；遮罩、Back、取消和拉下都只丢弃本次草稿。
                    if (!confirmed) { confirmed = true; onConfirm(selected ?: requireNotNull(customBytes)); dismiss() }
                }) { Text("确定") }
            }
        }) {
            Column(Modifier.fillMaxWidth().selectableGroup()) {
                (fileSizeFilterPresets + listOf<Long?>(null)).forEach { value ->
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .selectable(selected == value, role = Role.RadioButton, onClick = { selected = value })
                        .padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        RadioButton(selected == value, onClick = null)
                        Text(value?.let(::fileSizeFilterLabel) ?: "自定义", style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
            if (selected == null) KiyoriOutlinedTextField(custom, { custom = it }, Modifier.fillMaxWidth(),
                label = { Text("自定义大小（KB）") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                isError = custom.isNotEmpty() && customBytes == null,
                supportingText = { Text(if (custom.isNotEmpty() && customBytes == null) "请输入有效的正整数 KB" else "1KB = 1024B；仅隐藏严格小于此值的文件") })
        }
    }
}
