package com.kiyori.feature.anime

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.kiyori.ui.components.kiyoriIconColor

/** 根栏目只陈列来源；管理与检索分开，避免每条来源堆叠编辑工具。 */
@Composable internal fun AnimeRulesPage(state: AnimeLibraryState,onOpen: (AnimeRule) -> Unit,onManage: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf("全部") }
    val rules = state.rules.filter { (it.name.contains(query,true) || it.base.contains(query,true)) &&
        when(filter) { "已启用" -> it.key !in state.disabled; "已停用" -> it.key in state.disabled; else -> true } }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp,vertical = 2.dp),verticalAlignment = Alignment.CenterVertically) {
            Text("${state.rules.size} 个来源 · ${state.rules.count { it.key !in state.disabled }} 已启用",Modifier.weight(1f),style = MaterialTheme.typography.labelMedium,color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onManage) { Icon(Icons.Outlined.Tune,null,Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text("管理") }
        }
        AnimeSearchBox(query,{ query = it },"查找来源名称或网址",Modifier.padding(horizontal = 12.dp))
        AnimeFilterStrip(listOf("全部","已启用","已停用"),filter) { filter = it }
        LazyColumn(Modifier.weight(1f),contentPadding = PaddingValues(12.dp),verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if(!state.loading && rules.isEmpty()) item { AnimeMessage(if(query.isBlank()) "暂无来源" else "没有匹配的来源") }
            items(rules,key = { it.key }) { rule ->
                Surface(onClick = { onOpen(rule) },shape = MaterialTheme.shapes.medium,color = MaterialTheme.colorScheme.surfaceContainerLow) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp,vertical = 10.dp),verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Surface(shape = MaterialTheme.shapes.small,color = MaterialTheme.colorScheme.secondaryContainer) {
                            Icon(Icons.Outlined.Extension,null,Modifier.padding(8.dp).size(20.dp),tint = kiyoriIconColor(Icons.Outlined.Extension))
                        }
                        Column(Modifier.weight(1f),verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(rule.name,fontWeight = FontWeight.SemiBold,style = MaterialTheme.typography.bodyMedium)
                            Text(java.net.URI(rule.base).host.orEmpty(),style = MaterialTheme.typography.bodySmall,color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if(rule.key in state.disabled) Text("已停用",style = MaterialTheme.typography.labelSmall,color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Icon(Icons.Outlined.ChevronRight,null,Modifier.size(20.dp),tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
