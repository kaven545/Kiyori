package com.kiyori.feature.anime

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.widget.FrameLayout
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.kiyori.runtime.browser.browser.*
import com.kiyori.runtime.player.*
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.util.Base64

internal typealias AnimeRun = (String,suspend () -> Unit) -> Unit

@Composable internal fun AnimeUtilityPage(
    page: AnimePage,repo: AnimeRepository,state: AnimeLibraryState,network: AnimeNetwork,run: AnimeRun,
    notice: (String) -> Unit,error: (String) -> Unit,onHistory: (AnimeHistoryEntry) -> Unit,onOpenPage: (AnimePage) -> Unit,
) {
    val context = LocalContext.current
    when(page) {
        AnimePage.RULES -> AnimeRuleManagementPage(repo,state,network,run,notice,error)
        AnimePage.SYNC -> AnimeSyncPage(repo,network,run,notice,error)
        AnimePage.HISTORY -> AnimeHistoryPage(state,run,repo,onHistory)
        AnimePage.DOWNLOADS -> AnimeDownloadsPage(repo,state,run,notice)
        AnimePage.DANMAKU -> {
            val store = remember(context) { PlayerSettingsStore.getInstance(context) }
            val settings by store.state.collectAsState()
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 6.dp)) {
                com.kiyori.feature.player.PlayerDanmakuSettingsContent(settings,store,settingsPage = true)
                AnimeMessage("播放时可在内置播放器的弹幕面板搜索弹弹Play剧集、导入 XML/JSON 或加载网络弹幕。")
            }
        }
        AnimePage.STORAGE -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp,vertical = 6.dp),verticalArrangement = Arrangement.spacedBy(8.dp)) {
            AnimePanel("番剧资料") {
                Text("${state.rules.size} 条规则 · ${state.library.size} 部追番 · ${state.history.size} 条历史",style = MaterialTheme.typography.bodyMedium)
                Text("规则与观看资料保存在应用私有目录；清除应用数据前请先导出备份。",style = MaterialTheme.typography.bodySmall,color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedButton({ onOpenPage(AnimePage.SYNC) },Modifier.fillMaxWidth()) { Text("备份与恢复资料") }
            }
            AnimePanel("隐私") {
                AnimeToggleRow("无痕观看","不新增搜索与观看历史，已有记录保留",state.privateMode) { enabled -> run("更新隐私模式") { repo.update { it.copy(privateMode = enabled) } } }
                OutlinedButton({ onOpenPage(AnimePage.HISTORY) },Modifier.fillMaxWidth()) { Text("管理观看记录") }
            }
            AnimePanel("离线文件","下载目录、文件和任务由 Kiyori 下载管理器统一管理。") {
                Button({ onOpenPage(AnimePage.DOWNLOADS) },Modifier.fillMaxWidth()) { Text("管理下载文件") }
                OutlinedButton({ onOpenPage(AnimePage.DOWNLOAD_SETTINGS) },Modifier.fillMaxWidth()) { Text("下载目录与任务设置") }
            }
        }
        AnimePage.THEME -> Column(Modifier.padding(16.dp),verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("番剧沿用 Kiyori 全局主题、字体和图标颜色。可在应用设置 → 外观与主题中修改。")
        }
        else -> Unit
    }
}

