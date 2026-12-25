package com.kiyori.feature.anime

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriSurfaceColors
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriModalDialog
import com.kiyori.ui.components.KiyoriOutlinedTextField
import java.time.Instant
import java.time.ZoneId

@Composable internal fun AnimeSearchHistory(state: AnimeLibraryState,onSearch: (String) -> Unit,onRemove: (Set<String>) -> Unit,
    onPrivateMode: () -> Unit = {},registerBack: ((() -> Boolean)?) -> Unit = {}) {
    var editing by remember { mutableStateOf(false) }
    var clearing by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf(emptySet<String>()) }
    val closeEditing by rememberUpdatedState(newValue = {
        when { clearing -> { clearing = false; true }; editing -> { editing = false; pending = emptySet(); true }; else -> false }
    })
    DisposableEffect(Unit) { registerBack { closeEditing() }; onDispose { registerBack(null) } }
    LaunchedEffect(state.searches) {
        pending = pending.intersect(state.searches.keys)
        if(state.searches.isEmpty()) { editing = false; clearing = false }
    }
    androidx.activity.compose.BackHandler(com.kiyori.app.ai.components.LocalIsCurrentScreen.current && (editing || clearing)) {
        if(clearing) clearing = false else { editing = false; pending = emptySet() }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 12.dp,end = 12.dp,top = 2.dp,bottom = 14.dp)) {
        com.kiyori.ui.components.KiyoriSearchHistorySection(
            state.searches.entries.sortedByDescending { it.value }.map { it.key }.filterNot { it in pending },
            state.searches.isNotEmpty(),editing, pendingCount = pending.size,
            onEdit = { pending = emptySet(); editing = true },onClear = { clearing = true },
            onDone = { val removed = pending.intersect(state.searches.keys); if(removed.isNotEmpty()) onRemove(removed); pending = emptySet(); editing = false },
            onOpen = onSearch,onDelete = { pending = pending + it },leadingAction = {
                com.kiyori.ui.components.KiyoriSearchHistoryPrivacyAction(state.privateMode, onToggle = onPrivateMode)
            })
    }
    if(clearing) com.kiyori.ui.components.SearchHistoryClearConfirmationDialog({ clearing = false }) {
        clearing = false; editing = false; pending = emptySet(); onRemove(state.searches.keys)
    }
}

