package com.kiyori.integration.imagegeneration

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.KiyoriOutlinedTextField

/** 与 AI 快捷项一致的操作抽屉；所有数据操作交还原工作流 owner。 */
@Composable
internal fun ImageGenerationWorkflowMenu(name: String, names: List<String>, error: String?,
    onDismiss: () -> Unit, onOpen: () -> Unit, onRename: (String) -> Boolean, onDelete: () -> Boolean,
    onMove: (Int) -> Unit, onDismissError: () -> Unit, validate: (String) -> String?) {
    var mode by remember(name) { mutableStateOf("actions") }
    var value by remember(name) { mutableStateOf(name) }
    var afterDismiss by remember(name) { mutableStateOf<(() -> Unit)?>(null) }
    val index = names.indexOf(name)
    val localError = if (mode == "rename") validate(value) else null
    KiyoriModalBottomDrawer(onDismissRequest = { onDismiss(); afterDismiss?.invoke() }) { dismiss ->
        KiyoriDrawerScaffold(title = when (mode) { "rename" -> "重命名工作流"; "delete" -> "删除工作流"; else -> name }, onClose = dismiss) {
            if (error != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = KiyoriUiShapes.card,
                    color = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                ) {
                    Column(
                        modifier = Modifier.padding(start = 12.dp, end = 8.dp, top = 10.dp, bottom = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Outlined.ErrorOutline, null, Modifier.padding(top = 2.dp).size(18.dp))
                            Text(error, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            TextButton(
                                onClick = onDismissError,
                                modifier = Modifier.heightIn(min = 48.dp),
                                shape = KiyoriUiShapes.control,
                                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onErrorContainer),
                            ) { Text("关闭提示") }
                        }
                    }
                }
            }
            when (mode) {
                "rename" -> {
                    KiyoriOutlinedTextField(value, { value = it; onDismissError() }, Modifier.fillMaxWidth(),
                        singleLine = true, label = { Text("工作流名称") },
                        textStyle = MaterialTheme.typography.bodyMedium,
                        isError = localError != null,
                        supportingText = { Text(localError ?: "支持文字、数字、空格、短横线与下划线，最多 40 字") })
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    ) {
                        TextButton(
                            onClick = { mode = "actions"; onDismissError() },
                            modifier = Modifier.heightIn(min = 48.dp),
                            shape = KiyoriUiShapes.control,
                        ) { Text("返回") }
                        Button(
                            enabled = localError == null && value.trim() != name,
                            onClick = { if (onRename(value.trim())) dismiss() },
                            modifier = Modifier.heightIn(min = 48.dp),
                            shape = KiyoriUiShapes.control,
                        ) { Text("保存名称") }
                    }
                }
                "delete" -> {
                    Text("删除“$name”？保存的工作流及其草稿将被移除，当前画布和已生成作品保留。",
                        style = MaterialTheme.typography.bodyMedium)
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    ) {
                        TextButton(
                            onClick = { mode = "actions" },
                            modifier = Modifier.heightIn(min = 48.dp),
                            shape = KiyoriUiShapes.control,
                        ) { Text("取消") }
                        Button(
                            onClick = { if (onDelete()) dismiss() },
                            modifier = Modifier.heightIn(min = 48.dp),
                            shape = KiyoriUiShapes.control,
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                        ) {
                            Text("确认删除")
                        }
                    }
                }
                else -> {
                    WorkflowAction("打开工作流", Icons.AutoMirrored.Outlined.OpenInNew) {
                        afterDismiss = onOpen; dismiss()
                    }
                    WorkflowAction("重命名", Icons.Outlined.Edit) { onDismissError(); mode = "rename" }
                    HorizontalDivider()
                    listOf(Triple(0, "置顶", Icons.Outlined.VerticalAlignTop),
                        Triple(names.lastIndex, "置底", Icons.Outlined.VerticalAlignBottom),
                        Triple(index - 1, "前移", Icons.Outlined.ArrowUpward),
                        Triple(index + 1, "后移", Icons.Outlined.ArrowDownward)).forEach { (target, title, icon) ->
                        WorkflowAction(title, icon, index >= 0 && target in names.indices && target != index) { onMove(target) }
                    }
                    Text("顺序与工作流页面同步，保存后不会改变自定顺序。", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    HorizontalDivider()
                    WorkflowAction("删除工作流", Icons.Outlined.DeleteOutline, destructive = true) { onDismissError(); mode = "delete" }
                }
            }
        }
    }
}

@Composable
private fun WorkflowAction(label: String, icon: ImageVector, enabled: Boolean = true,
    destructive: Boolean = false, onClick: () -> Unit) {
    val colors = com.kiyori.ui.components.kiyoriIconColors(icon)
    TextButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        shape = KiyoriUiShapes.control,
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
        colors = ButtonDefaults.textButtonColors(contentColor = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface),
    ) {
        Icon(icon, null, Modifier.size(20.dp), tint = if (!enabled) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
            else if (destructive) MaterialTheme.colorScheme.error else colors.icon)
        Spacer(Modifier.width(12.dp))
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
    }
}