@Composable private fun AnimeRuleManagementPage(repo: AnimeRepository,state: AnimeLibraryState,network: AnimeNetwork,run: AnimeRun,
    notice: (String) -> Unit,error: (String) -> Unit) {
    val context = LocalContext.current
    var importText by rememberSaveable { mutableStateOf<String?>(null) }
    var edit by rememberSaveable { mutableStateOf<String?>(null) }
    var remove by remember { mutableStateOf<AnimeRule?>(null) }
    var repository by rememberSaveable(state.repository) { mutableStateOf(state.repository) }
    var catalog by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var catalogVisible by rememberSaveable { mutableStateOf(false) }
    var exportText by remember { mutableStateOf("") }
    var testRule by remember { mutableStateOf<AnimeRule?>(null) }
    var testKeyword by rememberSaveable { mutableStateOf("") }
    var testItems by remember { mutableStateOf<List<AnimeSourceItem>>(emptyList()) }
    var testReport by remember { mutableStateOf("") }
    var ruleQuery by rememberSaveable { mutableStateOf("") }
    var editKey by remember { mutableStateOf<String?>(null) }
    var editorError by remember { mutableStateOf<String?>(null) }
    var selection by remember { mutableStateOf<Set<String>?>(null) }
    var removeSelection by remember { mutableStateOf(false) }
    var catalogFilter by rememberSaveable { mutableStateOf("全部") }
    var catalogSort by rememberSaveable { mutableStateOf("名称") }
    var importOptions by rememberSaveable { mutableStateOf(false) }
    var repositoryOptions by rememberSaveable { mutableStateOf(false) }
    suspend fun updateRule(rule: AnimeRule): Boolean {
        val next = network.repositoryRule(state.repository,rule.name)
        if(!isAnimeRuleNewer(rule.version,next.version)) return false
        val result = repo.importRules(next.raw)
        notice("已更新 ${result.rules.size} 条规则"); return true
    }
    fun imported(result: AnimeRuleImport) {
        notice("已导入 ${result.rules.size} 条规则，重复 ${result.duplicates} 条" + if(result.failures.isEmpty()) "" else "\n${result.failures.joinToString("\n")}")
    }
    val fileImport = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if(uri != null) run("导入规则文件") { imported(repo.importRules(readAnimeDocument(context,uri,4*1024*1024))) }
    }
    val fileExport = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if(uri != null) run("导出规则") { writeAnimeDocument(context,uri,exportText); notice("规则已导出") }
    }
    LazyColumn(Modifier.fillMaxSize(),contentPadding = PaddingValues(12.dp),verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item { Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically) {
            Text("${state.rules.size} 个已安装来源",Modifier.weight(1f),style = MaterialTheme.typography.titleSmall)
            TextButton({ importOptions = !importOptions }) { Text(if(importOptions) "收起导入" else "导入") }
            TextButton({ repositoryOptions = !repositoryOptions }) { Text(if(repositoryOptions) "收起仓库" else "仓库") }
        } }
        if(importOptions) {
        item { FlowRow(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ importText = "" }) { Text("文本 / URL") }
            OutlinedButton({ fileImport.launch(arrayOf("application/json","text/*","application/octet-stream")) }) { Text("文件导入") }
            OutlinedButton({ editKey = null; edit = JSONObject().put("api",8).put("name","").put("version","1.0").put("baseURL","")
                .put("searchURL","").put("searchList","").put("searchName","").put("searchResult","").put("chapterRoads","").put("chapterResult","").toString(2) }) { Text("新建规则") }
            IconButton({ exportText = JSONArray(state.rules.map { it.json }).toString(2); fileExport.launch("kazumi-rules.json") }) { Icon(Icons.Outlined.IosShare,"导出全部规则") }
        } }
        }
        if(repositoryOptions) {
        item { OutlinedTextField(repository,{ repository = it },Modifier.fillMaxWidth(),label = { Text("规则仓库根地址") },singleLine = true) }
        item { FlowRow(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({ run("读取规则仓库") {
                val normalized = normalizedRepository(repository); val items = network.catalog(normalized)
                repo.update { it.copy(repository = normalized) }; catalog = items; catalogVisible = true
            } }) { Text("浏览仓库") }
            TextButton({ repository = KAZUMI_RULE_REPOSITORY }) { Text("官方仓库") }
            OutlinedButton({ run("更新全部规则") {
                var count = 0; var skipped = 0; val failures = mutableListOf<String>()
                for(rule in state.rules) try { if(updateRule(rule)) count++ else skipped++ }
                catch(e: CancellationException) { throw e }
                catch(e: Exception) { failures += "${rule.name}：${e.message}" }
                notice("更新 $count 条，跳过 $skipped 条" + if(failures.isEmpty()) "" else "\n${failures.joinToString("\n")}")
            } },enabled = state.rules.isNotEmpty()) { Text("更新全部") }
        } }
        }
        item { AnimeSearchBox(ruleQuery,{ ruleQuery = it },"搜索规则名称") }
        item { Text("已安装规则 · ${state.rules.size}",style = MaterialTheme.typography.titleMedium) }
        item { FlowRow {
            TextButton({ selection = if(selection == null) emptySet() else null }) { Text(if(selection == null) "批量管理规则" else "退出批量管理") }
            if(selection != null) {
                TextButton({ selection = state.rules.filter { it.name.contains(ruleQuery,true) }.map { it.key }.toSet() }) { Text("全选筛选规则") }
                for(enabled in listOf(true,false)) TextButton({ run("批量设置规则") {
                    val keys = selection.orEmpty()
                    repo.update { s -> s.copy(disabled = if(enabled) s.disabled - keys else s.disabled + keys,
                        ruleUpdated = s.ruleUpdated + keys.associateWith { System.currentTimeMillis() }) }
                } },enabled = !selection.isNullOrEmpty()) { Text(if(enabled) "启用所选" else "禁用所选") }
                TextButton({ removeSelection = true },enabled = !selection.isNullOrEmpty()) { Text("移除所选") }
                TextButton({ exportText = JSONArray(state.rules.filter { it.key in selection.orEmpty() }.map { it.json }).toString(2); fileExport.launch("kazumi-selected-rules.json") },enabled = !selection.isNullOrEmpty()) { Text("导出所选") }
            }
        } }
        if(state.rules.isEmpty()) item { AnimeMessage("从仓库安装或导入 Kazumi 规则后即可搜索观看来源") }
        // 已安装与仓库条目共享 LazyColumn，同名规则必须使用各自区段的身份。
        items(state.rules.filter { it.name.contains(ruleQuery,true) },key = { "installed-rule:${it.key}" }) { rule ->
            Surface(shape = MaterialTheme.shapes.medium,color = MaterialTheme.colorScheme.surfaceContainerLow) {
                Column(Modifier.padding(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if(selection != null) Checkbox(rule.key in selection.orEmpty(),{ checked -> selection = if(checked) selection.orEmpty() + rule.key else selection.orEmpty() - rule.key })
                        Column(Modifier.weight(1f)) { Text(rule.name); Text("v${rule.version} · ${rule.json.optString("searchMode","xpath")}",style = MaterialTheme.typography.bodySmall) }
                        Switch(rule.key !in state.disabled,{ enabled -> run("更新规则状态") { repo.toggleRule(rule,enabled) } })
                    var menu by remember { mutableStateOf(false) }
                    Box {
                        IconButton({ menu = true }) { Icon(Icons.Outlined.MoreHoriz,"操作",Modifier.size(20.dp)) }
                        DropdownMenu(menu,{ menu = false }) {
                            DropdownMenuItem(text = { Text("编辑") },onClick = { menu = false; editKey = rule.key; edit = rule.json.toString(2) })
                            DropdownMenuItem(text = { Text("测试") },onClick = { menu = false; testRule = rule; testItems = emptyList(); testReport = "" })
                            DropdownMenuItem(text = { Text("更新") },onClick = { menu = false; run("更新 ${rule.name}") {
                                if(!updateRule(rule)) notice("远程规则版本不高于本地，已跳过更新")
                            } })
                            DropdownMenuItem(text = { Text("复制分享链接") },onClick = {
                                menu = false
                                val share = "kazumi://" + Base64.getEncoder().encodeToString(rule.raw.toByteArray(Charsets.UTF_8))
                                (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText(rule.name,share))
                                notice("规则分享链接已复制")
                            })
                            for(delta in listOf(-1,1)) DropdownMenuItem(text = { Text(if(delta < 0) "上移" else "下移") },
                                enabled = state.rules.indexOf(rule) + delta in state.rules.indices,onClick = { menu = false; run("调整规则顺序") {
                                    repo.update { s ->
                                        val list = s.rules.toMutableList(); val index = list.indexOfFirst { it.key == rule.key }; val target = index + delta
                                        if(index >= 0 && target in list.indices) { val value = list.removeAt(index); list.add(target,value) }
                                        s.copy(rules = list)
                                    }
                                } })
                            DropdownMenuItem(text = { Text("移除") },onClick = { menu = false; remove = rule })
                        }
                    }
                    }
                }
            }
        }
        if(catalogVisible) {
            item { Text("规则仓库 · ${catalog.size}",style = MaterialTheme.typography.titleMedium) }
            item { FlowRow {
                AnimeChoiceMenu(catalogFilter,listOf("全部","已安装","未安装","可更新"),{ catalogFilter = it })
                AnimeChoiceMenu(catalogSort,listOf("名称","最近更新"),{ catalogSort = it })
            } }
            val entries = catalog.filter { item ->
                val local = state.rules.firstOrNull { it.name.equals(item.getString("name"),true) }
                item.getString("name").contains(ruleQuery,true) && when(catalogFilter) {
                    "已安装" -> local != null; "未安装" -> local == null
                    "可更新" -> local != null && isAnimeRuleNewer(local.version,item.getString("version"))
                    else -> true
                }
            }.let { if(catalogSort == "最近更新") it.sortedByDescending { item -> item.optString("lastUpdate") } else it.sortedBy { item -> item.getString("name").lowercase() } }
            items(entries,key = { "catalog-rule:${it.getString("name")}" }) { item ->
                Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Text(item.getString("name")); Text("v${item.optString("version")}",style = MaterialTheme.typography.bodySmall) }
                    TextButton({ run("安装 ${item.getString("name")}") {
                        val local = state.rules.firstOrNull { it.name.equals(item.getString("name"),true) }
                        if(local == null) imported(repo.importRules(network.repositoryRule(state.repository,item.getString("name")).raw))
                        else if(!updateRule(local)) notice("远程规则版本不高于本地，已跳过更新")
                    } }) { Text(if(state.rules.any { it.name == item.getString("name") }) "更新" else "安装") }
                }
            }
        }
    }
    if(removeSelection) AlertDialog(onDismissRequest = { removeSelection = false },title = { Text("移除 ${selection?.size} 条规则？") },text = { Text("观看历史和离线下载保留。") },
        confirmButton = { TextButton({ run("批量移除规则") {
            val keys = selection.orEmpty()
            repo.update { s -> s.copy(rules = s.rules.filter { it.key !in keys },disabled = s.disabled - keys,
                deletedRules = s.deletedRules + keys.associateWith { System.currentTimeMillis() }) }
            selection = null; removeSelection = false
        } }) { Text("确认移除") } },dismissButton = { TextButton({ removeSelection = false }) { Text("取消") } })
    importText?.let { value -> AlertDialog(onDismissRequest = { importText = null },title = { Text("导入 Kazumi 规则") },
        text = { OutlinedTextField(value,{ importText = it },Modifier.fillMaxWidth().heightIn(min = 180.dp,max = 360.dp),
            label = { Text("JSON、kazumi:// 或规则文件 URL") },minLines = 5) },
        confirmButton = { TextButton({ run("导入规则") {
            val raw = if(value.trim().startsWith("https://") || value.trim().startsWith("http://")) network.get(animeUrl(value)) else value
            imported(repo.importRules(raw)); importText = null
        } }) { Text("导入") } },dismissButton = { TextButton({ importText = null }) { Text("取消") } }) }
    edit?.let { value -> AnimeRuleEditor(value,editKey,{ edit = null; editorError = null },editorError) { raw -> run("保存规则") {
        try {
            if(editKey == null) require(state.rules.none { it.key == AnimeRule.parse(JSONObject(raw)).key }) { "同名规则已存在，请编辑已有规则" }
            imported(repo.importRules(raw)); edit = null; editorError = null
        } catch(e: CancellationException) { throw e } catch(e: Exception) { editorError = e.message; throw e }
    } } }
    remove?.let { rule -> AlertDialog(onDismissRequest = { remove = null },title = { Text("移除 ${rule.name}？") },text = { Text("观看历史保留；重新导入同名规则后可继续观看。") },
        confirmButton = { TextButton({ run("移除规则") { repo.deleteRule(rule); remove = null } }) { Text("移除") } },dismissButton = { TextButton({ remove = null }) { Text("取消") } }) }
    testRule?.let { rule -> Dialog({ testRule = null },properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize().padding(12.dp),shape = MaterialTheme.shapes.medium) { Column(Modifier.padding(12.dp)) {
            Text("${rule.name} · 规则测试",style = MaterialTheme.typography.titleMedium)
            AnimeSearchBox(testKeyword,{ testKeyword = it },"搜索关键词")
            Button({ run("测试规则搜索") {
                val engine = AnimeRuleEngine { spec ->
                    val cookie = if(spec.includeCookies) AnimeBrowserResolver(context).cookies(spec.url) else ""
                    network.request(spec.copy(headers = spec.headers + if(cookie.isBlank()) emptyMap() else mapOf("Cookie" to cookie)))
                }
                testItems = withContext(Dispatchers.IO) { engine.search(rule,testKeyword) }; testReport = "匹配 ${testItems.size} 个搜索结果；点击结果测试线路"
            } },enabled = testKeyword.isNotBlank()) { Text("执行搜索测试") }
            LazyColumn(Modifier.weight(1f),verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item { Text(testReport) }
                items(testItems,key = { "${it.name}:${it.source}" }) { item -> TextButton({ run("测试规则选集") {
                    val engine = AnimeRuleEngine { spec ->
                        val cookie = if(spec.includeCookies) AnimeBrowserResolver(context).cookies(spec.url) else ""
                        network.request(spec.copy(headers = spec.headers + if(cookie.isBlank()) emptyMap() else mapOf("Cookie" to cookie)))
                    }
                    val roads = withContext(Dispatchers.IO) { engine.chapters(rule,item.source) }
                    testReport = roads.joinToString("\n") { "${it.name}：${it.episodes.size} 集\n${it.episodes.joinToString("、") { ep -> ep.name }}" }.ifBlank { "未匹配到剧集" }
                } }) { Text(item.name) } }
            }
            TextButton({ testRule = null },Modifier.fillMaxWidth()) { Text("关闭") }
        } }
    } }
}

