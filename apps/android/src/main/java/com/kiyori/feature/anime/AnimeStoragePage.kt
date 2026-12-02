package com.kiyori.feature.anime

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.kiyori.ui.components.KiyoriAlertDialog

@Composable internal fun AnimeStoragePage(repo: AnimeRepository,state: AnimeLibraryState,run: AnimeRun,onOpenPage: (AnimePage) -> Unit) {
    var clear by remember { mutableStateOf<String?>(null) }
    var historyIds by remember { mutableStateOf(emptySet<Long>()) }
    var searchKeys by remember { mutableStateOf(emptySet<String>()) }
    val openSettings = LocalAnimeOpenSettingsHome.current
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),verticalArrangement = Arrangement.spacedBy(12.dp)) {
        AnimePanel("本地资料","追番、评价、别名、规则和观看记录保存在本机；清除应用数据前先导出备份。") {
            Text("${state.library.size} 部追番 · ${state.rules.size} 条规则 · ${state.aliases.size} 组自定义别名")
            Text("${state.history.size} 条观看记录 · ${state.searches.size} 条搜索历史",style = MaterialTheme.typography.bodySmall)
            OutlinedButton({ onOpenPage(AnimePage.DEVICE_SYNC) },Modifier.fillMaxWidth()) { Text("文件备份与多设备同步") }
            OutlinedButton({ onOpenPage(AnimePage.COLLECTION_SYNC) },Modifier.fillMaxWidth()) { Text("管理 Bangumi 追番同步") }
        }
        AnimePanel("历史与隐私","清理只删除选定的本地记录，保留追番、规则和离线文件；删除标记参与备份合并。") {
            AnimeToggleRow("无痕观看","不新增搜索与观看历史，已有记录保留",state.privateMode) { enabled -> run("更新隐私模式") { repo.update { it.copy(privateMode = enabled) } } }
            OutlinedButton({ onOpenPage(AnimePage.HISTORY) },Modifier.fillMaxWidth()) { Text("查看与管理观看历史") }
            OutlinedButton({ historyIds = state.history.map { it.subject.id }.toSet(); clear = "观看历史" },Modifier.fillMaxWidth(),enabled = state.history.isNotEmpty()) { Text("清空本地观看历史") }
            OutlinedButton({ searchKeys = state.searches.keys.toSet(); clear = "搜索历史" },Modifier.fillMaxWidth(),enabled = state.searches.isNotEmpty()) { Text("清空本地搜索历史") }
        }
        AnimePanel("离线下载","文件与任务由 Kiyori 下载管理器统一管理，离线文件不会随 Bangumi 或 WebDAV 传输。") {
            Text("${state.downloads.size} 个已关联的番剧下载任务",style = MaterialTheme.typography.bodyMedium)
            Button({ onOpenPage(AnimePage.DOWNLOADS) },Modifier.fillMaxWidth()) { Text("管理下载文件") }
            TextButton({ requireNotNull(openSettings).invoke() },Modifier.fillMaxWidth()) { Text("前往设置管理下载目录") }
        }
        AnimePanel("Bangumi 公开资料访问","仅公开索引、详情、周历与封面可使用镜像加速；账号和评论使用原站。失败会提示，不自动切换。") {
            AnimeBangumiAccess.entries.forEach { access -> Row(Modifier.fillMaxWidth(),verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                RadioButton(state.bangumiAccess == access,{ run("更新 Bangumi 访问方式") { repo.update { it.copy(bangumiAccess = access) } } })
                Text(access.label)
            } }
        }
        AnimePanel("Kazumi 规则仓库镜像","仅作用于官方 KazumiRules 仓库的目录读取与更新；选择 GitHub 直连时遵循内置代理规则模式。") {
            AnimeRulesMirror.entries.forEach { mirror -> Row(Modifier.fillMaxWidth(),verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                RadioButton(state.rulesMirror == mirror,{ run("更新规则仓库镜像") { repo.update { it.copy(rulesMirror = mirror) } } })
                Column { Text(mirror.label); Text(mirror.description,style = MaterialTheme.typography.labelSmall,color = MaterialTheme.colorScheme.onSurfaceVariant) }
            } }
        }
    }
    clear?.let { kind -> KiyoriAlertDialog(onDismissRequest = { clear = null },title = { Text("清空本地$kind？") },
        text = { Text("将清理 ${if(kind == "观看历史") historyIds.size else searchKeys.size} 条已选记录。追番、来源规则、账号收藏及下载文件保留；可先在多设备同步中导出备份。") },
        confirmButton = { TextButton({ run("清空本地$kind") {
            if(kind == "观看历史") repo.removeHistories(historyIds)
            else repo.removeSearches(searchKeys)
            clear = null
        } }, colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = androidx.compose.material3.MaterialTheme.colorScheme.error)) { Text("清空") } },dismissButton = { TextButton({ clear = null }) { Text("取消") } }) }
}
