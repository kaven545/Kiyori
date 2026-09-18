package com.ai.assistance.operit.ui.features.documents

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.ui.components.KiyoriActionRole
import com.ai.assistance.operit.ui.components.KiyoriToolbarAction
import com.ai.assistance.operit.ui.components.KiyoriModalBottomDrawer
import com.ai.assistance.operit.ui.main.shell.KiyoriSettingsSelection
import com.ai.assistance.operit.ui.main.shell.KiyoriSettingsSelectionOption
import com.ai.assistance.operit.ui.main.shell.KiyoriSettingsSelectionSheet
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.resolveColors

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DocumentHomeScreen(workspace: DocumentWorkspace, onOpen: () -> Unit, onCreate: () -> Unit,
    onContinue: () -> Unit, onBack: () -> Unit, onSettings: () -> Unit, onOpenOffice: (() -> Unit)?, modifier: Modifier = Modifier) {
    var query by rememberSaveable { mutableStateOf("") }
    var favorites by rememberSaveable { mutableStateOf(false) }
    var filter by rememberSaveable { mutableStateOf(DocumentListFilter.ALL) }
    var sort by rememberSaveable { mutableStateOf(DocumentListSort.RECENT) }
    var selecting by rememberSaveable { mutableStateOf(false) }
    var selected by remember { mutableStateOf(setOf<String>()) }
    var afterMenu by remember { mutableStateOf<(() -> Unit)?>(null) }
    var menu by remember { mutableStateOf<RecentDocument?>(null) }
    var details by remember { mutableStateOf<RecentDocument?>(null) }
    var removal by remember { mutableStateOf<List<RecentDocument>?>(null) }
    var sheet by remember { mutableStateOf<KiyoriSettingsSelection?>(null) }
    var discard by remember { mutableStateOf(false) }
    val protection = officeProtectionState(workspace)
    val operating = workspace.busy || protection.operating
    val needsRecovery = workspace.document?.needsRecovery == true || protection.requiresConfirmation
    val canOpen = workspace.settingsReady && !operating && !needsRecovery && !(workspace.document == null && workspace.recoveryAvailable)
    val records = projectDocumentRecords(workspace.recent, query, favorites, filter, sort)
    val listState = rememberLazyListState()
    val projection = listOf(query, favorites.toString(), filter.name, sort.name)
    var previousProjection by rememberSaveable { mutableStateOf(projection) }
    // 范围变化时清空选择，不能让不可见记录参与批量移除。
    LaunchedEffect(projection) {
        selected = emptySet(); selecting = false
        // 从阅读页或设置返回时保留滚动位置；只有查询条件改变才回到列表顶部。
        if (previousProjection != projection) { listState.scrollToItem(0); previousProjection = projection }
    }
    LaunchedEffect(workspace.recent) { selected = selected.intersect(workspace.recent.map { it.recordKey() }.toSet()) }
    BackHandler(enabled = selecting) { selecting = false; selected = emptySet() }
    fun toggle(row: RecentDocument) { val key = row.recordKey(); selected = if (key in selected) selected - key else selected + key }
    fun open(row: RecentDocument) {
        workspace.open(row.source, row.name, row.environment)
        // 同一文档不会触发 id 变化；其他文件成功后由 Host 的 id effect 切换，失败则留在列表。
        if (workspace.document?.source == row.source && workspace.document?.environment == row.environment) onContinue()
    }
    Column(modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        DocumentTopBar(if (selecting) "已选 ${selected.size} 项" else "文档工作台", onBack = {
            if (selecting) { selecting = false; selected = emptySet() } else onBack()
        }, backEnabled = !operating || selecting, actions = {
            if (selecting) {
                KiyoriToolbarAction(Icons.Outlined.SelectAll, "全选或取消全选", KiyoriActionRole.ORGANIZE) {
                    selected = if (selected.size == records.size) emptySet() else records.map { it.recordKey() }.toSet()
                }
                KiyoriToolbarAction(Icons.Outlined.DeleteOutline, "移除所选记录", KiyoriActionRole.ORGANIZE, enabled = selected.isNotEmpty()) {
                    removal = workspace.recent.filter { it.recordKey() in selected }
                }
            } else KiyoriToolbarAction(Icons.Outlined.Settings, "文档工作台设置", KiyoriActionRole.CONFIGURE, onClick = onSettings)
        })
        workspace.error?.let { DocumentFeedback(it, true, workspace::dismissError) }
        workspace.message?.let { DocumentFeedback(it, false, workspace::dismissMessage) }
        // 顶栏固定，其余内容共用一个滚动容器，横屏或输入法展开时仍能触达所有操作。
        LazyColumn(Modifier.fillMaxWidth().weight(1f), state = listState, contentPadding = PaddingValues(bottom = 24.dp)) {
        item(key = "document_controls") { Column {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                placeholder = { Text("搜索文档名称") }, leadingIcon = { Icon(Icons.Outlined.Search, null) },
                trailingIcon = { if (query.isNotEmpty()) DocumentIconButton("清除搜索", Icons.Outlined.Close) { query = "" } },
                shape = KiyoriUiShapes.field, textStyle = MaterialTheme.typography.bodyMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = onOpen, enabled = canOpen) { Icon(Icons.Outlined.FolderOpen, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)); Text("打开文件") }
                OutlinedButton(onClick = onCreate, enabled = canOpen) { Icon(Icons.Outlined.Add, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)); Text("新建文档") }
                if (onOpenOffice != null) TextButton(onClick = onOpenOffice, enabled = canOpen) { Text("办公工具") }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (selecting) {
                DocumentIconButton("退出选择", Icons.Outlined.Close) { selecting = false; selected = emptySet() }
                Text("已选 ${selected.size} 项", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                TextButton(onClick = { selected = if (selected.size == records.size) emptySet() else records.map { it.recordKey() }.toSet() }) { Text(if (selected.size == records.size) "全不选" else "全选") }
                DocumentIconButton("移除所选记录", Icons.Outlined.DeleteOutline, selected.isNotEmpty()) { removal = workspace.recent.filter { it.recordKey() in selected } }
            } else {
                FilterChip(!favorites, { favorites = false }, label = { Text("最近") })
                Spacer(Modifier.width(8.dp))
                FilterChip(favorites, { favorites = true }, label = { Text("收藏") })
                Spacer(Modifier.weight(1f))
            }
        }
        if (!selecting) Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${records.size} 项 · ${filter.label}", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                KiyoriToolbarAction(Icons.Outlined.Tune, "筛选格式", KiyoriActionRole.ORGANIZE, selected = filter != DocumentListFilter.ALL) {
                    sheet = KiyoriSettingsSelection("筛选格式", filter.label, DocumentListFilter.entries.map { value -> KiyoriSettingsSelectionOption(value.label, selected = filter == value) { filter = value } })
                }
                KiyoriToolbarAction(Icons.AutoMirrored.Outlined.Sort, "排列文档", KiyoriActionRole.ARRANGE) {
                    sheet = KiyoriSettingsSelection("排列文档", sort.label, DocumentListSort.entries.map { value -> KiyoriSettingsSelectionOption(value.label, selected = sort == value) { sort = value } })
                }
                KiyoriToolbarAction(Icons.Outlined.Checklist, "选择记录", KiyoriActionRole.ORGANIZE, enabled = records.isNotEmpty()) { selecting = true }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        } }
            if (!workspace.settingsReady) item {
                DocumentHomeNotice("文档记录", workspace.settingsError ?: "正在读取记录与偏好…") {
                    if (workspace.settingsError != null) TextButton(onClick = workspace::retrySettings, enabled = !operating) { Text("重新读取") }
                    else LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            }
            workspace.document?.let { document -> item {
                DocumentHomeNotice("继续当前文档", document.name) {
                    if (needsRecovery) Text("有未保存修改或待确认操作，请先处理当前文档。", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = onContinue, enabled = !workspace.busy) { Text(if (document.dirty) "继续编辑" else "继续阅读") }
                }
            } }
            if (workspace.document == null && workspace.recoveryAvailable) item {
                DocumentHomeNotice("发现未保存草稿", "恢复后可继续编辑，也可以明确丢弃。") {
                    Row {
                        TextButton(onClick = workspace::restoreDraft, enabled = !operating) { Text("恢复草稿") }
                        TextButton(onClick = { discard = true }, enabled = !operating) { Text("丢弃草稿") }
                    }
                }
            }
            item {
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(sort.label, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (filter != DocumentListFilter.ALL || query.isNotBlank()) TextButton(onClick = { query = ""; filter = DocumentListFilter.ALL }) { Text("重置") }
                }
            }
            if (records.isEmpty() && workspace.settingsReady) item {
                Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(if (favorites) Icons.Outlined.StarOutline else Icons.Outlined.FindInPage, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.outline)
                    Text(if (query.isNotBlank() || filter != DocumentListFilter.ALL) "没有匹配的文档" else if (favorites) "还没有收藏" else "从打开一份文档开始", style = MaterialTheme.typography.titleSmall)
                    Text(if (favorites) "在文档的更多操作中添加收藏。" else "支持办公文档、PDF、文本、代码和电子书。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            items(records, key = { it.recordKey() }) { row ->
                DocumentRecordRow(row, selecting, row.recordKey() in selected, canOpen || selecting,
                    onClick = { if (selecting) toggle(row) else open(row) }, onLongClick = { selecting = true; toggle(row) }, onMenu = { menu = row })
            }
        }
    }
    sheet?.let { KiyoriSettingsSelectionSheet(it, { sheet = null }, { option -> option.onSelect() }) }
    menu?.let { row ->
        KiyoriModalBottomDrawer(onDismissRequest = {
            menu = null
            // 抽屉完成退场再打开下一弹层，避免两个 Dialog 争用焦点和系统返回。
            val action = afterMenu; afterMenu = null; action?.invoke()
        }) { dismiss ->
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
                Text(row.name, Modifier.padding(vertical = 20.dp), style = MaterialTheme.typography.titleMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                DocumentRecordAction("打开文档", Icons.AutoMirrored.Outlined.OpenInNew, canOpen) { afterMenu = { open(row) }; dismiss() }
                DocumentRecordAction(if (row.favorite) "取消收藏" else "添加收藏", Icons.Outlined.StarOutline) { afterMenu = { workspace.toggleFavorite(row) }; dismiss() }
                DocumentRecordAction("文件信息", Icons.Outlined.Info) { afterMenu = { details = row }; dismiss() }
                DocumentRecordAction("选择记录", Icons.Outlined.Checklist) { afterMenu = { selecting = true; selected = setOf(row.recordKey()) }; dismiss() }
                HorizontalDivider()
                DocumentRecordAction("移除记录", Icons.Outlined.DeleteOutline) { afterMenu = { removal = listOf(row) }; dismiss() }
                Text("仅管理工作台记录，不删除原文件。", Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = dismiss, modifier = Modifier.fillMaxWidth()) { Text("取消") }
            }
        }
    }
    removal?.let { rows -> AlertDialog(onDismissRequest = { removal = null }, title = { Text("移除 ${rows.size} 条记录？") },
        text = { Text("${if (rows.any { it.favorite }) "所选收藏也将从列表移除。" else ""}原文件、当前文档、书签和草稿保持不变。") },
        confirmButton = { TextButton(onClick = { workspace.removeRecentRecords(rows); removal = null; selected = emptySet(); selecting = false }) { Text("移除记录") } },
        dismissButton = { TextButton(onClick = { removal = null }) { Text("取消") } }) }
    details?.let { row -> AlertDialog(onDismissRequest = { details = null }, title = { Text("文件信息") }, text = {
        SelectionContainer { Text("${row.name}\n\n${DocumentKind.detect(row.name)?.label ?: "文档"} · ${row.sourceLabel()}\n\n${row.source}\n\n此处保存的是打开记录。原文件移动或授权失效后，请重新选择文件。", Modifier.verticalScroll(rememberScrollState())) }
    }, confirmButton = { TextButton(onClick = { details = null }) { Text("关闭") } }) }
    if (discard) AlertDialog(onDismissRequest = { discard = false }, title = { Text("丢弃未保存草稿？") },
        text = { Text("草稿中的修改将无法恢复，原文件保持不变。") },
        confirmButton = { TextButton(onClick = { workspace.clearDocument(true); discard = false }, enabled = !operating) { Text("丢弃草稿") } },
        dismissButton = { TextButton(onClick = { discard = false }) { Text("取消") } })
}