@Composable private fun AnimeDownloadsPage(repo: AnimeRepository,state: AnimeLibraryState,run: AnimeRun,notice: (String) -> Unit) {
    val context = LocalContext.current
    val manager = remember(context) { BrowserDownloadManager.getInstance(context) }
    val tasks by manager.taskSnapshots.collectAsState()
    val visible = tasks.filter { it.sessionId?.startsWith("anime:") == true }
    var deletion by remember { mutableStateOf<Set<String>?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var collapsed by remember { mutableStateOf(emptySet<String>()) }
    val groups = groupAnimeDownloads(visible,state).filter { group ->
        query.isBlank() || group.title.contains(query,true) || group.tasks.any { it.fileName.contains(query,true) }
    }
    Column(Modifier.fillMaxSize()) {
    AnimeSearchBox(query,{ query = it },"搜索番剧、来源或文件",Modifier.padding(horizontal = 12.dp,vertical = 6.dp))
    LazyColumn(Modifier.weight(1f),contentPadding = PaddingValues(horizontal = 12.dp,vertical = 4.dp),verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if(visible.isEmpty()) item { AnimeMessage("还没有番剧下载；在选集页面点击下载按钮") }
        if(visible.isNotEmpty() && groups.isEmpty()) item { AnimeMessage("没有匹配的下载") }
        groups.forEach { group ->
        item(key = "group-${group.key}") {
            Surface(shape = MaterialTheme.shapes.medium,color = MaterialTheme.colorScheme.surfaceContainerLow) { Column(Modifier.padding(horizontal = 10.dp,vertical = 4.dp)) {
                TextButton({ collapsed = if(group.key in collapsed) collapsed - group.key else collapsed + group.key },Modifier.fillMaxWidth(),contentPadding = PaddingValues(vertical = 4.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(group.title,style = MaterialTheme.typography.bodyMedium,color = MaterialTheme.colorScheme.onSurface)
                        Text("${group.tasks.count { it.status == BrowserDownloadStatus.COMPLETED }}/${group.tasks.size} 集已完成",style = MaterialTheme.typography.labelSmall,color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Icon(if(group.key in collapsed) Icons.Outlined.KeyboardArrowDown else Icons.Outlined.KeyboardArrowUp,null,Modifier.size(20.dp))
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    for((label,action,predicate) in listOf(
                        Triple("全部暂停",BrowserDownloadAction.PAUSE,{ t: BrowserDownloadTaskRecord -> t.activeOrPending() }),
                        Triple("全部继续",BrowserDownloadAction.RESUME,{ t: BrowserDownloadTaskRecord -> t.supportsResumeAction() }),
                        Triple("全部重试",BrowserDownloadAction.RETRY,{ t: BrowserDownloadTaskRecord -> t.supportsRetry() }),
                    )) {
                        val targets = group.tasks.filter(predicate)
                        if(targets.isNotEmpty()) TextButton({ targets.forEach { manager.performAction(it.id,action) } },contentPadding = PaddingValues(horizontal = 6.dp,vertical = 0.dp)) { Text(label,style = MaterialTheme.typography.labelMedium) }
                    }
                    TextButton({ deletion = group.tasks.map { it.id }.toSet() }) { Text("删除此组") }
                }
            } }
        }
        if(group.key !in collapsed) items(group.tasks,key = { it.id }) { task ->
            Surface(shape = MaterialTheme.shapes.medium,color = MaterialTheme.colorScheme.surfaceContainerLow) { Column(Modifier.padding(12.dp)) {
                Text(task.fileName,style = MaterialTheme.typography.bodyMedium)
                Text("${animeDownloadStatusLabel(task.status)} · ${task.downloadedBytes/1024/1024} MB" + if(task.totalBytes > 0) " / ${task.totalBytes/1024/1024} MB" else "",style = MaterialTheme.typography.labelSmall,color = MaterialTheme.colorScheme.onSurfaceVariant)
                if(task.totalBytes > 0) LinearProgressIndicator(progress = { (task.downloadedBytes.toFloat()/task.totalBytes).coerceIn(0f,1f) },Modifier.fillMaxWidth())
                task.errorMessage?.let { Text(it,color = MaterialTheme.colorScheme.error) }
                FlowRow(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                if(task.status == BrowserDownloadStatus.COMPLETED) TextButton({
                    if(state.downloads.containsKey(task.id)) run("播放离线番剧") { AnimePlayback.getInstance(context).playDownload(task.id) }
                    else if(!manager.openDownloadedFile(task.id)) notice("此旧下载没有集数关联，且系统无法打开文件")
                }) { Text("播放") }
                    if(task.activeOrPending()) TextButton({ manager.performAction(task.id,BrowserDownloadAction.PAUSE) }) { Text("暂停") }
                    if(task.supportsResumeAction()) TextButton({ manager.performAction(task.id,BrowserDownloadAction.RESUME) }) { Text("继续") }
                    if(task.supportsRetry()) TextButton({ manager.performAction(task.id,BrowserDownloadAction.RETRY) }) { Text("重试") }
                    TextButton({ deletion = setOf(task.id) }) { Text("删除") }
                }
            } }
        }
        }
    }
    }
    deletion?.let { ids -> AlertDialog(onDismissRequest = { deletion = null },title = { Text("删除 ${ids.size} 个下载及离线文件？") },
        confirmButton = { TextButton({ ids.forEach { manager.performAction(it,BrowserDownloadAction.DELETE_WITH_FILE) }; run("删除下载关联") { repo.removeDownloads(ids) }; deletion = null }) { Text("删除文件") } },
        dismissButton = { TextButton({ deletion = null }) { Text("取消") } }) }
}

internal suspend fun readAnimeDocument(context: Context,uri: Uri,limit: Int): String = withContext(Dispatchers.IO) {
    val bytes = requireNotNull(context.contentResolver.openInputStream(uri)).use { input ->
        val out = java.io.ByteArrayOutputStream(); val buffer = ByteArray(8192)
        while(out.size() <= limit) { val count = input.read(buffer,0,minOf(buffer.size,limit+1-out.size())); if(count < 0) break; out.write(buffer,0,count) }
        out.toByteArray()
    }
    require(bytes.size <= limit) { "文件超过大小限制" }
    Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString().removePrefix("\uFEFF")
}
internal suspend fun writeAnimeDocument(context: Context,uri: Uri,text: String) = withContext(Dispatchers.IO) {
    requireNotNull(context.contentResolver.openOutputStream(uri,"wt")).use { it.write(text.toByteArray(Charsets.UTF_8)) }
}

@Composable internal fun AnimeVerificationDialog(request: AnimeCaptchaRequired,onClose: () -> Unit,onComplete: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val resolver = remember(context) { AnimeBrowserResolver(context) }
    var session by remember { mutableStateOf<com.kiyori.runtime.tools.builtin.standard.StandardBrowserSessionTools.WebSession?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val host = remember { WebSessionWebViewHost() }
    LaunchedEffect(request) {
        try { session = resolver.create(request.rule,request.request.url,request.request) }
        catch(e: CancellationException) { throw e }
        catch(e: Exception) { error = e.message }
    }
    DisposableEffect(session) {
        val owned = session
        onDispose { host.clear(); if(owned != null) com.kiyori.runtime.tools.builtin.standard.StandardBrowserSessionTools.getSharedInstance(context).closeSession(owned.id) }
    }
    Dialog(onClose,properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(),color = MaterialTheme.colorScheme.surface) { Column {
            Text("${request.rule.name} · 完成站点验证",Modifier.padding(12.dp),style = MaterialTheme.typography.titleMedium)
            error?.let { AnimeMessage(it) }
            AndroidView(factory = { FrameLayout(it).also { frame -> host.attachContainer(frame) } },
                modifier = Modifier.fillMaxWidth().weight(1f),update = { host.setActiveWebView(session?.webView) })
            Row(Modifier.padding(12.dp)) {
                TextButton(onClose) { Text("取消") }; Spacer(Modifier.weight(1f))
                Button({ val owned = session; if(owned != null) scope.launch {
                    try { onComplete(resolver.html(owned)) } catch(e: CancellationException) { throw e } catch(e: Exception) { error = e.message }
                } },enabled = session != null) { Text("验证完成") }
            }
            val config = request.rule.json.optJSONObject("antiCrawlerConfig")
            if(config != null && config.optInt("captchaType") in listOf(2,3)) {
                TextButton({
                    val script = if(config.optInt("captchaType") == 3) config.optString("captchaScript") else {
                        val selector = JSONObject.quote(config.optString("captchaButton"))
                        "(function(){var b=document.evaluate($selector,document,null,XPathResult.FIRST_ORDERED_NODE_TYPE,null).singleNodeValue;if(b)b.click();})()"
                    }
                    session?.webView?.evaluateJavascript(script,null)
                },Modifier.fillMaxWidth(),enabled = session != null) { Text("执行此规则的验证操作") }
            }
        } }
    }
}
