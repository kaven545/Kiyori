package com.kiyori.feature.anime

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.widget.FrameLayout
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriMistBackdrop
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.kiyoriSurfaceColors
import com.kiyori.runtime.browser.browser.*
import com.kiyori.runtime.player.*
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriDialogOwnsScrim
import com.kiyori.ui.components.KiyoriModalDialog
import com.kiyori.ui.components.KiyoriOutlinedTextField
import java.util.Base64
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject

internal typealias AnimeRun = (String,suspend () -> Unit) -> Unit

@Composable internal fun AnimeUtilityPage(
    page: AnimePage,repo: AnimeRepository,state: AnimeLibraryState,network: AnimeNetwork,run: AnimeRun,
    notice: (String) -> Unit,error: (String) -> Unit,onHistory: (AnimeHistoryEntry) -> Unit,onOpenPage: (AnimePage) -> Unit,onBrowserLogin: (String) -> Unit = {},
    registerBack: ((() -> Boolean)?) -> Unit = {},onLeave: () -> Unit = {},
    onOpenSourceWeb: (AnimeRule,String) -> Unit = { _,_ -> },
    proxySnapshot: AnimeProxySnapshot = AnimeProxySnapshot(),
    onOpenProxyDialog: () -> Unit = {},
    onSetHostProxy: ((String, com.kiyori.platform.network.KiyoriNetworkRuleMode?) -> Unit)? = null,
) {
    val context = LocalContext.current
    when(page) {
        AnimePage.RULES -> AnimeRuleManagementPage(repo,state,network,run,notice,error,onOpenSourceWeb,proxySnapshot,onOpenProxyDialog,onSetHostProxy)
        AnimePage.COLLECTION_SYNC, AnimePage.DEVICE_SYNC -> AnimeSyncPage(repo,network,run,notice,error,page == AnimePage.COLLECTION_SYNC,onBrowserLogin,registerBack,onLeave)
        AnimePage.HISTORY -> AnimeHistoryPage(state,run,repo,onHistory)
        AnimePage.DOWNLOADS -> AnimeDownloadsPage(repo,state,run,notice)
        AnimePage.STORAGE -> AnimeStoragePage(repo,state,run,onOpenPage)
        else -> Unit
    }
}

private fun formatCatalogTimestamp(item: JSONObject): String {
    val raw = item.opt("lastUpdate") ?: return ""
    val millis = when (raw) {
        is Number -> raw.toLong()
        is String -> raw.toLongOrNull()
        else -> null
    } ?: return raw.toString()
    if (millis <= 0L) return ""
    return runCatching {
        java.time.Instant.ofEpochMilli(millis).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toString()
    }.getOrDefault("")
}