@Composable internal fun AnimeHistoryPage(state: AnimeLibraryState,run: AnimeRun,repo: AnimeRepository,onHistory: (AnimeHistoryEntry) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var selection by remember { mutableStateOf<Set<Long>?>(null) }
    var deleting by remember { mutableStateOf<Set<Long>?>(null) }
    val visible = state.history.sortedByDescending { it.updated }.distinctBy { it.subject.id }
        .filter { state.searchSubject(it.subject).matchesAnimeQuery(query) || (query.isNotBlank() && it.rule.contains(query,true)) }
    LaunchedEffect(state.history) { selection = selection?.intersect(state.history.map { it.subject.id }.toSet()) }
    Column(Modifier.fillMaxSize()) {
        AnimeSearchBox(query,{ query = it },"搜索历史名称、别名或来源",Modifier.padding(horizontal = 12.dp,vertical = 6.dp))
        FlowRow(Modifier.padding(horizontal = 12.dp),horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton({ selection = if(selection == null) emptySet() else null }) { Text(if(selection == null) "批量管理" else "取消批量") }
            if(selection != null) {
                TextButton({ selection = visible.map { it.subject.id }.toSet() }) { Text("全选筛选结果") }
                TextButton({ deleting = selection },enabled = !selection.isNullOrEmpty()) { Text("删除 ${selection?.size} 部") }
            }
        }
        LazyVerticalGrid(GridCells.Fixed(ANIME_COVER_COLUMNS),Modifier.weight(1f),contentPadding = PaddingValues(12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if(visible.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { AnimeMessage(if(query.isBlank()) "还没有观看记录" else "没有匹配的观看记录") }
            val groups = visible.groupBy { Instant.ofEpochMilli(it.updated).atZone(ZoneId.systemDefault()).toLocalDate() }
            groups.forEach { (date,entries) ->
                item(key = "date-$date",span = { GridItemSpan(maxLineSpan) }) { Text(date.toString(),style = MaterialTheme.typography.titleSmall) }
                items(entries,key = { it.subject.id }) { history ->
                    Column {
                        Box {
                            AnimeSubjectCard(history.subject,{
                                if(selection == null) onHistory(history)
                                else selection = if(history.subject.id in selection.orEmpty()) selection.orEmpty() - history.subject.id else selection.orEmpty() + history.subject.id
                            })
                            if(selection != null) Checkbox(history.subject.id in selection.orEmpty(),{ checked ->
                                selection = if(checked) selection.orEmpty() + history.subject.id else selection.orEmpty() - history.subject.id
                            },Modifier.align(Alignment.TopEnd))
                        }
                        Text("${history.episodeName} · ${history.position.toInt()/60}:${(history.position.toInt()%60).toString().padStart(2,'0')}",style = MaterialTheme.typography.bodySmall)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(history.rule,Modifier.weight(1f),style = MaterialTheme.typography.labelSmall,maxLines = 1,overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                            IconButton({ deleting = setOf(history.subject.id) }) { Icon(Icons.Outlined.DeleteOutline,"移除此观看记录") }
                        }
                    }
                }
            }
        }
    }
    deleting?.let { ids -> KiyoriAlertDialog(onDismissRequest = { deleting = null },title = { Text("删除 ${ids.size} 部番剧的观看记录？") },
        text = { Text("所选番剧的各来源、线路和集数进度都会移除；下载文件与追番保留。") },
        confirmButton = { TextButton({ run("删除观看记录") { repo.removeHistories(ids); deleting = null; selection = selection?.minus(ids) } }, colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = androidx.compose.material3.MaterialTheme.colorScheme.error)) { Text("删除") } },
        dismissButton = { TextButton({ deleting = null }) { Text("取消") } }) }
}

@Composable internal fun AnimeReviewDialog(subject: AnimeSubject,entry: AnimeLibraryEntry?,onClose: () -> Unit,error: String? = null,busy: Boolean = false,onSave: (String,AnimeReview,Boolean) -> Unit) {
    val initial = entry?.review ?: AnimeReview()
    var score by rememberSaveable(subject.id, entry?.updated) { mutableIntStateOf(initial.score) }
    var comment by rememberSaveable(subject.id, entry?.updated) { mutableStateOf(initial.comment) }
    var tags by rememberSaveable(subject.id, entry?.updated) { mutableStateOf(initial.tags.joinToString("、")) }
    var private by rememberSaveable(subject.id, entry?.updated) { mutableStateOf(initial.private) }
    var status by rememberSaveable(subject.id, entry?.updated) { mutableStateOf(entry?.status ?: "在看") }
    var confirmPublish by remember { mutableStateOf(false) }
    var confirmDiscard by remember { mutableStateOf(false) }
    val parsedTags = tags.split(Regex("[、,，\\n]")).map(String::trim).filter(String::isNotEmpty).distinct()
    val valid = comment.length <= 380 && parsedTags.size <= 10 && parsedTags.all { it.length <= 30 }
    val dirty = score != initial.score || comment != initial.comment || parsedTags != initial.tags || private != initial.private || status != (entry?.status ?: "在看")
    val close = { if(dirty) confirmDiscard = true else onClose() }
    fun save(publish: Boolean) = onSave(status,AnimeReview(score,comment,parsedTags,private),publish)
    KiyoriModalDialog(onDismissRequest = close) {
        Surface(Modifier.fillMaxSize(), shape = KiyoriUiShapes.dialog, color = kiyoriSurfaceColors().popup) {
            Column(Modifier.padding(16.dp).imePadding(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("评分与吐槽 · ${subject.name}", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                error?.let { AnimeErrorBanner(it) }
                if(busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    AnimeChoiceMenu(status,collectionFilters.drop(1),{ status = it })
                    AnimeChoiceMenu(if(score == 0) "未评分" else "$score 分",listOf("未评分") + (1..10).map { "$it 分" }) { score = it.removeSuffix(" 分").toIntOrNull() ?: 0 }
                    KiyoriOutlinedTextField(comment,{ comment = it },Modifier.fillMaxWidth(),label = { Text("吐槽 · ${comment.length}/380") },minLines = 4,isError = comment.length > 380)
                    KiyoriOutlinedTextField(tags,{ tags = it },Modifier.fillMaxWidth(),label = { Text("标签，以顿号或逗号分隔 · 最多 10 个") },isError = !valid)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) { subject.tags.take(10).forEach { tag ->
                        SuggestionChip({ if(tag !in parsedTags) tags = (parsedTags + tag).joinToString("、") },label = { Text(tag) })
                    } }
                    Row(verticalAlignment = Alignment.CenterVertically) { Text("Bangumi 仅自己可见",Modifier.weight(1f)); com.kiyori.ui.components.KiyoriSwitch(private,{ private = it }) }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(close, shape = KiyoriUiShapes.control) { Text("取消") }
                    OutlinedButton({ save(false) }, enabled = valid && !busy, shape = KiyoriUiShapes.control) { Text("保存到本地") }
                    Button({ confirmPublish = true }, enabled = valid && !busy, shape = KiyoriUiShapes.control) { Text("发布至 Bangumi") }
                }
            }
        }
    }
    if(confirmPublish) KiyoriAlertDialog(onDismissRequest = { confirmPublish = false },title = { Text("发布评分与吐槽？") },text = { Text("将使用已保存的 Bangumi 账号更新此条目的追番状态、评分、吐槽、标签与可见性。") },
        confirmButton = { TextButton({ confirmPublish = false; save(true) }) { Text("确认发布") } },dismissButton = { TextButton({ confirmPublish = false }) { Text("取消") } })
    if(confirmDiscard) KiyoriAlertDialog(onDismissRequest = { confirmDiscard = false },title = { Text("放弃尚未保存的修改？") },
        confirmButton = { TextButton(onClose) { Text("放弃修改") } },dismissButton = { TextButton({ confirmDiscard = false }) { Text("继续编辑") } })
}

@Composable internal fun AnimeAliasDialog(subject: AnimeSubject,aliases: List<String>,onClose: () -> Unit,onSave: (List<String>) -> Unit) {
    var text by remember(subject.id) { mutableStateOf(aliases.joinToString("\n")) }
    val values = text.lines().map(String::trim).filter(String::isNotBlank).distinct()
    val valid = values.size <= 100 && values.all { it.length <= 200 }
    KiyoriAlertDialog(onDismissRequest = onClose,title = { Text("管理别名 · ${subject.name}") },text = {
        Column {
            Text("每行一个别名，所有来源共用；可添加自定义检索词或移除不需要的别名。")
            KiyoriOutlinedTextField(text,{ text = it },Modifier.fillMaxWidth(),minLines = 4,maxLines = 10,isError = !valid)
        }
    },confirmButton = { TextButton({ onSave(values); onClose() },enabled = valid) { Text("保存别名") } },dismissButton = { TextButton(onClose) { Text("取消") } })
}

@Composable internal fun AnimeCharacterDialog(item: AnimeInformationItem,network: AnimeNetwork,onClose: () -> Unit) {
    var comments by remember(item.id) { mutableStateOf<List<AnimeInformationItem>>(emptyList()) }
    var error by remember(item.id) { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var refresh by remember { mutableIntStateOf(0) }
    LaunchedEffect(item.id,refresh) {
        loading = true; error = null
        try { comments = network.characterComments(item.id) }
        catch(e: kotlinx.coroutines.CancellationException) { throw e }
        catch(e: Exception) { error = e.message ?: "角色评论加载失败" }
        finally { loading = false }
    }
    KiyoriAlertDialog(onDismissRequest = onClose,title = { Text(item.title) },text = {
        LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if(item.image.isNotBlank()) item { AsyncImage(animeDisplayImage(item.image),item.title,Modifier.fillMaxWidth().heightIn(max = 260.dp)) }
            item { Text(item.description.ifBlank { "此角色暂无简介" }) }
            item { Text("角色评论",style = MaterialTheme.typography.titleSmall) }
            if(loading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            error?.let { message -> item { Text(message); TextButton({ refresh++ }) { Text("重试评论") } } }
            if(!loading && error == null && comments.isEmpty()) item { Text("还没有评论") }
            items(comments,key = { it.id }) { comment -> Column { Text(comment.title,style = MaterialTheme.typography.labelLarge); Text(comment.description) } }
        }
    },confirmButton = { TextButton(onClose) { Text("关闭") } })
}