@Composable
private fun DocumentHomeNotice(title: String, description: String, actions: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), shape = KiyoriUiShapes.card, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(description, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
            actions()
        }
    }
}

@Composable
private fun DocumentRecordAction(title: String, icon: ImageVector, enabled: Boolean = true, onClick: () -> Unit) {
    TextButton(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp), shape = KiyoriUiShapes.control) {
        Icon(icon, null, Modifier.size(22.dp)); Spacer(Modifier.width(16.dp)); Text(title, Modifier.weight(1f))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DocumentRecordRow(row: RecentDocument, selecting: Boolean, checked: Boolean, canOpen: Boolean,
    onClick: () -> Unit, onLongClick: () -> Unit, onMenu: () -> Unit) {
    val kind = DocumentKind.detect(row.name)
    val tone = when (kind) {
        DocumentKind.XLSX -> KiyoriSemanticTone.GREEN
        DocumentKind.PPTX -> KiyoriSemanticTone.ORANGE
        DocumentKind.PDF -> KiyoriSemanticTone.RED
        DocumentKind.EPUB -> KiyoriSemanticTone.PURPLE
        DocumentKind.CODE -> KiyoriSemanticTone.CYAN
        else -> KiyoriSemanticTone.BLUE
    }.resolveColors()
    Row(Modifier.fillMaxWidth().background(if (checked) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface)
        .semantics { selected = checked }
        .combinedClickable(role = Role.Button, onClick = { if (canOpen) onClick() }, onLongClick = onLongClick)
        .padding(start = 20.dp, end = 4.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        if (selecting) Checkbox(checked, onCheckedChange = { onClick() })
        else Surface(Modifier.size(44.dp), color = tone.container, shape = KiyoriUiShapes.control) {
            Box(contentAlignment = Alignment.Center) { Icon(documentIcon(kind), null, Modifier.size(26.dp), tint = tone.icon) }
        }
        Column(Modifier.weight(1f).padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(row.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text("${kind?.label ?: "文档"} · ${row.sourceLabel()}", style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (!selecting) {
            if (row.favorite) Icon(Icons.Outlined.Star, "已收藏", Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
            DocumentIconButton("${row.name} 的更多操作", Icons.Outlined.MoreVert, onClick = onMenu)
        }
    }
}
