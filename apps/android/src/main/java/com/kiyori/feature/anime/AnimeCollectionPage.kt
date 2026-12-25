package com.kiyori.feature.anime

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.kiyori.ui.components.KiyoriAlertDialog
import java.util.Locale

internal fun sortedAnimeCollection(entries: List<AnimeLibraryEntry>,sort: String): List<AnimeLibraryEntry> {
    val comparison: Comparator<AnimeLibraryEntry> = when(sort) {
        "番剧名称" -> compareBy { it.subject.name.lowercase(Locale.ROOT) }
        "评分最高" -> compareByDescending { it.subject.score }
        "开播时间" -> compareByDescending { it.subject.date }
        else -> compareByDescending { it.updated }
    }
    return entries.sortedWith(comparison.thenByDescending { it.updated }.thenBy { it.subject.id })
}

@Composable internal fun AnimeCollectionPage(state: AnimeLibraryState,query: String,onQuery: (String) -> Unit,
    preferences: AnimeCollectionPreferences,onPreferences: (AnimeCollectionPreferences) -> Unit,
    onOpen: (AnimeSubject) -> Unit,run: AnimeRun,repo: AnimeRepository,
) {
    var selection by remember { mutableStateOf<Set<Long>?>(null) }
    var action by remember { mutableStateOf<String?>(null) }
    val matches = state.library.filter { state.searchSubject(it.subject).matchesAnimeQuery(query) }
    val filtered = matches.filter { preferences.filter == "全部" || it.status == preferences.filter }
    val sorted = sortedAnimeCollection(filtered,preferences.sort)
    LaunchedEffect(state.library.map { it.subject.id }) { selection = selection?.intersect(state.library.map { it.subject.id }.toSet()) }
    Column(Modifier.fillMaxSize()) {
        AnimeSearchBox(query,onQuery,"搜索追番名称或别名",Modifier.padding(horizontal = 12.dp,vertical = 4.dp))
        val labels = collectionFilters.associateWith { status -> "$status (${matches.count { status == "全部" || it.status == status }})" }
        AnimeFilterStrip(labels.values.toList(),labels.getValue(preferences.filter)) { label ->
            onPreferences(preferences.copy(filter = labels.entries.first { it.value == label }.key))
        }
        FlowRow(Modifier.fillMaxWidth().padding(horizontal = 8.dp),horizontalArrangement = Arrangement.spacedBy(2.dp),verticalArrangement = Arrangement.spacedBy(0.dp)) {
            AnimeChoiceMenu(preferences.sort,collectionSorts,{ onPreferences(preferences.copy(sort = it)) })
            TextButton({ selection = if(selection == null) emptySet() else null }) { Text(if(selection == null) "批量管理" else "取消批量") }
        }
        if(selection == null) AnimeSubjectList(sorted.map { it.subject },onOpen,false,null,"还没有${preferences.filter}的番剧",false,{})
        else {
            FlowRow(Modifier.padding(horizontal = 12.dp),horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton({ selection = if(selection.orEmpty().containsAll(sorted.map { it.subject.id })) selection.orEmpty() - sorted.map { it.subject.id }.toSet()
                    else selection.orEmpty() + sorted.map { it.subject.id } }) { Text("全选筛选结果") }
                if(!selection.isNullOrEmpty()) AnimeChoiceMenu("修改 ${selection?.size} 部",collectionFilters.drop(1) + "取消追番",{ action = it })
            }
            val bottomClearance = com.kiyori.ui.components.LocalKiyoriFloatingBottomBarClearance.current
            LazyVerticalGrid(
                GridCells.Fixed(ANIME_COVER_COLUMNS),
                Modifier.weight(1f),
                contentPadding = PaddingValues(start = 12.dp, top = 12.dp, end = 12.dp, bottom = 12.dp + bottomClearance),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(sorted,key = { it.subject.id }) { entry -> Column {
                    fun select(checked: Boolean) { selection = if(checked) selection.orEmpty() + entry.subject.id else selection.orEmpty() - entry.subject.id }
                    Box {
                        AnimeSubjectCard(entry.subject,{ select(entry.subject.id !in selection.orEmpty()) })
                        Checkbox(entry.subject.id in selection.orEmpty(),::select,Modifier.align(Alignment.TopEnd))
                    }
                    Text(entry.status,style = MaterialTheme.typography.bodySmall)
                } }
            }
        }
    }
    action?.let { status ->
        val selected = state.library.filter { it.subject.id in selection.orEmpty() }
        KiyoriAlertDialog(onDismissRequest = { action = null },title = { Text("将 ${selected.size} 部番剧改为「$status」？") },
            text = { Text("仅修改本地追番；观看进度和下载文件保留，保存的评分不会清空。") },
            confirmButton = { TextButton({ run("批量修改追番") { repo.collectMany(selected.map { it.subject },status); selection = null; action = null } }) { Text("确认修改") } },
            dismissButton = { TextButton({ action = null }) { Text("取消") } })
    }
}