@Composable private fun AnimeRuleManagementPage(repo: AnimeRepository,state: AnimeLibraryState,network: AnimeNetwork,run: AnimeRun,
    notice: (String) -> Unit,error: (String) -> Unit,
    onOpenSourceWeb: (AnimeRule,String) -> Unit = { _,_ -> },
    proxySnapshot: AnimeProxySnapshot = AnimeProxySnapshot(),
    onOpenProxyDialog: () -> Unit = {},
    onSetHostProxy: ((String, com.kiyori.platform.network.KiyoriNetworkRuleMode?) -> Unit)? = null) {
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
    val deprecatedCount = remember(state.rules) { state.rules.count { it.isDeprecated } }
    suspend fun updateRule(rule: AnimeRule, preferredName: String = rule.name): Boolean {
        val next = network.repositoryRule(state.repository, preferredName)
        if(!isAnimeRuleNewer(rule.version,next.version)) return false
        val result = repo.importRules(next.raw)
        notice("已更新 ${rule.name} 至 v${next.version}（共 ${result.rules.size} 条）"); return true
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
    LazyColumn(Modifier.fillMaxSize(),contentPadding = PaddingValues(16.dp),verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { AnimeProxyStatusStrip(proxySnapshot, onOpenProxyDialog) }
        if (deprecatedCount > 0) {
            item {
                Surface(shape = KiyoriUiShapes.card, color = MaterialTheme.colorScheme.errorContainer) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("检测到 $deprecatedCount 个官方已废弃旧源", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onErrorContainer)
                            Text("已自动停用；清理后可保持规则列表整洁，观看历史保留。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer)
                        }
                        TextButton({
                            run("清理已失效规则") {
                                val count = repo.removeDeprecatedRules()
                                notice("已清理 $count 个已失效来源")
                            }
                        }) { Text("一键清理", color = MaterialTheme.colorScheme.onErrorContainer) }
                    }
                }
            }
        }
        item { FlowRow(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("${state.rules.size} 个已安装来源 · 兼容 Kazumi API 1–$KAZUMI_RULE_API",Modifier.fillMaxWidth(),style = MaterialTheme.typography.titleSmall)
            TextButton({ importOptions = !importOptions }) { Text(if(importOptions) "收起导入" else "导入") }
            TextButton({ repositoryOptions = !repositoryOptions }) { Text(if(repositoryOptions) "收起仓库" else "仓库") }
        } }
        if(importOptions) {
        item { FlowRow(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ importText = "" }) { Text("文本 / URL") }
            OutlinedButton({ fileImport.launch(arrayOf("application/json","text/*","application/octet-stream")) }) { Text("文件导入") }
            OutlinedButton({ editKey = null; edit = JSONObject().put("api",KAZUMI_RULE_API).put("name","").put("version","1.0").put("baseURL","")
                .put("searchURL","").put("searchList","").put("searchName","").put("searchResult","").put("chapterRoads","").put("chapterResult","").toString(2) }) { Text("新建规则") }
            IconButton({ exportText = JSONArray(state.rules.map { it.json }).toString(2); fileExport.launch("kazumi-rules.json") }) { Icon(Icons.Outlined.IosShare,"导出全部规则") }
        } }
        }
        if(repositoryOptions) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("官方仓库镜像（仅作用于官方仓库地址）", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    AnimeRulesMirror.entries.forEach { mirror ->
                        com.kiyori.ui.components.KiyoriCapsuleChip(
                            label = "${mirror.label} · ${mirror.description}",
                            selected = state.rulesMirror == mirror,
                            onClick = { run("切换规则仓库镜像") { repo.update { it.copy(rulesMirror = mirror) } } },
                            compact = true,
                        )
                    }
                }
            }
        }
        item { KiyoriOutlinedTextField(repository,{ repository = it },Modifier.fillMaxWidth(),label = { Text("规则仓库根地址") },singleLine = true) }
        item { FlowRow(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({ run("读取规则仓库") {
                val normalized = normalizedRepository(repository); val items = network.catalog(normalized)
                repo.update { it.copy(repository = normalized) }; catalog = items; catalogVisible = true
            } }) { Text("浏览仓库") }
            TextButton({ repository = KAZUMI_RULE_REPOSITORY }) { Text("官方仓库") }
            OutlinedButton({ run("更新全部规则") {
                val normalized = normalizedRepository(repository)
                if (normalized != state.repository) repo.update { it.copy(repository = normalized) }
                val batch = network.updateAllRules(normalized, state.rules)
                if (batch.updatedRules.isNotEmpty()) {
                    val payload = JSONArray(batch.updatedRules.map { it.json }).toString()
                    repo.importRules(payload)
                }
                notice(buildString {
                    append("更新 ${batch.updatedRules.size} 条，已是最新 ${batch.upToDateCount} 条")
                    if (batch.notInCatalogCount > 0) append("，不在仓库 ${batch.notInCatalogCount} 条")
                    if (batch.failures.isNotEmpty()) append("\n失败 ${batch.failures.size} 条：\n${batch.failures.joinToString("\n")}")
                })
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
            val hostRouting = resolveAnimeHostProxyRouting(rule.host, proxySnapshot)
            Surface(shape = KiyoriUiShapes.card,color = MaterialTheme.colorScheme.surfaceContainerLow) {
                Column(Modifier.padding(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if(selection != null) Checkbox(rule.key in selection.orEmpty(),{ checked -> selection = if(checked) selection.orEmpty() + rule.key else selection.orEmpty() - rule.key })
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(rule.name)
                                if (rule.isDeprecated) Text("已失效", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                                AnimeHostProxyBadge(hostRouting)
                            }
                            Text("v${rule.version} · API ${rule.apiVersion} · ${rule.searchMode}/${rule.chapterMode} · ${rule.host}",style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        com.kiyori.ui.components.KiyoriSwitch(rule.key !in state.disabled,{ enabled -> run("更新规则状态") { repo.toggleRule(rule,enabled) } })
                    var menu by remember { mutableStateOf(false) }
                    Box {
                        IconButton({ menu = true }) { Icon(Icons.Outlined.MoreHoriz,"操作",Modifier.size(20.dp)) }
                        DropdownMenu(
                            menu,
                            { menu = false },
                            shape = KiyoriUiShapes.card,
                            containerColor = kiyoriSurfaceColors().popup,
                        ) {
                            DropdownMenuItem(text = { Text("打开官网（内置浏览器）") }, onClick = { menu = false; onOpenSourceWeb(rule, rule.base) })
                            DropdownMenuItem(text = { Text("编辑") },onClick = { menu = false; editKey = rule.key; edit = rule.json.toString(2) })
                            DropdownMenuItem(text = { Text("测试") },onClick = { menu = false; testRule = rule; testItems = emptyList(); testReport = "" })
                            DropdownMenuItem(text = { Text("更新") },onClick = { menu = false; run("更新 ${rule.name}") {
                                val catalogName = catalog.firstOrNull { it.optString("name").equals(rule.name, true) }?.optString("name")?.takeIf(String::isNotBlank) ?: rule.name
                                if(!updateRule(rule, catalogName)) notice("远程规则版本不高于本地，已跳过更新")
                            } })
                            if (proxySnapshot.isRuleModeActive && rule.host.isNotBlank() && onSetHostProxy != null) {
                                DropdownMenuItem(text = { Text("规则模式：走代理") }, onClick = { menu = false; onSetHostProxy(rule.host, com.kiyori.platform.network.KiyoriNetworkRuleMode.PROXY) })
                                DropdownMenuItem(text = { Text("规则模式：直连") }, onClick = { menu = false; onSetHostProxy(rule.host, com.kiyori.platform.network.KiyoriNetworkRuleMode.DIRECT) })
                                DropdownMenuItem(text = { Text("规则模式：跟随订阅") }, onClick = { menu = false; onSetHostProxy(rule.host, null) })
                            }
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
            item { FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.Center) {
                AnimeChoiceMenu(catalogFilter,listOf("全部","已安装","未安装","可更新"),{ catalogFilter = it })
                AnimeChoiceMenu(catalogSort,listOf("名称","最近更新"),{ catalogSort = it })
                val missing = catalog.filter { item -> state.rules.none { it.name.equals(item.getString("name"), true) } }
                if (missing.isNotEmpty()) {
                    TextButton({
                        run("安装缺失规则") {
                            val downloaded = mutableListOf<AnimeRule>()
                            val failures = mutableListOf<String>()
                            for (item in missing) {
                                val name = item.getString("name")
                                try { downloaded += network.repositoryRule(state.repository, name) }
                                catch (e: CancellationException) { throw e }
                                catch (e: Exception) { failures += "$name：${e.message}" }
                            }
                            if (downloaded.isNotEmpty()) repo.importRules(JSONArray(downloaded.map { it.json }).toString())
                            notice("已安装 ${downloaded.size} 条规则" + if (failures.isEmpty()) "" else "\n失败 ${failures.size} 条：\n${failures.joinToString("\n")}")
                        }
                    }) { Text("安装全部缺失 (${missing.size})") }
                }
            } }
            val entries = catalog.filter { item ->
                val local = state.rules.firstOrNull { it.name.equals(item.getString("name"),true) }
                val remoteVer = item.opt("version")?.toString().orEmpty()
                item.getString("name").contains(ruleQuery,true) && when(catalogFilter) {
                    "已安装" -> local != null; "未安装" -> local == null
                    "可更新" -> local != null && runCatching { isAnimeRuleNewer(local.version, remoteVer) }.getOrDefault(false)
                    else -> true
                }
            }.let {
                if(catalogSort == "最近更新") it.sortedByDescending { item -> (item.opt("lastUpdate") as? Number)?.toLong() ?: item.optString("lastUpdate").toLongOrNull() ?: 0L }
                else it.sortedBy { item -> item.getString("name").lowercase() }
            }
            items(entries,key = { "catalog-rule:${it.getString("name")}" }) { item ->
                val name = item.getString("name")
                val remoteVer = item.opt("version")?.toString().orEmpty()
                val local = state.rules.firstOrNull { it.name.equals(name, true) }
                val updatable = local != null && runCatching { isAnimeRuleNewer(local.version, remoteVer) }.getOrDefault(false)
                val updatedDate = formatCatalogTimestamp(item)
                Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(name)
                        Text(
                            buildString {
                                append(if (updatable && local != null) "v${local.version} → v$remoteVer" else "v$remoteVer")
                                if (item.optBoolean("antiCrawlerEnabled")) append(" · 需验证")
                                if (updatedDate.isNotBlank()) append(" · $updatedDate")
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (updatable) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton({ run("安装 $name") {
                        if(local == null) imported(repo.importRules(network.repositoryRule(state.repository,name).raw))
                        else if(!updateRule(local, name)) notice("远程规则版本不高于本地，已跳过更新")
                    } }) { Text(when { local == null -> "安装"; updatable -> "更新"; else -> "已最新" }) }
                }
            }
        }
    }
    if(removeSelection) KiyoriAlertDialog(onDismissRequest = { removeSelection = false },title = { Text("移除 ${selection?.size} 条规则？") },text = { Text("观看历史和离线下载保留。") },
        confirmButton = { TextButton({ run("批量移除规则") {
            val keys = selection.orEmpty()
            repo.update { s -> s.copy(rules = s.rules.filter { it.key !in keys },disabled = s.disabled - keys,
                deletedRules = s.deletedRules + keys.associateWith { System.currentTimeMillis() }) }
            selection = null; removeSelection = false
        } }, colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = androidx.compose.material3.MaterialTheme.colorScheme.error)) { Text("确认移除") } },dismissButton = { TextButton({ removeSelection = false }) { Text("取消") } })
    importText?.let { value -> KiyoriAlertDialog(onDismissRequest = { importText = null },title = { Text("导入 Kazumi 规则") },
        text = { KiyoriOutlinedTextField(value,{ importText = it },Modifier.fillMaxWidth().heightIn(min = 180.dp,max = 360.dp),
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
    remove?.let { rule -> KiyoriAlertDialog(onDismissRequest = { remove = null },title = { Text("移除 ${rule.name}？") },text = { Text("观看历史保留；重新导入同名规则后可继续观看。") },
        confirmButton = { TextButton({ run("移除规则") { repo.deleteRule(rule); remove = null } }, colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = androidx.compose.material3.MaterialTheme.colorScheme.error)) { Text("移除") } },dismissButton = { TextButton({ remove = null }) { Text("取消") } }) }
    testRule?.let { rule -> KiyoriModalDialog(onDismissRequest = { testRule = null }) {
        Surface(Modifier.fillMaxSize(), shape = KiyoriUiShapes.dialog, color = kiyoriSurfaceColors().popup) {
            Column(Modifier.padding(16.dp).imePadding(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${rule.name} · 规则测试", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                AnimeSearchBox(testKeyword, { testKeyword = it }, "搜索关键词")
                Button({ run("测试规则搜索") {
                    val engine = AnimeRuleEngine { spec ->
                        val cookie = if(spec.includeCookies) AnimeBrowserResolver(context).cookies(spec.url) else ""
                        network.request(spec.copy(headers = spec.headers + if(cookie.isBlank()) emptyMap() else mapOf("Cookie" to cookie)))
                    }
                    testItems = withContext(Dispatchers.IO) { engine.search(rule,testKeyword) }; testReport = "匹配 ${testItems.size} 个搜索结果；点击结果测试线路"
                } }, enabled = testKeyword.isNotBlank(), shape = KiyoriUiShapes.control) { Text("执行搜索测试") }
                LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { Text(testReport, style = MaterialTheme.typography.bodyMedium) }
                    items(testItems, key = { "${it.name}:${it.source}" }) { item ->
                        TextButton({ run("测试规则选集") {
                            val engine = AnimeRuleEngine { spec ->
                                val cookie = if(spec.includeCookies) AnimeBrowserResolver(context).cookies(spec.url) else ""
                                network.request(spec.copy(headers = spec.headers + if(cookie.isBlank()) emptyMap() else mapOf("Cookie" to cookie)))
                            }
                            val roads = withContext(Dispatchers.IO) { engine.chapters(rule,item.source) }
                            testReport = roads.joinToString("\n") { "${it.name}：${it.episodes.size} 集\n${it.episodes.joinToString("、") { ep -> ep.name }}" }.ifBlank { "未匹配到剧集" }
                        } }, shape = KiyoriUiShapes.control) { Text(item.name) }
                    }
                }
                TextButton({ testRule = null }, Modifier.fillMaxWidth(), shape = KiyoriUiShapes.control) { Text("关闭") }
            }
        }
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
            Surface(shape = KiyoriUiShapes.card,color = MaterialTheme.colorScheme.surfaceContainerLow) { Column(Modifier.padding(horizontal = 10.dp,vertical = 4.dp)) {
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
            Surface(shape = KiyoriUiShapes.card,color = MaterialTheme.colorScheme.surfaceContainerLow) { Column(Modifier.padding(12.dp)) {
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
    deletion?.let { ids -> KiyoriAlertDialog(onDismissRequest = { deletion = null },title = { Text("删除 ${ids.size} 个下载及离线文件？") },
        confirmButton = { TextButton({ ids.forEach { manager.performAction(it,BrowserDownloadAction.DELETE_WITH_FILE) }; run("删除下载关联") { repo.removeDownloads(ids) }; deletion = null }, colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = androidx.compose.material3.MaterialTheme.colorScheme.error)) { Text("删除文件") } },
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
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        KiyoriDialogOwnsScrim()
        val mist = kiyoriMistBackdropColors()
        Box(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .kiyoriMistBackdrop(mist),
        ) {
            Column(
                Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
                    .imePadding(),
            ) {
                com.kiyori.ui.components.KiyoriCompactTopBar(
                    title = "${request.rule.name} · 完成站点验证",
                    onBack = onClose,
                )
                error?.let { AnimeErrorBanner(it) }
                AndroidView(factory = { FrameLayout(it).also { frame -> host.attachContainer(frame) } },
                    modifier = Modifier.fillMaxWidth().weight(1f),update = { host.setActiveWebView(session?.webView) })
                Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClose, shape = KiyoriUiShapes.control) { Text("取消") }
                    Spacer(Modifier.weight(1f))
                    Button({ val owned = session; if(owned != null) scope.launch {
                        try { onComplete(resolver.html(owned)) } catch(e: CancellationException) { throw e } catch(e: Exception) { error = e.message }
                    } }, enabled = session != null, shape = KiyoriUiShapes.control) { Text("验证完成") }
                }
                val config = request.rule.json.optJSONObject("antiCrawlerConfig")
                if(config != null && config.optInt("captchaType") in listOf(2,3)) {
                    TextButton({
                        val script = if(config.optInt("captchaType") == 3) config.optString("captchaScript") else {
                            val selector = JSONObject.quote(config.optString("captchaButton"))
                            "(function(){var b=document.evaluate($selector,document,null,XPathResult.FIRST_ORDERED_NODE_TYPE,null).singleNodeValue;if(b)b.click();})()"
                        }
                        session?.webView?.evaluateJavascript(script,null)
                    }, Modifier.fillMaxWidth().padding(horizontal = 12.dp), enabled = session != null, shape = KiyoriUiShapes.control) { Text("执行此规则的验证操作") }
                }
            }
        }
    }
}
