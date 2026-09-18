package com.ai.assistance.operit.ui.features.documents

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

internal fun documentIcon(kind: DocumentKind?): ImageVector = when (kind) {
    DocumentKind.CODE -> Icons.Outlined.DataObject
    DocumentKind.PDF -> Icons.Outlined.PictureAsPdf
    DocumentKind.XLSX -> Icons.Outlined.TableChart
    DocumentKind.PPTX -> Icons.Outlined.Slideshow
    DocumentKind.EPUB -> Icons.AutoMirrored.Outlined.MenuBook
    else -> Icons.Outlined.Description
}

@Composable
internal fun DocumentIconButton(label: String, icon: ImageVector, enabled: Boolean = true, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)) {
        Icon(icon, contentDescription = label)
    }
}

@Composable
internal fun DocumentFeedback(text: String, error: Boolean, onDismiss: () -> Unit) {
    Surface(color = if (error) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (error) Icons.Outlined.ErrorOutline else Icons.Outlined.CheckCircle, null, Modifier.size(20.dp))
            Text(text, Modifier.weight(1f).padding(12.dp), style = MaterialTheme.typography.bodySmall)
            DocumentIconButton("关闭提示", Icons.Outlined.Close, onClick = onDismiss)
        }
    }
}

@Composable
internal fun DocumentHomeScreen(workspace: DocumentWorkspace, onOpen: () -> Unit, onCreate: () -> Unit,
    onContinue: () -> Unit, onOpenOffice: (() -> Unit)?, modifier: Modifier = Modifier) {
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf("全部") }
    var discardRecovery by remember { mutableStateOf(false) }
    val officeProtection = officeProtectionState(workspace)
    val needsRecovery = workspace.document?.needsRecovery == true || officeProtection.requiresConfirmation
    val canOpen = !workspace.busy && !officeProtection.operating && !needsRecovery &&
        !(workspace.document == null && workspace.recoveryAvailable)
    val recent = workspace.recent.filter { row ->
        val kind = DocumentKind.detect(row.name)
        row.name.contains(query, true) && when (filter) {
            "收藏" -> row.favorite
            "代码" -> kind == DocumentKind.CODE
            "办公" -> kind in setOf(DocumentKind.DOCX, DocumentKind.XLSX, DocumentKind.PPTX, DocumentKind.PDF)
            "书籍" -> kind == DocumentKind.EPUB
            else -> true
        }
    }
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(Modifier.widthIn(max = 960.dp).fillMaxSize(), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            item {
                Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                    Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(Icons.Outlined.AutoStories, null, Modifier.size(32.dp), tint = MaterialTheme.colorScheme.primary)
                        Text("阅读、创作与思考", style = MaterialTheme.typography.headlineSmall)
                        Text("从一份文档开始，让文字、代码与 AI 在同一处协作。", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Button(onClick = onOpen, enabled = canOpen) { Icon(Icons.Outlined.FolderOpen, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("打开文件") }
                            OutlinedButton(onClick = onCreate, enabled = canOpen) { Icon(Icons.Outlined.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("新建") }
                        }
                    }
                }
            }
            workspace.document?.let { document -> item {
                ElevatedCard(onClick = onContinue, enabled = !workspace.busy, elevation = CardDefaults.elevatedCardElevation(0.dp)) {
                    ListItem(headlineContent = { Text(document.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        overlineContent = { Text("继续当前文档") }, supportingContent = { Text(if (needsRecovery) "有未保存修改或待确认写入 · 先处理后再打开其他文件" else document.kind.label) },
                        leadingContent = { Icon(documentIcon(document.kind), null, tint = MaterialTheme.colorScheme.primary) },
                        trailingContent = { Icon(Icons.Outlined.ChevronRight, null) })
                }
            } }
            if (workspace.document == null && workspace.recoveryAvailable) item {
                OutlinedCard { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("发现未保存草稿", style = MaterialTheme.typography.titleMedium)
                    Text("先恢复或明确丢弃草稿，再打开其他文档。", style = MaterialTheme.typography.bodySmall)
                    Row {
                        TextButton(onClick = workspace::restoreDraft, enabled = !workspace.busy) { Text("恢复草稿") }
                        TextButton(onClick = { discardRecovery = true }, enabled = !workspace.busy) { Text("丢弃草稿") }
                    }
                } }
            }
            item {
                Text("最近与收藏", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                    placeholder = { Text("搜索文档名称") }, leadingIcon = { Icon(Icons.Outlined.Search, null) },
                    trailingIcon = { if (query.isNotEmpty()) DocumentIconButton("清除搜索", Icons.Outlined.Close) { query = "" } }, shape = RoundedCornerShape(16.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { items(listOf("全部", "收藏", "代码", "办公", "书籍")) { value ->
                    FilterChip(selected = filter == value, onClick = { filter = value }, label = { Text(value) })
                } }
            }
            if (recent.isEmpty()) item {
                Column(Modifier.fillMaxWidth().padding(vertical = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Outlined.FindInPage, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.outline)
                    Spacer(Modifier.height(12.dp))
                    Text(if (workspace.recent.isEmpty()) "打开的文档会出现在这里" else "没有匹配的文档", style = MaterialTheme.typography.bodyMedium)
                    Text("记录只是文件引用，不会自动上传内容", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }
            }
            items(recent, key = { it.source + "\u0000" + it.environment }) { row ->
                var menu by remember { mutableStateOf(false) }
                Surface(onClick = { workspace.open(row.source, row.name, row.environment); onContinue() }, enabled = canOpen,
                    shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface) {
                    ListItem(headlineContent = { Text(row.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        supportingContent = { Text(DocumentKind.detect(row.name)?.label ?: "文本", maxLines = 1) },
                        leadingContent = { Icon(documentIcon(DocumentKind.detect(row.name)), null, tint = MaterialTheme.colorScheme.primary) },
                        trailingContent = { Row(verticalAlignment = Alignment.CenterVertically) {
                            if (row.favorite) Icon(Icons.Outlined.Star, "已收藏", Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                            Box {
                                DocumentIconButton("${row.name} 的更多操作", Icons.Outlined.MoreVert) { menu = true }
                                DropdownMenu(menu, { menu = false }) {
                                    DropdownMenuItem(text = { Text(if (row.favorite) "取消收藏" else "收藏") }, onClick = { workspace.toggleFavorite(row); menu = false })
                                    DropdownMenuItem(text = { Text("移除记录，保留文件") }, onClick = { workspace.removeRecent(row); menu = false })
                                }
                            }
                        } })
                }
            }
            if (onOpenOffice != null) item { OutlinedButton(onClick = onOpenOffice, enabled = canOpen, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Outlined.Workspaces, null); Spacer(Modifier.width(8.dp)); Text("办公处理与转换")
            } }
        }
    }
    if (discardRecovery) AlertDialog(onDismissRequest = { discardRecovery = false }, title = { Text("丢弃未恢复的草稿？") },
        text = { Text("此操作只移除工作台中的未保存修改，原文件保持不变。") },
        confirmButton = { TextButton(onClick = { workspace.clearDocument(true); discardRecovery = false }) { Text("丢弃草稿") } },
        dismissButton = { TextButton(onClick = { discardRecovery = false }) { Text("取消") } })
}
