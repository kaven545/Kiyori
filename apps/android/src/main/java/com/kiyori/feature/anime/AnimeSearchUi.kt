package com.kiyori.feature.anime

import com.kiyori.ui.components.KiyoriMenuItem
import com.kiyori.ui.components.KiyoriPopupMenu
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.kiyori.ui.components.LocalIsCurrentScreen
import com.kiyori.ui.components.KiyoriDraggableBottomDrawer
import com.kiyori.ui.components.resolveKiyoriBottomDrawerPartialFraction

internal data class AnimeSearchFilters(
    val tags: List<String> = emptyList(),val year: Int = 0,val rating: Int = 0,
    val months: List<Int> = emptyList(),val weekdays: List<Int> = emptyList(),
    val hideWatched: Boolean = false,val hideAbandoned: Boolean = false,
) {
    val active: Boolean get() = tags.isNotEmpty() || year != 0 || rating != 0 || months.isNotEmpty() || weekdays.isNotEmpty() || hideWatched || hideAbandoned
}

@Composable internal fun AnimeSearchResultBar(count: Int,loading: Boolean,sort: String,onSort: (String) -> Unit,
    filtered: Boolean,onFilters: () -> Unit) {
    var sorting by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(start = 16.dp,end = 4.dp),verticalAlignment = Alignment.CenterVertically) {
        Text(if(loading) "正在搜索…" else "搜索结果：${count}部番剧",Modifier.weight(1f),style = MaterialTheme.typography.titleSmall,fontWeight = FontWeight.SemiBold)
        Box {
            IconButton({ sorting = true }) { Icon(Icons.AutoMirrored.Outlined.Sort,"排序方式") }
            KiyoriPopupMenu(sorting,{ sorting = false }) {
                listOf("heat" to "热度排序","match" to "匹配排序","score" to "评分排序","rank" to "排名排序").forEach { (value,label) ->
                    KiyoriMenuItem(text = { Text(label) },onClick = { sorting = false; onSort(value) },
                        selected = sort == value)
                }
            }
        }
        IconButton(onFilters) {
            BadgedBox(badge = { if(filtered) Badge() }) { Icon(Icons.Outlined.Tune,"筛选番剧") }
        }
    }
}

/** 与浏览器历史/下载共用可拖动抽屉。草稿只在应用时提交，关闭不触发查询。 */
@Composable internal fun AnimeSearchFilterDrawer(filters: AnimeSearchFilters,visible: Boolean,onDismiss: () -> Unit,onHidden: () -> Unit,onApply: (AnimeSearchFilters) -> Unit) {
    var tags by rememberSaveable { mutableStateOf<List<String>>(filters.tags.toList()) }
    var months by rememberSaveable { mutableStateOf<List<Int>>(filters.months.toList()) }
    var weekdays by rememberSaveable { mutableStateOf<List<Int>>(filters.weekdays.toList()) }
    var year by rememberSaveable { mutableIntStateOf(filters.year) }
    var rating by rememberSaveable { mutableIntStateOf(filters.rating) }
    var hideWatched by rememberSaveable { mutableStateOf(filters.hideWatched) }
    var hideAbandoned by rememberSaveable { mutableStateOf(filters.hideAbandoned) }
    LaunchedEffect(visible) {
        if(visible) {
            tags = ArrayList(filters.tags); months = ArrayList(filters.months); weekdays = ArrayList(filters.weekdays)
            year = filters.year; rating = filters.rating; hideWatched = filters.hideWatched; hideAbandoned = filters.hideAbandoned
        }
    }
    BackHandler(visible && LocalIsCurrentScreen.current,onBack = onDismiss)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        KiyoriDraggableBottomDrawer(visible,resolveKiyoriBottomDrawerPartialFraction(maxWidth.value,maxHeight.value),
            onDismissRequest = onDismiss,onHidden = onHidden) {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp,end = 4.dp),verticalAlignment = Alignment.CenterVertically) {
                Text("筛选番剧",Modifier.weight(1f),style = MaterialTheme.typography.titleMedium,fontWeight = FontWeight.SemiBold)
                IconButton(onDismiss) { Icon(Icons.Outlined.Close,"关闭筛选") }
            }
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp)) {
                AnimeIndexFilters(tags,{ tags = ArrayList(it) },year,{ year = it },rating,{ rating = it },"heat",{},
                    months,{ months = ArrayList(it) },weekdays,{ weekdays = ArrayList(it) },true,{},showSort = false,showExpansion = false)
                Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically) {
                    Text("隐藏看过",Modifier.weight(1f)); com.kiyori.ui.components.KiyoriSwitch(hideWatched,{ hideWatched = it })
                }
                Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically) {
                    Text("隐藏抛弃",Modifier.weight(1f)); com.kiyori.ui.components.KiyoriSwitch(hideAbandoned,{ hideAbandoned = it })
                }
            }
            Row(Modifier.fillMaxWidth().padding(12.dp),horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton({ tags = arrayListOf(); months = arrayListOf(); weekdays = arrayListOf(); year = 0; rating = 0; hideWatched = false; hideAbandoned = false },Modifier.weight(1f)) { Text("重置") }
                Button({ onApply(AnimeSearchFilters(tags.toList(),year,rating,months.toList(),weekdays.toList(),hideWatched,hideAbandoned)); onDismiss() },Modifier.weight(1f)) { Text("应用") }
            }
        }
    }
}
